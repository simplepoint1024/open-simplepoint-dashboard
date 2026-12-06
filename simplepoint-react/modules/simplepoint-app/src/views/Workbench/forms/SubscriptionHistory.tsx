import {useState} from 'react';
import {Alert} from 'antd';
import DataTable from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, put} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';

type Grant = {id: string; clientId: string; formId: string; formVersion: number; revision: number; changedAt: string};
type History = {content: Grant[]; totalElements: number};

export default function SubscriptionHistory({url, operation}: {url: string; operation: ReturnType<typeof useOperationScope>}) {
  const {t, locale} = useI18n();
  const [{page, size}, setPage] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  const [error, setError] = useState('');
  const history = useOwnedData<History>(['app-event-subscription-history', url, page, size],
    ({signal}) => get(url, {page, size}, {signal, notifyOnError: false}), {enabled: operation.selected});
  const revoke = async (grant: Grant) => {
    const request = operation.begin();
    if (!request) return;
    setError('');
    try {
      await put(`${url}/${encodeURIComponent(grant.id)}/revocation?revision=${grant.revision}`, undefined,
        {signal: request.signal, notifyOnError: false});
      if (!operation.current(request.signal)) return;
      if (page > 0 && history.data?.content.length === 1) setPage({page: page - 1, size});
      else await history.refetch();
    } catch (cause) {
      if (operation.current(request.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.integration.saveFailed', '订阅授权操作失败')));
        await history.refetch();
      }
    } finally {
      operation.finish(request);
    }
  };
  return <>
    {(error || history.error) && <Alert type="error" showIcon title={error
      || resolveApiErrorMessage(history.error, t('app.integration.loadFailed', '外部订阅加载失败'))}
      action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'retry', sort: 0,
        icon: 'ReloadOutlined', text: t('app.retry', '重试')}]} onButtonEvents={{retry: () => {
        setError(''); void history.refetch();
      }}}/>}/>}
    <div style={{height: 360, minWidth: 0}}>
      <DataTable<Grant> rowKey="id" storageKey="app.form.subscription.history" defaultOrder="provided"
        loading={history.isFetching} settings={false} cards={false} selectable={false} scroll={{x: 690}}
        dataSource={history.data?.content ?? []}
        pagination={{current: page + 1, pageSize: size, total: history.data?.totalElements ?? 0, disabled: operation.busy}}
        onChange={next => setPage({page: (next.current ?? 1) - 1, size: next.pageSize ?? DEFAULT_TABLE_PAGE_SIZE})}
        columns={[
          {key: 'clientId', dataIndex: 'clientId', title: t('app.integration.client', '外部服务'), width: 165},
          {key: 'version', title: t('app.release.formVersion', '表单版本'), width: 160,
            render: (_, item) => `${item.formId} · v${item.formVersion}`},
          {key: 'changedAt', title: t('app.integration.changedAt', '授权更新时间'), width: 175,
            render: (_, item) => formatDateTime(item.changedAt, locale)},
          {key: 'actions', title: t('app.application.actions', '操作'), width: 125,
            render: (_, item) => <TableActions appearance="row" selectedKeys={[item.id]} selectedRows={[item]}
              buttons={[{key: 'revoke', sort: 0, danger: true, disabled: operation.busy || history.isFetching || !!history.error,
                icon: 'StopOutlined', text: t('app.integration.revoke', '撤销授权')}]}
              onButtonEvents={{revoke: () => void revoke(item)}}/>},
        ]}/>
    </div>
  </>;
}
