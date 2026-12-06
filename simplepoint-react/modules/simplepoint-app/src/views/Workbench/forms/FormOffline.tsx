import {useRef, useState} from 'react';
import {Alert, Modal, Spin} from 'antd';
import TableActions from '@simplepoint/components/Table/Actions';
import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {applicationsUrl, type ApplicationPage} from '../model';

type OfflinePage = {pageId: string; formId: string; generation: number; unfinishedSubmissions: number; publicationPending: boolean};
type Intent = {formIds: string[]; pages: {pageId: string; formId: string; operationId: string; expectedGeneration: number}[]};

export default function FormOffline({applicationId, forms, pages, onClose, onAccepted}: {
  applicationId: string; forms: {id: string; name: string}[]; pages: ApplicationPage[];
  onClose: () => void; onAccepted: () => void;
}) {
  const {t} = useI18n();
  const endpoint = applicationsUrl + '/' + encodeURIComponent(applicationId) + '/resource-lifecycle';
  const operation = useOperationScope(endpoint);
  const formIds = forms.map(form => form.id).sort();
  const query = useOwnedData<OfflinePage[]>(['app-offline-plan', applicationId, formIds],
    ({signal}) => get(endpoint + '/offline-plan', {formIds}, {signal, notifyOnError: false}),
    {enabled: operation.selected, retry: false, refetchOnMount: 'always', refetchOnWindowFocus: false});
  const [error, setError] = useState('');
  const intent = useRef<Intent | undefined>(undefined);
  const pending = operation.busy || !!intent.current;
  usePageRetention(!pending, pending);
  const invalid = !query.data?.length || query.data.some(page => page.publicationPending || page.unfinishedSubmissions > 0);
  const close = () => {if (!operation.isBusy() && !intent.current) onClose();};
  const submit = async () => {
    if (!intent.current && (query.isFetching || query.error || invalid || !query.data)) return;
    const controller = operation.begin();
    if (!controller) return;
    const command = intent.current ?? {formIds, pages: query.data!.map(page => ({
      pageId: page.pageId, formId: page.formId, operationId: crypto.randomUUID(), expectedGeneration: page.generation,
    }))};
    intent.current = command;
    setError('');
    try {
      await post(endpoint + '/offline', command, {signal: controller.signal, notifyOnError: false});
      if (!operation.current(controller.signal)) return;
      intent.current = undefined;
      onAccepted();
    } catch (cause) {
      if (!operation.current(controller.signal)) return;
      setError(resolveApiErrorMessage(cause, t('app.resource.offlineFailed', '下线结果尚未确认，请刷新状态或重试原操作。')));
      if (isHttpError(cause) && cause.status >= 400 && cause.status < 500 && cause.status !== 408) {
        intent.current = undefined;
        void query.refetch();
      }
    } finally {
      operation.finish(controller);
    }
  };
  const labels = new Map(pages.map(page => [page.id, page.name]));
  return <Modal open={operation.selected} title={t('app.resource.offlineForms', '下线表单')} onCancel={close}
    closable={!pending} keyboard={!pending} mask={{closable: false}}
    footer={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[
      {key: 'cancel', sort: 0, text: t('app.resource.closeOffline', '取消'), disabled: pending},
      ...(query.error && !intent.current ? [{key: 'refresh', sort: 1, icon: 'ReloadOutlined',
        text: t('app.retry', '重试'), disabled: query.isFetching}] : []),
      {key: 'offline', sort: 2, type: 'primary', danger: true,
        text: intent.current ? t('app.resource.retry', '重试原下线') : t('app.resource.confirmOffline', '确认下线并收回授权'),
        disabled: operation.busy || (!intent.current && (invalid || query.isFetching || !!query.error))},
    ]} onButtonEvents={{cancel: close, refresh: () => void query.refetch(), offline: () => void submit()}}/>}>
    <div className="app-offline-plan">
      {query.isFetching && !query.data && <Spin/>}
      {query.error && <Alert type="error" showIcon title={resolveApiErrorMessage(query.error, t('app.resource.loadFailed', '资源状态读取失败'))}/>}
      {error && <Alert type="error" showIcon title={error}/>}
      {query.data && <>
        <p>{t('app.resource.offlineScope', '将下线 {forms} 张表单关联的 {pages} 个在线页面。', {forms: forms.length, pages: query.data.length})}</p>
        <ul className="app-offline-pages">
          {query.data.map(page => <li key={page.pageId}>
            {labels.get(page.pageId) ?? forms.find(form => form.id === page.formId)?.name}
            {page.unfinishedSubmissions > 0 && <div>{t('app.resource.blocked', '还有 {count} 项未完成提交或流程，处理完成后才能下线。', {count: page.unfinishedSubmissions})}</div>}
            {page.publicationPending && <div>{t('app.resource.pendingPublication', '请先完成或取消待发布操作。')}</div>}
          </li>)}
        </ul>
        <Alert type="info" showIcon title={t('app.resource.offlineEffect', '下线会关闭入口并收回相关授权，业务数据与历史保留。再次上线后需要重新授权。')}/>
      </>}
    </div>
  </Modal>;
}
