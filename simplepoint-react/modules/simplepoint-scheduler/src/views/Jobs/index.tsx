import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {Alert, App, Input, Segmented, Space, Tag, Tooltip, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import type {RJSFSchema, UiSchema} from '@rjsf/utils';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useData} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import DataTable from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import {
  DEFAULT_SCHEDULE_RULE,
  formatScheduleSummary,
  normalizeScheduleRule,
  serializeScheduleRule,
  type ScheduleRuleValue,
} from '@simplepoint/components/FormComponents/ScheduleRule/model';
import {
  pageTotal,
  schedulerApi,
  type ExecutionStatus,
  type ScheduledJobCommand,
  type ScheduledJobExecutionView,
  type ScheduledJobHandlerType,
  type ScheduledJobStatus,
  type ScheduledJobView,
} from '../../api/scheduler';

type JobFormData = {
  code: string;
  name: string;
  description?: string;
  handlerType: ScheduledJobHandlerType;
  schedule: ScheduleRuleValue;
  notificationTitle?: string;
  notificationContent?: string;
  notificationRecipients?: string[];
  notificationLinkUrl?: string;
  builtinTaskKey?: string;
  retentionDays?: number;
  maxRetries?: number;
  retryBackoffSeconds?: number;
  circuitBreakerThreshold?: number;
  enabled?: boolean;
};

type EditorState =
  | {mode: 'create'}
  | {mode: 'edit'; job: ScheduledJobView};

function toFormData(job?: ScheduledJobView, isPlatform = false): JobFormData {
  if (!job) {
    return {
      code: '',
      name: '',
      description: '',
      handlerType: isPlatform ? 'PLATFORM_BUILTIN' : 'NOTIFICATION_DISPATCH',
      schedule: {...DEFAULT_SCHEDULE_RULE},
      notificationTitle: '',
      notificationContent: '',
      notificationRecipients: [],
      notificationLinkUrl: '/scheduler/jobs',
      builtinTaskKey: 'scheduler.heartbeat.ping',
      retentionDays: 90,
      maxRetries: 3,
      retryBackoffSeconds: 30,
      circuitBreakerThreshold: 5,
      enabled: true,
    };
  }
  const payload = job.payload ?? {};
  const recipients = Array.isArray(payload.recipientUserIds)
    ? payload.recipientUserIds.filter((item): item is string => typeof item === 'string')
    : typeof payload.recipientUserId === 'string'
      ? [payload.recipientUserId]
      : [];
  return {
    code: job.code,
    name: job.name,
    description: job.description ?? '',
    handlerType: job.handlerType,
    schedule: normalizeScheduleRule(job.schedule),
    notificationTitle: typeof payload.title === 'string' ? payload.title : '',
    notificationContent: typeof payload.content === 'string' ? payload.content : '',
    notificationRecipients: recipients,
    notificationLinkUrl: typeof payload.linkUrl === 'string' ? payload.linkUrl : '/scheduler/jobs',
    builtinTaskKey: typeof payload.taskKey === 'string' ? payload.taskKey : 'scheduler.heartbeat.ping',
    retentionDays: typeof payload.retentionDays === 'number' ? payload.retentionDays : 90,
    maxRetries: job.maxRetries,
    retryBackoffSeconds: job.retryBackoffSeconds,
    circuitBreakerThreshold: job.circuitBreakerThreshold,
    enabled: job.status === 'ACTIVE',
  };
}

