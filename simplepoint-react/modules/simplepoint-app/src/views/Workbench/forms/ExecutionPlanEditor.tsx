import {useRef, useState} from 'react';
import {Alert, Spin} from 'antd';
import type {RJSFSchema} from '@rjsf/utils';
import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import type {QueryNode} from '@simplepoint/components/Table/query';
import {ruleCondition} from '@simplepoint/components/FormDesigner/ruleModel';
import {get} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {applicationsUrl, type ApplicationPage} from '../model';
import ExecutionCondition, {compileExecutionCondition} from './ExecutionCondition';
import WritebackMappings from './WritebackMappings';
import {
  executionPath,
  isRecordLifecycleBinding,
  receiptTrigger,
  recordTriggerKinds,
  workflowTriggerKinds,
  type Assignment,
  type ExecutionStep,
  type NotificationPriority,
  type NotificationRecipientMode,
  type PermissionOperation,
  type PermissionRoleBinding,
  type PermissionRoleSource,
  type PermissionUserMode,
  type RelatedRoleTarget,
  type ScheduleAction,
  type ScheduleSource,
  type TriggerKind,
  type WorkflowNodes,
  type Writeback,
} from './executionPlanModel';
import {
  buildRule,
  choice,
  executionFormDefaults,
  ruleInputs,
  updateRuleInputs,
  type RuleBinding,
  type RuleInputs,
  type RulePage,
  type RuleSpec,
} from './executionRuleModel';
import {executionRuleSchema} from './executionRuleSchema';

type StepOperation = 'WRITEBACK' | 'NOTIFICATION' | 'PERMISSION_CHANGE' | 'SCHEDULE' | 'BUSINESS';
type WritebackScope = 'SELF' | 'RELATED';

