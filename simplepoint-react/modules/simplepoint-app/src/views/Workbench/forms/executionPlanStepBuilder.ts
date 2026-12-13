import type {RJSFSchema} from '@rjsf/utils';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type {
  ExecutionStep,
  NotificationPriority,
  NotificationRecipientMode,
  PermissionChangeSpec,
  PermissionOperation,
  PermissionRoleBinding,
  PermissionRoleSource,
  PermissionUserMode,
  RelatedRoleTarget,
  ScheduleAction,
  ScheduleSource,
  ScheduleSpec,
  TriggerKind,
  Writeback,
} from './executionPlanModel';
import {choice, type RulePage} from './executionRuleModel';

export type StepOperation = 'WRITEBACK' | 'NOTIFICATION' | 'PERMISSION_CHANGE' | 'SCHEDULE' | 'BUSINESS';
export type WritebackScope = 'SELF' | 'RELATED';
export type StepTranslate = (key: string, fallback?: string) => string;

export type StepInput = {
  label: string;
  kind: TriggerKind;
  reference?: string;
  resumeNode?: string;
  operation: StepOperation;
  writebackScope?: WritebackScope;
  relationId?: string;
  fulfillmentSourceDetailId?: string;
  fulfillmentTargetDetailId?: string;
  fulfillmentRowMatchFieldId?: string;
  conditional?: boolean;
  conflict: Writeback['conflict'];
  recipientMode?: NotificationRecipientMode;
  userFieldId?: string;
  userIdsText?: string;
  priority?: NotificationPriority;
  titleTemplate?: string;
  contentTemplate?: string;
  onTransitionOnly?: boolean;
  permOperation?: PermissionOperation;
  permUserMode?: PermissionUserMode;
  permUserFieldId?: string;
  permStaticUserId?: string;
  permEnsureTenantMembership?: boolean;
  permOrgFieldId?: string;
  grantRoleSource?: PermissionRoleSource;
  grantRoleFieldId?: string;
  grantRelationId?: string;
  grantRelatedRoleFieldId?: string;
  grantStaticRoleIds?: string[];
  revokeRoleSource?: PermissionRoleSource;
  revokeRoleFieldId?: string;
  revokeRelationId?: string;
  revokeRelatedRoleFieldId?: string;
  revokeStaticRoleIds?: string[];
  schedAction?: ScheduleAction;
  schedTriggerKey?: string;
  schedSource?: ScheduleSource;
  schedDateTimeFieldId?: string;
  schedRuleFieldId?: string;
  schedDelaySeconds?: number;
  schedCronExpression?: string;
  schedTimeZone?: string;
  schedCalendarCode?: string;
  schedHolidayPolicy?: 'RUN' | 'SKIP' | 'NEXT_WORKDAY';
  schedJobNameTemplate?: string;
};

