import {parseFormula, validateFormula, type FormulaField, type FormulaFunction} from '@simplepoint/calculation';
import type {
  FormComponentDefinition,
  FormCondition,
  FormDynamicDefault,
  FormFieldWritePolicy,
  FormRuleDefinition,
} from '../FormRuntime/contracts.ts';
import type {DesignDocument, DesignField} from './contracts.ts';
import {persistentField} from './fieldCapabilities.ts';
import {businessReferenceField, fieldRelation} from './relations/model.ts';
import {sameDesignValue} from './draftState.ts';

export type FieldAccessMode = 'EDITABLE' | 'CREATE_ONLY' | 'UNTIL_SUBMITTED' | 'SYSTEM_LOCKED' | 'UI_READ_ONLY';

export const WIDTH_PRESETS = [24, 12, 8, 6] as const;

export function isWidthPreset(span: number): boolean {
  return (WIDTH_PRESETS as readonly number[]).includes(span);
}

/**
 * Resolve the user-facing access mode from the underlying node/field contract
 * without altering or dropping any existing backend semantics.
 */
export function resolveFieldAccessMode(
  node?: Pick<FormComponentDefinition, 'readOnly'>,
  field?: Pick<DesignField, 'writePolicy' | 'access'>,
): FieldAccessMode {
  if (field?.access?.readOnly === true) return 'SYSTEM_LOCKED';
  if (field?.writePolicy === 'CREATE_ONLY') return 'CREATE_ONLY';
  if (field?.writePolicy === 'UNTIL_SUBMITTED') return 'UNTIL_SUBMITTED';
  if (node?.readOnly) return 'UI_READ_ONLY';
  return 'EDITABLE';
}

/**
 * Mutate a cloned node/field pair to match the chosen business access mode,
 * preserving unrelated create/edit visibility rules on `field.access`.
 */
export function applyFieldAccessMode(
  node: Pick<FormComponentDefinition, 'readOnly'> | undefined,
  field: DesignField | undefined,
  mode: FieldAccessMode,
  allowedWritePolicies: readonly FormFieldWritePolicy[],
): void {
  if (node) {
    node.readOnly = mode === 'UI_READ_ONLY';
  }
  if (!field || field.serialNumber || field.calculation || !persistentField(field)) return;

  if (mode === 'CREATE_ONLY' && allowedWritePolicies.includes('CREATE_ONLY')) {
    field.writePolicy = 'CREATE_ONLY';
  } else if (mode === 'UNTIL_SUBMITTED' && allowedWritePolicies.includes('UNTIL_SUBMITTED')) {
    field.writePolicy = 'UNTIL_SUBMITTED';
  } else {
    delete field.writePolicy;
  }

  if (mode === 'SYSTEM_LOCKED') {
    field.access = {
      readOnly: true,
      create: field.access?.create ?? 'WRITE',
      edit: field.access?.edit ?? 'WRITE',
    };
  } else if (field.access) {
    const hasOther = field.access.create === 'HIDDEN' || field.access.edit === 'READ' || field.access.edit === 'HIDDEN';
    if (hasOther) {
      field.access = {...field.access, readOnly: false};
    } else {
      delete field.access;
    }
  }
}

/**
 * Return available access modes for the selected field/node based on platform
 * capabilities and whether the field is persistent/editable.
 */
export function availableFieldAccessModes(
  hasNode: boolean,
  field: DesignField | undefined,
  writePolicies: readonly FormFieldWritePolicy[],
): FieldAccessMode[] {
  const modes: FieldAccessMode[] = ['EDITABLE'];
  const canPersistPolicy = Boolean(field && !field.serialNumber && !field.calculation && persistentField(field));
  if (canPersistPolicy) {
    if (writePolicies.includes('CREATE_ONLY')) modes.push('CREATE_ONLY');
    if (writePolicies.includes('UNTIL_SUBMITTED')) modes.push('UNTIL_SUBMITTED');
    modes.push('SYSTEM_LOCKED');
  }
  if (hasNode) {
    modes.push('UI_READ_ONLY');
  }
  return modes;
}

/** Whether the widget has an explicit scene-level display label separate from the field name. */
export function hasSceneLabelOverride(
  node: Pick<FormComponentDefinition, 'label' | 'labelLocalization'>,
  field?: Pick<DesignField, 'label' | 'labelLocalization'>,
): boolean {
  if (!field) return false;
  const nodeLabel = node.label?.trim() ?? '';
  if (nodeLabel && nodeLabel !== field.label.trim()) return true;
  if (node.labelLocalization && !sameDesignValue(node.labelLocalization, field.labelLocalization)) {
    const hasCustomTranslation =
      node.labelLocalization.defaultValue.trim() !== field.label.trim() ||
      Object.values(node.labelLocalization.translations).some((value) => Boolean(value.trim()));
    return hasCustomTranslation;
  }
  return false;
}

/** Detect whether any non-default option lives inside the collapsed Advanced section. */
export function hasActiveAdvancedSettings(
  node: Pick<FormComponentDefinition, 'label' | 'labelLocalization' | 'description'>,
  field?: DesignField,
): boolean {
  if (node.description?.trim()) return true;
  if (!field) return false;
  if (hasSceneLabelOverride(node, field)) return true;
  if (field.calculation) return true;
  if (field.storageRequired) return true;
  if (
    field.validation &&
    (field.validation.minLength != null || field.validation.maxLength != null || field.validation.pattern)
  ) {
    return true;
  }
  if (field.type === 'STRING' && field.length != null && field.length !== 255) return true;
  if (field.type === 'DECIMAL' && (field.precision !== 18 || field.scale !== 2)) return true;
  return false;
}

