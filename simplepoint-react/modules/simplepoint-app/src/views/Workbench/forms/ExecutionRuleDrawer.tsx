import {useRef, useState} from 'react';
import {Alert, Spin} from 'antd';
import EntitySelect, {type EntitySelectSource} from '@simplepoint/components/EntitySelect';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import type {QueryNode} from '@simplepoint/components/Table/query';
import {ruleCondition} from '@simplepoint/components/FormDesigner/ruleModel';
import {get, post, put} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {applicationsUrl, type ApplicationPage} from '../model';
import ExecutionCondition, {compileExecutionCondition} from './ExecutionCondition';
import ExecutionPlanEditor from './ExecutionPlanEditor';
import ExecutionPlanPreview from './ExecutionPlanPreview';
import ExecutionSampleFields, {type ExecutionSample} from './ExecutionSampleFields';
import {
  RECORD_LIFECYCLE_DEFINITION_ID,
  RECORD_LIFECYCLE_DEFINITION_VERSION,
  isRecordLifecycleBinding,
  type ExecutionStep,
} from './executionPlanModel';
import {
  buildRule,
  choice,
  executionFormDefaults,
  formWorkflowsSource,
  ruleInputs,
  updateRuleInputs,
  type CrossAppTargetOption,
  type RuleBinding,
  type RuleInputs,
  type RulePage,
  type RulePreview,
  type RuleSpec,
  type RuleVersion,
  type RuleWorkspace,
} from './executionRuleModel';
import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {executionRuleSchema} from './executionRuleSchema';

const submissions = (binding: RuleBinding): EntitySelectSource => ({
  key: `app.execution-rule.submissions:${binding.definitionId}:${binding.definitionVersion}:${binding.formVersion}`,
  searchParams: (keyword, page, size) => ({
    page,
    size,
    definitionId: `equals:${binding.definitionId}`,
    definitionVersion: `equals:${binding.definitionVersion}`,
    formVersion: `equals:${binding.formVersion}`,
    ...(keyword.trim() ? {title: `like:${keyword.trim()}`} : {}),
  }),
  option: row => typeof row.id === 'string' && typeof row.title === 'string'
    ? {value: row.id, label: row.title} : undefined,
});

const ruleUrl = (app: string, page: string) =>
  `${applicationsUrl}/${encodeURIComponent(app)}/pages/${encodeURIComponent(page)}/execution-rule`;
const submissionsUrl = (app: string, page: string) =>
  `/app/runtime/applications/${encodeURIComponent(app)}/pages/${encodeURIComponent(page)}/submissions`;