export function createInitialStepInput(
  initial: ExecutionStep | undefined,
  source: RulePage,
  recordMode: boolean,
): StepInput {
  const relatedRoleTargets = source.relatedRoleTargets ?? [];
  const directRoleFields = source.roleFields ?? [];
  const scheduleRuleFields = source.scheduleRuleFields ?? [];
  const initialOp: StepOperation = initial?.schedule
    ? 'SCHEDULE'
    : initial?.permissionChange
      ? 'PERMISSION_CHANGE'
      : initial?.notification ? 'NOTIFICATION' : initial?.action ? 'BUSINESS' : 'WRITEBACK';
  const initPerm = initial?.permissionChange;
  const initSched = initial?.schedule;
  const defaultRoleSource: PermissionRoleSource = relatedRoleTargets.length
    ? 'RELATED_FORM_ROLE_FIELD' : directRoleFields.length ? 'DIRECT_ROLE_FIELD' : 'STATIC_ROLES';

  return {
    label: initial?.label ?? '',
    kind: initial?.trigger.kind ?? (recordMode ? 'RECORD_CREATED' : 'APPROVED'),
    reference: initial?.trigger.reference,
    resumeNode: initial?.resumeNode,
    operation: initialOp,
    writebackScope: initial?.writeback?.relatedTarget ? 'RELATED' : 'SELF',
    relationId: initial?.writeback?.relatedTarget?.relationId,
    fulfillmentSourceDetailId: initial?.writeback?.relatedTarget?.targetDetailId
      ? initial.writeback.relatedTarget.sourceDetailId : undefined,
    fulfillmentTargetDetailId: initial?.writeback?.relatedTarget?.targetDetailId,
    fulfillmentRowMatchFieldId: initial?.writeback?.relatedTarget?.rowMatchFieldId,
    onTransitionOnly: initial?.notification?.onTransitionOnly ?? false,
    conditional: Boolean(initial?.writeback?.condition ?? initial?.notification?.condition
      ?? initial?.permissionChange?.condition ?? initial?.schedule?.condition),
    conflict: initial?.writeback?.conflict ?? 'PROTECT_FIELDS',
    recipientMode: initial?.notification?.recipientMode ?? 'SUBMITTER',
    userFieldId: initial?.notification?.userFieldId,
    userIdsText: initial?.notification?.userIds?.join(', ') ?? '',
    priority: initial?.notification?.priority ?? 'NORMAL',
    titleTemplate: initial?.notification?.titleTemplate ?? '',
    contentTemplate: initial?.notification?.contentTemplate ?? '',
    permOperation: initPerm?.operation ?? 'GRANT_ROLES',
    permUserMode: initPerm?.userMode ?? 'USER_FIELD',
    permUserFieldId: initPerm?.userFieldId,
    permStaticUserId: initPerm?.staticUserId,
    permEnsureTenantMembership: initPerm?.ensureTenantMembership ?? true,
    permOrgFieldId: initPerm?.organizationFieldId ?? '',
    grantRoleSource: initPerm?.grantRoles?.source ?? defaultRoleSource,
    grantRoleFieldId: initPerm?.grantRoles?.roleFieldId,
    grantRelationId: initPerm?.grantRoles?.relatedTarget?.relationId,
    grantRelatedRoleFieldId: initPerm?.grantRoles?.relatedRoleFieldId,
    grantStaticRoleIds: initPerm?.grantRoles?.staticRoleIds ?? [],
    revokeRoleSource: initPerm?.revokeRoles?.source ?? defaultRoleSource,
    revokeRoleFieldId: initPerm?.revokeRoles?.roleFieldId,
    revokeRelationId: initPerm?.revokeRoles?.relatedTarget?.relationId,
    revokeRelatedRoleFieldId: initPerm?.revokeRoles?.relatedRoleFieldId,
    revokeStaticRoleIds: initPerm?.revokeRoles?.staticRoleIds ?? [],
    schedAction: initSched?.action ?? 'UPSERT',
    schedTriggerKey: initSched?.triggerKey ?? '',
    schedSource: initSched?.scheduleSource ?? (scheduleRuleFields.length ? 'SCHEDULE_RULE_FIELD' : 'DATETIME_FIELD'),
    schedDateTimeFieldId: initSched?.dateTimeFieldId,
    schedRuleFieldId: initSched?.scheduleRuleFieldId,
    schedDelaySeconds: initSched?.delaySeconds ?? 300,
    schedCronExpression: initSched?.cronExpression ?? '0 9 * * *',
    schedTimeZone: initSched?.timeZone ?? 'Asia/Shanghai',
    schedCalendarCode: initSched?.calendarCode ?? '',
    schedHolidayPolicy: initSched?.holidayPolicy ?? 'RUN',
    schedJobNameTemplate: initSched?.jobNameTemplate ?? '',
  };
}

export function permissionChangeFlags(op?: PermissionOperation) {
  const effective = op ?? 'GRANT_ROLES';
  return {
    operation: effective,
    needsGrantRoles: effective === 'GRANT_ROLES' || effective === 'REPLACE_ROLES',
    needsRevokeRoles: effective === 'REVOKE_ROLES' || effective === 'REPLACE_ROLES',
    supportsMembership: effective === 'GRANT_ROLES' || effective === 'REPLACE_ROLES' || effective === 'SYNC_MEMBER_ORG',
  };
}

