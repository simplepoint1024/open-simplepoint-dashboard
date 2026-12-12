import type {StatusTone} from '@simplepoint/components/StatusTag';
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