function conditionReferencesField(condition: FormCondition, fieldId: string): boolean {
  if (condition.fieldId === fieldId) return true;
  return condition.children.some((child) => conditionReferencesField(child, fieldId));
}

export type FieldRuleSummary = {
  targeted: FormRuleDefinition[];
  referenced: FormRuleDefinition[];
  total: number;
};

/** Summarize all interactive rules targeting a component or triggered by its backing field. */
export function summarizeFieldRules(
  document: Pick<DesignDocument, 'rules'>,
  componentId: string,
  fieldId?: string | null,
): FieldRuleSummary {
  const targeted = document.rules.filter((rule) => rule.targetComponentId === componentId);
  const referenced = fieldId
    ? document.rules.filter(
        (rule) => rule.targetComponentId !== componentId && conditionReferencesField(rule.condition, fieldId),
      )
    : [];
  return {targeted, referenced, total: targeted.length + referenced.length};
}

export type CanvasLogicBadge =
  | {kind: 'formula'}
  | {kind: 'serial'}
  | {kind: 'relation'; mappingsCount: number; configured: boolean}
  | {kind: 'rules'; count: number}
  | {kind: 'dynamic'; dynamicDefault: FormDynamicDefault}
  | {kind: 'lock'; mode: Exclude<FieldAccessMode, 'EDITABLE'>};

/** Derive compact logic badges rendered directly on canvas cards so hidden behavior stays visible. */
export function canvasNodeBadges(document: DesignDocument, node: FormComponentDefinition): CanvasLogicBadge[] {
  const badges: CanvasLogicBadge[] = [];
  const field = node.fieldId ? document.fields.find((item) => item.fieldId === node.fieldId) : undefined;

  if (field?.calculation) {
    badges.push({kind: 'formula'});
  }
  if (field?.serialNumber) {
    badges.push({kind: 'serial'});
  }
  if (field && (node.componentType === 'field.reference' || businessReferenceField(document, field))) {
    const relation = fieldRelation(document, {fieldId: field.fieldId});
    badges.push({
      kind: 'relation',
      configured: Boolean(relation?.target),
      mappingsCount: relation?.mappings?.length ?? 0,
    });
  }
  const rules = summarizeFieldRules(document, node.componentId, node.fieldId);
  if (rules.total > 0) {
    badges.push({kind: 'rules', count: rules.total});
  }
  if (field?.dynamicDefault) {
    badges.push({kind: 'dynamic', dynamicDefault: field.dynamicDefault});
  }
  const accessMode = resolveFieldAccessMode(node, field);
  if (accessMode !== 'EDITABLE' && !field?.calculation && !field?.serialNumber) {
    badges.push({kind: 'lock', mode: accessMode});
  }
  return badges;
}

export type FormulaPreset = {
  id: string;
  labelKey: string;
  fallbackLabel: string;
  expression: string;
  description: string;
};

const NUMERIC_TYPES = new Set(['DECIMAL', 'INT32', 'INT64']);

/**
 * Build context-aware, syntax-verified formula starter presets from the current form fields
 * and available server function catalog.
 */
export function formulaStarterTemplates(
  fields: readonly FormulaField[],
  functions: readonly FormulaFunction[],
  scope: string,
): FormulaPreset[] {
  const hasFn = (name: string) => functions.some((item) => item.name.toUpperCase() === name);
  const candidates: FormulaPreset[] = [];
  const numericFields = fields.filter((item) => NUMERIC_TYPES.has(item.type));
  const detailNumeric = numericFields.filter((item) => item.id.includes('.') && !item.id.startsWith('parent.'));
  const localNumeric = numericFields.filter((item) => !item.id.includes('.'));

  if (scope === 'parent' && detailNumeric.length > 0 && hasFn('SUM')) {
    const first = detailNumeric[0];
    candidates.push({
      id: `sum:${first.id}`,
      labelKey: 'app.calculation.preset.sumDetail',
      fallbackLabel: `汇总明细「${first.label}」`,
      expression: `SUM([${first.id}])`,
      description: `${first.group ? `${first.group} · ` : ''}${first.label}`,
    });
  }
  if (scope === 'parent' && detailNumeric.length > 0 && hasFn('COUNT')) {
    const first = detailNumeric[0];
    candidates.push({
      id: `count:${first.id}`,
      labelKey: 'app.calculation.preset.countDetail',
      fallbackLabel: `统计明细行数（${first.group || first.label}）`,
      expression: `COUNT([${first.id}])`,
      description: first.group || first.label,
    });
  }
  if (localNumeric.length >= 2) {
    const [first, second] = localNumeric;
    candidates.push({
      id: `mul:${first.id}:${second.id}`,
      labelKey: 'app.calculation.preset.multiply',
      fallbackLabel: `${first.label} × ${second.label}`,
      expression: `[${first.id}] * [${second.id}]`,
      description: `${first.label} × ${second.label}`,
    });
    candidates.push({
      id: `add:${first.id}:${second.id}`,
      labelKey: 'app.calculation.preset.add',
      fallbackLabel: `${first.label} + ${second.label}`,
      expression: `[${first.id}] + [${second.id}]`,
      description: `${first.label} + ${second.label}`,
    });
  }

  return candidates.filter((preset) => {
    try {
      validateFormula(parseFormula(preset.expression), fields, functions);
      return true;
    } catch {
      // Skip any preset whose inferred fields or functions are incompatible with the active catalog.
      return false;
    }
  });
}