export function buildPermissionChangeSchemaProperties(params: {
  settings: StepInput;
  source: RulePage;
  locale: string;
  userFieldOptions: Array<{value: string; label: string}>;
  t: StepTranslate;
}): Record<string, RJSFSchema> {
  const {settings, source, locale, userFieldOptions, t} = params;
  const fieldLabel = (field: RulePage['fields'][number]) =>
    resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
  const relatedRoleTargets = source.relatedRoleTargets ?? [];
  const directRoleFields = source.roleFields ?? [];
  const orgFieldOptions = [
    {value: '', label: t('app.execution.perm.noOrgSync', '不同步部门')},
    ...source.fields
      .filter(field => !field.masked && ['STRING', 'UUID'].includes(field.type))
      .map(field => ({value: field.id, label: fieldLabel(field)})),
  ];
  const directRoleOptions = directRoleFields.map(field => ({value: field.id, label: fieldLabel(field)}));
  const relatedRoleTargetOptions = relatedRoleTargets.map(item => ({
    value: item.relationId,
    label: `${resolveLocalizedText(item.sourceFieldLabelLocalization, locale, undefined, 'TENANT', item.sourceFieldLabel).text} → ${item.targetPageName}`,
  }));
  const roleSourceOptions = [
    ...(relatedRoleTargets.length ? [{value: 'RELATED_FORM_ROLE_FIELD', label: t('app.execution.perm.roleFromRelated', '关联表单角色字段（如岗位→角色，实时读取）')}] : []),
    ...(directRoleFields.length ? [{value: 'DIRECT_ROLE_FIELD', label: t('app.execution.perm.roleFromSelf', '当前表单角色字段')}] : []),
    {value: 'STATIC_ROLES', label: t('app.execution.perm.roleStatic', '指定固定角色')},
  ];
  const selectedGrantRelated = relatedRoleTargets.find(item => item.relationId === settings.grantRelationId);
  const selectedRevokeRelated = relatedRoleTargets.find(item => item.relationId === settings.revokeRelationId);
  const {needsGrantRoles, needsRevokeRoles, supportsMembership} = permissionChangeFlags(settings.permOperation);

  return {
    permOperation: choice(t('app.execution.perm.operation', '权限变更动作'), [
      {value: 'GRANT_ROLES', label: t('app.execution.perm.opGrant', '授予角色（支持入职自动拉入租户）')},
      {value: 'REPLACE_ROLES', label: t('app.execution.perm.opReplace', '差量替换角色（调岗：撤旧岗、授新岗）')},
      {value: 'REVOKE_ROLES', label: t('app.execution.perm.opRevoke', '撤销指定角色')},
      {value: 'REVOKE_ALL_NON_ADMIN_ROLES', label: t('app.execution.perm.opRevokeAll', '撤销当前租户全部非管理员角色')},
      {value: 'OFFBOARD_TENANT_MEMBER', label: t('app.execution.perm.opOffboard', '离职退租并回收全部权限（保留全局账号）')},
      {value: 'SYNC_MEMBER_ORG', label: t('app.execution.perm.opSyncOrg', '仅同步成员归属部门')},
    ]),
    permUserMode: choice(t('app.execution.perm.userMode', '目标用户来源'), [
      {value: 'USER_FIELD', label: t('app.execution.perm.userField', '表单中的人员字段')},
      {value: 'SUBMITTER', label: t('app.execution.perm.userSubmitter', '提交人本人')},
      {value: 'STATIC_USER', label: t('app.execution.perm.userStatic', '指定固定用户')},
    ]),
    ...(settings.permUserMode === 'USER_FIELD' && {
      permUserFieldId: choice(t('app.execution.perm.targetUserField', '目标人员字段'), userFieldOptions),
    }),
    ...(settings.permUserMode === 'STATIC_USER' && {
      permStaticUserId: {type: 'string', title: t('app.execution.perm.targetStaticUser', '目标用户')},
    }),
    ...(supportsMembership && {
      permEnsureTenantMembership: {
        type: 'boolean',
        title: t('app.execution.perm.ensureTenantMembership', '若用户尚未加入当前租户，自动拉入本租户'),
      },
      permOrgFieldId: choice(t('app.execution.perm.orgField', '同步归属部门字段'), orgFieldOptions),
    }),
    ...(needsGrantRoles && {
      grantRoleSource: choice(t('app.execution.perm.grantSource', '拟授予角色来源'), roleSourceOptions),
      ...(settings.grantRoleSource === 'DIRECT_ROLE_FIELD' && {
        grantRoleFieldId: choice(t('app.execution.perm.grantField', '授予角色字段'), directRoleOptions),
      }),
      ...(settings.grantRoleSource === 'RELATED_FORM_ROLE_FIELD' && {
        grantRelationId: choice(t('app.execution.perm.grantRelation', '授予关联表单（如入职/新岗位）'), relatedRoleTargetOptions),
        ...(selectedGrantRelated && {
          grantRelatedRoleFieldId: choice(t('app.execution.perm.grantRelatedField', '关联表单中的角色字段'),
            selectedGrantRelated.roleFields.map(field => ({value: field.id, label: fieldLabel(field)}))),
        }),
      }),
      ...(settings.grantRoleSource === 'STATIC_ROLES' && {
        grantStaticRoleIds: {
          type: 'array',
          items: {type: 'string'},
          maxItems: 50,
          title: t('app.execution.perm.grantStaticRoles', '选择拟授予的租户角色'),
        },
      }),
    }),
    ...(needsRevokeRoles && {
      revokeRoleSource: choice(t('app.execution.perm.revokeSource', '拟撤销角色来源'), roleSourceOptions),
      ...(settings.revokeRoleSource === 'DIRECT_ROLE_FIELD' && {
        revokeRoleFieldId: choice(t('app.execution.perm.revokeField', '撤销角色字段'), directRoleOptions),
      }),
      ...(settings.revokeRoleSource === 'RELATED_FORM_ROLE_FIELD' && {
        revokeRelationId: choice(t('app.execution.perm.revokeRelation', '撤销关联表单（如原岗位）'), relatedRoleTargetOptions),
        ...(selectedRevokeRelated && {
          revokeRelatedRoleFieldId: choice(t('app.execution.perm.revokeRelatedField', '关联表单中的角色字段'),
            selectedRevokeRelated.roleFields.map(field => ({value: field.id, label: fieldLabel(field)}))),
        }),
      }),
      ...(settings.revokeRoleSource === 'STATIC_ROLES' && {
        revokeStaticRoleIds: {
          type: 'array',
          items: {type: 'string'},
          maxItems: 50,
          title: t('app.execution.perm.revokeStaticRoles', '选择拟撤销的租户角色'),
        },
      }),
    }),
    conditional: {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')},
  };
}

export function buildScheduleSchemaProperties(params: {
  settings: StepInput;
  source: RulePage;
  locale: string;
  t: StepTranslate;
}): Record<string, RJSFSchema> {
  const {settings, source, locale, t} = params;
  const fieldLabel = (field: RulePage['fields'][number]) =>
    resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
  const dateTimeFieldOptions = source.fields
    .filter(field => !field.masked && (field.type === 'DATETIME' || field.type === 'DATE'))
    .map(field => ({value: field.id, label: fieldLabel(field)}));
  const scheduleRuleFieldOptions = (source.scheduleRuleFields ?? [])
    .map(field => ({value: field.id, label: fieldLabel(field)}));
  const schedAction = settings.schedAction ?? 'UPSERT';
  const schedSource = settings.schedSource ?? 'DATETIME_FIELD';

  return {
    schedAction: choice(t('app.execution.sched.action', '调度操作'), [
      {value: 'UPSERT', label: t('app.execution.sched.actionUpsert', '创建或更新定时任务')},
      {value: 'CANCEL', label: t('app.execution.sched.actionCancel', '取消已编排的定时任务')},
    ]),
    schedTriggerKey: {
      type: 'string',
      maxLength: 64,
      title: t('app.execution.sched.triggerKey', '回调标识 Key'),
      description: t('app.execution.sched.triggerKeyHelp', '用于唯一定位单据定时任务并匹配到期回调步骤，仅支持字母/数字/下划线/短横线。'),
    },
    ...(schedAction === 'UPSERT' && {
      schedSource: choice(t('app.execution.sched.source', '触发时间来源'), [
        ...(dateTimeFieldOptions.length ? [{value: 'DATETIME_FIELD', label: t('app.execution.sched.sourceDateTime', '表单日期时间字段（单次触发）')}] : []),
        ...(scheduleRuleFieldOptions.length ? [{value: 'SCHEDULE_RULE_FIELD', label: t('app.execution.sched.sourceRuleField', '表单定时规则组件（支持单次/周期/节假日）')}] : []),
        {value: 'RELATIVE_DELAY', label: t('app.execution.sched.sourceDelay', '相对延迟秒数（单次触发）')},
        {value: 'STATIC_CRON', label: t('app.execution.sched.sourceCron', '固定 Cron 周期表达式')},
      ]),
      ...(schedSource === 'DATETIME_FIELD' && {
        schedDateTimeFieldId: choice(t('app.execution.sched.dateTimeField', '触发时间字段'), dateTimeFieldOptions),
      }),
      ...(schedSource === 'SCHEDULE_RULE_FIELD' && {
        schedRuleFieldId: choice(t('app.execution.sched.ruleField', '调度规则字段'), scheduleRuleFieldOptions),
      }),
      ...(schedSource === 'RELATIVE_DELAY' && {
        schedDelaySeconds: {
          type: 'integer',
          minimum: 5,
          maximum: 31536000,
          title: t('app.execution.sched.delaySeconds', '延迟秒数'),
        },
      }),
      ...(schedSource === 'STATIC_CRON' && {
        schedCronExpression: {
          type: 'string',
          maxLength: 128,
          title: t('app.execution.sched.cronExpression', 'Cron 表达式'),
        },
      }),
      schedJobNameTemplate: {
        type: 'string',
        maxLength: 160,
        title: t('app.execution.sched.jobNameTemplate', '调度中心任务名称模板'),
      },
      schedHolidayPolicy: choice(t('app.execution.sched.holidayPolicy', '节假日策略'), [
        {value: 'RUN', label: t('app.execution.sched.holidayRun', '照常执行')},
        {value: 'SKIP', label: t('app.execution.sched.holidaySkip', '节假日跳过')},
        {value: 'NEXT_WORKDAY', label: t('app.execution.sched.holidayDefer', '顺延至下一工作日')},
      ]),
      schedCalendarCode: {
        type: 'string',
        maxLength: 64,
        title: t('app.execution.sched.calendarCode', '工作日历编码（可选，如 CN_LEGAL）'),
      },
    }),
    conditional: {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')},
  };
}

function buildRoleBinding(
  roleSource: PermissionRoleSource | undefined,
  roleFieldId: string | undefined,
  relationId: string | undefined,
  relatedRoleFieldId: string | undefined,
  staticRoleIds: string[] | undefined,
  relatedRoleTargets: RelatedRoleTarget[],
): PermissionRoleBinding {
  if (!roleSource || roleSource === 'NONE') throw new Error('Role source required');
  if (roleSource === 'DIRECT_ROLE_FIELD') {
    if (!roleFieldId) throw new Error('Role field required');
    return {source: 'DIRECT_ROLE_FIELD', roleFieldId};
  }
  if (roleSource === 'RELATED_FORM_ROLE_FIELD') {
    const target = relatedRoleTargets.find(item => item.relationId === relationId);
    if (!target || !relatedRoleFieldId) throw new Error('Related role target required');
    return {
      source: 'RELATED_FORM_ROLE_FIELD',
      relatedTarget: {
        relationId: target.relationId,
        sourceFieldId: target.sourceFieldId,
        targetApplicationId: target.targetApplicationId,
        targetPageId: target.targetPageId,
        targetFormId: target.targetFormId,
        targetFormVersion: target.targetFormVersion,
      },
      relatedRoleFieldId,
    };
  }
  const cleaned = Array.from(new Set((staticRoleIds ?? []).map(item => item.trim()).filter(Boolean)));
  if (!cleaned.length || cleaned.length > 50) throw new Error('Static roles required');
  return {source: 'STATIC_ROLES', staticRoleIds: cleaned};
}

export function compilePermissionChangeSpec(
  settings: StepInput,
  relatedRoleTargets: RelatedRoleTarget[],
  condition?: PermissionChangeSpec['condition'],
): PermissionChangeSpec {
  const {operation, needsGrantRoles, needsRevokeRoles, supportsMembership} = permissionChangeFlags(settings.permOperation);
  const userMode = settings.permUserMode ?? 'USER_FIELD';
  if (userMode === 'USER_FIELD' && !settings.permUserFieldId) throw new Error('Target user field required');
  if (userMode === 'STATIC_USER' && !settings.permStaticUserId?.trim()) throw new Error('Target static user required');
  const organizationFieldId = supportsMembership && settings.permOrgFieldId?.trim()
    ? settings.permOrgFieldId.trim() : undefined;
  if (operation === 'SYNC_MEMBER_ORG' && !organizationFieldId) throw new Error('Organization field required');
  const grantRoles = needsGrantRoles
    ? buildRoleBinding(settings.grantRoleSource, settings.grantRoleFieldId, settings.grantRelationId,
      settings.grantRelatedRoleFieldId, settings.grantStaticRoleIds, relatedRoleTargets)
    : undefined;
  const revokeRoles = needsRevokeRoles
    ? buildRoleBinding(settings.revokeRoleSource, settings.revokeRoleFieldId, settings.revokeRelationId,
      settings.revokeRelatedRoleFieldId, settings.revokeStaticRoleIds, relatedRoleTargets)
    : undefined;
  return {
    condition,
    operation,
    userMode,
    ...(userMode === 'USER_FIELD' ? {userFieldId: settings.permUserFieldId} : {}),
    ...(userMode === 'STATIC_USER' ? {staticUserId: settings.permStaticUserId?.trim()} : {}),
    ensureTenantMembership: supportsMembership ? Boolean(settings.permEnsureTenantMembership) : false,
    ...(organizationFieldId ? {organizationFieldId} : {}),
    ...(grantRoles ? {grantRoles} : {}),
    ...(revokeRoles ? {revokeRoles} : {}),
  };
}

export function compileScheduleSpec(settings: StepInput, condition?: ScheduleSpec['condition']): ScheduleSpec {
  const action = settings.schedAction ?? 'UPSERT';
  const triggerKey = settings.schedTriggerKey?.trim() ?? '';
  if (!triggerKey || !/^[A-Za-z0-9_-]{1,64}$/.test(triggerKey)) throw new Error('Trigger key required');
  if (action === 'CANCEL') {
    return {condition, action, triggerKey};
  }
  const src = settings.schedSource ?? 'DATETIME_FIELD';
  if (src === 'DATETIME_FIELD' && !settings.schedDateTimeFieldId) throw new Error('DateTime field required');
  if (src === 'SCHEDULE_RULE_FIELD' && !settings.schedRuleFieldId) throw new Error('Schedule rule field required');
  if (src === 'RELATIVE_DELAY' && (!settings.schedDelaySeconds || settings.schedDelaySeconds < 5)) throw new Error('Delay required');
  if (src === 'STATIC_CRON' && !settings.schedCronExpression?.trim()) throw new Error('Cron required');
  return {
    condition,
    action,
    triggerKey,
    scheduleSource: src,
    ...(src === 'DATETIME_FIELD' ? {dateTimeFieldId: settings.schedDateTimeFieldId} : {}),
    ...(src === 'SCHEDULE_RULE_FIELD' ? {scheduleRuleFieldId: settings.schedRuleFieldId} : {}),
    ...(src === 'RELATIVE_DELAY' ? {delaySeconds: settings.schedDelaySeconds} : {}),
    ...(src === 'STATIC_CRON' ? {cronExpression: settings.schedCronExpression?.trim()} : {}),
    timeZone: settings.schedTimeZone?.trim() || 'Asia/Shanghai',
    ...(settings.schedCalendarCode?.trim() ? {calendarCode: settings.schedCalendarCode.trim()} : {}),
    holidayPolicy: settings.schedHolidayPolicy ?? 'RUN',
    ...(settings.schedJobNameTemplate?.trim() ? {jobNameTemplate: settings.schedJobNameTemplate.trim()} : {}),
  };
}