function toCommand(form: JobFormData, existing?: ScheduledJobView): ScheduledJobCommand {
  let payload: Record<string, unknown> = existing?.payload ? {...existing.payload} : {};
  if (form.handlerType === 'NOTIFICATION_DISPATCH') {
    payload = {
      title: form.notificationTitle?.trim() || form.name.trim(),
      content: form.notificationContent?.trim() || form.description?.trim() || form.name.trim(),
      recipientUserIds: (form.notificationRecipients ?? []).filter(Boolean),
      linkUrl: form.notificationLinkUrl?.trim() || '/scheduler/jobs',
    };
  } else if (form.handlerType === 'PLATFORM_BUILTIN') {
    payload = {
      taskKey: form.builtinTaskKey || 'scheduler.heartbeat.ping',
      ...(form.builtinTaskKey === 'scheduler.execution.prune'
        ? {retentionDays: form.retentionDays ?? 90}
        : {}),
    };
  }
  return {
    code: form.code.trim(),
    name: form.name.trim(),
    description: form.description?.trim() || null,
    handlerType: form.handlerType,
    payload,
    schedule: serializeScheduleRule(normalizeScheduleRule(form.schedule)),
    maxRetries: form.maxRetries ?? 3,
    retryBackoffSeconds: form.retryBackoffSeconds ?? 30,
    circuitBreakerThreshold: form.circuitBreakerThreshold ?? 5,
    enabled: form.enabled ?? true,
  };
}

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
  const [formData, setFormData] = useState<JobFormData>(() => toFormData());
  const [saving, setSaving] = useState(false);
  const [actionBusyId, setActionBusyId] = useState<string | null>(null);
  const [historyJob, setHistoryJob] = useState<ScheduledJobView | null>(null);
  const [execPage, setExecPage] = useState(0);
  const [execPageSize, setExecPageSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const formRef = useRef<SFormHandle>(null);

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

  const statusPresentation = useCallback((status?: ScheduledJobStatus | null): {label: string; tone: StatusTone} => {
    switch (status) {
      case 'ACTIVE': return {label: t('scheduler.status.ACTIVE', '运行中'), tone: 'success'};
      case 'PAUSED': return {label: t('scheduler.status.PAUSED', '已暂停'), tone: 'warning'};
      case 'COMPLETED': return {label: t('scheduler.status.COMPLETED', '已完成'), tone: 'neutral'};
      case 'CANCELLED': return {label: t('scheduler.status.CANCELLED', '已取消'), tone: 'neutral'};
      case 'CIRCUIT_OPEN': return {label: t('scheduler.status.CIRCUIT_OPEN', '熔断保护'), tone: 'error'};
      default: return {label: status || '—', tone: 'neutral'};
    }
  }, [t]);

  const execStatusPresentation = useCallback((status?: ExecutionStatus | null): {label: string; tone: StatusTone} => {
    switch (status) {
      case 'RUNNING': return {label: t('scheduler.exec.status.RUNNING', '执行中'), tone: 'processing'};
      case 'SUCCEEDED': return {label: t('scheduler.exec.status.SUCCEEDED', '成功'), tone: 'success'};
      case 'FAILED': return {label: t('scheduler.exec.status.FAILED', '失败'), tone: 'error'};
      case 'SKIPPED': return {label: t('scheduler.exec.status.SKIPPED', '已跳过'), tone: 'neutral'};
      case 'RETRYING': return {label: t('scheduler.exec.status.RETRYING', '重试中'), tone: 'warning'};
      default: return {label: status || '—', tone: 'neutral'};
    }
  }, [t]);

  const handlerLabel = useCallback((handler: ScheduledJobHandlerType) => {
    if (handler === 'APP_FORM_CALLBACK') return t('scheduler.handler.APP_FORM_CALLBACK', 'APP 表单回调');
    if (handler === 'PLATFORM_BUILTIN') return t('scheduler.handler.PLATFORM_BUILTIN', '平台内置维护');
    return t('scheduler.handler.NOTIFICATION_DISPATCH', '站内通知提醒');
  }, [t]);

  const formatTime = useCallback((iso?: string | null) => (iso ? formatDateTime(iso, locale) : '—'), [locale]);

  const openCreate = useCallback(() => {
    setFormData(toFormData(undefined, isPlatform));
    setEditor({mode: 'create'});
  }, [isPlatform]);

  const openEdit = useCallback((job: ScheduledJobView) => {
    setFormData(toFormData(job, isPlatform));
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
      const command = toCommand(submitted, editor.mode === 'edit' ? editor.job : undefined);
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

  const isEditingManaged = editor?.mode === 'edit' && editor.job.sourceModule !== 'scheduler';

  const formSchema = useMemo<RJSFSchema>(() => {
    const handlerOptions: Array<{const: ScheduledJobHandlerType; title: string}> = isEditingManaged
      ? [{const: formData.handlerType, title: handlerLabel(formData.handlerType)}]
      : [
        ...(isPlatform ? [{const: 'PLATFORM_BUILTIN' as const, title: t('scheduler.handler.PLATFORM_BUILTIN', '平台内置维护')}] : []),
        {const: 'NOTIFICATION_DISPATCH' as const, title: t('scheduler.handler.NOTIFICATION_DISPATCH', '站内通知提醒')},
      ];

    const properties: Record<string, RJSFSchema> = {
      code: {type: 'string', title: t('scheduler.field.code', '任务编码'), minLength: 1, maxLength: 96},
      name: {type: 'string', title: t('scheduler.field.name', '任务名称'), minLength: 1, maxLength: 160},
      description: {type: 'string', title: t('scheduler.field.description', '任务说明'), maxLength: 500},
      handlerType: {
        type: 'string',
        title: t('scheduler.field.handlerType', '执行器类型'),
        oneOf: handlerOptions,
      },
      schedule: {
        type: 'object',
        title: t('scheduler.field.scheduleRule', '调度规则'),
      },
    };
    const required = ['code', 'name', 'handlerType', 'schedule'];

    if (formData.handlerType === 'NOTIFICATION_DISPATCH') {
      properties.notificationTitle = {
        type: 'string',
        title: t('scheduler.field.notificationTitle', '通知标题'),
        maxLength: 200,
      };
      properties.notificationContent = {
        type: 'string',
        title: t('scheduler.field.notificationContent', '通知内容'),
        maxLength: 1000,
      };
      properties.notificationRecipients = {
        type: 'array',
        title: t('scheduler.field.notificationRecipients', '接收人'),
        items: {type: 'string'},
        maxItems: 50,
      };
      properties.notificationLinkUrl = {
        type: 'string',
        title: t('scheduler.field.notificationLinkUrl', '跳转链接'),
        maxLength: 300,
      };
    } else if (formData.handlerType === 'PLATFORM_BUILTIN') {
      properties.builtinTaskKey = {
        type: 'string',
        title: t('scheduler.field.builtinTaskKey', '内置维护任务'),
        oneOf: [
          {const: 'scheduler.heartbeat.ping', title: t('scheduler.builtin.heartbeat', '调度中心心跳自检')},
          {const: 'scheduler.execution.prune', title: t('scheduler.builtin.prune', '清理过期执行历史日志')},
        ],
      };
      if (formData.builtinTaskKey === 'scheduler.execution.prune') {
        properties.retentionDays = {
          type: 'integer',
          title: t('scheduler.field.retentionDays', '日志保留天数'),
          minimum: 1,
          maximum: 3650,
        };
      }
    }

    properties.maxRetries = {
      type: 'integer',
      title: t('scheduler.field.maxRetries', '最大重试次数'),
      minimum: 0,
      maximum: 10,
    };
    properties.retryBackoffSeconds = {
      type: 'integer',
      title: t('scheduler.field.retryBackoffSeconds', '重试退避(秒)'),
      minimum: 5,
      maximum: 3600,
    };
    properties.circuitBreakerThreshold = {
      type: 'integer',
      title: t('scheduler.field.circuitBreakerThreshold', '熔断阈值'),
      minimum: 1,
      maximum: 50,
    };
    if (editor?.mode === 'create') {
      properties.enabled = {
        type: 'boolean',
        title: t('scheduler.field.enabled', '创建后立即启用'),
      };
    }
    return {type: 'object', required, properties};
  }, [editor?.mode, formData.builtinTaskKey, formData.handlerType, handlerLabel, isEditingManaged, isPlatform, t]);

  const formUiSchema = useMemo<UiSchema>(() => ({
    code: {'ui:disabled': editor?.mode === 'edit'},
    handlerType: {'ui:disabled': isEditingManaged},
    description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
    notificationContent: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
    notificationRecipients: {'ui:widget': 'UserSelect', 'ui:options': {multiple: true, directory: isPlatform ? 'accounts' : 'tenant'}},
    enabled: {'ui:widget': 'Switch'},
    schedule: {
      'ui:widget': 'ScheduleRule',
      'ui:options': {
        jsonString: false,
        minIntervalSeconds: isPlatform ? 10 : 60,
      },
    },
  }), [editor?.mode, isEditingManaged, isPlatform]);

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
      render: (handler: ScheduledJobHandlerType) => handlerLabel(handler),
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
      render: (status: ScheduledJobStatus) => <StatusTag {...statusPresentation(status)}/>,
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
        const tag = <StatusTag {...execStatusPresentation(v)}/>;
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
  ], [actionBusyId, caps, execStatusPresentation, formatTime, handleControl, handleDelete, handlerLabel, isPlatform, locale, openEdit, openHistory, selected, statusPresentation, t]);

  const executionColumns: ColumnsType<ScheduledJobExecutionView> = useMemo(() => [
    {
      key: 'status',
      dataIndex: 'status',
      title: t('scheduler.field.status', '状态'),
      width: 100,
      render: (v: ExecutionStatus) => <StatusTag {...execStatusPresentation(v)}/>,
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
      render: (v?: string | null) => formatTime(v),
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
  ], [execStatusPresentation, formatTime, t]);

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

      <ResourceDrawer
        open={Boolean(editor)}
        placement="right"
        defaultWidth={760}
        locked={saving}
        title={editor?.mode === 'edit'
          ? t('scheduler.action.edit', '编辑任务')
          : t('scheduler.action.create', '新建任务')}
        onClose={() => setEditor(null)}
      >
        <div style={{display: 'flex', flexDirection: 'column', height: '100%', minHeight: 0, gap: 12}}>
          {isEditingManaged && editor?.mode === 'edit' && (
            <Alert
              type="info"
              showIcon
              title={t(
                'scheduler.message.managedReadOnly',
                '该任务由 {module} 模块自动编排，建议在来源表单或自动化规则中修改',
                {module: editor.job.sourceModule},
              )}
            />
          )}
          <div style={{flex: 1, minHeight: 0, overflow: 'auto', paddingRight: 4}}>
            {editor && (
              <SForm
                ref={formRef}
                schema={formSchema}
                uiSchema={formUiSchema}
                formData={formData}
                i18nNamespaces={['scheduler', 'common']}
                hideSubmit
                disabled={saving}
                onChange={event => setFormData(event.formData as JobFormData)}
                onSubmit={event => void handleSave(event.formData as JobFormData)}
              />
            )}
          </div>
          <div style={{display: 'flex', justifyContent: 'flex-end', borderTop: '1px solid rgba(0,0,0,0.08)', paddingTop: 10}}>
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              isButtonDisabled={() => saving}
              buttons={[
                {key: 'cancel', sort: 1, text: t('scheduler.action.cancel', '取消')},
                {key: 'save', sort: 2, type: 'primary', text: t('scheduler.action.save', '保存')},
              ]}
              onButtonEvents={{
                cancel: () => setEditor(null),
                save: () => {formRef.current?.submit();},
              }}
            />
          </div>
        </div>
      </ResourceDrawer>

      <ResourceDrawer
        open={Boolean(historyJob)}
        placement="right"
        defaultWidth={960}
        title={historyJob
          ? `${t('scheduler.exec.title', '任务执行历史')} — ${historyJob.name}`
          : t('scheduler.exec.title', '任务执行历史')}
        onClose={() => setHistoryJob(null)}
      >
        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
          <DataTable<ScheduledJobExecutionView>
            rowKey="id"
            fitContainer
            defaultOrder="provided"
            storageKey="scheduler.job.executions"
            loading={execQuery.isLoading || execQuery.isFetching}
            dataSource={execQuery.data?.content ?? []}
            columns={executionColumns}
            scroll={{x: 960}}
            refresh={() => void execQuery.refetch()}
            pagination={{
              current: execPage + 1,
              pageSize: execPageSize,
              total: pageTotal(execQuery.data),
              onChange: (nextPage, nextSize) => {
                setExecPage(nextSize !== execPageSize ? 0 : nextPage - 1);
                setExecPageSize(nextSize);
              },
            }}
          />
        </div>
      </ResourceDrawer>
    </div>
  );
}
