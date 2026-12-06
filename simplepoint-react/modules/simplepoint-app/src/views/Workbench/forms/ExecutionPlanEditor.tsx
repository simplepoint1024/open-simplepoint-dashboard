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
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {applicationsUrl, type ApplicationPage} from '../model';
import ExecutionCondition, {compileExecutionCondition} from './ExecutionCondition';
import WritebackMappings from './WritebackMappings';
import {executionPath, receiptTrigger, triggerKinds, type Assignment, type ExecutionStep, type TriggerKind,
  type WorkflowNodes, type Writeback} from './executionPlanModel';
import {buildRule, choice, executionFormDefaults, ruleInputs, updateRuleInputs, type RuleBinding, type RuleInputs, type RulePage, type RuleSpec} from './executionRuleModel';
import {executionRuleSchema} from './executionRuleSchema';

type StepInput = {label: string; kind: TriggerKind; reference?: string; resumeNode?: string;
  operation: 'WRITEBACK' | 'BUSINESS'; conditional?: boolean; conflict: Writeback['conflict']};

function useTriggers() {
  const {t} = useI18n();
  return {
    APPROVED: t('app.execution.plan.approved', '整单审批通过'),
    REJECTED: t('app.execution.plan.rejected', '整单驳回'),
    WITHDRAWN: t('app.execution.plan.withdrawn', '整单撤回'),
    APPROVAL_NODE: t('app.execution.plan.nodeApproved', '指定节点通过'),
    STEP_SUCCEEDED: t('app.execution.plan.stepSucceeded', '上一步成功'),
    STEP_FAILED: t('app.execution.plan.stepFailed', '上一步失败'),
  };
}

