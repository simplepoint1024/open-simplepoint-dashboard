import type {EntitySelectSource} from '@simplepoint/components/EntitySelect';
import type {RJSFSchema} from '@rjsf/utils';
import type {FormCondition, FormFieldDefinition} from '@simplepoint/components/FormRuntime/contracts';
import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type {ExecutionPlan, RelatedRoleTarget, RelatedWritebackTarget, WritebackCatalog} from './executionPlanModel';

export type ExecutionAction = 'NONE' | 'CREATE_RECEIPT' | 'REQUEST_EXTERNAL_RESULT';
export type RuleField = Pick<FormFieldDefinition, 'type' | 'length' | 'precision' | 'scale'> & {
  id: string;
  label: string;
  labelLocalization?: LocalizedText;
  writable: boolean;
  masked: boolean;
  referenceTargetFormId?: string;
  componentType?: string;
};
export type RuleDetail = {id: string; label: string; labelLocalization?: LocalizedText; fields: RuleField[]};
export type RuleFieldCatalog = {
  fields: RuleField[];
  details: RuleDetail[];
  canCreate: boolean;
  canStartProcess: boolean;
};
export type RulePage = {
  formId: string;
  formVersion: number;
  fields: RuleField[];
  references: RuleField[];
  details: RuleDetail[];
  actions: ExecutionAction[];
  externalClients: string[];
  writeback?: WritebackCatalog;
  relatedWritebacks?: RelatedWritebackTarget[];
  roleFields?: RuleField[];
  relatedRoleTargets?: RelatedRoleTarget[];
  scheduleRuleFields?: RuleField[];
};
export type RuleBinding = {formVersion: number; definitionId: string; definitionVersion: number};
type ReceiptState = 'DRAFT' | 'SUBMITTED';
type ReceiptConstant = {kind: string; value?: string | null};
export type ReceiptDetailRowTemplate = {
  targetDetailId: string;
  when?: FormCondition | null;
  fields: Record<string, unknown>;
};
export type CrossAppTargetOption = {
  applicationId: string;
  applicationName: string;
  applicationNameLocalization?: LocalizedText;
  pageId: string;
  pageName: string;
  pageNameLocalization?: LocalizedText;
  formId: string;
};
type Receipt = {
  targetApplicationId?: string;
  targetPageId: string;
  targetFormId: string;
  targetFormVersion: number;
  sourceRecordField?: string;
  fields: Record<string, string>;
  sourceDetailId?: string;
  targetDetailId?: string;
  sourceRowField?: string;
  detailFields?: Record<string, string>;
  targetState?: ReceiptState;
  constants?: Record<string, ReceiptConstant>;
  valueFields?: Record<string, unknown>;
  detailRowTemplates?: ReceiptDetailRowTemplate[];
};
type External = {clientId: string};
export type RuleSpec = {
  action: ExecutionAction;
  condition?: FormCondition;
  receipt?: Receipt;
  external?: External;
  plan?: ExecutionPlan;
};
export type RuleVersion = {version: number; spec: RuleSpec; publishedAt: string};
export type RuleWorkspace = {draftRevision: number; draft?: RuleSpec; versions: RuleVersion[]};
export type RulePreview = {action: ExecutionAction; matched: boolean; input: Record<string, unknown>};
export type RuleInputs = Partial<Omit<Receipt, 'targetFormId' | 'targetFormVersion'> & External> & {
  action: ExecutionAction;
  conditional?: boolean;
  copyDetails?: boolean;
};

export const ruleInputs = (spec?: RuleSpec): RuleInputs => ({
  action: spec?.action ?? 'NONE',
  ...(spec?.receipt ?? spec?.external),
  conditional: !!spec?.condition,
  copyDetails: !!spec?.receipt?.sourceDetailId,
});

export function updateRuleInputs(previous: RuleInputs, value: RuleInputs): RuleInputs {
  if (value.action !== previous.action) return {action: value.action, conditional: value.conditional};
  const next = {...value};
  if (next.targetApplicationId !== previous.targetApplicationId) {
    delete next.targetPageId;
    next.fields = {};
    next.copyDetails = false;
    delete next.sourceDetailId;
    delete next.targetDetailId;
    delete next.sourceRecordField;
    delete next.sourceRowField;
    delete next.detailFields;
    delete next.constants;
    delete next.valueFields;
    delete next.detailRowTemplates;
  } else if (next.targetPageId !== previous.targetPageId) {
    next.fields = {};
    next.copyDetails = false;
    delete next.targetDetailId;
    delete next.sourceRecordField;
    delete next.sourceRowField;
    delete next.constants;
    delete next.valueFields;
    delete next.detailRowTemplates;
  }
  if (!next.copyDetails) {
    delete next.sourceDetailId;
    delete next.targetDetailId;
    delete next.sourceRowField;
    delete next.detailFields;
  } else {
    delete next.detailRowTemplates;
  }
  if (
    next.copyDetails &&
    (next.sourceDetailId !== previous.sourceDetailId || next.targetDetailId !== previous.targetDetailId)
  ) {
    next.detailFields = {};
    delete next.sourceRowField;
  }
  if (next.sourceRecordField && next.fields)
    next.fields = Object.fromEntries(
      Object.entries(next.fields).filter(([, value]) => value !== next.sourceRecordField),
    );
  if (next.sourceRowField && next.detailFields)
    next.detailFields = Object.fromEntries(
      Object.entries(next.detailFields).filter(([, value]) => value !== next.sourceRowField),
    );
  return next;
}

