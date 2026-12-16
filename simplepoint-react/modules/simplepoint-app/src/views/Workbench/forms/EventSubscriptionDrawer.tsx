import {useRef, useState} from 'react';
import {Alert, Spin} from 'antd';
import type {RJSFSchema} from '@rjsf/utils';
import type {ApplicationFormRuntimeView, FormCondition} from '@simplepoint/components/FormRuntime/contracts';
import {ruleCondition} from '@simplepoint/components/FormDesigner/ruleModel';
import type {QueryNode} from '@simplepoint/components/Table/query';
import SubscriptionHistory from './SubscriptionHistory';
import EntitySelect from '@simplepoint/components/EntitySelect';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, put} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {hasOwn} from '@simplepoint/shared/utils/hasOwn.ts';
import {applicationsUrl, type ApplicationPage} from '../model';
import ExecutionCondition, {compileExecutionCondition} from './ExecutionCondition';
import {choice, formWorkflowsSource, type RuleField, type RuleFieldCatalog} from './executionRuleModel';

type Selection = {events: string[]; fields: string[]; details: Record<string, string[]>; mode: 'REFERENCE' | 'INLINE'};
type Action = 'CREATE_DRAFT' | 'SUBMIT';
type Invocation = {action: Action; fields: Record<string, string>;
  details: Record<string, {detailId: string; fields: Record<string, string>}>; definitionId?: string; definitionVersion?: number};
type Inbound = {invocation?: Invocation; acceptsResults: boolean};
type Subscription = {revision: number; allowed?: Selection; selected?: Selection; inbound?: Inbound};
type Management = {clientId: string; grant?: Subscription; recordScope?: FormCondition; queued: number; confirmed: number;
  suppressed: number; lastConfirmation?: string; supportsInbound?: boolean};
type InvocationProgress = {pending: number; accepted: number; rejected: number; attention: number; lastReceived?: string};
type Runtime = Pick<ApplicationFormRuntimeView, 'formId' | 'formVersion'>;
type ManagementPage = {runtime: Runtime; fields: RuleFieldCatalog; services: Management[]; inbound: Record<string, InvocationProgress>};
type Values = Selection & {restricted?: boolean; outbound: boolean; action?: Action | 'NONE'; acceptsResults?: boolean;
  inputFields?: Record<string, string>; inputDetails?: Record<string, {alias?: string; fields?: Record<string, string>}>};

const invert = (mapping?: Record<string, string>) =>
  Object.fromEntries(Object.entries(mapping ?? {}).map(([alias, field]) => [field, alias]));

const many = (title: string, options: {value: string; label: string}[]): RJSFSchema =>
  ({type: 'array', title, uniqueItems: true, maxItems: 32, items: choice('', options)});
const kinds = ['SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN'];

