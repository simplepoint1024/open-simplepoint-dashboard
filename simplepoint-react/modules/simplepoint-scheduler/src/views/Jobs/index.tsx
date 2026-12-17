import {useCallback, useEffect, useMemo, useState} from 'react';
import {Alert, App, Space, Tag, Tooltip, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {useData} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import DataTable, {type TableQueryState} from '@simplepoint/components/DataTable';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {transportFilters} from '@simplepoint/components/Table/query';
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
  enrichJobQuerySchema,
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
  const scopeContextKey = JSON.stringify(scopeKey);
  return <SchedulerJobsSession key={scopeContextKey} scopeContextKey={scopeContextKey}/>;
}

function SchedulerJobsSession({scopeContextKey}: {scopeContextKey: string}) {
  const {t, ensure, locale} = useI18n();
  const {message, modal} = App.useApp();
  const selected = usePageSelected();
  useEffect(() => {void ensure(['scheduler', 'common', 'table']);}, [ensure, locale]);

  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [tableQuery, setTableQuery] = useState<TableQueryState>({filters: {}});
  const [editor, setEditor] = useState<EditorState | null>(null);
  const [formData, setFormData] = useState<JobFormData>(() => toJobFormData());
  const [saving, setSaving] = useState(false);
  const [actionBusyId, setActionBusyId] = useState<string | null>(null);
  const [historyJob, setHistoryJob] = useState<ScheduledJobView | null>(null);
  const [execRefreshToken, setExecRefreshToken] = useState(0);

  const locked = Boolean(editor || historyJob || saving || actionBusyId);
  usePageRetention(!locked, locked);

  const capabilitiesQuery = useData(
    ['scheduler', 'capabilities'],
    ({signal}) => schedulerApi.capabilities(signal),
    {retry: false},
  );
  const caps = capabilitiesQuery.data;
  const canView = caps?.canView === true;
  const isPlatform = caps?.scope === 'PLATFORM';

  const jobsSchemaQuery = useSchema('/scheduler/jobs', {
    enabled: canView,
    retry: false,
    staleTime: 30_000,
  });
  const jobQuerySchema = useMemo(
    () => enrichJobQuerySchema(jobsSchemaQuery.data?.schema, t, isPlatform),
    [isPlatform, jobsSchemaQuery.data?.schema, t],
  );
  const schemaButtonsByKey = useMemo(
    () => new Map<string, TableButtonProps>(
      (jobsSchemaQuery.data?.buttons ?? []).map(button => [String(button.key), button]),
    ),
    [jobsSchemaQuery.data?.buttons],
  );

  const listParams = useMemo(() => ({
    ...transportFilters(tableQuery.filters),
    page,
    size: pageSize,
    ...(tableQuery.sort ? {sort: tableQuery.sort} : {}),
  }), [page, pageSize, tableQuery]);

  const jobsQuery = useData(
    ['scheduler', 'jobs', listParams],
    ({signal}) => schedulerApi.list(listParams, signal),
    {enabled: canView && Boolean(jobQuerySchema), retry: false},
  );

  const totalPages = jobsQuery.data?.page?.totalPages;
  useEffect(() => {
    if (!jobsQuery.error && totalPages != null && page > 0 && page >= totalPages) {
      setPage(Math.max(0, totalPages - 1));
    }
  }, [jobsQuery.error, page, totalPages]);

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
        setExecRefreshToken(token => token + 1);
      }
    } catch (cause) {
      message.error(resolveApiErrorMessage(cause, t('scheduler.message.actionFailed', '操作失败')));
    } finally {
      setActionBusyId(null);
    }
  }, [actionBusyId, historyJob?.id, jobsQuery, message, t]);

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

  const toolbarButtons = useMemo<TableButtonProps[]>(() => {
    if (!caps?.canCreate) return [];
    const createButton = schemaButtonsByKey.get('create');
    return createButton ? [createButton] : [];
  }, [caps?.canCreate, schemaButtonsByKey]);

  const hasRowActions = useMemo(() => (
    Boolean(caps?.canViewExecutions && schemaButtonsByKey.has('executions'))
    || Boolean(caps?.canControl && (
      schemaButtonsByKey.has('trigger')
      || schemaButtonsByKey.has('pause')
      || schemaButtonsByKey.has('resume')
    ))
    || Boolean(caps?.canEdit && schemaButtonsByKey.has('edit'))
    || Boolean(caps?.canDelete && schemaButtonsByKey.has('delete'))
  ), [caps, schemaButtonsByKey]);

  const columns = useMemo<ColumnsType<ScheduledJobView>>(() => [
    {
      key: 'code',
      dataIndex: 'code',
      title: t('scheduler.field.code', '任务编码'),
      width: 170,
      render: (code: string) => <Typography.Text code>{code}</Typography.Text>,
    },
    {
      key: 'name',
      dataIndex: 'name',
      title: t('scheduler.field.name', '任务名称'),
      width: 220,
      render: (_: unknown, row: ScheduledJobView) => (
        <Space size={6}>
          <Typography.Text strong>{row.name}</Typography.Text>
          {row.sourceModule !== 'scheduler' && <Tag color="purple">{row.sourceModule}</Tag>}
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
      render: (v: ExecutionStatus | null | undefined, row: ScheduledJobView) => {
        if (!v) return '—';
        const tag = <StatusTag {...execStatusPresentation(t, v)}/>;
        return row.lastError ? <Tooltip title={row.lastError}>{tag}</Tooltip> : tag;
      },
    },
    ...(hasRowActions ? [{
      key: 'actions',
      title: t('scheduler.field.actions', '操作'),
      width: 310,
      fixed: 'right' as const,
      render: (_: unknown, row: ScheduledJobView) => {
        const executionsBtn = caps?.canViewExecutions ? schemaButtonsByKey.get('executions') : undefined;
        const triggerBtn = caps?.canControl ? schemaButtonsByKey.get('trigger') : undefined;
        const pauseBtn = caps?.canControl && row.status === 'ACTIVE' ? schemaButtonsByKey.get('pause') : undefined;
        const resumeBtn = caps?.canControl && (row.status === 'PAUSED' || row.status === 'CIRCUIT_OPEN')
          ? schemaButtonsByKey.get('resume')
          : undefined;
        const editBtn = caps?.canEdit ? schemaButtonsByKey.get('edit') : undefined;
        const deleteBtn = caps?.canDelete ? schemaButtonsByKey.get('delete') : undefined;
        const buttons = [executionsBtn, triggerBtn, pauseBtn, resumeBtn, editBtn, deleteBtn]
          .filter((button): button is TableButtonProps => Boolean(button));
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
    }] : []),
  ], [
    actionBusyId,
    caps,
    formatTime,
    handleControl,
    handleDelete,
    hasRowActions,
    isPlatform,
    locale,
    openEdit,
    openHistory,
    schemaButtonsByKey,
    selected,
    t,
  ]);

  if (capabilitiesQuery.isError || caps?.canView === false) {
    const deniedTitle = capabilitiesQuery.isError
      ? resolveApiErrorMessage(
        capabilitiesQuery.error,
        t('scheduler.error.accessDenied', '当前账号无权操作此定时任务'),
      )
      : t('scheduler.error.accessDenied', '当前账号无权操作此定时任务');
    return (
      <div style={{display: 'flex', flexDirection: 'column', height: '100%', minHeight: 0, padding: 12}}>
        <Alert type="error" showIcon title={deniedTitle}/>
      </div>
    );
  }

  const tableError = jobsSchemaQuery.error ?? jobsQuery.error;
  const tableLoading = capabilitiesQuery.isLoading
    || jobsSchemaQuery.isLoading
    || jobsQuery.isLoading
    || jobsQuery.isFetching;

  const handleRefresh = () => {
    if (jobsSchemaQuery.error) {
      void jobsSchemaQuery.refetch();
    } else {
      void jobsQuery.refetch();
    }
  };

  return (
    <div style={{display: 'flex', flexDirection: 'column', height: '100%', minHeight: 0, padding: 12, gap: 10}}>
      {tableError && (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(tableError, t('scheduler.message.loadFailed', '加载定时任务失败'))}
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
        <DataTable<ScheduledJobView>
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          storageKey="scheduler.jobs"
          query={jobQuerySchema ? {
            mode: 'remote',
            schema: jobQuerySchema,
            state: tableQuery,
            contextKey: scopeContextKey,
            onChange: next => {
              setTableQuery(next);
              setPage(0);
            },
          } : undefined}
          loading={tableLoading}
          dataSource={tableError ? [] : (jobsQuery.data?.content ?? [])}
          columns={columns}
          scroll={{x: 1620}}
          refresh={handleRefresh}
          pagination={{
            current: page + 1,
            pageSize,
            total: pageTotal(jobsQuery.data),
            onChange: (nextPage, nextSize) => {
              setPage(nextSize !== pageSize ? 0 : nextPage - 1);
              setPageSize(nextSize);
            },
          }}
          toolbarExtra={toolbarButtons.length > 0 ? (
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              isButtonDisabled={() => !selected || saving}
              buttons={toolbarButtons}
              onButtonEvents={{create: openCreate}}
            />
          ) : undefined}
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
        refreshToken={execRefreshToken}
        onClose={() => setHistoryJob(null)}
      />
    </div>
  );
}
