import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import type {AlertEventStatus, AlertMetricKey, AlertNotifyChannel, AlertOperator, AlertSeverity} from '@/api/infra';

export const ALERT_METRIC_KEYS: readonly AlertMetricKey[] = [
  'SERVICE_DOWN_COUNT',
  'MQ_READY_MESSAGES',
  'MQ_DLQ_MESSAGES',
  'OUTBOX_DEAD_COUNT',
  'ROUTE_ERROR_RATE',
];

export const ALERT_OPERATORS: readonly AlertOperator[] = ['GTE', 'GT', 'EQ'];
export const ALERT_SEVERITIES: readonly AlertSeverity[] = ['WARNING', 'CRITICAL'];
export const ALERT_CHANNELS: readonly AlertNotifyChannel[] = ['IN_APP', 'WEBHOOK'];

export function formatAlertMetricLabel(t: TranslateFn, metricKey?: string | null): string {
  switch (metricKey) {
    case 'SERVICE_DOWN_COUNT':
      return t('infra.alert.metric.SERVICE_DOWN_COUNT', '宕机服务数');
    case 'MQ_READY_MESSAGES':
      return t('infra.alert.metric.MQ_READY_MESSAGES', 'MQ 就绪积压数');
    case 'MQ_DLQ_MESSAGES':
      return t('infra.alert.metric.MQ_DLQ_MESSAGES', 'MQ 死信消息数');
    case 'OUTBOX_DEAD_COUNT':
      return t('infra.alert.metric.OUTBOX_DEAD_COUNT', 'Outbox 死信事件数');
    case 'ROUTE_ERROR_RATE':
      return t('infra.alert.metric.ROUTE_ERROR_RATE', '路由错误率 (%)');
    default:
      return metricKey || '—';
  }
}

export function formatAlertOperatorLabel(t: TranslateFn, operator?: string | null): string {
  switch (operator) {
    case 'GT':
      return t('infra.alert.operator.GT', '大于 (>)');
    case 'GTE':
      return t('infra.alert.operator.GTE', '大于等于 (>=)');
    case 'EQ':
      return t('infra.alert.operator.EQ', '等于 (==)');
    default:
      return operator || '—';
  }
}

export function formatAlertOperatorSymbol(operator?: string | null): string {
  switch (operator) {
    case 'GT':
      return '>';
    case 'GTE':
      return '>=';
    case 'EQ':
      return '==';
    default:
      return operator || '—';
  }
}

export function formatAlertChannelLabel(t: TranslateFn, channel?: string | null): string {
  switch (channel) {
    case 'IN_APP':
      return t('infra.alert.channel.IN_APP', '站内通知');
    case 'WEBHOOK':
      return t('infra.alert.channel.WEBHOOK', 'Webhook 回调');
    default:
      return channel || '—';
  }
}

export function formatAlertMetricValue(metricKey: AlertMetricKey | string, value: number): string {
  if (!Number.isFinite(value)) return '—';
  if (metricKey === 'ROUTE_ERROR_RATE') {
    return `${value.toFixed(2)}%`;
  }
  return Number.isInteger(value) ? String(value) : value.toFixed(2);
}

export function alertSeverityTone(severity?: AlertSeverity | string | null): StatusTone {
  const upper = String(severity ?? '').toUpperCase();
  if (upper === 'CRITICAL') return 'error';
  if (upper === 'WARNING') return 'warning';
  return 'neutral';
}

export function alertEventStatusTone(status?: AlertEventStatus | string | null): StatusTone {
  const upper = String(status ?? '').toUpperCase();
  if (upper === 'FIRING') return 'error';
  if (upper === 'ACKNOWLEDGED') return 'warning';
  if (upper === 'RESOLVED') return 'success';
  return 'neutral';
}

export function AlertSeverityBadge({severity, t}: {severity?: AlertSeverity | string | null; t: TranslateFn}) {
  const upper = String(severity ?? '').toUpperCase();
  const label =
    upper === 'CRITICAL'
      ? t('infra.alert.severity.CRITICAL', '严重 (CRITICAL)')
      : upper === 'WARNING'
        ? t('infra.alert.severity.WARNING', '警告 (WARNING)')
        : upper || 'UNKNOWN';
  return <StatusTag tone={alertSeverityTone(upper)} label={label} />;
}

export function AlertEventStatusBadge({status, t}: {status?: AlertEventStatus | string | null; t: TranslateFn}) {
  const upper = String(status ?? '').toUpperCase();
  const label =
    upper === 'FIRING'
      ? t('infra.alert.status.FIRING', '触发中 (FIRING)')
      : upper === 'ACKNOWLEDGED'
        ? t('infra.alert.status.ACKNOWLEDGED', '已确认 (ACKNOWLEDGED)')
        : upper === 'RESOLVED'
          ? t('infra.alert.status.RESOLVED', '已恢复 (RESOLVED)')
          : upper || 'UNKNOWN';
  return <StatusTag tone={alertEventStatusTone(upper)} label={label} />;
}
