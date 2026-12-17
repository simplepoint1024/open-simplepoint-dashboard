import {useEffect, useMemo, useState} from 'react';
import {Alert, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {useData} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import DataTable, {type TableQueryState} from '@simplepoint/components/DataTable';
import {transportFilters} from '@simplepoint/components/Table/query';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {
  pageTotal,
  schedulerApi,
  type ExecutionStatus,
  type ScheduledJobExecutionView,
  type ScheduledJobView,
} from '../../api/scheduler';
import {enrichExecutionQuerySchema, execStatusPresentation} from './jobModel';

interface Props {
  job: ScheduledJobView | null;
  refreshToken: number;
  onClose: () => void;
}

export default function JobExecutionsDrawer({
  job,
  refreshToken,
  onClose,
}: Props) {
  const {t, locale} = useI18n();
  const selected = usePageSelected();
  const scopeKey = useQueryScope();
  const isOpen = Boolean(job?.id) && selected;

  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [tableQuery, setTableQuery] = useState<TableQueryState>({filters: {}});

  const jobId = job?.id;
  useEffect(() => {
    setPage(0);
    setTableQuery({filters: {}});
  }, [jobId]);

  const schemaQuery = useSchema('/scheduler/jobs/executions', {
    enabled: isOpen,
    retry: false,
    staleTime: 30_000,
  });
  const querySchema = useMemo(
    () => enrichExecutionQuerySchema(schemaQuery.data?.schema, t),
    [schemaQuery.data?.schema, t],
  );

  const execParams = useMemo(() => ({
    ...transportFilters(tableQuery.filters),
    page,
    size: pageSize,
    ...(tableQuery.sort ? {sort: tableQuery.sort} : {}),
  }), [page, pageSize, tableQuery]);

  const execQuery = useData(
    ['scheduler', 'executions', jobId, refreshToken, execParams],
    ({signal}) => schedulerApi.executions(jobId!, execParams, signal),
    {enabled: isOpen && Boolean(querySchema) && Boolean(jobId), retry: false},
  );

  const totalPages = execQuery.data?.page?.totalPages;
  useEffect(() => {
    if (!execQuery.error && totalPages != null && page > 0 && page >= totalPages) {
      setPage(Math.max(0, totalPages - 1));
    }
  }, [execQuery.error, page, totalPages]);

  const execError = schemaQuery.error ?? execQuery.error;
  const loading = schemaQuery.isLoading || execQuery.isLoading || execQuery.isFetching;

  const executionColumns: ColumnsType<ScheduledJobExecutionView> = useMemo(() => [
    {
      key: 'status',
      dataIndex: 'status',
      title: t('scheduler.field.status', '状态'),
      width: 110,
      render: (v: ExecutionStatus) => <StatusTag {...execStatusPresentation(t, v)}/>,
    },
    {
      key: 'triggerType',
      dataIndex: 'triggerType',
      title: t('scheduler.exec.triggerType', '触发方式'),
      width: 115,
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
      width: 105,
      render: (v?: number | null) => (v == null ? '—' : String(v)),
    },
    {
      key: 'attempt',
      dataIndex: 'attempt',
      title: t('scheduler.exec.attempt', '尝试次数'),
      width: 100,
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

  const handleRefresh = () => {
    if (schemaQuery.error) {
      void schemaQuery.refetch();
    } else {
      void execQuery.refetch();
    }
  };

  return (
    <ResourceDrawer
      open={isOpen}
      placement="right"
      defaultWidth={960}
      title={job
        ? `${t('scheduler.exec.title', '任务执行历史')} — ${job.name}`
        : t('scheduler.exec.title', '任务执行历史')}
      onClose={onClose}
    >
      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', gap: 10}}>
        {execError && (
          <Alert
            type="error"
            showIcon
            title={resolveApiErrorMessage(execError, t('scheduler.message.loadFailed', '加载定时任务失败'))}
            action={(
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[{key: 'retry', sort: 1, text: t('scheduler.action.retry', '重试')}]}
                onButtonEvents={{retry: handleRefresh}}
              />
            )}
          />
        )}
        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
          <DataTable<ScheduledJobExecutionView>
            rowKey="id"
            fitContainer
            defaultOrder="provided"
            storageKey="scheduler.job.executions"
            query={querySchema ? {
              mode: 'remote',
              schema: querySchema,
              state: tableQuery,
              contextKey: JSON.stringify([scopeKey, jobId]),
              onChange: next => {
                setTableQuery(next);
                setPage(0);
              },
            } : undefined}
            loading={loading}
            dataSource={execError ? [] : (execQuery.data?.content ?? [])}
            columns={executionColumns}
            scroll={{x: 1020}}
            refresh={handleRefresh}
            pagination={{
              current: page + 1,
              pageSize,
              total: pageTotal(execQuery.data),
              onChange: (nextPage, nextSize) => {
                setPage(nextSize !== pageSize ? 0 : nextPage - 1);
                setPageSize(nextSize);
              },
            }}
          />
        </div>
      </div>
    </ResourceDrawer>
  );
}
