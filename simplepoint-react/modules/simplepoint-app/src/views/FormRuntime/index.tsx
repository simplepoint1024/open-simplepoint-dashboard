import {asyncComponent} from '@simplepoint/components/AsyncComponent';
import {useRegisterPageAiContext} from '@simplepoint/components/AiCopilot/pageContext';
import type {ApplicationFormRuntimeView} from '@simplepoint/components/FormRuntime/contracts';
import {runtimeDescriptorKey} from '@simplepoint/components/FormRuntime/recordTableModel';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, useData} from '@simplepoint/shared/api/methods';
import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {Alert, App, Skeleton} from 'antd';
import {useEffect, useState} from 'react';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageLocation} from '@simplepoint/shared/page/hooks';
import PageSection from '@simplepoint/shared/page/Section';
import RecordTable from '@simplepoint/components/FormRuntime/RecordTable';
import {readFormReferenceLocation} from '@simplepoint/components/FormRuntime/referenceLocation';

const ReferencePage = asyncComponent(() => import('@simplepoint/components/FormRuntime/ReferencePage'));

/** Local drafts and outstanding writes belong to exactly one route and authorization scope. */
export default function FormRuntime() {
  const location = usePageLocation();
  const scope = useQueryScope();
  return <RuntimeEntry key={JSON.stringify([scope, location])} location={location}/>;
}

function RuntimeEntry({location}: {location: string}) {
  const {t} = useI18n();
  const selection = readFormReferenceLocation(location);
  if (selection.state === 'invalid') return <Alert type="error" showIcon title={t('app.runtime.invalidRoute', '应用页面地址无效')}/>;
  if (selection.state === 'reference') return <ReferencePage reference={selection.reference}/>;
  return <RuntimePage location={location}/>;
}

function RuntimePage({location}: {location: string}) {
  const {t, ensure, locale} = useI18n();
  const [readAccessError, setReadAccessError] = useState<unknown>();
  const route = location.split(/[?#]/)[0].split('/').filter(Boolean);
  const validRoute = route.length === 4 && route[0] === 'app' && route[1] === 'runtime';
  const applicationId = validRoute ? route[2] : undefined;
  const pageId = validRoute ? route[3] : undefined;
  const queryPart = location.includes('?') ? location.slice(location.indexOf('?') + 1).split('#')[0] : '';
  const focusRecordId = queryPart ? new URLSearchParams(queryPart).get('recordId')?.trim() || undefined : undefined;
  const descriptor = useData<ApplicationFormRuntimeView>(
    ['app', 'runtime', applicationId, pageId],
    ({signal}) => get<ApplicationFormRuntimeView>(
      `/app/runtime/applications/${encodeURIComponent(applicationId!)}/pages/${encodeURIComponent(pageId!)}`,
      undefined, {signal, notifyOnError: false},
    ),
    {enabled: validRoute, retry: false, staleTime: 30_000},
  );
  useEffect(() => {void ensure(['app-workbench']);}, [ensure, locale]);
  const loadError = readAccessError ?? descriptor.error;
  const denied = !!readAccessError || isHttpError(descriptor.error) && [401, 403, 404].includes(descriptor.error.status);
  const retry = async () => {
    const result = await descriptor.refetch();
    if (!result.isError) setReadAccessError(undefined);
  };
  if (!validRoute) {
    return <Alert type="error" showIcon title={t('app.runtime.invalidRoute', '应用页面地址无效')}/>;
  }
  return <section style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      {descriptor.isPending && <Skeleton active paragraph={{rows: 6}}/>}
      {!!loadError && <Alert type="error" showIcon
        title={t('app.runtime.loadFailed', '应用页面加载失败')}
        description={resolveApiErrorMessage(loadError, t('app.runtime.loadFailed', '应用页面加载失败'))}
        action={<TableActions selectedKeys={[]} selectedRows={[]}
          buttons={[{key: 'retry', sort: 0, text: t('app.retry', '重试')}]}
          onButtonEvents={{retry: () => void retry()}}/>}/>}
      {descriptor.data && !denied && <RuntimeWorkspace descriptor={descriptor.data}
        focusRecordId={focusRecordId}
        available={!descriptor.isError} onReadAccessDenied={setReadAccessError}/>}
  </section>;
}

function RuntimeWorkspace({descriptor, focusRecordId, available, onReadAccessDenied}: {
  descriptor: ApplicationFormRuntimeView; focusRecordId?: string; available: boolean; onReadAccessDenied: (error: unknown) => void;
}) {
  const {t} = useI18n();
  const {modal} = App.useApp();
  const [pinned, setPinned] = useState(descriptor);
  const [locked, setLocked] = useState(false);
  const changed = runtimeDescriptorKey(pinned) !== runtimeDescriptorKey(descriptor);
  // Refreshes may discover a new publication, but must never discard an in-progress draft.
  const current = changed ? pinned : descriptor;
  useRegisterPageAiContext(
    {
      domain: 'APP',
      route: `/app/runtime/${current.applicationId}/${current.pageId}`,
      title: current.pageName || current.formName || 'APP 表单',
      applicationId: current.applicationId,
      pageId: current.pageId,
      formId: current.formId,
      entityId: focusRecordId ?? null,
      preferredAgentCode: 'app-copilot',
      suggestedPrompts: [
        '查询并汇总分析当前业务表单的记录数据',
        '查看当前表单的字段结构与填写规范',
        '帮我草拟一条新的业务单据并提交确认',
      ],
    },
    available,
  );
  return <>
    {changed && <Alert type="warning" showIcon title={t('app.runtime.versionChanged', '表单已更新，请加载新版本后继续')}
      action={<TableActions selectedKeys={[]} selectedRows={[]}
        buttons={[{key: 'reload', sort: 0, icon: 'ReloadOutlined', disabled: locked, text: t('app.runtime.reload', '加载新版本')}]}
        onButtonEvents={{reload: () => {
          modal.confirm({
            title: t('app.runtime.discardForReload', '加载新版本将丢弃当前未保存内容，是否继续？'),
            onOk: () => setPinned(descriptor),
          });
        }}}/>}/>}
    {focusRecordId && (
      <div style={{marginBottom: 8}}>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'backToList',
              sort: 0,
              icon: 'ArrowLeftOutlined',
              text: t('app.runtime.backToList', '返回完整列表'),
            },
          ]}
          onButtonEvents={{
            backToList: () => {
              window.location.hash = `#/app/runtime/${encodeURIComponent(current.applicationId)}/${encodeURIComponent(current.pageId)}`;
            },
          }}
        />
      </div>
    )}
    <div style={{flex: 1, minHeight: 0}}>
      <PageSection selected={available}>
        <RecordTable key={runtimeDescriptorKey(current)} descriptor={current} recordId={focusRecordId} available={!changed}
          onReadAccessDenied={onReadAccessDenied} onInteractionLockChange={setLocked}/>
      </PageSection>
    </div>
  </>;
}