type StepInput = {
  label: string;
  kind: TriggerKind;
  reference?: string;
  resumeNode?: string;
  operation: StepOperation;
  writebackScope?: WritebackScope;
  relationId?: string;
  conditional?: boolean;
  conflict: Writeback['conflict'];
  recipientMode?: NotificationRecipientMode;
  userFieldId?: string;
  userIdsText?: string;
  priority?: NotificationPriority;
  titleTemplate?: string;
  contentTemplate?: string;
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

function useTriggers() {
  const {t} = useI18n();
  return {
    APPROVED: t('app.execution.plan.approved', '整单审批通过'),
    REJECTED: t('app.execution.plan.rejected', '整单驳回'),
    WITHDRAWN: t('app.execution.plan.withdrawn', '整单撤回'),
    APPROVAL_NODE: t('app.execution.plan.nodeApproved', '指定节点通过'),
    RECORD_CREATED: t('app.execution.plan.recordCreated', '新增记录后'),
    RECORD_UPDATED: t('app.execution.plan.recordUpdated', '更新记录后'),
    RECORD_SUBMITTED: t('app.execution.plan.recordSubmitted', '提交记录后'),
    SCHEDULE_TRIGGERED: t('app.execution.plan.scheduleTriggered', '定时任务到期回调'),
    STEP_SUCCEEDED: t('app.execution.plan.stepSucceeded', '上一步成功'),
    STEP_FAILED: t('app.execution.plan.stepFailed', '上一步失败'),
  };
}

export default function ExecutionPlanEditor({url, binding, app, source, targets, steps, disabled, onChange}: {
  url: string;
  binding: RuleBinding;
  app: string;
  source: RulePage;
  targets: ApplicationPage[];
  steps: ExecutionStep[];
  disabled: boolean;
  onChange: (steps: ExecutionStep[]) => void;
}) {
  const {t} = useI18n(), selected = usePageSelected(), labels = useTriggers();
  const [editing, setEditing] = useState<string>();
  const recordMode = isRecordLifecycleBinding(binding);
  const topology = useOwnedData<WorkflowNodes>(['app-execution-plan-nodes', url, binding],
    ({signal}) => get(url + '/workflow-nodes', binding, {signal, notifyOnError: false}),
    {enabled: selected && !recordMode, retry: false});
  const resolvedNodes: WorkflowNodes | undefined = recordMode ? {approvals: [], waits: []} : topology.data;
  const canEdit = !disabled && !editing && !!resolvedNodes && !topology.error;
  const current = steps.find(step => step.key === editing);
  const triggers = new Map(steps.map(step => [step.key, step.label]));
  const nodes = new Map(resolvedNodes?.approvals.map(node => [node.id, node.label]));
  const unassigned = resolvedNodes?.waits.filter(wait => !steps.some(step => {
    if (step.resumeNode !== wait.id) return false;
    const cond = step.action?.condition ?? step.writeback?.condition ?? step.notification?.condition
      ?? step.permissionChange?.condition ?? step.schedule?.condition;
    const path = executionPath(step.trigger, steps, step.key, Boolean(cond));
    return path?.canResume && path.root.reference === wait.approvalNode;
  }));
  const add = () => setEditing(crypto.randomUUID());
  const remove = (key: string) => onChange(steps.filter(step => step.key !== key));
  const save = (step: ExecutionStep) => {
    onChange(current ? steps.map(item => item.key === step.key ? step : item) : [...steps, step]);
    setEditing(undefined);
  };
  const stepOperationLabel = (step: ExecutionStep) => {
    if (step.schedule) return t('app.execution.plan.schedule', '编排定时任务');
    if (step.permissionChange) return t('app.execution.plan.permissionChange', '自动权限变更');
    if (step.notification) return t('app.execution.plan.notification', '发送站内通知');
    if (step.writeback?.relatedTarget) return t('app.execution.plan.relatedWriteback', '更新关联表单记录');
    if (step.writeback) return t('app.execution.plan.writeback', '更新原单字段');
    return t('app.execution.plan.business', '领域业务动作');
  };
  return <section>
    {!recordMode && topology.error && <Alert showIcon type="error" title={resolveApiErrorMessage(topology.error,
      t('app.execution.plan.nodesFailed', '无法读取已发布流程节点'))}
      action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'retry', sort: 0,
        icon: 'ReloadOutlined', text: t('app.retry', '重试')}]} onButtonEvents={{retry: () => void topology.refetch()}}/>}/>}
    {!recordMode && topology.isFetching && <Spin/>}
    {!!unassigned?.length && <Alert showIcon type="info" title={t('app.execution.plan.unassignedWaits',
      '以下流程等待节点需要绑定无条件成功步骤：{nodes}', {nodes: unassigned.map(wait => wait.label).join(' · ')})}/>}
    <div style={{height: 288, minWidth: 0}}>
      <DataTable rowKey="key" storageKey="app.execution.plan.steps" pagination={false}
        cards={false} settings={false} selectable={false} defaultOrder="provided"
        scroll={{x: 680}} dataSource={steps}
        toolbarExtra={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'add', sort: 0,
          icon: 'PlusOutlined', disabled: !canEdit || steps.length >= 24,
          text: t('app.execution.plan.addStep', '添加执行步骤')}]} onButtonEvents={{add}}/>}
        columns={[
          {key: 'label', title: t('app.execution.plan.step', '步骤'), width: 190, dataIndex: 'label'},
          {key: 'trigger', title: t('app.execution.plan.trigger', '触发时机'), width: 220,
            render: (_, step) => [labels[step.trigger.kind], step.trigger.reference &&
              (receiptTrigger(step.trigger.kind)
                ? triggers.get(step.trigger.reference)
                : step.trigger.kind === 'SCHEDULE_TRIGGERED'
                  ? step.trigger.reference
                  : nodes.get(step.trigger.reference))]
              .filter(Boolean).join(' · ')},
          {key: 'kind', title: t('app.execution.plan.operation', '执行动作'), width: 165,
            render: (_, step) => stepOperationLabel(step)},
          {key: 'actions', title: t('app.designer.actions', '操作'), width: 130,
            render: (_, step) => <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
              {key: 'edit', sort: 0, icon: 'EditOutlined', disabled: !canEdit,
                text: t('table.button.edit', '编辑')},
              {key: 'remove', sort: 1, icon: 'DeleteOutlined', danger: true, disabled: disabled || !!editing
                  || steps.some(item => receiptTrigger(item.trigger.kind) && item.trigger.reference === step.key),
                text: t('table.button.delete', '删除')},
            ]} onButtonEvents={{edit: () => setEditing(step.key), remove: () => remove(step.key)}}/>},
        ]}/>
    </div>
    {editing && resolvedNodes && <StepEditor key={editing} id={editing} initial={current} steps={steps}
      source={source} app={app} targets={targets} nodes={resolvedNodes} recordMode={recordMode}
      onSave={save} onClose={() => setEditing(undefined)}/>}
  </section>;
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