export function buildRule(
  inputs: RuleInputs,
  condition?: FormCondition,
  target?: RulePage,
  currentAppId?: string,
): RuleSpec {
  const {action} = inputs;
  if (action === 'NONE') return {action};
  if (action === 'REQUEST_EXTERNAL_RESULT') {
    if (!inputs.clientId) throw new Error();
    return {action, condition, external: {clientId: inputs.clientId}};
  }
  if (!target || !inputs.targetPageId) throw new Error();
  const mappedFields = selected(inputs.fields);
  const constants = inputs.constants && Object.keys(inputs.constants).length ? inputs.constants : undefined;
  const valueFields = inputs.valueFields && Object.keys(inputs.valueFields).length ? inputs.valueFields : undefined;
  const detailRowTemplates =
    !inputs.copyDetails && inputs.detailRowTemplates?.length ? inputs.detailRowTemplates : undefined;
  const sourceRecordField = inputs.sourceRecordField || undefined;
  if (!sourceRecordField && !Object.keys(mappedFields).length && !constants && !valueFields && !detailRowTemplates) {
    throw new Error();
  }
  const detailFields = inputs.copyDetails ? selected(inputs.detailFields) : {};
  if (
    inputs.copyDetails &&
    (!inputs.sourceDetailId || !inputs.targetDetailId || !inputs.sourceRowField || !Object.keys(detailFields).length)
  )
    throw new Error();
  const targetApplicationId =
    inputs.targetApplicationId && inputs.targetApplicationId !== currentAppId ? inputs.targetApplicationId : undefined;
  return {
    action,
    condition,
    receipt: {
      ...(targetApplicationId && {targetApplicationId}),
      targetPageId: inputs.targetPageId,
      targetFormId: target.formId,
      targetFormVersion: target.formVersion,
      ...(sourceRecordField && {sourceRecordField}),
      fields: mappedFields,
      ...(inputs.copyDetails && {
        sourceDetailId: inputs.sourceDetailId,
        targetDetailId: inputs.targetDetailId,
        sourceRowField: inputs.sourceRowField,
        detailFields,
      }),
      ...(inputs.targetState && {targetState: inputs.targetState}),
      ...(constants && {constants}),
      ...(valueFields && {valueFields}),
      ...(detailRowTemplates && {detailRowTemplates}),
    },
  };
}

function selected(values?: Record<string, string>) {
  const entries = Object.entries(values ?? {}).filter(([, value]) => !!value);
  if (new Set(entries.map(([, target]) => target)).size !== entries.length) throw new Error();
  return Object.fromEntries(entries);
}

/** A capability or mapping option only takes effect after the author chooses it. */
export const executionFormDefaults = {constAsDefaults: 'skipOneOf', emptyObjectFields: 'skipEmptyDefaults'} as const;

export const choice = (title: string, options: {value: string; label: string}[]): RJSFSchema =>
  options.length
    ? {type: 'string', title, oneOf: options.map((option) => ({const: option.value, title: option.label}))}
    : {type: 'string', title, readOnly: true, not: {}};

export const formWorkflowsSource: EntitySelectSource = {
  key: 'app.published-form.workflows',
  searchParams: (keyword, page, size) => ({keyword, page, size}),
  option: (row) =>
    typeof row.id === 'string' && typeof row.name === 'string' && typeof row.version === 'number'
      ? {
          value: `${row.id}:${row.version}`,
          label: `${row.name} · v${row.version}`,
          metadata: {definitionId: row.id, definitionVersion: row.version},
        }
      : undefined,
};

export const identityField = (field: RuleField) => field.type === 'STRING' || field.type === 'UUID';

export const receiptIdentityTarget = (field: RuleField) =>
  field.writable && identityField(field) && (field.type === 'UUID' || field.length == null || field.length >= 36);

export function assignableField(source: RuleField, target: RuleField) {
  if ((source.referenceTargetFormId ?? null) !== (target.referenceTargetFormId ?? null)) return false;
  if (
    source.type !== target.type ||
    (target.length != null && (source.length == null || source.length > target.length))
  )
    return false;
  if (source.type !== 'DECIMAL') return true;
  return (
    source.precision != null &&
    source.scale != null &&
    target.precision != null &&
    target.scale != null &&
    source.scale <= target.scale &&
    source.precision - source.scale <= target.precision - target.scale
  );
}

export function mappingSchema(
  title: string,
  from: RuleField[],
  to: RuleField[],
  reserved: string | undefined,
  label: (field: RuleField) => string,
  unmapped: string,
  current?: Record<string, string>,
): RJSFSchema {
  const properties: Record<string, RJSFSchema> = {};
  for (const input of from) {
    const compatible = to.filter(
      (output) => output.writable && output.id !== reserved && assignableField(input, output),
    );
    if (compatible.length || current?.[input.id])
      properties[input.id] = choice(label(input), [
        {value: '', label: unmapped},
        ...compatible.map((output) => ({value: output.id, label: label(output)})),
      ]);
  }
  return {type: 'object', title, properties};
}