export default function EventSubscriptionDrawer({applicationId, pages, onClose}: {
  applicationId: string; pages: ApplicationPage[]; onClose: () => void;
}) {
  const {t, locale} = useI18n(), selected = usePageSelected();
  const [pageId, setPageId] = useState(pages.length === 1 ? pages[0].id : '');
  const [clientId, setClientId] = useState('');
  const [history, setHistory] = useState(false);
  const root = pageId ? `${applicationsUrl}/${encodeURIComponent(applicationId)}/pages/${encodeURIComponent(pageId)}` : '';
  const url = root + '/event-subscriptions';
  const management = useOwnedData<ManagementPage>(['app-event-subscriptions', url],
    ({signal}) => get(url, undefined, {signal, notifyOnError: false}), {enabled: selected && !!pageId && !history, retry: false});
  const runtime = management.data?.runtime;
  const owner = JSON.stringify([url, history, clientId, !history && runtime?.formId, !history && runtime?.formVersion]);
  const operation = useOperationScope(owner);
  const services = management.data?.services;
  const row = services?.find(item => item.clientId === clientId);
  const error = management.error;
  return <ResourceDrawer open rootClassName="app-event-subscription-drawer" placement="right" defaultWidth={870} locked={operation.busy} onClose={onClose}
    title={t('app.integration.title', '外部服务订阅')}>
    <SForm hideSubmit disabled={operation.busy} schema={{type: 'object', properties: {
      pageId: choice(t('app.execution.sourcePage', '触发表单页面'), pages.map(page => ({value: page.id,
        label: resolveLocalizedText(page.nameLocalization, locale, undefined, 'TENANT', page.name).text}))),
      ...(pageId ? {history: {type: 'boolean', title: t('app.integration.history', '管理历史版本授权')}} : {}),
      ...(history || !services?.length ? {} : {clientId: choice(t('app.integration.client', '外部服务'),
        services.map(item => ({value: item.clientId, label: item.clientId})))}),
    }}} formData={{pageId, clientId, history}} onChange={({formData}, changed) => {
      if (!changed || operation.isBusy() || !formData) return;
      if (formData.pageId !== pageId) {setPageId(formData.pageId ?? ''); setClientId('');}
      else if (!!formData.history !== history) setHistory(!!formData.history);
      else setClientId(formData.clientId ?? '');
    }}/>
    {!history && management.isFetching && <Spin/>}
    {!history && error && <Alert showIcon type="error" title={resolveApiErrorMessage(error, t('app.integration.loadFailed', '外部订阅加载失败'))}
      action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'retry', icon: 'ReloadOutlined', sort: 0,
        text: t('app.retry', '重试')}]} onButtonEvents={{retry: () => void management.refetch()}}/>}/>}
    {!history && services?.length === 0 && <Alert type="info" showIcon title={t('app.integration.noClients', '此租户尚未登记外部服务')}/>}
    {history && pageId && <SubscriptionHistory key={url} url={url + '/history'} operation={operation}/>}
    {!history && row && management.data && runtime && !error && <GrantEditor key={owner} runtime={runtime} row={row} page={management.data.fields} url={url}
      inboundProgress={management.data.inbound[row.clientId]}
      definitionsUrl={`/app/runtime/applications/${encodeURIComponent(applicationId)}`
        + `/pages/${encodeURIComponent(pageId)}/submissions/definitions`}
      onChanged={() => void management.refetch()} operation={operation}/>}
  </ResourceDrawer>;
}

