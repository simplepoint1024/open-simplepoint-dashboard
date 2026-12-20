import type {QuerySchema} from '@simplepoint/components/DataTable';
import type {StatusTone} from '@simplepoint/components/StatusTag';
import type {
  WebhookDeliveryStatus,
  WebhookScopeType,
  WebhookSubscriptionInput,
  WebhookSubscriptionView,
} from '@/api/webhooks';

export type TranslateFn = (key: string, fallback?: string, params?: Record<string, unknown>) => string;

export const DEFAULT_WEBHOOK_EVENTS: readonly string[] = [
  'CONTENT_PUBLISHED',
  'WORKFLOW_COMPLETED',
  'INFRA_ALERT',
  'NOTIFICATION_SENT',
  'WEBHOOK_TEST_PING',
];

export interface WebhookFormValues {
  code: string;
  name: string;
  targetUrl: string;
  eventTypes: string[];
  signingSecret: string;
  customHeadersJson: string;
  timeoutMillis: number;
  maxRetries: number;
  enabled: boolean;
}

export function defaultWebhookForm(): WebhookFormValues {
  return {
    code: '',
    name: '',
    targetUrl: '',
    eventTypes: ['CONTENT_PUBLISHED'],
    signingSecret: '',
    customHeadersJson: '',
    timeoutMillis: 5000,
    maxRetries: 3,
    enabled: true,
  };
}

export function toWebhookForm(row: WebhookSubscriptionView): WebhookFormValues {
  const headers = row.customHeaders && Object.keys(row.customHeaders).length > 0 ? row.customHeaders : null;
  return {
    code: row.code ?? '',
    name: row.name ?? '',
    targetUrl: row.targetUrl ?? '',
    eventTypes: Array.isArray(row.eventTypes) ? [...row.eventTypes] : [],
    signingSecret: '',
    customHeadersJson: headers ? JSON.stringify(headers, null, 2) : '',
    timeoutMillis: row.timeoutMillis || 5000,
    maxRetries: typeof row.maxRetries === 'number' ? row.maxRetries : 3,
    enabled: row.enabled !== false,
  };
}

export function parseCustomHeadersJson(raw: string): Record<string, string> | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;
  const parsed: unknown = JSON.parse(trimmed);
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    throw new Error('INVALID_HEADERS_OBJECT');
  }
  const result: Record<string, string> = {};
  for (const [key, val] of Object.entries(parsed as Record<string, unknown>)) {
    if (typeof val !== 'string') {
      throw new Error('INVALID_HEADERS_VALUE');
    }
    result[key] = val;
  }
  return Object.keys(result).length > 0 ? result : null;
}

export function toWebhookInput(values: WebhookFormValues): WebhookSubscriptionInput {
  return {
    code: values.code.trim(),
    name: values.name.trim(),
    targetUrl: values.targetUrl.trim(),
    signingSecret: values.signingSecret?.trim() || null,
    eventTypes: Array.isArray(values.eventTypes) ? values.eventTypes.filter(Boolean) : [],
    customHeaders: parseCustomHeadersJson(values.customHeadersJson ?? ''),
    timeoutMillis: Math.max(1000, Math.min(30000, Number(values.timeoutMillis) || 5000)),
    maxRetries: Math.max(0, Math.min(5, Number(values.maxRetries ?? 3))),
    enabled: values.enabled !== false,
  };
}

export function webhookScopeLabel(scope: WebhookScopeType | string, t: TranslateFn): string {
  switch (scope) {
    case 'PLATFORM':
      return t('notifications.webhooks.scope.PLATFORM', '平台级');
    case 'TENANT':
      return t('notifications.webhooks.scope.TENANT', '组织租户级');
    default:
      return scope;
  }
}

export function webhookEventLabel(eventType: string, t: TranslateFn): string {
  switch (eventType) {
    case '*':
      return t('notifications.webhooks.event.ALL', '*（全部事件）');
    case 'CONTENT_PUBLISHED':
      return t('notifications.webhooks.event.CONTENT_PUBLISHED', '内容发布 (CONTENT_PUBLISHED)');
    case 'WORKFLOW_COMPLETED':
      return t('notifications.webhooks.event.WORKFLOW_COMPLETED', '流程审批完成 (WORKFLOW_COMPLETED)');
    case 'INFRA_ALERT':
      return t('notifications.webhooks.event.INFRA_ALERT', '基础设施告警 (INFRA_ALERT)');
    case 'NOTIFICATION_SENT':
      return t('notifications.webhooks.event.NOTIFICATION_SENT', '站内通知送达 (NOTIFICATION_SENT)');
    case 'WEBHOOK_TEST_PING':
      return t('notifications.webhooks.event.WEBHOOK_TEST_PING', '连通性测试 (WEBHOOK_TEST_PING)');
    default:
      return eventType;
  }
}

export function deliveryStatusMeta(
  status: WebhookDeliveryStatus | string | null | undefined,
  t: TranslateFn,
): {label: string; tone: StatusTone} {
  switch (status) {
    case 'SUCCEEDED':
      return {label: t('notifications.webhooks.status.SUCCEEDED', '投递成功'), tone: 'success'};
    case 'FAILED':
      return {label: t('notifications.webhooks.status.FAILED', '投递失败'), tone: 'warning'};
    case 'DEAD':
      return {label: t('notifications.webhooks.status.DEAD', '死信'), tone: 'error'};
    default:
      return {label: t('notifications.webhooks.status.NONE', '未投递'), tone: 'neutral'};
  }
}

export function formatJsonExcerpt(raw: string | null | undefined): string {
  if (!raw?.trim()) return '—';
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    // Non-JSON payload/response excerpts are rendered verbatim.
    return raw;
  }
}

export function enrichWebhookQueryEnums(
  schema: QuerySchema | undefined,
  optionMap: Record<string, ReadonlyArray<{const: string; title: string}>>,
): QuerySchema | undefined {
  if (!schema) return undefined;
  const nextProperties: QuerySchema['properties'] = {...schema.properties};
  let changed = false;
  for (const [field, options] of Object.entries(optionMap)) {
    const prop = nextProperties[field];
    if (!prop || !options.length) continue;
    nextProperties[field] = {
      ...prop,
      oneOf: options.map((opt) => ({const: opt.const, title: opt.title})),
    };
    changed = true;
  }
  return changed ? {...schema, properties: nextProperties} : schema;
}
