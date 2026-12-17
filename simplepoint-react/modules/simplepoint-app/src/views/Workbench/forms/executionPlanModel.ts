import type {DesignField} from '@simplepoint/components/FormDesigner/contracts';
import type {FormCondition, FormValue} from '@simplepoint/components/FormRuntime/contracts';
import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type {RuleBinding, RuleField, RuleSpec} from './executionRuleModel';

export const RECORD_LIFECYCLE_DEFINITION_ID = 'sp.record.lifecycle';
export const RECORD_LIFECYCLE_DEFINITION_VERSION = 1;

export const isRecordLifecycleBinding = (binding?: RuleBinding) =>
  binding?.definitionId === RECORD_LIFECYCLE_DEFINITION_ID
  && binding.definitionVersion === RECORD_LIFECYCLE_DEFINITION_VERSION;

export const workflowTriggerKinds = [
  'SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN', 'APPROVAL_NODE', 'SCHEDULE_TRIGGERED', 'STEP_SUCCEEDED', 'STEP_FAILED',
] as const;
export const recordTriggerKinds = [
  'RECORD_CREATED', 'RECORD_UPDATED', 'RECORD_SUBMITTED', 'SCHEDULE_TRIGGERED', 'STEP_SUCCEEDED', 'STEP_FAILED',
] as const;
export const triggerKinds = [
  'SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN', 'APPROVAL_NODE',
  'RECORD_CREATED', 'RECORD_UPDATED', 'RECORD_SUBMITTED',
  'SCHEDULE_TRIGGERED',
  'STEP_SUCCEEDED', 'STEP_FAILED',
] as const;
export type TriggerKind = typeof triggerKinds[number];
export type PlanTrigger = {kind: TriggerKind; reference?: string};

export type WritebackTarget = {detailId?: string; fieldId: string};
export const writeModes = ['SET', 'ADD', 'SUBTRACT'] as const;
export type WriteMode = typeof writeModes[number];

export type RelatedTarget = {
  relationId: string;
  sourceDetailId?: string;
  sourceFieldId: string;
  targetApplicationId: string;
  targetPageId: string;
  targetFormId: string;
  targetFormVersion: number;
  targetDetailId?: string;
  rowMatchFieldId?: string;
};

export type RelatedWritebackTarget = RelatedTarget & {
  sourceDetailLabel?: string;
  sourceDetailLabelLocalization?: LocalizedText;
  sourceFieldLabel: string;
  sourceFieldLabelLocalization?: LocalizedText;
  targetPageName: string;
  writeback: WritebackCatalog;
};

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

export type Assignment = {target: WritebackTarget; value: WritebackValue; mode?: WriteMode};
export type TargetTransition = {
  when?: FormCondition;
  target: WritebackTarget;
  value: {source: 'CONSTANT'; constant: FormValue} | {source: 'DECIDED_AT'};
};
export type Writeback = {
  condition?: FormCondition;
  conflict: 'PROTECT_FIELDS' | 'REQUIRE_VERSION';
  assignments: Assignment[];
  relatedTarget?: RelatedTarget;
  transitions?: TargetTransition[];
};

export type NotificationRecipientMode = 'SUBMITTER' | 'USER_FIELD' | 'STATIC_USERS';
export type NotificationPriority = 'LOW' | 'NORMAL' | 'HIGH' | 'URGENT';
export type NotificationSpec = {
  condition?: FormCondition;
  recipientMode: NotificationRecipientMode;
  userFieldId?: string;
  userIds?: string[];
  titleTemplate: string;
  contentTemplate: string;
  priority?: NotificationPriority;
  onTransitionOnly?: boolean;
};

export type PermissionOperation =
  | 'GRANT_ROLES'
  | 'REVOKE_ROLES'
  | 'REPLACE_ROLES'
  | 'REVOKE_ALL_NON_ADMIN_ROLES'
  | 'OFFBOARD_TENANT_MEMBER'
  | 'SYNC_MEMBER_ORG';
export type PermissionUserMode = 'SUBMITTER' | 'USER_FIELD' | 'STATIC_USER';
export type PermissionRoleSource = 'NONE' | 'DIRECT_ROLE_FIELD' | 'RELATED_FORM_ROLE_FIELD' | 'STATIC_ROLES';
export type PermissionRoleBinding = {
  source: PermissionRoleSource;
  roleFieldId?: string;
  relatedTarget?: RelatedTarget;
  relatedRoleFieldId?: string;
  staticRoleIds?: string[];
};
export type PermissionChangeSpec = {
  condition?: FormCondition;
  operation: PermissionOperation;
  userMode: PermissionUserMode;
  userFieldId?: string;
  staticUserId?: string;
  ensureTenantMembership: boolean;
  organizationFieldId?: string;
  grantRoles?: PermissionRoleBinding;
  revokeRoles?: PermissionRoleBinding;
};
export type RelatedRoleTarget = RelatedTarget & {
  sourceFieldLabel: string;
  sourceFieldLabelLocalization?: LocalizedText;
  targetPageName: string;
  roleFields: RuleField[];
};