export default function ExecutionPlanEditor({url, binding, app, source, targets, steps, disabled, onChange}: {
  url: string; binding: RuleBinding; app: string; source: RulePage; targets: ApplicationPage[];
  steps: ExecutionStep[]; disabled: boolean; onChange: (steps: ExecutionStep[]) => void;
}) {
  const {t} = useI18n(), selected = usePageSelected(), labels = useTriggers();
  const [editing, setEditing] = useState<string>();
  const topology = useOwnedData<WorkflowNodes>(['app-execution-plan-nodes', url, binding],
    ({signal}) => get(url + '/workflow-nodes', binding, {signal, notifyOnError: false}),
    {enabled: selected, retry: false});
  const canEdit = !disabled && !editing && !!topology.data && !topology.error;
  const current = steps.find(step => step.key === editing);
  const triggers = new Map(steps.map(step => [step.key, step.label]));
  const nodes = new Map(topology.data?.approvals.map(node => [node.id, node.label]));
  const unassigned = topology.data?.waits.filter(wait => !steps.some(step => {
    if (step.resumeNode !== wait.id) return false;
    const path = executionPath(step.trigger, steps, step.key, Boolean(step.action?.condition ?? step.writeback?.condition));
    return path?.canResume && path.root.reference === wait.approvalNode;
  }));
  const add = () => setEditing(crypto.randomUUID());
  const remove = (key: string) => onChange(steps.filter(step => step.key !== key));
  const save = (step: ExecutionStep) => {
    onChange(current ? steps.map(item => item.key === step.key ? step : item) : [...steps, step]);
    setEditing(undefined);
  };
  return <section>
    {topology.error && <Alert showIcon type="error" title={resolveApiErrorMessage(topology.error,
      t('app.execution.plan.nodesFailed', '无法读取已发布流程节点'))}
      action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'retry', sort: 0,
        icon: 'ReloadOutlined', text: t('app.retry', '重试')}]} onButtonEvents={{retry: () => void topology.refetch()}}/>}/>}
    {topology.isFetching && <Spin/>}
    {!!unassigned?.length && <Alert showIcon type="info" title={t('app.execution.plan.unassignedWaits',
      '以下流程等待节点需要绑定无条件成功步骤：{nodes}', {nodes: unassigned.map(wait => wait.label).join(' · ')})}/>}
    <div style={{height: 288, minWidth: 0}}>
      <DataTable rowKey="key" storageKey="app.execution.plan.steps" pagination={false}
        cards={false} settings={false} selectable={false} defaultOrder="provided"
        scroll={{x: 660}} dataSource={steps}
        toolbarExtra={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'add', sort: 0,
          icon: 'PlusOutlined', disabled: !canEdit || steps.length >= 24,
          text: t('app.execution.plan.addStep', '添加执行步骤')}]} onButtonEvents={{add}}/>}
        columns={[
          {key: 'label', title: t('app.execution.plan.step', '步骤'), width: 190, dataIndex: 'label'},
          {key: 'trigger', title: t('app.execution.plan.trigger', '触发时机'), width: 230,
            render: (_, step) => [labels[step.trigger.kind], step.trigger.reference &&
              (receiptTrigger(step.trigger.kind) ? triggers.get(step.trigger.reference) : nodes.get(step.trigger.reference))]
              .filter(Boolean).join(' · ')},
          {key: 'kind', title: t('app.execution.plan.operation', '执行动作'), width: 150,
            render: (_, step) => step.writeback ? t('app.execution.plan.writeback', '更新原单字段')
              : t('app.execution.plan.business', '领域业务动作')},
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
    {editing && topology.data && <StepEditor key={editing} id={editing} initial={current} steps={steps}
      source={source} app={app} targets={targets} nodes={topology.data}
      onSave={save} onClose={() => setEditing(undefined)}/>}
  </section>;
}

function StepEditor({id, initial, steps, source, app, targets, nodes, onSave, onClose}: {
  id: string; initial?: ExecutionStep; steps: ExecutionStep[]; source: RulePage;
  app: string; targets: ApplicationPage[]; nodes: WorkflowNodes; onSave: (step: ExecutionStep) => void; onClose: () => void;
}) {
  const {t, locale} = useI18n(), selected = usePageSelected(), labels = useTriggers();
  const existingCondition = initial?.writeback?.condition ?? initial?.action?.condition;
  const [settings, setSettings] = useState<StepInput>(() => ({
    label: initial?.label ?? '', kind: initial?.trigger.kind ?? 'APPROVED', reference: initial?.trigger.reference,
    resumeNode: initial?.resumeNode, operation: initial?.action ? 'BUSINESS' : 'WRITEBACK',
    conditional: !!initial?.writeback?.condition, conflict: initial?.writeback?.conflict ?? 'PROTECT_FIELDS',
  }));
  const [assignment, setAssignment] = useState<Assignment[]>(initial?.writeback?.assignments ?? []);
  const [mappingIndex, editMapping] = useState<number>();
  const [condition, setCondition] = useState<QueryNode>(() => existingCondition
    ? ruleCondition(existingCondition) : {op: 'and', children: []});
  const firstAction = source.actions.find(action => action !== 'NONE');
  const [inputs, setInputs] = useState(() => ruleInputs(initial?.action ?? (firstAction && {action: firstAction})));
  const [error, setError] = useState(false);
  const native = useRef<SFormHandle>(null);
  const trigger = {kind: settings.kind, reference: settings.reference};
  const conditional = settings.operation === 'WRITEBACK' ? settings.conditional : inputs.conditional;
  const path = executionPath(trigger, steps, id, conditional);
  const waits = nodes.waits.filter(wait => path?.canResume && path.root.reference === wait.approvalNode
    && !steps.some(step => step.key !== id && step.resumeNode === wait.id));
  const predecessors = steps.filter(step => step.key !== id && executionPath(step.trigger, steps, id));
  const targetUrl = settings.operation === 'BUSINESS' && inputs.action === 'CREATE_RECEIPT' && inputs.targetPageId
    ? `${applicationsUrl}/${encodeURIComponent(app)}/pages/${encodeURIComponent(inputs.targetPageId)}/execution-rule` : '';
  const target = useOwnedData<RulePage>(['execution-rule-metadata', targetUrl],
    ({signal}) => get(targetUrl + '/metadata', undefined, {signal, notifyOnError: false}), {enabled: selected && !!targetUrl, retry: false});
  const properties: Record<string, RJSFSchema> = {
    label: {type: 'string', title: t('app.execution.plan.step', '步骤'), maxLength: 120},
    kind: choice(t('app.execution.plan.trigger', '触发时机'),
      triggerKinds.map(value => ({value, label: labels[value]}))),
    ...(receiptTrigger(settings.kind) && {reference: choice(t('app.execution.plan.predecessor', '前置步骤'),
      predecessors.map(step => ({value: step.key, label: step.label})))}),
    ...(settings.kind === 'APPROVAL_NODE' && {reference: choice(t('app.execution.plan.approvalNode', '审批节点'),
      nodes.approvals.map(node => ({value: node.id, label: node.label})))}),
    ...((waits.length > 0 || settings.resumeNode) && {resumeNode: choice(t('app.execution.plan.resumeNode', '成功后继续流程'),
      [{value: '', label: t('app.execution.plan.noResume', '本步骤不恢复流程')},
        ...waits.map(wait => ({value: wait.id, label: wait.label}))])}),
    operation: choice(t('app.execution.plan.operation', '执行动作'), [
      {value: 'WRITEBACK', label: t('app.execution.plan.writeback', '更新原单字段')},
      ...(firstAction ? [{value: 'BUSINESS', label: t('app.execution.plan.business', '领域业务动作')}] : []),
    ]),
    ...(settings.operation === 'WRITEBACK' && {
      conflict: choice(t('app.execution.plan.conflict', '并发处理'), [
        {value: 'PROTECT_FIELDS', label: t('app.execution.plan.protectFields', '保护目标字段和依赖字段')},
        {value: 'REQUIRE_VERSION', label: t('app.execution.plan.requireVersion', '记录版本必须一致')},
      ]),
      conditional: {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')},
    }),
  };
  const sourceIsReceipt = receiptTrigger(settings.kind);
  const externalReceipt = sourceIsReceipt && steps.find(step => step.key === settings.reference)?.action?.action === 'REQUEST_EXTERNAL_RESULT';
  const priorTarget = initial?.action?.receipt;
  const changedTarget = priorTarget && priorTarget.targetPageId === inputs.targetPageId && target.data
    && (priorTarget.targetFormId !== target.data.formId || priorTarget.targetFormVersion !== target.data.formVersion);
  const save = (value?: RuleInputs) => {
    try {
      if (!settings.label.trim() || !path || (settings.kind === 'APPROVAL_NODE'
        && !nodes.approvals.some(node => node.id === settings.reference))
        || settings.resumeNode && !waits.some(wait => wait.id === settings.resumeNode)) throw new Error();
      const base = {key: id, label: settings.label.trim(),
        trigger: {kind: settings.kind, ...(settings.reference && {reference: settings.reference})},
        ...(settings.resumeNode && {resumeNode: settings.resumeNode})};
      if (settings.operation === 'WRITEBACK') {
        if (!assignment.length || assignment.some(({value}) => value.source === 'RECEIPT'
          && (!sourceIsReceipt || value.receipt === 'OUTPUT' && !externalReceipt))) throw new Error();
        const filter = settings.conditional ? compileExecutionCondition(condition, source.fields) : undefined;
        onSave({...base, writeback: {conflict: settings.conflict, assignments: assignment, condition: filter}});
      } else {
        if (!value || value.action === 'NONE' || !source.actions.includes(value.action)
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
    setSettings(next.kind !== settings.kind ? {...next, reference: undefined, resumeNode: undefined}
      : next.reference !== settings.reference ? {...next, resumeNode: undefined} : next);
    setError(false);
  };
  return <ResourceDrawer open={selected} placement="right" defaultWidth={720} onClose={onClose}
    title={t('app.execution.plan.step', '步骤')}>
    {error && <Alert showIcon type="error" title={t('app.execution.incomplete', '请补全字段映射或修正条件')}/>}
    <SForm experimental_defaultFormStateBehavior={executionFormDefaults} hideSubmit disabled={!selected || mappingIndex !== undefined} formData={settings} schema={{type: 'object', properties}}
      onChange={({formData}, changed) => {if (changed && formData && selected) updateSettings(formData as StepInput);}}/>
    {settings.operation === 'WRITEBACK' ? <WritebackMappings catalog={source.writeback} assignments={assignment}
      editing={mappingIndex} onEdit={editMapping}
      receiptAvailable={sourceIsReceipt} externalReceipt={externalReceipt}
      disabled={!selected} onChange={setAssignment}/>
      : <>
        {changedTarget && <Alert showIcon type="warning" title={t('app.execution.targetChanged', '目标版本已变更，请重新确认映射并保存草稿')}/>}
        {target.error && <Alert showIcon type="error" title={resolveApiErrorMessage(target.error,
          t('app.execution.targetFailed', '目标表单加载失败'))}/>}
        <SForm ref={native} experimental_defaultFormStateBehavior={executionFormDefaults} hideSubmit disabled={!selected} formData={inputs}
          schema={executionRuleSchema({source, inputs, targets, target: target.error ? undefined : target.data, t, locale, step: true})}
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
    ]} onButtonEvents={{cancel: onClose, save: () => settings.operation === 'WRITEBACK' ? save() : native.current?.submit()}}/>
  </ResourceDrawer>;
}
