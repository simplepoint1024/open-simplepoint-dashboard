import type {QuerySchema} from '@simplepoint/components/DataTable';
import type {StatusTone} from '@simplepoint/components/StatusTag';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {
  DEFAULT_SCHEDULE_RULE,
  normalizeScheduleRule,
  serializeScheduleRule,
  type ScheduleRuleValue,
} from '@simplepoint/components/FormComponents/ScheduleRule/model';
import type {
  ExecutionStatus,
  ScheduledJobCommand,
  ScheduledJobHandlerType,
  ScheduledJobStatus,
  ScheduledJobView,
} from '../../api/scheduler';

export type JobFormData = {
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

export type EditorState =
  | {mode: 'create'}
  | {mode: 'edit'; job: ScheduledJobView};

export type TranslateFn = (key: string, fallback?: string, params?: Record<string, string>) => string;

export function toJobFormData(job?: ScheduledJobView, isPlatform = false): JobFormData {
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

export function toJobCommand(form: JobFormData, existing?: ScheduledJobView): ScheduledJobCommand {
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

export function jobStatusPresentation(
  t: TranslateFn,
  status?: ScheduledJobStatus | null,
): {label: string; tone: StatusTone} {
  switch (status) {
    case 'ACTIVE': return {label: t('scheduler.status.ACTIVE', '运行中'), tone: 'success'};
    case 'PAUSED': return {label: t('scheduler.status.PAUSED', '已暂停'), tone: 'warning'};
    case 'COMPLETED': return {label: t('scheduler.status.COMPLETED', '已完成'), tone: 'neutral'};
    case 'CANCELLED': return {label: t('scheduler.status.CANCELLED', '已取消'), tone: 'neutral'};
    case 'CIRCUIT_OPEN': return {label: t('scheduler.status.CIRCUIT_OPEN', '熔断保护'), tone: 'error'};
    default: return {label: status || '—', tone: 'neutral'};
  }
}

export function execStatusPresentation(
  t: TranslateFn,
  status?: ExecutionStatus | null,
): {label: string; tone: StatusTone} {
  switch (status) {
    case 'RUNNING': return {label: t('scheduler.exec.status.RUNNING', '执行中'), tone: 'processing'};
    case 'SUCCEEDED': return {label: t('scheduler.exec.status.SUCCEEDED', '成功'), tone: 'success'};
    case 'FAILED': return {label: t('scheduler.exec.status.FAILED', '失败'), tone: 'error'};
    case 'SKIPPED': return {label: t('scheduler.exec.status.SKIPPED', '已跳过'), tone: 'neutral'};
    case 'RETRYING': return {label: t('scheduler.exec.status.RETRYING', '重试中'), tone: 'warning'};
    default: return {label: status || '—', tone: 'neutral'};
  }
}

export function jobHandlerLabel(t: TranslateFn, handler: ScheduledJobHandlerType): string {
  if (handler === 'APP_FORM_CALLBACK') return t('scheduler.handler.APP_FORM_CALLBACK', 'APP 表单回调');
  if (handler === 'PLATFORM_BUILTIN') return t('scheduler.handler.PLATFORM_BUILTIN', '平台内置维护');
  return t('scheduler.handler.NOTIFICATION_DISPATCH', '站内通知提醒');
}

function setEnumOptions(
  properties: Record<string, TableSchema> | undefined,
  field: string,
  options: Array<{const: string; title: string}>,
) {
  const target = properties?.[field];
  if (!target) return;
  delete target.enum;
  target.oneOf = options;
}

export function enrichJobQuerySchema(
  rawSchema: TableSchema | undefined,
  t: TranslateFn,
  isPlatform: boolean,
): QuerySchema | undefined {
  if (!rawSchema?.['x-query']) return undefined;
  const next = structuredClone(rawSchema);
  if (isPlatform) {
    setEnumOptions(next.properties, 'scope', [
      {const: 'PLATFORM', title: t('scheduler.scope.PLATFORM', '平台级')},
      {const: 'TENANT', title: t('scheduler.scope.TENANT', '租户级')},
    ]);
  } else {
    if (next.properties) delete next.properties.scope;
    const xQuery = next['x-query'] as QuerySchema['x-query'] | undefined;
    if (xQuery?.fields) delete xQuery.fields.scope;
  }
  setEnumOptions(next.properties, 'handlerType', [
    {const: 'APP_FORM_CALLBACK', title: jobHandlerLabel(t, 'APP_FORM_CALLBACK')},
    {const: 'NOTIFICATION_DISPATCH', title: jobHandlerLabel(t, 'NOTIFICATION_DISPATCH')},
    {const: 'PLATFORM_BUILTIN', title: jobHandlerLabel(t, 'PLATFORM_BUILTIN')},
  ]);
  setEnumOptions(next.properties, 'status', [
    {const: 'ACTIVE', title: jobStatusPresentation(t, 'ACTIVE').label},
    {const: 'PAUSED', title: jobStatusPresentation(t, 'PAUSED').label},
    {const: 'COMPLETED', title: jobStatusPresentation(t, 'COMPLETED').label},
    {const: 'CANCELLED', title: jobStatusPresentation(t, 'CANCELLED').label},
    {const: 'CIRCUIT_OPEN', title: jobStatusPresentation(t, 'CIRCUIT_OPEN').label},
  ]);
  setEnumOptions(next.properties, 'lastStatus', [
    {const: 'RUNNING', title: execStatusPresentation(t, 'RUNNING').label},
    {const: 'SUCCEEDED', title: execStatusPresentation(t, 'SUCCEEDED').label},
    {const: 'FAILED', title: execStatusPresentation(t, 'FAILED').label},
    {const: 'SKIPPED', title: execStatusPresentation(t, 'SKIPPED').label},
    {const: 'RETRYING', title: execStatusPresentation(t, 'RETRYING').label},
  ]);
  return next as unknown as QuerySchema;
}

export function enrichExecutionQuerySchema(
  rawSchema: TableSchema | undefined,
  t: TranslateFn,
): QuerySchema | undefined {
  if (!rawSchema?.['x-query']) return undefined;
  const next = structuredClone(rawSchema);
  setEnumOptions(next.properties, 'status', [
    {const: 'RUNNING', title: execStatusPresentation(t, 'RUNNING').label},
    {const: 'SUCCEEDED', title: execStatusPresentation(t, 'SUCCEEDED').label},
    {const: 'FAILED', title: execStatusPresentation(t, 'FAILED').label},
    {const: 'SKIPPED', title: execStatusPresentation(t, 'SKIPPED').label},
    {const: 'RETRYING', title: execStatusPresentation(t, 'RETRYING').label},
  ]);
  setEnumOptions(next.properties, 'triggerType', [
    {const: 'SCHEDULED', title: t('scheduler.exec.trigger.SCHEDULED', '定时触发')},
    {const: 'MANUAL', title: t('scheduler.exec.trigger.MANUAL', '手动触发')},
  ]);
  setEnumOptions(next.properties, 'handlerType', [
    {const: 'APP_FORM_CALLBACK', title: jobHandlerLabel(t, 'APP_FORM_CALLBACK')},
    {const: 'NOTIFICATION_DISPATCH', title: jobHandlerLabel(t, 'NOTIFICATION_DISPATCH')},
    {const: 'PLATFORM_BUILTIN', title: jobHandlerLabel(t, 'PLATFORM_BUILTIN')},
  ]);
  setEnumOptions(next.properties, 'scope', [
    {const: 'PLATFORM', title: t('scheduler.scope.PLATFORM', '平台级')},
    {const: 'TENANT', title: t('scheduler.scope.TENANT', '租户级')},
  ]);
  return next as unknown as QuerySchema;
}
