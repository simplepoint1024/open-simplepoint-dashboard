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
  type WorkflowNodes,
} from './executionPlanModel';
import {
  buildRule,
  choice,
  executionFormDefaults,
  ruleInputs,
  updateRuleInputs,
  type CrossAppTargetOption,
  type RuleBinding,
  type RuleInputs,
  type RulePage,
  type RuleSpec,
} from './executionRuleModel';
import {executionRuleSchema} from './executionRuleSchema';
import {
  buildAttendanceSchemaProperties,
  buildContactsSyncSchemaProperties,
  buildPermissionChangeSchemaProperties,
  buildScheduleSchemaProperties,
  compileAttendanceActionSpec,
  compileContactsSyncSpec,
  compilePermissionChangeSpec,
  compileScheduleSpec,
  createInitialStepInput,
  type StepInput,
} from './executionPlanStepBuilder';

function useTriggers() {
  const {t} = useI18n();
  return {
    SUBMITTED: t('app.execution.plan.submitted', '审批发起后'),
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

export default function ExecutionPlanEditor({
  url,
  binding,
  app,
  source,
  targets,
  crossAppTargets,
  steps,
  disabled,
  onChange,
}: {
  url: string;
  binding: RuleBinding;
  app: string;
  source: RulePage;
  targets: ApplicationPage[];
  crossAppTargets?: CrossAppTargetOption[];
  steps: ExecutionStep[];
  disabled: boolean;
  onChange: (steps: ExecutionStep[]) => void;
}) {
  const {t} = useI18n(),
    selected = usePageSelected(),
    labels = useTriggers();
  const [editing, setEditing] = useState<string>();
  const recordMode = isRecordLifecycleBinding(binding);
  const topology = useOwnedData<WorkflowNodes>(
    ['app-execution-plan-nodes', url, binding],
    ({signal}) => get(url + '/workflow-nodes', binding, {signal, notifyOnError: false}),
    {enabled: selected && !recordMode, retry: false},
  );
  const resolvedNodes: WorkflowNodes | undefined = recordMode ? {approvals: [], waits: []} : topology.data;
  const canEdit = !disabled && !editing && !!resolvedNodes && !topology.error;
  const current = steps.find((step) => step.key === editing);
  const triggers = new Map(steps.map((step) => [step.key, step.label]));
  const nodes = new Map(resolvedNodes?.approvals.map((node) => [node.id, node.label]));
  const unassigned = resolvedNodes?.waits.filter(
    (wait) =>
      !steps.some((step) => {
        if (step.resumeNode !== wait.id) return false;
        const cond =
          step.action?.condition ??
          step.writeback?.condition ??
          step.notification?.condition ??
          step.permissionChange?.condition ??
          step.schedule?.condition ??
          step.attendance?.condition ??
          step.contacts?.condition;
        const path = executionPath(step.trigger, steps, step.key, Boolean(cond));
        return path?.canResume && path.root.reference === wait.approvalNode;
      }),
  );
  const add = () => setEditing(crypto.randomUUID());
  const remove = (key: string) => onChange(steps.filter((step) => step.key !== key));
  const save = (step: ExecutionStep) => {
    onChange(current ? steps.map((item) => (item.key === step.key ? step : item)) : [...steps, step]);
    setEditing(undefined);
  };
  const stepOperationLabel = (step: ExecutionStep) => {
    if (step.attendance) return t('app.execution.plan.attendance', '考勤联动');
    if (step.contacts) return t('app.execution.plan.contacts', '通讯录同步');
    if (step.schedule) return t('app.execution.plan.schedule', '编排定时任务');
    if (step.permissionChange) return t('app.execution.plan.permissionChange', '自动权限变更');
    if (step.notification) return t('app.execution.plan.notification', '发送站内通知');
    if (step.writeback?.relatedTarget?.targetDetailId) {
      return t('app.execution.plan.fulfillmentWriteback', '按明细行回写目标子表');
    }
    if (step.writeback?.relatedTarget?.sourceDetailId) {
      return t('app.execution.plan.batchRelatedWriteback', '按明细行批量更新关联记录');
    }
    if (step.writeback?.relatedTarget) return t('app.execution.plan.relatedWriteback', '更新关联表单记录');
    if (step.writeback) return t('app.execution.plan.writeback', '更新原单字段');
    return t('app.execution.plan.business', '领域业务动作');
  };
  return (
    <section>
      {!recordMode && topology.error && (
        <Alert
          showIcon
          type="error"
          title={resolveApiErrorMessage(topology.error, t('app.execution.plan.nodesFailed', '无法读取已发布流程节点'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 0, icon: 'ReloadOutlined', text: t('app.retry', '重试')}]}
              onButtonEvents={{retry: () => void topology.refetch()}}
            />
          }
        />
      )}
      {!recordMode && topology.isFetching && <Spin />}
      {!!unassigned?.length && (
        <Alert
          showIcon
          type="info"
          title={t('app.execution.plan.unassignedWaits', '以下流程等待节点需要绑定无条件成功步骤：{nodes}', {
            nodes: unassigned.map((wait) => wait.label).join(' · '),
          })}
        />
      )}
      <div style={{height: 288, minWidth: 0}}>
        <DataTable
          rowKey="key"
          storageKey="app.execution.plan.steps"
          pagination={false}
          cards={false}
          settings={false}
          selectable={false}
          defaultOrder="provided"
          scroll={{x: 680}}
          dataSource={steps}
          toolbarExtra={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'add',
                  sort: 0,
                  icon: 'PlusOutlined',
                  disabled: !canEdit || steps.length >= 48,
                  text: t('app.execution.plan.addStep', '添加执行步骤'),
                },
              ]}
              onButtonEvents={{add}}
            />
          }
          columns={[
            {key: 'label', title: t('app.execution.plan.step', '步骤'), width: 190, dataIndex: 'label'},
            {
              key: 'trigger',
              title: t('app.execution.plan.trigger', '触发时机'),
              width: 220,
              render: (_, step) =>
                [
                  labels[step.trigger.kind],
                  step.trigger.reference &&
                    (receiptTrigger(step.trigger.kind)
                      ? triggers.get(step.trigger.reference)
                      : step.trigger.kind === 'SCHEDULE_TRIGGERED'
                        ? step.trigger.reference
                        : nodes.get(step.trigger.reference)),
                ]
                  .filter(Boolean)
                  .join(' · '),
            },
            {
              key: 'kind',
              title: t('app.execution.plan.operation', '执行动作'),
              width: 165,
              render: (_, step) => stepOperationLabel(step),
            },
            {
              key: 'actions',
              title: t('app.designer.actions', '操作'),
              width: 130,
              render: (_, step) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'edit',
                      sort: 0,
                      icon: 'EditOutlined',
                      disabled: !canEdit,
                      text: t('table.button.edit', '编辑'),
                    },
                    {
                      key: 'remove',
                      sort: 1,
                      icon: 'DeleteOutlined',
                      danger: true,
                      disabled:
                        disabled ||
                        !!editing ||
                        steps.some((item) => receiptTrigger(item.trigger.kind) && item.trigger.reference === step.key),
                      text: t('table.button.delete', '删除'),
                    },
                  ]}
                  onButtonEvents={{edit: () => setEditing(step.key), remove: () => remove(step.key)}}
                />
              ),
            },
          ]}
        />
      </div>
      {editing && resolvedNodes && (
        <StepEditor
          key={editing}
          id={editing}
          initial={current}
          steps={steps}
          source={source}
          app={app}
          targets={targets}
          crossAppTargets={crossAppTargets}
          nodes={resolvedNodes}
          recordMode={recordMode}
          onSave={save}
          onClose={() => setEditing(undefined)}
        />
      )}
    </section>
  );
}