export type ScheduleAction = 'UPSERT' | 'CANCEL';
export type ScheduleSource = 'DATETIME_FIELD' | 'SCHEDULE_RULE_FIELD' | 'RELATIVE_DELAY' | 'STATIC_CRON';
export type ScheduleSpec = {
  condition?: FormCondition;
  action: ScheduleAction;
  triggerKey: string;
  scheduleSource?: ScheduleSource;
  dateTimeFieldId?: string;
  scheduleRuleFieldId?: string;
  delaySeconds?: number;
  cronExpression?: string;
  timeZone?: string;
  calendarCode?: string;
  holidayPolicy?: 'RUN' | 'SKIP' | 'NEXT_WORKDAY';
  jobNameTemplate?: string;
};

export type AttendanceOperation = 'UPSERT_ADJUSTMENT' | 'CANCEL_ADJUSTMENT' | 'SYNC_MEMBER' | 'LOCK_PERIOD';
export type AttendanceAdjustmentType = 'LEAVE' | 'MAKEUP_IN' | 'MAKEUP_OUT' | 'OVERTIME' | 'BUSINESS_TRIP' | 'FIELD_WORK';
export type AttendanceMemberAction = 'JOIN_DEFAULT_OR_GROUP' | 'REMOVE_FROM_ALL';
export type AttendanceActionSpec = {
  condition?: FormCondition;
  operation: AttendanceOperation;
  userMode?: PermissionUserMode;
  userFieldId?: string;
  adjustmentType?: AttendanceAdjustmentType;
  startDateFieldId?: string;
  endDateFieldId?: string;
  effectiveTimeFieldId?: string;
  durationDaysFieldId?: string;
  durationHoursFieldId?: string;
  leaveTypeFieldId?: string;
  remarkFieldId?: string;
  cancelSourceFieldId?: string;
  memberAction?: AttendanceMemberAction;
  groupIdFieldId?: string;
  effectiveDateFieldId?: string;
  yearMonthFieldId?: string;
};

export type ContactsSyncOperation = 'UPSERT_PROFILE' | 'CLEAR_PROFILE';
export type ContactsSyncSpec = {
  condition?: FormCondition;
  operation: ContactsSyncOperation;
  userMode?: PermissionUserMode;
  userFieldId?: string;
  employeeNoFieldId?: string;
  jobTitleFieldId?: string;
  workPhoneFieldId?: string;
  workEmailFieldId?: string;
  workLocationFieldId?: string;
};

export type ExecutionStep = {key: string; label: string; trigger: PlanTrigger; resumeNode?: string}
  & (
    | {action: RuleSpec; writeback?: never; notification?: never; permissionChange?: never; schedule?: never; attendance?: never; contacts?: never}
    | {writeback: Writeback; action?: never; notification?: never; permissionChange?: never; schedule?: never; attendance?: never; contacts?: never}
    | {notification: NotificationSpec; action?: never; writeback?: never; permissionChange?: never; schedule?: never; attendance?: never; contacts?: never}
    | {permissionChange: PermissionChangeSpec; action?: never; writeback?: never; notification?: never; schedule?: never; attendance?: never; contacts?: never}
    | {schedule: ScheduleSpec; action?: never; writeback?: never; notification?: never; permissionChange?: never; attendance?: never; contacts?: never}
    | {attendance: AttendanceActionSpec; action?: never; writeback?: never; notification?: never; permissionChange?: never; schedule?: never; contacts?: never}
    | {contacts: ContactsSyncSpec; action?: never; writeback?: never; notification?: never; permissionChange?: never; schedule?: never; attendance?: never}
  );
export type ExecutionPlan = {steps: ExecutionStep[]};

type FieldOption = {
  field: RuleField;
  storageMode: DesignField['storageMode'];
  choices: {value: string; label: string; labelLocalization?: LocalizedText}[];
};
export type WritebackCatalog = {
  fields: FieldOption[];
  details: {id: string; label: string; labelLocalization?: LocalizedText; fields: FieldOption[]}[];
};
export type WorkflowNodes = {
  approvals: {id: string; label: string}[];
  waits: {id: string; label: string; approvalNode: string}[];
};

export const receiptTrigger = (trigger: TriggerKind) => trigger === 'STEP_SUCCEEDED' || trigger === 'STEP_FAILED';
export const fieldKey = (target: WritebackTarget) => JSON.stringify([target.detailId ?? null, target.fieldId]);
export const numericFieldType = (type?: string) => type === 'INT32' || type === 'INT64' || type === 'DECIMAL';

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
    unconditional &&= current.kind === 'STEP_SUCCEEDED'
      && !parent.action?.condition
      && !parent.writeback?.condition
      && !parent.notification?.condition
      && !parent.permissionChange?.condition
      && !parent.schedule?.condition
      && !parent.attendance?.condition
      && !parent.contacts?.condition;
    current = parent.trigger;
  }
  return {root: current, canResume: unconditional && current.kind === 'APPROVAL_NODE'};
}
