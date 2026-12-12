import {useMemo} from 'react';
import {Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import {
  pageTotal,
  type ExecutionStatus,
  type ScheduledJobExecutionView,
  type ScheduledJobView,
} from '../../api/scheduler';
import {execStatusPresentation} from './jobModel';

interface Props {
  job: ScheduledJobView | null;
  page: number;
  pageSize: number;
  loading: boolean;
  data?: {content?: ScheduledJobExecutionView[]; totalElements?: number; page?: {totalElements?: number}};
  onClose: () => void;
  onRefresh: () => void;
  onPageChange: (nextPage: number, nextSize: number) => void;
}

export default function JobExecutionsDrawer({
  job,
  page,
  pageSize,
  loading,
  data,
  onClose,
  onRefresh,
  onPageChange,
}: Props) {
  const {t, locale} = useI18n();

  const executionColumns: ColumnsType<ScheduledJobExecutionView> = useMemo(() => [
    {
      key: 'status',
      dataIndex: 'status',
      title: t('scheduler.field.status', '状态'),
      width: 100,
      render: (v: ExecutionStatus) => <StatusTag {...execStatusPresentation(t, v)}/>,
    },
    {
      key: 'triggerType',
      dataIndex: 'triggerType',
      title: t('scheduler.exec.triggerType', '触发方式'),
      width: 105,
      render: (v: string) => v === 'MANUAL'
        ? t('scheduler.exec.trigger.MANUAL', '手动触发')
        : t('scheduler.exec.trigger.SCHEDULED', '定时触发'),
    },
    {
      key: 'startedAt',
      dataIndex: 'startedAt',
      title: t('scheduler.exec.startedAt', '开始时间'),
      width: 175,
      render: (v?: string | null) => (v ? formatDateTime(v, locale) : '—'),
    },
    {
      key: 'durationMs',
      dataIndex: 'durationMs',
      title: t('scheduler.exec.durationMs', '耗时(ms)'),
      width: 95,
      render: (v?: number | null) => (v == null ? '—' : String(v)),
    },
    {
      key: 'attempt',
      dataIndex: 'attempt',
      title: t('scheduler.exec.attempt', '尝试次数'),
      width: 90,
    },
    {
      key: 'resultSummary',
      dataIndex: 'resultSummary',
      title: t('scheduler.exec.summary', '执行摘要'),
      width: 240,
      render: (v?: string | null, row?: ScheduledJobExecutionView) =>
        row?.errorMessage
          ? <Typography.Text type="danger">{row.errorMessage}</Typography.Text>
          : <Typography.Text>{v || '—'}</Typography.Text>,
    },
    {
      key: 'executorNode',
      dataIndex: 'executorNode',
      title: t('scheduler.exec.node', '执行节点'),
      width: 160,
      render: (v?: string | null) => v || '—',
    },
  ], [locale, t]);

  return (
    <ResourceDrawer
      open={Boolean(job)}
      placement="right"
      defaultWidth={960}
      title={job
        ? `${t('scheduler.exec.title', '任务执行历史')} — ${job.name}`
        : t('scheduler.exec.title', '任务执行历史')}
      onClose={onClose}
    >
      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
        <DataTable<ScheduledJobExecutionView>
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          storageKey="scheduler.job.executions"
          loading={loading}
          dataSource={data?.content ?? []}
          columns={executionColumns}
          scroll={{x: 960}}
          refresh={onRefresh}
          pagination={{
            current: page + 1,
            pageSize,
            total: pageTotal(data),
            onChange: onPageChange,
          }}
        />
      </div>
    </ResourceDrawer>
  );
}
