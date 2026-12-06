import type {DesignField} from '@simplepoint/components/FormDesigner/contracts';
import type {FormCondition, FormValue} from '@simplepoint/components/FormRuntime/contracts';
import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type {RuleField, RuleSpec} from './executionRuleModel';

export const triggerKinds = ['APPROVED', 'REJECTED', 'WITHDRAWN', 'APPROVAL_NODE', 'STEP_SUCCEEDED', 'STEP_FAILED'] as const;
export type TriggerKind = typeof triggerKinds[number];
export type PlanTrigger = {kind: TriggerKind; reference?: string};

export type WritebackTarget = {detailId?: string; fieldId: string};
export const valueSources = ['CONSTANT', 'SNAPSHOT', 'DECISION', 'DECIDED_AT', 'CALCULATION', 'RECEIPT'] as const;
export type ValueSource = typeof valueSources[number];
export const receiptFields = ['OPERATION_ID', 'RECORD_ID', 'RESULT', 'REASON', 'COMPLETED_AT', 'OUTPUT'] as const;
export type ReceiptField = typeof receiptFields[number];
export type WritebackValue =
  | {source: 'CONSTANT'; constant: FormValue}
  | {source: 'SNAPSHOT'; snapshot: WritebackTarget}
  | {source: 'DECISION' | 'DECIDED_AT'}
  | {source: 'CALCULATION'; calculation: {languageVersion: '1'; expression: string}}
  | {source: 'RECEIPT'; receipt: ReceiptField; output?: string};

export type Assignment = {target: WritebackTarget; value: WritebackValue};
export type Writeback = {
  condition?: FormCondition;
  conflict: 'PROTECT_FIELDS' | 'REQUIRE_VERSION';
  assignments: Assignment[];
};
export type ExecutionStep = {key: string; label: string; trigger: PlanTrigger; resumeNode?: string}
  & ({action: RuleSpec; writeback?: never} | {writeback: Writeback; action?: never});
export type ExecutionPlan = {steps: ExecutionStep[]};

type FieldOption = {field: RuleField; storageMode: DesignField['storageMode']; choices: {value: string; label: string; labelLocalization?: LocalizedText}[]};
export type WritebackCatalog = {fields: FieldOption[];
  details: {id: string; label: string; labelLocalization?: LocalizedText; fields: FieldOption[]}[]};
export type WorkflowNodes = {approvals: {id: string; label: string}[];
  waits: {id: string; label: string; approvalNode: string}[]};

export const receiptTrigger = (trigger: TriggerKind) => trigger === 'STEP_SUCCEEDED' || trigger === 'STEP_FAILED';
export const fieldKey = (target: WritebackTarget) => JSON.stringify([target.detailId ?? null, target.fieldId]);

/** Follow the dependency chain while excluding a step being edited as its own ancestor. */
export function executionPath(trigger: PlanTrigger, steps: ExecutionStep[], excluded: string, conditional = false) {
  const seen = new Set([excluded]);
  let current = trigger;
  let unconditional = !conditional;
  while (receiptTrigger(current.kind)) {
    if (!current.reference || seen.has(current.reference)) return undefined;
    seen.add(current.reference);
    const parent = steps.find(step => step.key === current.reference);
    if (!parent) return undefined;
    unconditional &&= current.kind === 'STEP_SUCCEEDED' && !parent.action?.condition && !parent.writeback?.condition;
    current = parent.trigger;
  }
  return {root: current, canResume: unconditional && current.kind === 'APPROVAL_NODE'};
}
