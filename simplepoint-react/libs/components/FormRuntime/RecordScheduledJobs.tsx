import {useCallback, useEffect, useMemo, useState} from 'react';
import {Alert, Divider, message, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {get, post, useData} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {normalizePage, type RawPage} from '@simplepoint/shared/types/request';
import DataTable from '../DataTable';
import ResourceDrawer from '../ResourceDrawer';
import StatusTag, {type StatusTone} from '../StatusTag';
import TableActions from '../Table/Actions';
import type {TableButtonProps} from '../Table';
import {formatScheduleSummary, type ScheduleRuleValue} from '../FormComponents/ScheduleRule/model';

type RecordScheduledJob = {
  id: string;
  name: string;
  code: string;
  status: 'ACTIVE' | 'PAUSED' | 'COMPLETED' | 'CANCELLED' | 'CIRCUIT_OPEN';
  schedule: ScheduleRuleValue;
  nextFireAt?: string | null;
  lastFireAt?: string | null;
  lastStatus?: 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'SKIPPED' | 'RETRYING' | null;
};

type SchedulerCapabilities = {
  canControl?: boolean;
  canViewExecutions?: boolean;
};

type ScheduledJobExecution = {
  id: string;
  triggerType: string;
  scheduledAt: string;
  startedAt: string;
  finishedAt?: string | null;
  durationMs?: number | null;
  attempt: number;
  status: 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'SKIPPED' | 'RETRYING';
  resultSummary?: string | null;
  errorMessage?: string | null;
  executorNode?: string | null;
};

/** Displays managed Scheduler Center jobs attached to one APP form record in the detail drawer. */
export default function RecordScheduledJobs({baseUrl, recordId}: {baseUrl: string; recordId: string}) {
  const {t, ensure, locale} = useI18n();
  const [busyJobId, setBusyJobId] = useState<string>();
  const [execJob, setExecJob] = useState<RecordScheduledJob>();
  const [execPage, setExecPage] = useState(0);
  const [execPageSize, setExecPageSize] = useState(50);

  useEffect(() => {void ensure(['app-workbench', 'scheduler', 'table', 'common']);}, [ensure, locale]);

  const query = useData(
    ['app', 'record-scheduled-jobs', baseUrl, recordId],
    ({signal}) => get<RecordScheduledJob[]>(
      `${baseUrl}/${encodeURIComponent(recordId)}/scheduled-jobs`,
      undefined,
      {signal, notifyOnError: false},
    ),
    {enabled: Boolean(baseUrl && recordId), retry: false},
  );
  const rows = query.data ?? [];

  const capabilitiesQuery = useData(
    ['scheduler', 'capabilities'],
    ({signal}) => get<SchedulerCapabilities>('/scheduler/jobs/capabilities', undefined, {signal, notifyOnError: false}),
    {enabled: rows.length > 0, retry: false, staleTime: 30_000},
  );
  const canControl = capabilitiesQuery.data?.canControl === true;
  const canViewExecutions = capabilitiesQuery.data?.canViewExecutions === true;

  const executionsQuery = useData(
    ['scheduler', 'record-job-executions', execJob?.id, execPage, execPageSize],
    async ({signal}) => normalizePage(await get<RawPage<ScheduledJobExecution>>(
      `/scheduler/jobs/${encodeURIComponent(execJob!.id)}/executions`,
      {page: execPage, size: execPageSize},
      {signal, notifyOnError: false},
    )),
    {enabled: Boolean(execJob?.id && canViewExecutions), retry: false},
  );

  const runJobAction = useCallback(async (job: RecordScheduledJob, action: 'pause' | 'resume' | 'trigger') => {
    if (busyJobId) return;
    setBusyJobId(job.id);
    try {
      await post(`/scheduler/jobs/${encodeURIComponent(job.id)}/${action}`, {}, {notifyOnError: false});
      if (action === 'pause') message.success(t('scheduler.message.paused', '定时任务已暂停'));
      else if (action === 'resume') message.success(t('scheduler.message.resumed', '定时任务已恢复'));
      else message.success(t('scheduler.message.triggered', '已提交立即执行请求'));
      await query.refetch();
    } catch (error) {
      message.error(resolveApiErrorMessage(error, t('scheduler.message.actionFailed', '操作失败')));
    } finally {
      setBusyJobId(undefined);
    }
  }, [busyJobId, query, t]);

  const statusTone = useCallback((status: RecordScheduledJob['status']): {label: string; tone: StatusTone} => {
    switch (status) {
      case 'ACTIVE': return {label: t('scheduler.status.ACTIVE', '运行中'), tone: 'success'};
      case 'PAUSED': return {label: t('scheduler.status.PAUSED', '已暂停'), tone: 'warning'};
      case 'COMPLETED': return {label: t('scheduler.status.COMPLETED', '已完成'), tone: 'neutral'};
      case 'CANCELLED': return {label: t('scheduler.status.CANCELLED', '已取消'), tone: 'neutral'};
      case 'CIRCUIT_OPEN': return {label: t('scheduler.status.CIRCUIT_OPEN', '熔断保护'), tone: 'error'};
      default: return {label: status, tone: 'neutral'};
    }
  }, [t]);

  const execTone = useCallback((status: ScheduledJobExecution['status']): {label: string; tone: StatusTone} => {
    switch (status) {
      case 'SUCCEEDED': return {label: t('scheduler.exec.status.SUCCEEDED', '成功'), tone: 'success'};
      case 'FAILED': return {label: t('scheduler.exec.status.FAILED', '失败'), tone: 'error'};
      case 'RUNNING': return {label: t('scheduler.exec.status.RUNNING', '执行中'), tone: 'processing'};
      case 'RETRYING': return {label: t('scheduler.exec.status.RETRYING', '重试中'), tone: 'warning'};
      case 'SKIPPED': return {label: t('scheduler.exec.status.SKIPPED', '已跳过'), tone: 'neutral'};
      default: return {label: status, tone: 'neutral'};
    }
  }, [t]);

  const columns = useMemo<ColumnsType<RecordScheduledJob>>(() => {
    const baseCols: ColumnsType<RecordScheduledJob> = [
      {key: 'name', dataIndex: 'name', title: t('scheduler.field.name', '任务名称'), width: 190},
      {
        key: 'status', dataIndex: 'status', title: t('scheduler.field.status', '状态'), width: 100,
        render: value => <StatusTag {...statusTone(value)}/>,
      },
      {
        key: 'schedule', dataIndex: 'schedule', title: t('scheduler.field.scheduleRule', '调度规则'), width: 230,
        render: value => formatScheduleSummary(value, iso => formatDateTime(iso, locale)),
      },
      {
        key: 'nextFireAt', dataIndex: 'nextFireAt', title: t('scheduler.field.nextFireAt', '下次执行时间'), width: 165,
        render: value => (value ? formatDateTime(value, locale) : '—'),
      },
      {
        key: 'lastFireAt', dataIndex: 'lastFireAt', title: t('scheduler.field.lastFireAt', '上次执行时间'), width: 165,
        render: value => (value ? formatDateTime(value, locale) : '—'),
      },
    ];
    if (canControl || canViewExecutions) {
      baseCols.push({
        key: 'actions',
        title: t('table.actions', '操作'),
        width: 220,
        fixed: 'right',
        render: (_: unknown, job) => {
          const buttons: TableButtonProps[] = [];
          if (canViewExecutions) {
            buttons.push({
              key: 'executions',
              sort: 1,
              icon: 'HistoryOutlined',
              text: t('scheduler.action.executions', '执行记录'),
              onClick: () => {setExecPage(0); setExecJob(job);},
            });
          }
          if (canControl && job.status === 'ACTIVE') {
            buttons.push({
              key: 'pause',
              sort: 2,
              icon: 'PauseCircleOutlined',
              text: t('scheduler.action.pause', '暂停'),
              loading: busyJobId === job.id,
              disabled: Boolean(busyJobId && busyJobId !== job.id),
              onClick: () => void runJobAction(job, 'pause'),
            });
          }
          if (canControl && (job.status === 'PAUSED' || job.status === 'CIRCUIT_OPEN')) {
            buttons.push({
              key: 'resume',
              sort: 2,
              icon: 'PlayCircleOutlined',
              text: t('scheduler.action.resume', '恢复'),
              loading: busyJobId === job.id,
              disabled: Boolean(busyJobId && busyJobId !== job.id),
              onClick: () => void runJobAction(job, 'resume'),
            });
          }
          if (canControl && job.status !== 'CANCELLED') {
            buttons.push({
              key: 'trigger',
              sort: 3,
              icon: 'ThunderboltOutlined',
              text: t('scheduler.action.trigger', '立即触发'),
              loading: busyJobId === job.id,
              disabled: Boolean(busyJobId && busyJobId !== job.id),
              onClick: () => void runJobAction(job, 'trigger'),
            });
          }
          if (!buttons.length) return '—';
          return <TableActions appearance="row" selectedKeys={[job.id]} selectedRows={[job]} buttons={buttons}/>;
        },
      });
    }
    return baseCols;
  }, [busyJobId, canControl, canViewExecutions, locale, runJobAction, statusTone, t]);

  const executionColumns = useMemo<ColumnsType<ScheduledJobExecution>>(() => [
    {
      key: 'startedAt', dataIndex: 'startedAt', title: t('scheduler.exec.startedAt', '开始时间'), width: 170,
      render: value => (value ? formatDateTime(value, locale) : '—'),
    },
    {
      key: 'triggerType', dataIndex: 'triggerType', title: t('scheduler.exec.triggerType', '触发方式'), width: 110,
      render: value => value === 'MANUAL' ? t('scheduler.exec.trigger.MANUAL', '手动触发') : t('scheduler.exec.trigger.SCHEDULED', '定时触发'),
    },
    {
      key: 'status', dataIndex: 'status', title: t('scheduler.field.status', '状态'), width: 100,
      render: value => <StatusTag {...execTone(value)}/>,
    },
    {
      key: 'durationMs', dataIndex: 'durationMs', title: t('scheduler.exec.durationMs', '耗时(ms)'), width: 100,
      render: value => (value ?? '—'),
    },
    {
      key: 'summary', title: t('scheduler.exec.summary', '结果 / 错误信息'), width: 320,
      render: (_: unknown, row) => row.errorMessage || row.resultSummary || '—',
    },
  ], [execTone, locale, t]);

  if (!rows.length) return null;

  return (
    <div style={{marginTop: 16}}>
      <Divider style={{margin: '12px 0'}}/>
      <Typography.Title level={5} style={{marginBottom: 8}}>
        {t('app.runtime.record.scheduledJobs', '关联定时任务')}
      </Typography.Title>
      <div style={{height: 240}}>
        <DataTable<RecordScheduledJob>
          rowKey="id"
          fitContainer
          pagination={false}
          settings={false}
          cards={false}
          selectable={false}
          defaultOrder="provided"
          storageKey="app.record.scheduledJobs"
          loading={query.isFetching}
          dataSource={rows}
          columns={columns}
          scroll={{x: canControl || canViewExecutions ? 1070 : 880}}
          refresh={() => void query.refetch()}
        />
      </div>
      <ResourceDrawer
        rootClassName="app-record-job-executions-drawer"
        open={Boolean(execJob)}
        onClose={() => setExecJob(undefined)}
        defaultHeight={typeof window === 'undefined' ? 560 : Math.min(680, Math.round(window.innerHeight * 0.72))}
        minHeight={360}
        title={execJob ? `${t('scheduler.action.executions', '执行记录')} — ${execJob.name}` : t('scheduler.action.executions', '执行记录')}
      >
        <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
          {executionsQuery.error && (
            <Alert
              type="error"
              showIcon
              title={resolveApiErrorMessage(executionsQuery.error, t('scheduler.message.loadFailed', '加载定时任务失败'))}
            />
          )}
          <div style={{flex: 1, minHeight: 0}}>
            <DataTable<ScheduledJobExecution>
              rowKey="id"
              fitContainer
              storageKey="app.record.scheduledJobExecutions"
              loading={executionsQuery.isFetching}
              dataSource={executionsQuery.error ? [] : executionsQuery.data?.content ?? []}
              columns={executionColumns}
              refresh={() => void executionsQuery.refetch()}
              pagination={{
                current: execPage + 1,
                pageSize: execPageSize,
                total: executionsQuery.data?.page?.totalElements ?? 0,
                showSizeChanger: true,
                pageSizeOptions: [50, 100, 200, 500],
                onChange: (nextPage, nextSize) => {
                  setExecPage(nextSize === execPageSize ? nextPage - 1 : 0);
                  setExecPageSize(nextSize);
                },
              }}
              scroll={{x: 820}}
            />
          </div>
        </div>
      </ResourceDrawer>
    </div>
  );
}