function StepEditor({id, initial, steps, source, app, targets, nodes, recordMode, onSave, onClose}: {
  id: string;
  initial?: ExecutionStep;
  steps: ExecutionStep[];
  source: RulePage;
  app: string;
  targets: ApplicationPage[];
  nodes: WorkflowNodes;
  recordMode: boolean;
  onSave: (step: ExecutionStep) => void;
  onClose: () => void;
}) {
  const {t, locale} = useI18n(), selected = usePageSelected(), labels = useTriggers();
  const existingCondition = initial?.writeback?.condition ?? initial?.action?.condition
    ?? initial?.notification?.condition ?? initial?.permissionChange?.condition ?? initial?.schedule?.condition;
  const relatedTargets = source.relatedWritebacks ?? [];
  const relatedRoleTargets = source.relatedRoleTargets ?? [];
  const directRoleFields = source.roleFields ?? [];
  const scheduleRuleFields = source.scheduleRuleFields ?? [];
  const availableBusinessActions = source.actions.filter(action =>
    action !== 'NONE' && (!recordMode || action !== 'REQUEST_EXTERNAL_RESULT'));
  const firstAction = availableBusinessActions[0];
  const initialOp: StepOperation = initial?.schedule
    ? 'SCHEDULE'
    : initial?.permissionChange
      ? 'PERMISSION_CHANGE'
      : initial?.notification ? 'NOTIFICATION' : initial?.action ? 'BUSINESS' : 'WRITEBACK';
  const initPerm = initial?.permissionChange;
  const initSched = initial?.schedule;
  const defaultRoleSource: PermissionRoleSource = relatedRoleTargets.length
    ? 'RELATED_FORM_ROLE_FIELD' : directRoleFields.length ? 'DIRECT_ROLE_FIELD' : 'STATIC_ROLES';
  const [settings, setSettings] = useState<StepInput>(() => ({
    label: initial?.label ?? '',
    kind: initial?.trigger.kind ?? (recordMode ? 'RECORD_CREATED' : 'APPROVED'),
    reference: initial?.trigger.reference,
    resumeNode: initial?.resumeNode,
    operation: initialOp,
    writebackScope: initial?.writeback?.relatedTarget ? 'RELATED' : 'SELF',
    relationId: initial?.writeback?.relatedTarget?.relationId,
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
  }));
  const [assignment, setAssignment] = useState<Assignment[]>(initial?.writeback?.assignments ?? []);
  const [mappingIndex, editMapping] = useState<number>();
  const [condition, setCondition] = useState<QueryNode>(() => existingCondition
    ? ruleCondition(existingCondition) : {op: 'and', children: []});
  const [inputs, setInputs] = useState(() => ruleInputs(initial?.action ?? (firstAction && {action: firstAction})));
  const [error, setError] = useState(false);
  const native = useRef<SFormHandle>(null);

  const trigger = {kind: settings.kind, reference: settings.reference};
  const conditional = settings.operation === 'BUSINESS' ? inputs.conditional : settings.conditional;
  const path = executionPath(trigger, steps, id, conditional);
  const waits = recordMode ? [] : nodes.waits.filter(wait => path?.canResume && path.root.reference === wait.approvalNode
    && !steps.some(step => step.key !== id && step.resumeNode === wait.id));
  const predecessors = steps.filter(step => step.key !== id && executionPath(step.trigger, steps, id));
  const targetUrl = settings.operation === 'BUSINESS' && inputs.action === 'CREATE_RECEIPT' && inputs.targetPageId
    ? `${applicationsUrl}/${encodeURIComponent(app)}/pages/${encodeURIComponent(inputs.targetPageId)}/execution-rule` : '';
  const target = useOwnedData<RulePage>(['execution-rule-metadata', targetUrl],
    ({signal}) => get(targetUrl + '/metadata', undefined, {signal, notifyOnError: false}),
    {enabled: selected && !!targetUrl, retry: false});

  const selectedRelated = settings.writebackScope === 'RELATED'
    ? relatedTargets.find(item => item.relationId === settings.relationId)
    : undefined;
  const fieldLabel = (field: RulePage['fields'][number]) =>
    resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
  const userFieldOptions = source.fields
    .filter(field => !field.masked && ['STRING', 'TEXT', 'UUID'].includes(field.type))
    .map(field => ({value: field.id, label: fieldLabel(field)}));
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
  const permOp = settings.permOperation ?? 'GRANT_ROLES';
  const needsGrantRoles = permOp === 'GRANT_ROLES' || permOp === 'REPLACE_ROLES';
  const needsRevokeRoles = permOp === 'REVOKE_ROLES' || permOp === 'REPLACE_ROLES';
  const supportsMembership = permOp === 'GRANT_ROLES' || permOp === 'REPLACE_ROLES' || permOp === 'SYNC_MEMBER_ORG';

  const dateTimeFieldOptions = source.fields
    .filter(field => !field.masked && (field.type === 'DATETIME' || field.type === 'DATE'))
    .map(field => ({value: field.id, label: fieldLabel(field)}));
  const scheduleRuleFieldOptions = scheduleRuleFields.map(field => ({value: field.id, label: fieldLabel(field)}));
  const schedAction = settings.schedAction ?? 'UPSERT';
  const schedSource = settings.schedSource ?? 'DATETIME_FIELD';

  const availableTriggers = recordMode ? recordTriggerKinds : workflowTriggerKinds;
  const properties: Record<string, RJSFSchema> = {
    label: {type: 'string', title: t('app.execution.plan.step', '步骤'), maxLength: 120},
    kind: choice(t('app.execution.plan.trigger', '触发时机'),
      availableTriggers.map(value => ({value, label: labels[value]}))),
    ...(receiptTrigger(settings.kind) && {reference: choice(t('app.execution.plan.predecessor', '前置步骤'),
      predecessors.map(step => ({value: step.key, label: step.label})))}),
    ...(settings.kind === 'APPROVAL_NODE' && {reference: choice(t('app.execution.plan.approvalNode', '审批节点'),
      nodes.approvals.map(node => ({value: node.id, label: node.label})))}),
    ...(settings.kind === 'SCHEDULE_TRIGGERED' && {
      reference: {
        type: 'string',
        maxLength: 64,
        title: t('app.execution.sched.callbackKey', '定时回调标识 Key'),
        description: t('app.execution.sched.callbackKeyHelp', '与编排定时任务步骤中的回调标识保持一致，如 expire_revoke。'),
      },
    }),
    ...(!recordMode && (waits.length > 0 || settings.resumeNode) && {
      resumeNode: choice(t('app.execution.plan.resumeNode', '成功后继续流程'), [
        {value: '', label: t('app.execution.plan.noResume', '本步骤不恢复流程')},
        ...waits.map(wait => ({value: wait.id, label: wait.label})),
      ]),
    }),
    operation: choice(t('app.execution.plan.operation', '执行动作'), [
      {value: 'WRITEBACK', label: t('app.execution.plan.writebackAction', '回写表单字段')},
      {value: 'NOTIFICATION', label: t('app.execution.plan.notification', '发送站内通知')},
      {value: 'PERMISSION_CHANGE', label: t('app.execution.plan.permissionChange', '自动权限变更')},
      {value: 'SCHEDULE', label: t('app.execution.plan.schedule', '编排定时任务')},
      ...(firstAction ? [{value: 'BUSINESS', label: t('app.execution.plan.business', '领域业务动作')}] : []),
    ]),
    ...(settings.operation === 'WRITEBACK' && {
      ...(relatedTargets.length > 0 && {
        writebackScope: choice(t('app.execution.plan.writebackScope', '回写目标'), [
          {value: 'SELF', label: t('app.execution.plan.targetSelf', '更新原单自身字段')},
          {value: 'RELATED', label: t('app.execution.plan.targetRelated', '更新关联表单记录')},
        ]),
      }),
      ...(settings.writebackScope === 'RELATED' && {
        relationId: choice(t('app.execution.plan.relatedRelation', '选择关联目标表单'),
          relatedTargets.map(item => ({
            value: item.relationId,
            label: `${resolveLocalizedText(item.sourceFieldLabelLocalization, locale, undefined, 'TENANT', item.sourceFieldLabel).text} → ${item.targetPageName}`,
          }))),
      }),
      ...(settings.writebackScope !== 'RELATED' && {
        conflict: choice(t('app.execution.plan.conflict', '并发处理'), [
          {value: 'PROTECT_FIELDS', label: t('app.execution.plan.protectFields', '保护目标字段和依赖字段')},
          {value: 'REQUIRE_VERSION', label: t('app.execution.plan.requireVersion', '记录版本必须一致')},
        ]),
      }),
      conditional: {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')},
    }),
    ...(settings.operation === 'NOTIFICATION' && {
      recipientMode: choice(t('app.execution.plan.recipientMode', '接收人来源'), [
        {value: 'SUBMITTER', label: t('app.execution.plan.recipientSubmitter', '提交/操作人')},
        {value: 'USER_FIELD', label: t('app.execution.plan.recipientUserField', '表单中的人员字段')},
        {value: 'STATIC_USERS', label: t('app.execution.plan.recipientStaticUsers', '指定用户编号')},
      ]),
      ...(settings.recipientMode === 'USER_FIELD' && {
        userFieldId: choice(t('app.execution.plan.recipientField', '人员字段'), userFieldOptions),
      }),
      ...(settings.recipientMode === 'STATIC_USERS' && {
        userIdsText: {
          type: 'string',
          title: t('app.execution.plan.recipientUsers', '用户编号列表'),
          description: t('app.execution.plan.recipientUsersHelp', '多个用户编号使用英文逗号分隔，最多 20 人。'),
        },
      }),
      priority: choice(t('app.execution.plan.notificationPriority', '通知级别'), [
        {value: 'LOW', label: t('app.execution.plan.priorityLow', '低')},
        {value: 'NORMAL', label: t('app.execution.plan.priorityNormal', '普通')},
        {value: 'HIGH', label: t('app.execution.plan.priorityHigh', '高')},
        {value: 'URGENT', label: t('app.execution.plan.priorityUrgent', '紧急')},
      ]),
      titleTemplate: {
        type: 'string',
        maxLength: 200,
        title: t('app.execution.plan.notificationTitle', '通知标题模板'),
        description: t('app.execution.plan.notificationTemplateHelp', '支持 {{字段ID}}、{{formName}}、{{pageName}}、{{decision}}、{{recordId}} 占位符。'),
      },
      contentTemplate: {
        type: 'string',
        maxLength: 2000,
        title: t('app.execution.plan.notificationContent', '通知内容模板'),
      },
      conditional: {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')},
    }),
    ...(settings.operation === 'PERMISSION_CHANGE' && {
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
    }),
    ...(settings.operation === 'SCHEDULE' && {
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
    }),
  };

  const sourceIsReceipt = receiptTrigger(settings.kind);
  const externalReceipt = sourceIsReceipt
    && steps.find(step => step.key === settings.reference)?.action?.action === 'REQUEST_EXTERNAL_RESULT';
  const priorTarget = initial?.action?.receipt;
  const changedTarget = priorTarget && priorTarget.targetPageId === inputs.targetPageId && target.data
    && (priorTarget.targetFormId !== target.data.formId || priorTarget.targetFormVersion !== target.data.formVersion);

  const save = (value?: RuleInputs) => {
    try {
      if (!settings.label.trim() || !path || (settings.kind === 'APPROVAL_NODE'
        && !nodes.approvals.some(node => node.id === settings.reference))
        || (settings.kind === 'SCHEDULE_TRIGGERED' && !settings.reference?.trim())
        || settings.resumeNode && !waits.some(wait => wait.id === settings.resumeNode)) throw new Error();
      const base = {
        key: id,
        label: settings.label.trim(),
        trigger: {kind: settings.kind, ...(settings.reference && {reference: settings.reference})},
        ...(settings.resumeNode && {resumeNode: settings.resumeNode}),
      };
      if (settings.operation === 'WRITEBACK') {
        const isRelated = settings.writebackScope === 'RELATED';
        if (isRelated && !selectedRelated) throw new Error();
        if (!assignment.length || assignment.some(({value: assigned}) => assigned.source === 'RECEIPT'
          && (!sourceIsReceipt || assigned.receipt === 'OUTPUT' && (!externalReceipt || isRelated)))) throw new Error();
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({
          ...base,
          writeback: {
            conflict: isRelated ? 'PROTECT_FIELDS' : settings.conflict,
            assignments: assignment,
            condition: filter,
            ...(isRelated && selectedRelated ? {
              relatedTarget: {
                relationId: selectedRelated.relationId,
                sourceFieldId: selectedRelated.sourceFieldId,
                targetApplicationId: selectedRelated.targetApplicationId,
                targetPageId: selectedRelated.targetPageId,
                targetFormId: selectedRelated.targetFormId,
                targetFormVersion: selectedRelated.targetFormVersion,
              },
            } : {}),
          },
        });
      } else if (settings.operation === 'NOTIFICATION') {
        const recipientMode = settings.recipientMode ?? 'SUBMITTER';
        const titleTemplate = settings.titleTemplate?.trim() ?? '';
        const contentTemplate = settings.contentTemplate?.trim() ?? '';
        if (!titleTemplate || !contentTemplate) throw new Error();
        const userIds = recipientMode === 'STATIC_USERS'
          ? Array.from(new Set((settings.userIdsText ?? '').split(/[,;\s]+/).map(item => item.trim()).filter(Boolean)))
          : [];
        if (recipientMode === 'USER_FIELD' && !settings.userFieldId) throw new Error();
        if (recipientMode === 'STATIC_USERS' && (!userIds.length || userIds.length > 20)) throw new Error();
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({
          ...base,
          notification: {
            condition: filter,
            recipientMode,
            ...(recipientMode === 'USER_FIELD' ? {userFieldId: settings.userFieldId} : {}),
            ...(recipientMode === 'STATIC_USERS' ? {userIds} : {}),
            titleTemplate,
            contentTemplate,
            priority: settings.priority ?? 'NORMAL',
          },
        });
      } else if (settings.operation === 'PERMISSION_CHANGE') {
        const operation = settings.permOperation ?? 'GRANT_ROLES';
        const userMode = settings.permUserMode ?? 'USER_FIELD';
        if (userMode === 'USER_FIELD' && !settings.permUserFieldId) throw new Error();
        if (userMode === 'STATIC_USER' && !settings.permStaticUserId?.trim()) throw new Error();
        const organizationFieldId = supportsMembership && settings.permOrgFieldId?.trim()
          ? settings.permOrgFieldId.trim() : undefined;
        if (operation === 'SYNC_MEMBER_ORG' && !organizationFieldId) throw new Error();
        const grantRoles = needsGrantRoles
          ? buildRoleBinding(settings.grantRoleSource, settings.grantRoleFieldId, settings.grantRelationId,
            settings.grantRelatedRoleFieldId, settings.grantStaticRoleIds, relatedRoleTargets)
          : undefined;
        const revokeRoles = needsRevokeRoles
          ? buildRoleBinding(settings.revokeRoleSource, settings.revokeRoleFieldId, settings.revokeRelationId,
            settings.revokeRelatedRoleFieldId, settings.revokeStaticRoleIds, relatedRoleTargets)
          : undefined;
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({
          ...base,
          permissionChange: {
            condition: filter,
            operation,
            userMode,
            ...(userMode === 'USER_FIELD' ? {userFieldId: settings.permUserFieldId} : {}),
            ...(userMode === 'STATIC_USER' ? {staticUserId: settings.permStaticUserId?.trim()} : {}),
            ensureTenantMembership: supportsMembership ? Boolean(settings.permEnsureTenantMembership) : false,
            ...(organizationFieldId ? {organizationFieldId} : {}),
            ...(grantRoles ? {grantRoles} : {}),
            ...(revokeRoles ? {revokeRoles} : {}),
          },
        });
      } else if (settings.operation === 'SCHEDULE') {
        const action = settings.schedAction ?? 'UPSERT';
        const triggerKey = settings.schedTriggerKey?.trim() ?? '';
        if (!triggerKey || !/^[A-Za-z0-9_-]{1,64}$/.test(triggerKey)) throw new Error();
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        if (action === 'CANCEL') {
          onSave({...base, schedule: {condition: filter, action, triggerKey}});
        } else {
          const src = settings.schedSource ?? 'DATETIME_FIELD';
          if (src === 'DATETIME_FIELD' && !settings.schedDateTimeFieldId) throw new Error();
          if (src === 'SCHEDULE_RULE_FIELD' && !settings.schedRuleFieldId) throw new Error();
          if (src === 'RELATIVE_DELAY' && (!settings.schedDelaySeconds || settings.schedDelaySeconds < 5)) throw new Error();
          if (src === 'STATIC_CRON' && !settings.schedCronExpression?.trim()) throw new Error();
          onSave({
            ...base,
            schedule: {
              condition: filter,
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
            },
          });
        }
      } else {
        if (!value || value.action === 'NONE' || !availableBusinessActions.includes(value.action)
          || value.action === 'CREATE_RECEIPT' && (!target.data || target.error)) throw new Error();
        const filter = value.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        const action: RuleSpec = buildRule(value, filter, target.data);
        onSave({...base, action});
      }
    } catch {
      setError(true);
    }
  };

  const updateSettings = (next: StepInput) => {
    const scopeChanged = next.writebackScope !== settings.writebackScope || next.relationId !== settings.relationId;
    if (scopeChanged) {
      setAssignment([]);
      editMapping(undefined);
    }
    const normalized = next.kind !== settings.kind
      ? {...next, reference: undefined, resumeNode: undefined}
      : next.reference !== settings.reference
        ? {...next, resumeNode: undefined}
        : next;
    if (normalized.writebackScope !== 'RELATED') {
      normalized.relationId = undefined;
    }
    if (normalized.grantRelationId !== settings.grantRelationId) {
      normalized.grantRelatedRoleFieldId = undefined;
    }
    if (normalized.revokeRelationId !== settings.revokeRelationId) {
      normalized.revokeRelatedRoleFieldId = undefined;
    }
    setSettings(normalized);
    setError(false);
  };

  const filteredSource: RulePage = recordMode
    ? {...source, actions: source.actions.filter(a => a !== 'REQUEST_EXTERNAL_RESULT')}
    : source;

  return <ResourceDrawer open={selected} placement="right" defaultWidth={760} onClose={onClose}
    title={t('app.execution.plan.step', '步骤')}>
    {error && <Alert showIcon type="error" title={t('app.execution.incomplete', '请补全字段映射或修正条件')}/>}
    <SForm experimental_defaultFormStateBehavior={executionFormDefaults} hideSubmit
      disabled={!selected || mappingIndex !== undefined} formData={settings}
      schema={{type: 'object', properties}}
      uiSchema={{
        contentTemplate: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
        permStaticUserId: {'ui:widget': 'UserSelect', 'ui:options': {directory: 'tenant'}},
        permEnsureTenantMembership: {'ui:widget': 'Switch'},
        grantStaticRoleIds: {'ui:widget': 'RoleSelect', 'ui:options': {directory: 'tenant-ids', excludeAdmin: true, multiple: true}},
        revokeStaticRoleIds: {'ui:widget': 'RoleSelect', 'ui:options': {directory: 'tenant-ids', excludeAdmin: true, multiple: true}},
      }}
      onChange={({formData}, changed) => {if (changed && formData && selected) updateSettings(formData as StepInput);}}/>
    {settings.operation === 'WRITEBACK' && (settings.writebackScope !== 'RELATED' || selectedRelated) && (
      <WritebackMappings
        catalog={settings.writebackScope === 'RELATED' ? selectedRelated?.writeback : source.writeback}
        sourceCatalog={source.writeback}
        crossForm={settings.writebackScope === 'RELATED'}
        assignments={assignment}
        editing={mappingIndex}
        onEdit={editMapping}
        receiptAvailable={sourceIsReceipt}
        externalReceipt={externalReceipt}
        disabled={!selected}
        onChange={setAssignment}/>
    )}
    {settings.operation === 'BUSINESS' && <>
      {changedTarget && <Alert showIcon type="warning" title={t('app.execution.targetChanged', '目标版本已变更，请重新确认映射并保存草稿')}/>}
      {target.error && <Alert showIcon type="error" title={resolveApiErrorMessage(target.error,
        t('app.execution.targetFailed', '目标表单加载失败'))}/>}
      <SForm ref={native} experimental_defaultFormStateBehavior={executionFormDefaults} hideSubmit disabled={!selected} formData={inputs}
        schema={executionRuleSchema({source: filteredSource, inputs, targets, target: target.error ? undefined : target.data, t, locale, step: true})}
        onChange={({formData}, changed) => {
          if (changed && formData && selected) {
            setInputs(updateRuleInputs(inputs, formData as RuleInputs)); setError(false);
          }
        }} onSubmit={({formData}) => {if (formData) save(formData as RuleInputs);}}/>
    </>}
    {conditional &&
      <ExecutionCondition label={t('app.execution.condition', '执行条件')} fields={source.fields}
        disabled={!selected} value={condition} onChange={setCondition}/>}
    <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
      {key: 'cancel', sort: 0, text: t('app.cancel', '取消')},
      {key: 'save', sort: 1, type: 'primary', icon: 'CheckOutlined', disabled: !selected || mappingIndex !== undefined,
        text: t('app.execution.plan.saveStep', '确认步骤')},
    ]} onButtonEvents={{
      cancel: onClose,
      save: () => settings.operation === 'BUSINESS' ? native.current?.submit() : save(),
    }}/>
  </ResourceDrawer>;
}
