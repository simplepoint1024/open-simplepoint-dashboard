import {useCallback, useEffect, useMemo, useState} from 'react';
import {Alert, App, Input, Segmented, Space, Tag, Tooltip, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useData} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import DataTable from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import StatusTag from '@simplepoint/components/StatusTag';
import {
  formatScheduleSummary,
  type ScheduleRuleValue,
} from '@simplepoint/components/FormComponents/ScheduleRule/model';
import {
  pageTotal,
  schedulerApi,
  type ExecutionStatus,
  type ScheduledJobHandlerType,
  type ScheduledJobStatus,
  type ScheduledJobView,
} from '../../api/scheduler';
import JobEditorDrawer from './JobEditorDrawer';
import JobExecutionsDrawer from './JobExecutionsDrawer';
import {
  execStatusPresentation,
  jobHandlerLabel,
  jobStatusPresentation,
  toJobCommand,
  toJobFormData,
  type EditorState,
  type JobFormData,
} from './jobModel';

export default function SchedulerJobsPage() {
  const scopeKey = useQueryScope();
  return <SchedulerJobsSession key={JSON.stringify(scopeKey)}/>;
}

function SchedulerJobsSession() {
  const {t, ensure, locale} = useI18n();
  const {message, modal} = App.useApp();
  const selected = usePageSelected();
  useEffect(() => {void ensure(['scheduler', 'common']);}, [ensure, locale]);

  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [keyword, setKeyword] = useState('');
  const [scopeFilter, setScopeFilter] = useState<'ALL' | 'PLATFORM' | 'TENANT'>('ALL');
  const [statusFilter, setStatusFilter] = useState<'ALL' | ScheduledJobStatus>('ALL');
  const [editor, setEditor] = useState<EditorState | null>(null);
  const [formData, setFormData] = useState<JobFormData>(() => toJobFormData());
  const [saving, setSaving] = useState(false);
  const [actionBusyId, setActionBusyId] = useState<string | null>(null);
  const [historyJob, setHistoryJob] = useState<ScheduledJobView | null>(null);
  const [execPage, setExecPage] = useState(0);
  const [execPageSize, setExecPageSize] = useState(DEFAULT_TABLE_PAGE_SIZE);

  const locked = Boolean(editor || historyJob || saving || actionBusyId);
  usePageRetention(!locked, locked);

  const capabilitiesQuery = useData(
    ['scheduler', 'capabilities'],
    ({signal}) => schedulerApi.capabilities(signal),
    {retry: false},
  );
  const caps = capabilitiesQuery.data;
  const isPlatform = caps?.scope === 'PLATFORM';

  const listParams = useMemo(() => ({
    page,
    size: pageSize,
    ...(keyword.trim() ? {keyword: keyword.trim()} : {}),
    ...(isPlatform && scopeFilter !== 'ALL' ? {scope: scopeFilter} : {}),
    ...(statusFilter !== 'ALL' ? {status: statusFilter} : {}),
  }), [page, pageSize, keyword, isPlatform, scopeFilter, statusFilter]);

  const jobsQuery = useData(
    ['scheduler', 'jobs', listParams],
    ({signal}) => schedulerApi.list(listParams, signal),
    {enabled: caps?.canView !== false, retry: false},
  );

  const execQuery = useData(
    ['scheduler', 'executions', historyJob?.id, execPage, execPageSize],
    ({signal}) => schedulerApi.executions(historyJob!.id, {page: execPage, size: execPageSize}, signal),
    {enabled: Boolean(historyJob?.id), retry: false},
  );

  const formatTime = useCallback((iso?: string | null) => (iso ? formatDateTime(iso, locale) : '—'), [locale]);

  const openCreate = useCallback(() => {
    setFormData(toJobFormData(undefined, isPlatform));
    setEditor({mode: 'create'});
  }, [isPlatform]);

  const openEdit = useCallback((job: ScheduledJobView) => {
    setFormData(toJobFormData(job, isPlatform));
    setEditor({mode: 'edit', job});
  }, [isPlatform]);

  const openHistory = useCallback((job: ScheduledJobView) => {
    setExecPage(0);
    setHistoryJob(job);
  }, []);

  const handleControl = useCallback(async (job: ScheduledJobView, kind: 'pause' | 'resume' | 'trigger') => {
    if (actionBusyId) return;
    setActionBusyId(job.id);
    try {
      if (kind === 'pause') {
        await schedulerApi.pause(job.id);
        message.success(t('scheduler.message.paused', '定时任务已暂停'));
      } else if (kind === 'resume') {
        await schedulerApi.resume(job.id);
        message.success(t('scheduler.message.resumed', '定时任务已恢复'));
      } else {
        await schedulerApi.triggerNow(job.id);
        message.success(t('scheduler.message.triggered', '已提交立即执行请求'));
      }
      await jobsQuery.refetch();
      if (historyJob?.id === job.id) {
        await execQuery.refetch();
      }
    } catch (cause) {
      message.error(resolveApiErrorMessage(cause, t('scheduler.message.actionFailed', '操作失败')));
    } finally {
      setActionBusyId(null);
    }
  }, [actionBusyId, execQuery, historyJob?.id, jobsQuery, message, t]);

  const handleDelete = useCallback((job: ScheduledJobView) => {
    modal.confirm({
      title: t('scheduler.action.delete', '删除任务'),
      content: t('scheduler.message.deleteConfirm', '确认删除定时任务「{name}」？删除后将取消所有待执行计划。', {name: job.name}),
      okButtonProps: {danger: true},
      onOk: async () => {
        setActionBusyId(job.id);
        try {
          await schedulerApi.remove(job.id);
          message.success(t('scheduler.message.deleted', '定时任务已删除'));
          await jobsQuery.refetch();
        } catch (cause) {
          message.error(resolveApiErrorMessage(cause, t('scheduler.message.actionFailed', '操作失败')));
        } finally {
          setActionBusyId(null);
        }
      },
    });
  }, [jobsQuery, message, modal, t]);

  const handleSave = useCallback(async (submitted: JobFormData) => {
    if (!editor || saving) return;
    setSaving(true);
    try {
      const command = toJobCommand(submitted, editor.mode === 'edit' ? editor.job : undefined);
      if (editor.mode === 'create') {
        await schedulerApi.create(command);
        message.success(t('scheduler.message.created', '定时任务创建成功'));
      } else {
        await schedulerApi.update(editor.job.id, command);
        message.success(t('scheduler.message.updated', '定时任务更新成功'));
      }
      setEditor(null);
      await jobsQuery.refetch();
    } catch (cause) {
      message.error(resolveApiErrorMessage(cause, t('scheduler.message.actionFailed', '操作失败')));
    } finally {
      setSaving(false);
    }
  }, [editor, jobsQuery, message, saving, t]);

  const columns: ColumnsType<ScheduledJobView> = useMemo(() => [
    {
      key: 'name',
      dataIndex: 'name',
      title: t('scheduler.field.name', '任务名称'),
      width: 240,
      render: (_, row) => (
        <Space direction="vertical" size={2}>
          <Space size={6}>
            <Typography.Text strong>{row.name}</Typography.Text>
            {row.sourceModule !== 'scheduler' && <Tag color="purple">{row.sourceModule}</Tag>}
          </Space>
          <Typography.Text type="secondary" style={{fontSize: 12}}>{row.code}</Typography.Text>
        </Space>
      ),
    },
    ...(isPlatform ? [{
      key: 'scope',
      dataIndex: 'scope',
      title: t('scheduler.field.scope', '作用域'),
      width: 110,
      render: (scope: ScheduledJobView['scope']) => (
        <Tag color={scope === 'PLATFORM' ? 'geekblue' : 'cyan'}>
          {scope === 'PLATFORM' ? t('scheduler.scope.PLATFORM', '平台级') : t('scheduler.scope.TENANT', '租户级')}
        </Tag>
      ),
    }] : []),
    {
      key: 'handlerType',
      dataIndex: 'handlerType',
      title: t('scheduler.field.handlerType', '执行器类型'),
      width: 150,
      render: (handler: ScheduledJobHandlerType) => jobHandlerLabel(t, handler),
    },
    {
      key: 'schedule',
      dataIndex: 'schedule',
      title: t('scheduler.field.scheduleRule', '调度规则'),
      width: 260,
      render: (schedule: ScheduleRuleValue) => (
        <Typography.Text style={{fontSize: 12}}>
          {formatScheduleSummary(schedule, iso => formatDateTime(iso, locale))}
        </Typography.Text>
      ),
    },
    {
      key: 'status',
      dataIndex: 'status',
      title: t('scheduler.field.status', '状态'),
      width: 110,
      render: (status: ScheduledJobStatus) => <StatusTag {...jobStatusPresentation(t, status)}/>,
    },
    {
      key: 'nextFireAt',
      dataIndex: 'nextFireAt',
      title: t('scheduler.field.nextFireAt', '下次执行时间'),
      width: 175,
      render: (v?: string | null) => formatTime(v),
    },
    {
      key: 'lastFireAt',
      dataIndex: 'lastFireAt',
      title: t('scheduler.field.lastFireAt', '上次执行时间'),
      width: 175,
      render: (v?: string | null) => formatTime(v),
    },
    {
      key: 'lastStatus',
      dataIndex: 'lastStatus',
      title: t('scheduler.field.lastStatus', '上次结果'),
      width: 115,
      render: (v: ExecutionStatus | null | undefined, row) => {
        if (!v) return '—';
        const tag = <StatusTag {...execStatusPresentation(t, v)}/>;
        return row.lastError ? <Tooltip title={row.lastError}>{tag}</Tooltip> : tag;
      },
    },
    {
      key: 'actions',
      title: t('scheduler.field.actions', '操作'),
      width: 310,
      fixed: 'right',
      render: (_, row) => {
        const buttons = [
          ...(caps?.canViewExecutions ? [{
            key: 'executions', sort: 1, icon: 'HistoryOutlined',
            text: t('scheduler.action.executions', '执行记录'),
          }] : []),
          ...(caps?.canControl ? [{
            key: 'trigger', sort: 2, icon: 'ThunderboltOutlined',
            text: t('scheduler.action.trigger', '立即触发'),
          }] : []),
          ...(caps?.canControl && row.status === 'ACTIVE' ? [{
            key: 'pause', sort: 3, icon: 'PauseCircleOutlined',
            text: t('scheduler.action.pause', '暂停'),
          }] : []),
          ...(caps?.canControl && (row.status === 'PAUSED' || row.status === 'CIRCUIT_OPEN') ? [{
            key: 'resume', sort: 3, icon: 'PlayCircleOutlined',
            text: t('scheduler.action.resume', '恢复'),
          }] : []),
          ...(caps?.canEdit ? [{
            key: 'edit', sort: 4, icon: 'EditOutlined',
            text: t('scheduler.action.edit', '编辑任务'),
          }] : []),
          ...(caps?.canDelete ? [{
            key: 'delete', sort: 5, icon: 'DeleteOutlined', danger: true,
            text: t('scheduler.action.delete', '删除任务'),
          }] : []),
        ];
        return (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            isButtonDisabled={() => !selected || actionBusyId === row.id}
            buttons={buttons}
            onButtonEvents={{
              executions: () => openHistory(row),
              trigger: () => void handleControl(row, 'trigger'),
              pause: () => void handleControl(row, 'pause'),
              resume: () => void handleControl(row, 'resume'),
              edit: () => openEdit(row),
              delete: () => handleDelete(row),
            }}
          />
        );
      },
    },
  ], [actionBusyId, caps, formatTime, handleControl, handleDelete, isPlatform, locale, openEdit, openHistory, selected, t]);

  return (
    <div style={{display: 'flex', flexDirection: 'column', height: '100%', minHeight: 0, padding: 12, gap: 10}}>
      {jobsQuery.error && (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(jobsQuery.error, t('scheduler.message.loadFailed', '加载定时任务失败'))}
          action={(
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 1, text: t('scheduler.action.retry', '重试')}]}
              onButtonEvents={{retry: () => void jobsQuery.refetch()}}
            />
          )}
        />
      )}

      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
        <DataTable<ScheduledJobView>
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          storageKey="scheduler.jobs"
          loading={jobsQuery.isLoading || jobsQuery.isFetching}
          dataSource={jobsQuery.data?.content ?? []}
          columns={columns}
          scroll={{x: 1500}}
          refresh={() => void jobsQuery.refetch()}
          pagination={{
            current: page + 1,
            pageSize,
            total: pageTotal(jobsQuery.data),
            onChange: (nextPage, nextSize) => {
              setPage(nextSize !== pageSize ? 0 : nextPage - 1);
              setPageSize(nextSize);
            },
          }}
          toolbarExtra={(
            <Space wrap size={8}>
              {caps?.canCreate && (
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[{
                    key: 'create',
                    sort: 1,
                    type: 'primary',
                    icon: 'PlusOutlined',
                    text: t('scheduler.action.create', '新建任务'),
                  }]}
                  onButtonEvents={{create: openCreate}}
                />
              )}
              {isPlatform && (
                <Segmented
                  value={scopeFilter}
                  onChange={val => {
                    setScopeFilter(val as 'ALL' | 'PLATFORM' | 'TENANT');
                    setPage(0);
                  }}
                  options={[
                    {value: 'ALL', label: t('scheduler.filter.all', '全部')},
                    {value: 'PLATFORM', label: t('scheduler.scope.PLATFORM', '平台级')},
                    {value: 'TENANT', label: t('scheduler.scope.TENANT', '租户级')},
                  ]}
                />
              )}
              <Segmented
                value={statusFilter}
                onChange={val => {
                  setStatusFilter(val as 'ALL' | ScheduledJobStatus);
                  setPage(0);
                }}
                options={[
                  {value: 'ALL', label: t('scheduler.filter.all', '全部')},
                  {value: 'ACTIVE', label: t('scheduler.status.ACTIVE', '运行中')},
                  {value: 'PAUSED', label: t('scheduler.status.PAUSED', '已暂停')},
                  {value: 'COMPLETED', label: t('scheduler.status.COMPLETED', '已完成')},
                  {value: 'CIRCUIT_OPEN', label: t('scheduler.status.CIRCUIT_OPEN', '熔断保护')},
                ]}
              />
              <Input.Search
                allowClear
                style={{width: 220}}
                placeholder={t('scheduler.filter.searchPlaceholder', '搜索任务名称或编码')}
                onSearch={val => {
                  setKeyword(val);
                  setPage(0);
                }}
                onChange={e => {
                  if (!e.target.value) {
                    setKeyword('');
                    setPage(0);
                  }
                }}
              />
            </Space>
          )}
        />
      </div>

      <JobEditorDrawer
        editor={editor}
        formData={formData}
        isPlatform={isPlatform}
        saving={saving}
        onChange={setFormData}
        onClose={() => setEditor(null)}
        onSubmit={submitted => void handleSave(submitted)}
      />

      <JobExecutionsDrawer
        job={historyJob}
        page={execPage}
        pageSize={execPageSize}
        loading={execQuery.isLoading || execQuery.isFetching}
        data={execQuery.data}
        onClose={() => setHistoryJob(null)}
        onRefresh={() => void execQuery.refetch()}
        onPageChange={(nextPage, nextSize) => {
          setExecPage(nextSize !== execPageSize ? 0 : nextPage - 1);
          setExecPageSize(nextSize);
        }}
      />
    </div>
  );
}