function GrantEditor({row, page, url, definitionsUrl, onChanged, operation, runtime, inboundProgress}: {
  row: Management; page: RuleFieldCatalog; url: string; definitionsUrl: string; onChanged: () => void;
  operation: ReturnType<typeof useOperationScope>; runtime: Runtime; inboundProgress?: InvocationProgress;
}) {
  const {t, locale} = useI18n();
  const editor = useRef<SFormHandle>(null);
  const [revision, setRevision] = useState(row.grant?.revision ?? 0);
  const invocation = row.grant?.inbound?.invocation;
  const [granted, setGranted] = useState(!!(row.grant?.allowed || row.grant?.inbound));
  const [draft, setDraft] = useState<Values>(() => ({
    ...(row.grant?.allowed ?? {events: [], fields: [], details: {}, mode: 'REFERENCE'}),
    outbound: !!row.grant?.allowed || !row.grant?.inbound,
    restricted: !!row.recordScope, action: invocation?.action ?? 'NONE',
    acceptsResults: !!row.grant?.inbound?.acceptsResults,
    inputFields: invert(invocation?.fields),
    inputDetails: Object.fromEntries(Object.entries(invocation?.details ?? {}).map(([alias, item]) =>
      [item.detailId, {alias, fields: invert(item.fields)}])),
  }));
  const [definition, setDefinition] = useState(() => invocation?.definitionId && invocation.definitionVersion
    ? {id: invocation.definitionId, version: invocation.definitionVersion} : undefined);
  const [scope, setScope] = useState<QueryNode>(() => row.recordScope
    ? ruleCondition(row.recordScope) : {op: 'and', children: []});
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const labels = (fields: RuleField[]) => fields.map(field => {
    const label = resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
    return {value: field.id, label: field.masked ? t('app.integration.maskedField', '{label}（脱敏）', {label}) : label};
  });
  const conditionFields = page.fields.filter(field => !field.masked);
  const kindLabel = (event: string) => t(`app.integration.event.${event}`);
  const alias = (title: string): RJSFSchema => ({type: 'string', title, pattern: '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}$'});
  const inputAliases = (fields: RuleField[]) => Object.fromEntries(labels(fields.filter(field => field.writable))
    .map(field => [field.value, alias(field.label)]));
  const schema: RJSFSchema = {type: 'object', required: draft.outbound ? ['mode', 'events'] : [], properties: {
    ...(row.supportsInbound ? {outbound: {type: 'boolean', title: t('app.integration.outbound', '允许订阅表单事件')},
      action: choice(t('app.integration.inbound', '允许执行的表单动作'), [
        {value: 'NONE', label: t('app.integration.noInvocation', '关闭入站动作')},
        ...(page.canCreate ? [{value: 'CREATE_DRAFT', label: t('app.integration.createDraft', '创建草稿')}] : []),
        ...(page.canCreate && page.canStartProcess ? [{value: 'SUBMIT', label: t('app.integration.submit', '提交并发起流程')}] : []),
      ]),
      ...(draft.outbound && draft.events?.includes('APPROVED') ? {acceptsResults: {type: 'boolean',
        title: t('app.integration.acceptsResults', '允许接收审批后的请求并回传结果')}} : {}),
    } : {}),
    ...(draft.outbound ? {
    events: {...many(t('app.integration.events', '允许的表单事件'), kinds.map(event => ({value: event, label: kindLabel(event)}))), minItems: 1},
    fields: many(t('app.integration.fields', '允许读取的主表字段'), labels(page.fields)),
    details: {type: 'object', title: t('app.integration.details', '允许读取的明细字段'),
      properties: Object.fromEntries(page.details.map(detail => [detail.id, many(
        resolveLocalizedText(detail.labelLocalization, locale, undefined, 'TENANT', detail.label).text, labels(detail.fields))]))},
    mode: choice(t('app.integration.mode', '允许的消息内容'), [
      {value: 'REFERENCE', label: t('app.integration.reference', '仅快照引用')},
      {value: 'INLINE', label: t('app.integration.inline', '可附带授权数据，超限改用引用')},
    ]),
    } : {}),
    ...(draft.action && draft.action !== 'NONE' ? {
      inputFields: {type: 'object', title: t('app.integration.inputFields', '可写主表字段的消息键'),
        properties: inputAliases(page.fields)},
      inputDetails: {type: 'object', title: t('app.integration.inputDetails', '可写明细的消息键'),
        properties: Object.fromEntries(page.details.map(detail => [detail.id, {type: 'object',
          title: resolveLocalizedText(detail.labelLocalization, locale, undefined, 'TENANT', detail.label).text,
          properties: {alias: alias(t('app.integration.detailAlias', '明细消息键')),
            fields: {type: 'object', properties: inputAliases(detail.fields)}}}]))},
    } : {}),
    restricted: {type: 'boolean', title: t('app.integration.restricted', '限制可交互的记录范围')},
  }};
  const save = async (value?: Values) => {
    const request = operation.begin();
    if (!request) return;
    setError(''); setNotice('');
    try {
      let recordScope: FormCondition | undefined;
      if (value?.restricted) {
        try {recordScope = compileExecutionCondition(scope, conditionFields);}
        catch {setError(t('app.execution.incomplete', '请修正条件')); return;}
      }
      const allowed = value?.outbound ? {events: value.events, fields: value.fields ?? [], mode: value.mode,
        details: Object.fromEntries(Object.entries(value.details ?? {}).filter(([, fields]) => fields.length))} : null;
      let received: Invocation | undefined;
      if (value?.action && value.action !== 'NONE') {
        try {
          if (value.action === 'SUBMIT' && !definition) throw new Error();
          const fields = inputMap(value.inputFields);
          const details = new Map<string, {detailId: string; fields: Record<string, string>}>();
          for (const [detailId, item] of Object.entries(value.inputDetails ?? {})) {
            const detailFields = inputMap(item.fields);
            if (!item.alias && !Object.keys(detailFields).length) continue;
            if (!item.alias || !Object.keys(detailFields).length || hasOwn(fields, item.alias)
              || details.has(item.alias)) throw new Error();
            details.set(item.alias, {detailId, fields: detailFields});
          }
          if (!Object.keys(fields).length && !details.size) throw new Error();
          received = {action: value.action, fields, details: Object.fromEntries(details), ...(value.action === 'SUBMIT' && definition
            ? {definitionId: definition.id, definitionVersion: definition.version} : {})};
        } catch {
          setError(t('app.integration.invalidInput', '请补全可写字段和流程版本，并使用唯一消息键'));
          return;
        }
      }
      const acceptsResults = !!(value?.acceptsResults && allowed?.events.includes('APPROVED'));
      const inbound = received || acceptsResults ? {invocation: received, acceptsResults} : null;
      if (value && !allowed && !inbound) {
        setError(t('app.integration.emptyGrant', '请选择至少一项授权'));
        return;
      }
      const result = await put<Subscription>(url, {clientId: row.clientId, expectedRevision: revision, runtime, allowed, recordScope, inbound},
        {signal: request.signal, notifyOnError: false});
      if (!operation.current(request.signal)) return;
      setRevision(result.revision); setGranted(!!(result.allowed || result.inbound));
      setNotice(value ? t('app.integration.granted', '授权已登记') : t('app.integration.revoked', '授权已撤销'));
      onChanged();
    } catch (cause) {
      if (operation.current(request.signal)) setError(resolveApiErrorMessage(cause, t('app.integration.saveFailed', '订阅授权操作失败')));
    } finally {operation.finish(request);}
  };
  return <section className="app-execution-editor">
    <p>{t('app.integration.progress', '待投递 {queued} · 已确认 {confirmed} · 已停止 {suppressed}', {
      queued: row.queued, confirmed: row.confirmed, suppressed: row.suppressed,
    })}</p>
    {row.lastConfirmation && <p>{t('app.integration.lastConfirmation', '最近确认 {time}', {
      time: formatDateTime(row.lastConfirmation, locale),
    })}</p>}
    {inboundProgress && <p>{t('app.integration.inboundProgress',
      '入站待处理 {pending} · 已受理 {accepted} · 已拒绝 {rejected} · 待核对 {attention}', inboundProgress)}</p>}
    {inboundProgress?.lastReceived && <p>{t('app.integration.lastReceived', '最近收到 {time}', {
      time: formatDateTime(inboundProgress.lastReceived, locale),
    })}</p>}
    {row.grant?.selected && <p>{t('app.integration.activeSelection', '服务已订阅 {events}', {
      events: row.grant.selected.events.map(kindLabel).join('、'),
    })}</p>}
    {notice && <Alert showIcon type="success" title={notice}/>}
    {error && <Alert showIcon type="error" title={error}/>}
    <SForm ref={editor} hideSubmit disabled={operation.busy} schema={schema} formData={draft}
      onChange={({formData}, changed) => {if (changed && !operation.isBusy() && formData) setDraft(formData as Values);}}
      onSubmit={({formData}) => {if (formData) void save(formData as Values);}}/>
    {draft.action === 'SUBMIT' && <EntitySelect endpoint={definitionsUrl} source={formWorkflowsSource}
      disabled={operation.busy} value={definition && `${definition.id}:${definition.version}`}
      ariaLabel={t('app.execution.process', '绑定流程版本')}
      placeholder={t('app.execution.process', '选择已发布的流程版本')}
      onChange={(id, option) => {
        const data = option?.metadata;
        setDefinition(id && typeof data?.definitionId === 'string' && typeof data.definitionVersion === 'number'
          ? {id: data.definitionId, version: data.definitionVersion} : undefined);
      }}/>}
    {draft.restricted && <ExecutionCondition label={t('app.integration.scope', '记录范围条件')} fields={conditionFields}
      value={scope} disabled={operation.busy} onChange={setScope}/>}
    <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
      {key: 'grant', sort: 0, icon: 'SafetyOutlined', type: 'primary', disabled: operation.busy,
        text: t('app.integration.grant', '保存授权')},
      {key: 'revoke', sort: 1, icon: 'StopOutlined', danger: true, disabled: operation.busy || !granted,
        text: t('app.integration.revoke', '撤销授权')},
    ]} onButtonEvents={{grant: () => editor.current?.submit(), revoke: () => void save()}}/>
  </section>;
}

function inputMap(values?: Record<string, string>) {
  const pairs = Object.entries(values ?? {}).filter(([, alias]) => !!alias);
  if (new Set(pairs.map(([, alias]) => alias)).size !== pairs.length) throw new Error();
  return Object.fromEntries(pairs.map(([field, alias]) => [alias, field]));
}