function StepEditor({
  id,
  initial,
  steps,
  source,
  app,
  targets,
  crossAppTargets,
  nodes,
  recordMode,
  onSave,
  onClose,
}: {
  id: string;
  initial?: ExecutionStep;
  steps: ExecutionStep[];
  source: RulePage;
  app: string;
  targets: ApplicationPage[];
  crossAppTargets?: CrossAppTargetOption[];
  nodes: WorkflowNodes;
  recordMode: boolean;
  onSave: (step: ExecutionStep) => void;
  onClose: () => void;
}) {
  const {t, locale} = useI18n(),
    selected = usePageSelected(),
    labels = useTriggers();
  const existingCondition =
    initial?.writeback?.condition ??
    initial?.action?.condition ??
    initial?.notification?.condition ??
    initial?.permissionChange?.condition ??
    initial?.schedule?.condition ??
    initial?.attendance?.condition ??
    initial?.contacts?.condition;
  const relatedTargets = source.relatedWritebacks ?? [];
  const relatedRoleTargets = source.relatedRoleTargets ?? [];
  const availableBusinessActions = source.actions.filter(
    (action) => action !== 'NONE' && (!recordMode || action !== 'REQUEST_EXTERNAL_RESULT'),
  );
  const firstAction = availableBusinessActions[0];
  const [settings, setSettings] = useState<StepInput>(() => createInitialStepInput(initial, source, recordMode));
  const [assignment, setAssignment] = useState<Assignment[]>(initial?.writeback?.assignments ?? []);
  const [mappingIndex, editMapping] = useState<number>();
  const [condition, setCondition] = useState<QueryNode>(() =>
    existingCondition ? ruleCondition(existingCondition) : {op: 'and', children: []},
  );
  const [inputs, setInputs] = useState(() => ruleInputs(initial?.action ?? (firstAction && {action: firstAction})));
  const [error, setError] = useState(false);
  const native = useRef<SFormHandle>(null);

  const trigger = {kind: settings.kind, reference: settings.reference};
  const conditional = settings.operation === 'BUSINESS' ? inputs.conditional : settings.conditional;
  const path = executionPath(trigger, steps, id, conditional);
  const waits = recordMode
    ? []
    : nodes.waits.filter(
        (wait) =>
          path?.canResume &&
          path.root.reference === wait.approvalNode &&
          !steps.some((step) => step.key !== id && step.resumeNode === wait.id),
      );
  const predecessors = steps.filter((step) => step.key !== id && executionPath(step.trigger, steps, id));
  const effectiveTargetApp = inputs.targetApplicationId || app;
  const targetUrl =
    settings.operation === 'BUSINESS' && inputs.action === 'CREATE_RECEIPT' && inputs.targetPageId
      ? `${applicationsUrl}/${encodeURIComponent(effectiveTargetApp)}/pages/${encodeURIComponent(inputs.targetPageId)}/execution-rule`
      : '';
  const target = useOwnedData<RulePage>(
    ['execution-rule-metadata', targetUrl],
    ({signal}) => get(targetUrl + '/metadata', undefined, {signal, notifyOnError: false}),
    {enabled: selected && !!targetUrl, retry: false},
  );

  const selectedRelated =
    settings.writebackScope === 'RELATED'
      ? relatedTargets.find((item) => item.relationId === settings.relationId)
      : undefined;
  const fieldLabel = (field: RulePage['fields'][number]) =>
    resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
  const userFieldOptions = source.fields
    .filter((field) => !field.masked && ['STRING', 'TEXT', 'UUID'].includes(field.type))
    .map((field) => ({value: field.id, label: fieldLabel(field)}));

  const availableTriggers = recordMode ? recordTriggerKinds : workflowTriggerKinds;
  const properties: Record<string, RJSFSchema> = {
    label: {type: 'string', title: t('app.execution.plan.step', '步骤'), maxLength: 120},
    kind: choice(
      t('app.execution.plan.trigger', '触发时机'),
      availableTriggers.map((value) => ({value, label: labels[value]})),
    ),
    ...(receiptTrigger(settings.kind) && {
      reference: choice(
        t('app.execution.plan.predecessor', '前置步骤'),
        predecessors.map((step) => ({value: step.key, label: step.label})),
      ),
    }),
    ...(settings.kind === 'APPROVAL_NODE' && {
      reference: choice(
        t('app.execution.plan.approvalNode', '审批节点'),
        nodes.approvals.map((node) => ({value: node.id, label: node.label})),
      ),
    }),
    ...(settings.kind === 'SCHEDULE_TRIGGERED' && {
      reference: {
        type: 'string',
        maxLength: 64,
        title: t('app.execution.sched.callbackKey', '定时回调标识 Key'),
        description: t(
          'app.execution.sched.callbackKeyHelp',
          '与编排定时任务步骤中的回调标识保持一致，如 expire_revoke。',
        ),
      },
    }),
    ...(!recordMode &&
      (waits.length > 0 || settings.resumeNode) && {
        resumeNode: choice(t('app.execution.plan.resumeNode', '成功后继续流程'), [
          {value: '', label: t('app.execution.plan.noResume', '本步骤不恢复流程')},
          ...waits.map((wait) => ({value: wait.id, label: wait.label})),
        ]),
      }),
    operation: choice(t('app.execution.plan.operation', '执行动作'), [
      {value: 'WRITEBACK', label: t('app.execution.plan.writebackAction', '回写表单字段')},
      {value: 'NOTIFICATION', label: t('app.execution.plan.notification', '发送站内通知')},
      {value: 'PERMISSION_CHANGE', label: t('app.execution.plan.permissionChange', '自动权限变更')},
      {value: 'SCHEDULE', label: t('app.execution.plan.schedule', '编排定时任务')},
      {value: 'ATTENDANCE', label: t('app.execution.plan.attendance', '考勤联动')},
      {value: 'CONTACTS', label: t('app.execution.plan.contacts', '通讯录同步')},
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
        relationId: choice(
          t('app.execution.plan.relatedRelation', '选择关联目标表单'),
          relatedTargets.map((item) => {
            const fieldText = resolveLocalizedText(
              item.sourceFieldLabelLocalization,
              locale,
              undefined,
              'TENANT',
              item.sourceFieldLabel,
            ).text;
            const detailText = item.sourceDetailId
              ? resolveLocalizedText(
                  item.sourceDetailLabelLocalization,
                  locale,
                  undefined,
                  'TENANT',
                  item.sourceDetailLabel ?? item.sourceDetailId,
                ).text
              : undefined;
            return {
              value: item.relationId,
              label: detailText
                ? `${detailText} / ${fieldText} → ${item.targetPageName} (${t('app.execution.plan.batchTag', '按明细行批量')})`
                : `${fieldText} → ${item.targetPageName}`,
            };
          }),
        ),
      }),
      ...(settings.writebackScope !== 'RELATED' && {
        conflict: choice(t('app.execution.plan.conflict', '并发处理'), [
          {value: 'PROTECT_FIELDS', label: t('app.execution.plan.protectFields', '保护目标字段和依赖字段')},
          {value: 'REQUIRE_VERSION', label: t('app.execution.plan.requireVersion', '记录版本必须一致')},
        ]),
      }),
      ...(settings.kind === 'RECORD_UPDATED' && {
        onTransitionOnly: {
          type: 'boolean',
          title: t('app.execution.plan.onTransitionOnly', '仅在条件由不满足转为满足时通知（防重复预警）'),
        },
      }),
      conditional: {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')},
    }),
    ...(settings.operation === 'NOTIFICATION' && {
      recipientMode: choice(t('app.execution.plan.recipientMode', '接收人来源'), [
        {value: 'SUBMITTER', label: t('app.execution.plan.recipientSubmitter', '提交/操作人')},
        {value: 'USER_FIELD', label: t('app.execution.plan.recipientUserField', '表单中的人员字段')},
        {value: 'STATIC_USERS', label: t('app.execution.plan.recipientStaticUsers', '指定接收人')},
      ]),
      ...(settings.recipientMode === 'USER_FIELD' && {
        userFieldId: choice(t('app.execution.plan.recipientField', '人员字段'), userFieldOptions),
      }),
      ...(settings.recipientMode === 'STATIC_USERS' && {
        userIds: {
          type: 'array',
          items: {type: 'string'},
          maxItems: 20,
          title: t('app.execution.plan.recipientUsers', '指定接收人'),
          description: t('app.execution.plan.recipientUsersHelp', '选择站内通知接收成员，最多 20 人。'),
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
        description: t(
          'app.execution.plan.notificationTemplateHelp',
          '支持 {{字段ID}}、{{formName}}、{{pageName}}、{{decision}}、{{recordId}} 占位符。',
        ),
      },
      contentTemplate: {
        type: 'string',
        maxLength: 2000,
        title: t('app.execution.plan.notificationContent', '通知内容模板'),
      },
      ...(settings.kind === 'RECORD_UPDATED' && {
        onTransitionOnly: {
          type: 'boolean',
          title: t('app.execution.plan.onTransitionOnly', '仅在条件由不满足转为满足时通知（防重复预警）'),
        },
      }),
      conditional: {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')},
    }),
    ...(settings.operation === 'PERMISSION_CHANGE' &&
      buildPermissionChangeSchemaProperties({settings, source, locale, userFieldOptions, t})),
    ...(settings.operation === 'SCHEDULE' && buildScheduleSchemaProperties({settings, source, locale, t})),
    ...(settings.operation === 'ATTENDANCE' &&
      buildAttendanceSchemaProperties({settings, source, locale, userFieldOptions, t})),
    ...(settings.operation === 'CONTACTS' &&
      buildContactsSyncSchemaProperties({settings, source, locale, userFieldOptions, t})),
  };

  const sourceIsReceipt = receiptTrigger(settings.kind);
  const externalReceipt =
    sourceIsReceipt &&
    steps.find((step) => step.key === settings.reference)?.action?.action === 'REQUEST_EXTERNAL_RESULT';
  const priorTarget = initial?.action?.receipt;
  const changedTarget =
    priorTarget &&
    priorTarget.targetPageId === inputs.targetPageId &&
    target.data &&
    (priorTarget.targetFormId !== target.data.formId || priorTarget.targetFormVersion !== target.data.formVersion);

  const save = (value?: RuleInputs) => {
    try {
      if (
        !settings.label.trim() ||
        !path ||
        (settings.kind === 'APPROVAL_NODE' && !nodes.approvals.some((node) => node.id === settings.reference)) ||
        (settings.kind === 'SCHEDULE_TRIGGERED' && !settings.reference?.trim()) ||
        (settings.resumeNode && !waits.some((wait) => wait.id === settings.resumeNode))
      )
        throw new Error();
      const base = {
        key: id,
        label: settings.label.trim(),
        trigger: {kind: settings.kind, ...(settings.reference && {reference: settings.reference})},
        ...(settings.resumeNode && {resumeNode: settings.resumeNode}),
      };
      if (settings.operation === 'WRITEBACK') {
        const isRelated = settings.writebackScope === 'RELATED';
        if (isRelated && !selectedRelated) throw new Error();
        if (
          !assignment.length ||
          assignment.some(
            ({value: assigned}) =>
              assigned.source === 'RECEIPT' &&
              (!sourceIsReceipt || (assigned.receipt === 'OUTPUT' && (!externalReceipt || isRelated))),
          )
        )
          throw new Error();
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        const isFulfillment =
          isRelated && Boolean(settings.fulfillmentTargetDetailId && settings.fulfillmentRowMatchFieldId);
        const effSourceDetailId = isFulfillment ? settings.fulfillmentSourceDetailId : selectedRelated?.sourceDetailId;
        onSave({
          ...base,
          writeback: {
            conflict: isRelated ? 'PROTECT_FIELDS' : settings.conflict,
            assignments: assignment,
            condition: filter,
            ...(initial?.writeback?.transitions?.length ? {transitions: initial.writeback.transitions} : {}),
            ...(isRelated && selectedRelated
              ? {
                  relatedTarget: {
                    relationId: selectedRelated.relationId,
                    ...(effSourceDetailId ? {sourceDetailId: effSourceDetailId} : {}),
                    sourceFieldId: selectedRelated.sourceFieldId,
                    targetApplicationId: selectedRelated.targetApplicationId,
                    targetPageId: selectedRelated.targetPageId,
                    targetFormId: selectedRelated.targetFormId,
                    targetFormVersion: selectedRelated.targetFormVersion,
                    ...(isFulfillment
                      ? {
                          targetDetailId: settings.fulfillmentTargetDetailId,
                          rowMatchFieldId: settings.fulfillmentRowMatchFieldId,
                        }
                      : {}),
                  },
                }
              : {}),
          },
        });
      } else if (settings.operation === 'NOTIFICATION') {
        const recipientMode = settings.recipientMode ?? 'SUBMITTER';
        const titleTemplate = settings.titleTemplate?.trim() ?? '';
        const contentTemplate = settings.contentTemplate?.trim() ?? '';
        if (!titleTemplate || !contentTemplate) throw new Error();
        const userIds =
          recipientMode === 'STATIC_USERS'
            ? Array.from(
                new Set(
                  (Array.isArray(settings.userIds) ? settings.userIds : [])
                    .map((item) => item.trim())
                    .filter(Boolean),
                ),
              )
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
            ...(settings.kind === 'RECORD_UPDATED' && settings.onTransitionOnly ? {onTransitionOnly: true} : {}),
          },
        });
      } else if (settings.operation === 'PERMISSION_CHANGE') {
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({...base, permissionChange: compilePermissionChangeSpec(settings, relatedRoleTargets, filter)});
      } else if (settings.operation === 'SCHEDULE') {
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({...base, schedule: compileScheduleSpec(settings, filter)});
      } else if (settings.operation === 'ATTENDANCE') {
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({...base, attendance: compileAttendanceActionSpec(settings, filter)});
      } else if (settings.operation === 'CONTACTS') {
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({...base, contacts: compileContactsSyncSpec(settings, filter)});
      } else {
        if (
          !value ||
          value.action === 'NONE' ||
          !availableBusinessActions.includes(value.action) ||
          (value.action === 'CREATE_RECEIPT' && (!target.data || target.error))
        )
          throw new Error();
        const filter = value.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        const action: RuleSpec = buildRule(value, filter, target.data, app);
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
    const normalized =
      next.kind !== settings.kind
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
    ? {...source, actions: source.actions.filter((a) => a !== 'REQUEST_EXTERNAL_RESULT')}
    : source;

  return (
    <ResourceDrawer
      open={selected}
      placement="right"
      defaultWidth={760}
      onClose={onClose}
      title={t('app.execution.plan.step', '步骤')}
    >
      {error && <Alert showIcon type="error" title={t('app.execution.incomplete', '请补全字段映射或修正条件')} />}
      <SForm
        experimental_defaultFormStateBehavior={executionFormDefaults}
        hideSubmit
        disabled={!selected || mappingIndex !== undefined}
        formData={settings}
        schema={{type: 'object', properties}}
        uiSchema={{
          contentTemplate: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
          onTransitionOnly: {'ui:widget': 'Switch'},
          userIds: {'ui:widget': 'UserSelect', 'ui:options': {directory: 'tenant', multiple: true}},
          permStaticUserId: {'ui:widget': 'UserSelect', 'ui:options': {directory: 'tenant'}},
          permEnsureTenantMembership: {'ui:widget': 'Switch'},
          grantStaticRoleIds: {
            'ui:widget': 'RoleSelect',
            'ui:options': {directory: 'tenant-ids', excludeAdmin: true, multiple: true},
          },
          revokeStaticRoleIds: {
            'ui:widget': 'RoleSelect',
            'ui:options': {directory: 'tenant-ids', excludeAdmin: true, multiple: true},
          },
        }}
        onChange={({formData}, changed) => {
          if (changed && formData && selected) updateSettings(formData as StepInput);
        }}
      />
      {settings.operation === 'WRITEBACK' && (settings.writebackScope !== 'RELATED' || selectedRelated) && (
        <WritebackMappings
          catalog={settings.writebackScope === 'RELATED' ? selectedRelated?.writeback : source.writeback}
          sourceCatalog={source.writeback}
          crossForm={settings.writebackScope === 'RELATED'}
          sourceDetailId={
            settings.fulfillmentTargetDetailId ? settings.fulfillmentSourceDetailId : selectedRelated?.sourceDetailId
          }
          targetDetailId={settings.fulfillmentTargetDetailId}
          assignments={assignment}
          editing={mappingIndex}
          onEdit={editMapping}
          receiptAvailable={sourceIsReceipt}
          externalReceipt={externalReceipt}
          disabled={!selected}
          onChange={setAssignment}
        />
      )}
      {settings.operation === 'BUSINESS' && (
        <>
          {changedTarget && (
            <Alert
              showIcon
              type="warning"
              title={t('app.execution.targetChanged', '目标版本已变更，请重新确认映射并保存草稿')}
            />
          )}
          {target.error && (
            <Alert
              showIcon
              type="error"
              title={resolveApiErrorMessage(target.error, t('app.execution.targetFailed', '目标表单加载失败'))}
            />
          )}
          <SForm
            ref={native}
            experimental_defaultFormStateBehavior={executionFormDefaults}
            hideSubmit
            disabled={!selected}
            formData={inputs}
            schema={executionRuleSchema({
              source: filteredSource,
              inputs,
              targets,
              target: target.error ? undefined : target.data,
              t,
              locale,
              step: true,
              currentAppId: app,
              crossAppTargets,
            })}
            onChange={({formData}, changed) => {
              if (changed && formData && selected) {
                setInputs(updateRuleInputs(inputs, formData as RuleInputs));
                setError(false);
              }
            }}
            onSubmit={({formData}) => {
              if (formData) save(formData as RuleInputs);
            }}
          />
        </>
      )}
      {conditional && (
        <ExecutionCondition
          label={t('app.execution.condition', '执行条件')}
          fields={source.fields}
          disabled={!selected}
          value={condition}
          onChange={setCondition}
        />
      )}
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[
          {key: 'cancel', sort: 0, text: t('app.cancel', '取消')},
          {
            key: 'save',
            sort: 1,
            type: 'primary',
            icon: 'CheckOutlined',
            disabled: !selected || mappingIndex !== undefined,
            text: t('app.execution.plan.saveStep', '确认步骤'),
          },
        ]}
        onButtonEvents={{
          cancel: onClose,
          save: () => (settings.operation === 'BUSINESS' ? native.current?.submit() : save()),
        }}
      />
    </ResourceDrawer>
  );
}