export default function ExecutionRuleDrawer({applicationId, sources, targets, onClose}: {
  applicationId: string;
  sources: ApplicationPage[];
  targets: ApplicationPage[];
  onClose: () => void;
}) {
  const {t, locale} = useI18n(), selected = usePageSelected();
  const [sourceId, setSourceId] = useState(sources.length === 1 ? sources[0].id : '');
  const [triggerScope, setTriggerScope] = useState<'WORKFLOW' | 'RECORD'>('WORKFLOW');
  const [workflow, setWorkflow] = useState<{id: string; definitionId: string; definitionVersion: number}>();
  const url = sourceId ? ruleUrl(applicationId, sourceId) : '';
  const pageUrl = sourceId ? submissionsUrl(applicationId, sourceId) : '';
  const metadata = useOwnedData<RulePage>(['execution-rule-metadata', url],
    ({signal}) => get(url + '/metadata', undefined, {signal, notifyOnError: false}),
    {enabled: selected && !!sourceId, retry: false});
  const relationTargets = useOwnedData<{
    records: Array<{
      target: {applicationId: string; formId: string; accessResourceId: string};
      pageId: string;
      applicationName: string;
      pageName: string;
      applicationNameLocalization?: LocalizedText;
      pageNameLocalization?: LocalizedText;
    }>;
  }>(
    ['execution-rule-cross-app-targets', applicationId, metadata.data?.formId],
    ({signal}) => get(
      `${applicationsUrl}/${encodeURIComponent(applicationId)}/forms/${encodeURIComponent(metadata.data!.formId)}/relation-targets`,
      {page: 0, size: 100},
      {signal, notifyOnError: false},
    ),
    {enabled: selected && !!metadata.data?.formId, retry: false},
  );
  const crossAppTargets: CrossAppTargetOption[] = (relationTargets.data?.records ?? [])
    .filter(item => item.pageId !== sourceId && item.target.formId !== metadata.data?.formId)
    .map(item => ({
      applicationId: item.target.applicationId,
      applicationName: item.applicationName,
      applicationNameLocalization: item.applicationNameLocalization,
      pageId: item.pageId,
      pageName: item.pageName,
      pageNameLocalization: item.pageNameLocalization,
      formId: item.target.formId,
    }));
  const binding: RuleBinding | undefined = metadata.data
    ? triggerScope === 'RECORD'
      ? {
        formVersion: metadata.data.formVersion,
        definitionId: RECORD_LIFECYCLE_DEFINITION_ID,
        definitionVersion: RECORD_LIFECYCLE_DEFINITION_VERSION,
      }
      : workflow
        ? {
          formVersion: metadata.data.formVersion,
          definitionId: workflow.definitionId,
          definitionVersion: workflow.definitionVersion,
        }
        : undefined
    : undefined;
  const workspace = useOwnedData<RuleWorkspace>(['execution-rule-workspace', url, binding],
    ({signal}) => get(url, binding, {signal, notifyOnError: false}),
    {enabled: selected && !!binding, retry: false, staleTime: 0, refetchOnMount: 'always', refetchOnWindowFocus: false});
  const editorKey = JSON.stringify([url, binding]);
  const operation = useOperationScope(editorKey);
  const busy = operation.busy;
  const error = metadata.error ?? workspace.error;
  return <ResourceDrawer open rootClassName="app-execution-rule-drawer" placement="right" defaultWidth={870} locked={busy} onClose={onClose}
    title={t('app.execution.title', '执行与自动化规则')}>
    <SForm hideSubmit disabled={busy} schema={{
      type: 'object',
      properties: {
        sourceId: choice(t('app.execution.sourcePage', '触发表单页面'), sources.map(page => ({
          value: page.id,
          label: resolveLocalizedText(page.nameLocalization, locale, undefined, 'TENANT', page.name).text,
        }))),
        ...(metadata.data && !metadata.error ? {
          triggerScope: choice(t('app.execution.triggerScope', '触发方式'), [
            {value: 'WORKFLOW', label: t('app.execution.scopeWorkflow', '审批流程触发')},
            {value: 'RECORD', label: t('app.execution.scopeRecord', '记录变更触发（无需审批）')},
          ]),
        } : {}),
      },
    }} formData={{sourceId, triggerScope}} onChange={({formData}, changed) => {
      if (!changed || busy) return;
      if (formData?.sourceId !== sourceId) {
        setSourceId(formData?.sourceId ?? '');
        setWorkflow(undefined);
      }
      if ((formData?.triggerScope === 'WORKFLOW' || formData?.triggerScope === 'RECORD')
        && formData.triggerScope !== triggerScope) {
        setTriggerScope(formData.triggerScope);
      }
    }}/>
    {metadata.data && !metadata.error && triggerScope === 'WORKFLOW' && <EntitySelect
      endpoint={pageUrl + '/definitions'} source={formWorkflowsSource}
      disabled={busy} value={workflow?.id} ariaLabel={t('app.execution.process', '绑定流程版本')}
      placeholder={t('app.execution.process', '选择已发布的流程版本')} onChange={(id, option) => {
        const data = option?.metadata;
        setWorkflow(id && typeof data?.definitionId === 'string' && typeof data.definitionVersion === 'number'
          ? {id, definitionId: data.definitionId, definitionVersion: data.definitionVersion} : undefined);
      }}/>}
    {(metadata.isFetching || workspace.isFetching) && <Spin/>}
    {error && <Alert showIcon type="error" title={resolveApiErrorMessage(error, t('app.execution.loadFailed', '规则加载失败'))}
      action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'retry', sort: 0, icon: 'ReloadOutlined',
        text: t('app.retry', '重试')}]} onButtonEvents={{retry: () => void (metadata.error ? metadata.refetch() : workspace.refetch())}}/>}/>}
    {binding && metadata.data && workspace.isFetchedAfterMount && workspace.data && !error && <RuleEditor
      key={editorKey} url={url} app={applicationId} pageUrl={pageUrl} binding={binding}
      source={metadata.data} targets={targets.filter(page => page.id !== sourceId && page.formId !== metadata.data?.formId)}
      crossAppTargets={crossAppTargets} initial={workspace.data} operation={operation}/>}
  </ResourceDrawer>;
}

