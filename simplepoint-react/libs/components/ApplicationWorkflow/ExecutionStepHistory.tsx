import {useState} from 'react';
import {Alert, Modal} from 'antd';
import DataTable from '../DataTable';
import StatusTag, {type StatusTone} from '../StatusTag';
import TableActions from '../Table/Actions';
import {get, post} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {formatDateTime, formatTemporal} from '@simplepoint/shared/format/temporal';
import {usePageSelected} from '@simplepoint/shared/page/hooks';

type Step = {id: string; label: string; state: string; reason?: string; triggeredAt: string;
  completedAt?: string; retry: boolean; hasChanges: boolean};
type Page = {content: Step[]; totalElements: number};
type Change = {target: {fieldId: string; detailId?: string}; rowId?: string; field: string; type: string;
  fieldLocalization?: LocalizedText; before: unknown; after: unknown};
const tones: Record<string, StatusTone> = {PENDING: 'neutral', WAITING: 'neutral', QUEUED: 'processing', PROCESSING: 'processing',
  WAITING_RESULT: 'processing', SUCCEEDED: 'success', REJECTED: 'error', ATTENTION: 'warning',
  ON_HOLD: 'warning', SKIPPED: 'neutral', CANCELLED: 'neutral'};

export default function ExecutionStepHistory({endpoint, retryEndpoint, onClose}: {
  endpoint: string; retryEndpoint: string; onClose: () => void;
}) {
  const {t, locale} = useI18n(), selected = usePageSelected(), operation = useOperationScope(endpoint);
  const [location, setLocation] = useState({page: 0, size: 50});
  const [changeId, setChangeId] = useState<string>();
  const [error, setError] = useState('');
  const list = useOwnedData<Page>(['app-execution-steps', endpoint, location],
    ({signal}) => get(endpoint, location, {signal, notifyOnError: false}), {enabled: selected, retry: false});
  const changes = useOwnedData<Change[]>(['app-execution-step-changes', endpoint, changeId],
    ({signal}) => get(endpoint + '/' + encodeURIComponent(changeId ?? '') + '/changes', undefined,
      {signal, notifyOnError: false}), {enabled: selected && !!changeId, retry: false});
  const labels: Record<string, string> = {
    PENDING: t('app.execution.plan.state.pending', '待执行'), WAITING: t('app.execution.plan.state.waiting', '等待生效'),
    QUEUED: t('app.execution.plan.state.queued', '已登记派发'), PROCESSING: t('app.execution.plan.state.processing', '执行中'),
    WAITING_RESULT: t('app.execution.plan.state.waitingResult', '等待业务回执'),
    SUCCEEDED: t('app.execution.plan.state.succeeded', '执行成功'), REJECTED: t('app.execution.plan.state.rejected', '业务拒绝'),
    ATTENTION: t('app.execution.plan.state.attention', '待核对'), ON_HOLD: t('app.execution.plan.state.onHold', '已挂起'),
    SKIPPED: t('app.execution.plan.state.skipped', '已跳过'), CANCELLED: t('app.execution.plan.state.cancelled', '已取消'),
  };
  const display = (value: unknown, type: string) => {
    if (value == null) return '—';
    if (type === 'DATE' || type === 'DATETIME' || type === 'TIME') return formatTemporal(value,
      {locale, kind: type === 'DATE' ? 'date' : type === 'TIME' ? 'time' : 'datetime'});
    return typeof value === 'object' ? JSON.stringify(value) : String(value);
  };
  async function retry(row: Step) {
    if (!row.retry) return;
    const request = operation.begin();
    if (!request) return;
    setError('');
    try {
      await post(retryEndpoint + '/' + encodeURIComponent(row.id) + '/retry', {},
        {signal: request.signal, notifyOnError: false});
      if (operation.current(request.signal)) await list.refetch();
    } catch (failure) {
      if (operation.current(request.signal)) setError(resolveApiErrorMessage(failure, t('app.submission.failed', '提交未完成')));
    } finally {
      operation.finish(request);
    }
  }
  return <>
    <Modal open={selected} width="min(1150px, 96vw)" destroyOnHidden footer={null}
      title={t('app.submission.executionSteps', '执行步骤')}
      closable={!operation.busy} mask={{closable: !operation.busy}}
      onCancel={() => {if (!operation.isBusy()) onClose();}}>
      {(error || list.error) && <Alert showIcon type="error" title={error
        || resolveApiErrorMessage(list.error, t('app.submission.failed', '提交未完成'))}/>}
      <div style={{height: 'min(520px, 62dvh)', minWidth: 0}}>
        <DataTable rowKey="id" storageKey="app.submission.executionSteps" cards={false}
          settings={false} selectable={false} defaultOrder="provided"
          scroll={{x: 920}} loading={list.isFetching} dataSource={list.data?.content ?? []}
          refresh={() => list.refetch()} pagination={{current: location.page + 1, pageSize: location.size,
            total: list.data?.totalElements ?? 0, pageSizeOptions: [50, 100, 200, 500], showSizeChanger: true,
            onChange: (page, size) => setLocation({page: size === location.size ? page - 1 : 0, size})}}
          columns={[
            {key: 'label', title: t('app.execution.plan.step', '步骤'), width: 195, dataIndex: 'label'},
            {key: 'state', title: t('app.execution.plan.state', '执行状态'), width: 130,
              render: (_, row) => <StatusTag label={labels[row.state] ?? row.state} tone={tones[row.state] ?? 'neutral'}/>},
            {key: 'reason', title: t('app.execution.plan.reason', '失败原因'), width: 165, dataIndex: 'reason'},
            {key: 'triggeredAt', title: t('app.execution.plan.triggeredAt', '触发时间'), width: 175,
              render: (_, row) => formatDateTime(row.triggeredAt, locale)},
            {key: 'completedAt', title: t('app.execution.plan.completedAt', '业务完成时间'), width: 175,
              render: (_, row) => row.completedAt ? formatDateTime(row.completedAt, locale) : '—'},
            {key: 'actions', title: t('app.designer.actions', '操作'), width: 170,
              render: (_, row) => <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
                ...(row.hasChanges ? [{key: 'details', sort: 0, icon: 'FileSearchOutlined', disabled: operation.busy,
                  text: t('app.execution.plan.changes', '字段变更')}] : []),
                ...(row.retry ? [{key: 'retry', sort: 1, icon: 'ReloadOutlined', disabled: operation.busy,
                  text: t('app.retry', '重试')}] : []),
              ]} onButtonEvents={{details: () => setChangeId(row.id), retry: () => void retry(row)}}/>},
          ]}/>
      </div>
    </Modal>
    <Modal open={selected && !!changeId} width="min(900px, 96vw)" destroyOnHidden footer={null}
      title={t('app.execution.plan.changes', '字段变更')} onCancel={() => setChangeId(undefined)}>
      {changes.error && <Alert showIcon type="error" title={resolveApiErrorMessage(changes.error,
        t('app.submission.failed', '提交未完成'))}/>}
      <div style={{height: 'min(360px, 55dvh)', minWidth: 0}}>
        <DataTable rowKey="key" storageKey="app.submission.executionChanges" cards={false}
          settings={false} selectable={false} defaultOrder="provided"
          scroll={{x: 670}} loading={changes.isFetching} pagination={false}
          dataSource={(changes.data ?? []).map(change => ({...change,
            key: JSON.stringify([change.target.detailId, change.target.fieldId, change.rowId])}))}
          columns={[
            {key: 'field', title: t('app.execution.plan.targetField', '原单目标字段'), width: 170,
              render: (_, change) => resolveLocalizedText(change.fieldLocalization, locale, undefined, 'TENANT', change.field).text},
            {key: 'row', title: t('app.runtime.detailIdentifier', '明细行编号'), width: 230,
              render: (_, change) => change.rowId && <code>{change.rowId}</code>},
            {key: 'before', title: t('app.execution.plan.before', '原值'), width: 135,
              render: (_, change) => display(change.before, change.type)},
            {key: 'after', title: t('app.execution.plan.after', '写入值'), width: 135,
              render: (_, change) => display(change.after, change.type)},
          ]}/>
      </div>
    </Modal>
  </>;
}