function RuleEditor({url, app, pageUrl, binding, source, targets, crossAppTargets, initial, operation}: {
  url: string;
  app: string;
  pageUrl: string;
  binding: RuleBinding;
  source: RulePage;
  targets: ApplicationPage[];
  crossAppTargets: CrossAppTargetOption[];
  initial: RuleWorkspace;
  operation: ReturnType<typeof useOperationScope>;
}) {
  const {t, locale} = useI18n();
  const form = useRef<SFormHandle>(null);
  const recordMode = isRecordLifecycleBinding(binding);
  const [inputs, setInputs] = useState(() => ruleInputs(initial.draft));
  const [mode, setMode] = useState<'plan' | 'action'>(() =>
    !recordMode && initial.draft && !initial.draft.plan ? 'action' : 'plan');
  const [steps, setSteps] = useState<ExecutionStep[]>(initial.draft?.plan?.steps ?? []);
  const [revision, setRevision] = useState(initial.draftRevision);
  const [saved, setSaved] = useState(initial.draft);
  const [published, setPublished] = useState<RuleVersion | undefined>(initial.versions[0]);
  const [sampleSource, setSampleSource] = useState<'snapshot' | 'manual'>(recordMode ? 'manual' : 'snapshot');
  const [sample, setSample] = useState<ExecutionSample>({});
  const [submission, setSubmission] = useState<string>();
  const [preview, setPreview] = useState<RulePreview>();
  const [feedback, setFeedback] = useState('');
  const [error, setError] = useState('');
  const [condition, setCondition] = useState<QueryNode>(() => initial.draft?.condition
    ? ruleCondition(initial.draft.condition) : {op: 'and', children: []});
  const intent = useRef<'save' | 'preview'>('save');
  const effectiveTargetApp = inputs.targetApplicationId || app;
  const targetUrl = mode === 'action' && inputs.action === 'CREATE_RECEIPT' && inputs.targetPageId
    ? ruleUrl(effectiveTargetApp, inputs.targetPageId) : '';
  const target = useOwnedData<RulePage>(['execution-rule-metadata', targetUrl],
    ({signal}) => get(targetUrl + '/metadata', undefined, {signal, notifyOnError: false}),
    {enabled: operation.selected && !!targetUrl, retry: false});
  const pinned = saved?.receipt?.targetPageId === inputs.targetPageId
    && (saved?.receipt?.targetApplicationId ?? app) === effectiveTargetApp ? saved?.receipt : undefined;
  const changedTarget = mode === 'action' && !!pinned && !!target.data &&
    (target.data.formId !== pinned.targetFormId || target.data.formVersion !== pinned.targetFormVersion);
  const schema = executionRuleSchema({
    source, inputs, targets, target: target.error ? undefined : target.data,
    t, locale, currentAppId: app, crossAppTargets,
  });
  const canEditInputs = !operation.busy && operation.selected;
  const clearResult = () => {setError(''); setFeedback(''); setPreview(undefined);};
  const apply = async (kind: 'save' | 'preview' | 'publish', value?: RuleInputs, plan?: RuleSpec) => {
    const request = kind === 'preview' ? operation.beginRead() : operation.begin();
    if (!request) return;
    clearResult();
    const options = {signal: request.signal, notifyOnError: false};
    try {
      if (kind === 'publish') {
        const version = await post<RuleVersion>(url + '/publish', {binding, expectedRevision: revision}, options);
        if (operation.current(request.signal)) setPublished(version);
      } else if (value || plan) {
        let spec;
        try {
          spec = plan ?? buildRule(value!, value?.conditional && value.action !== 'NONE'
            ? compileExecutionCondition(condition, source.fields) : undefined, target.data, app);
        } catch {
          setError(t('app.execution.incomplete', '请补全字段映射或修正条件'));
          return;
        }
        if (kind === 'save') {
          const next = await put<number>(url, {binding, expectedRevision: revision, spec}, options);
          if (operation.current(request.signal)) {
            setRevision(next);
            setSaved(spec);
            setFeedback(t('app.execution.saved', '规则草稿已保存'));
          }
        } else {
          const result = await post<RulePreview>(url + '/preview', {
            binding,
            spec,
            ...(recordMode || sampleSource === 'manual' ? {sample} : {submissionId: submission}),
          }, options);
          if (operation.current(request.signal)) setPreview(result);
        }
      }
    } catch (cause) {
      if (operation.current(request.signal)) setError(resolveApiErrorMessage(cause, t('app.execution.failed', '规则操作失败')));
    } finally {operation.finish(request);}
  };
  const formReady = mode === 'plan' ? steps.length > 0 : !!inputs.action && source.actions.includes(inputs.action)
    && (inputs.action !== 'CREATE_RECEIPT' || !!target.data && !target.error);
  const submit = (kind: 'save' | 'preview') => {
    if (mode === 'plan') void apply(kind, undefined, {action: 'NONE', plan: {steps}});
    else {intent.current = kind; form.current?.submit();}
  };
  return <section className="app-execution-editor">
    {published && <p>{t('app.execution.published', '已发布版本 {version} · {time}', {
      version: published.version, time: formatDateTime(published.publishedAt, locale),
    })}</p>}
    {(error || target.error) && <Alert showIcon type="error" title={error
      || resolveApiErrorMessage(target.error, t('app.execution.targetFailed', '目标表单加载失败'))}/>}
    {changedTarget && <Alert showIcon type="warning" title={t('app.execution.targetChanged', '目标版本已变更，请重新确认映射并保存草稿')}/>}
    {feedback && <Alert showIcon type="success" title={feedback}/>}
    {!recordMode && <SForm hideSubmit disabled={!canEditInputs} formData={{mode}} schema={{
      type: 'object',
      properties: {
        mode: choice(t('app.execution.plan.mode', '执行方式'), [
          {value: 'plan', label: t('app.execution.plan.title', '执行计划')},
          {value: 'action', label: t('app.execution.plan.single', '单个动作')},
        ]),
      },
    }} onChange={({formData}, changed) => {
      if (changed && canEditInputs && (formData?.mode === 'plan' || formData?.mode === 'action')) {
        setMode(formData.mode); clearResult();
      }
    }}/>}
    {mode === 'plan' ? <ExecutionPlanEditor url={url} binding={binding} app={app}
      source={source} targets={targets} crossAppTargets={crossAppTargets} steps={steps} disabled={!canEditInputs}
      onChange={next => {setSteps(next); clearResult();}}/> : <>
      <SForm ref={form} experimental_defaultFormStateBehavior={executionFormDefaults} hideSubmit disabled={!canEditInputs} schema={schema} formData={inputs}
        onChange={({formData}, changed) => {if (changed && canEditInputs && formData) {setInputs(updateRuleInputs(inputs, formData as RuleInputs)); clearResult();}}}
        onSubmit={({formData}) => {if (formData) void apply(intent.current, formData as RuleInputs);}}/>
      {inputs.conditional && inputs.action !== 'NONE' &&
        <ExecutionCondition label={t('app.execution.condition', '执行条件')} fields={source.fields}
          disabled={!canEditInputs} value={condition} onChange={next => {setCondition(next); clearResult();}}/>}
    </>}
    {!recordMode && <SForm hideSubmit disabled={!canEditInputs} schema={{
      type: 'object',
      properties: {
        sampleSource: choice(t('app.execution.sampleSource', '试运行数据'), [
          {value: 'snapshot', label: t('app.execution.ownedSnapshot', '本人的提交快照')},
          {value: 'manual', label: t('app.execution.manualSample', '手动填写样例')},
        ]),
      },
    }} formData={{sampleSource}} onChange={({formData}, changed) => {
      const next = formData?.sampleSource;
      if (changed && canEditInputs && (next === 'snapshot' || next === 'manual')) {setSampleSource(next); clearResult();}
    }}/>}
    {recordMode || sampleSource === 'manual' ? <ExecutionSampleFields source={source} sample={sample} disabled={!canEditInputs}
      onChange={next => {setSample(next); clearResult();}}/> : <EntitySelect endpoint={pageUrl} source={submissions(binding)} disabled={operation.busy} value={submission}
      placeholder={t('app.execution.sample', '选择本人的提交快照进行试运行')}
      onChange={id => {setSubmission(id); clearResult();}}/>}
    <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
      {key: 'preview', sort: 0, icon: 'ExperimentOutlined',
        disabled: !formReady || (!recordMode && sampleSource === 'snapshot' && !submission) || operation.busy,
        text: t('app.execution.preview', '试运行')},
      {key: 'save', sort: 1, icon: 'SaveOutlined', disabled: !formReady || operation.busy, text: t('app.execution.saveDraft', '保存草稿')},
      {key: 'publish', sort: 2, icon: 'CheckOutlined', type: 'primary', disabled: revision < 1 || operation.busy || changedTarget,
        text: t('app.execution.publish', '发布已保存版本')},
    ]} onButtonEvents={{
      preview: () => submit('preview'),
      save: () => submit('save'),
      publish: () => void apply('publish'),
    }}/>
    {preview && Array.isArray(preview.input.steps) ? <ExecutionPlanPreview steps={preview.input.steps} source={source} t={t} locale={locale}/>
      : preview && <Alert showIcon type="info" title={preview.matched
      ? t('app.execution.matched', '条件命中，试运行输入') : t('app.execution.notMatched', '本次数据未命中执行条件')}
      description={preview.matched && <pre>{JSON.stringify(preview.input, null, 2)}</pre>}/>}
  </section>;
}
