import {request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {RawPage} from '@simplepoint/shared/types/request';
import {contextPath} from '@/services';

export const INFRA_BASE = `${contextPath}/infra`;

export type ProviderCategory = 'MESSAGE_BROKER' | 'SERVICE_REGISTRY' | 'CONFIG_CENTER';
export type ConfigFormat = 'PROPERTIES' | 'YAML' | 'JSON' | 'TEXT';
export type HealthStatus = 'UP' | 'DEGRADED' | 'DOWN' | 'UNKNOWN';
export type RouteLayer = 'RPC' | 'HTTP' | 'GATEWAY';

export interface InfraCapabilities {
  scopeType: string;
  canViewCockpit: boolean;
  canViewProviders: boolean;
  canManageProviders: boolean;
  canViewServices: boolean;
  canViewRoutes: boolean;
  canRefreshRoutes: boolean;
  canViewMq: boolean;
  canOperateMq: boolean;
  canReplayEvents: boolean;
  canViewConfig: boolean;
  canEditConfig: boolean;
  canDeleteConfig: boolean;
  canRollbackConfig: boolean;
  canRefreshConfig: boolean;
}

export interface ProviderAdapterDescriptor {
  category: ProviderCategory;
  providerType: string;
  displayName: string;
  implemented: boolean;
  supportsWrite: boolean;
  description: string;
}

export interface ProviderConfigRow {
  id: string;
  code: string;
  name: string;
  category: ProviderCategory;
  providerType: string;
  endpoint?: string | null;
  username?: string | null;
  hasSecret: boolean;
  namespaceOrVhost?: string | null;
  enabled: boolean;
  defaultProvider: boolean;
  healthStatus: HealthStatus;
  lastCheckedAt?: string | null;
  lastError?: string | null;
  optionsJson?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface SaveProviderConfigPayload {
  code: string;
  name: string;
  category: ProviderCategory;
  providerType: string;
  endpoint?: string;
  username?: string;
  secret?: string;
  namespaceOrVhost?: string;
  optionsJson?: string;
  enabled?: boolean;
  defaultProvider?: boolean;
}

export interface ProviderConnectionTestResult {
  providerCode: string;
  providerType: string;
  status: HealthStatus;
  latencyMs: number;
  message: string;
  checkedAt: string;
}

export interface ServiceInstanceRow {
  serviceId: string;
  instanceId: string;
  host: string;
  port: number;
  secure: boolean;
  uri: string;
  healthStatus: HealthStatus;
  capabilities: string[];
  metadata: Record<string, string>;
}

export interface ServiceSummaryRow {
  serviceId: string;
  healthStatus: HealthStatus;
  healthyInstances: number;
  totalInstances: number;
  rpcCapabilityCount: number;
  providerType: string;
  tags: string[];
  instances: ServiceInstanceRow[];
}

export interface ServiceInstanceMetrics {
  serviceId: string;
  instanceId: string;
  healthStatus: HealthStatus;
  jvmMemoryUsedMb?: number | null;
  jvmMemoryMaxMb?: number | null;
  processCpuUsage?: number | null;
  uptimeSeconds?: number | null;
  liveThreads?: number | null;
  healthDetails: Record<string, unknown>;
  checkedAt: string;
}

export interface ServiceRouteRow {
  layer: RouteLayer;
  serviceId: string;
  routeKey: string;
  target: string;
  method?: string | null;
  source: string;
  overrideActive: boolean;
  totalCalls: number;
  failedCalls: number;
  avgLatencyMs: number;
  lastError?: string | null;
}

export interface BrokerOverview {
  providerCode: string;
  providerType: string;
  status: HealthStatus;
  clusterName: string;
  version: string;
  nodeCount: number;
  queueCount: number;
  exchangeCount: number;
  connectionCount: number;
  channelCount: number;
  consumerCount: number;
  messagesReady: number;
  messagesUnacknowledged: number;
  publishRatePerSec: number;
  deliverRatePerSec: number;
  message: string;
  checkedAt: string;
}

export interface BrokerQueueRow {
  vhost: string;
  name: string;
  queueType: string;
  state: string;
  durable: boolean;
  messagesReady: number;
  messagesUnacknowledged: number;
  consumers: number;
  node?: string | null;
}

export interface BrokerExchangeRow {
  vhost: string;
  name: string;
  type: string;
  durable: boolean;
  autoDelete: boolean;
  internal: boolean;
}

export interface BrokerBindingRow {
  vhost: string;
  source: string;
  destination: string;
  destinationType: string;
  routingKey: string;
}

export interface BrokerMessageItem {
  exchange: string;
  routingKey: string;
  redelivered: boolean;
  payloadBytes: number;
  payloadEncoding: string;
  payload: string;
  properties: Record<string, unknown>;
}

export interface EventJobRow {
  id: string;
  owner: string;
  direction: string;
  subscription: string;
  eventId: string;
  state: string;
  attempts: number;
  lastError?: string | null;
  nextAt?: string | null;
  createdAt: string;
}

export interface EventQuarantineRow {
  id: string;
  owner: string;
  subscription: string;
  originalBytes: number;
  bodyPreview: string;
  createdAt: string;
}

export interface EventReplayAuditRow {
  id: string;
  jobId: string;
  actor: string;
  reason: string;
  createdAt: string;
}

export interface EventLedgerSummary {
  tablesAvailable: boolean;
  outboxPending: number;
  outboxProcessing: number;
  outboxDead: number;
  inboxPending: number;
  inboxProcessing: number;
  inboxDead: number;
  quarantineCount: number;
}

export interface ConfigItemSummaryRow {
  providerCode: string;
  namespace: string;
  groupName: string;
  dataId: string;
  format: ConfigFormat;
  latestVersion: number;
  containsSensitiveKeys: boolean;
  updatedAt?: string | null;
  updatedBy?: string | null;
}

export interface ConfigItemDetail {
  providerCode: string;
  namespace: string;
  groupName: string;
  dataId: string;
  format: ConfigFormat;
  content: string;
  masked: boolean;
  latestVersion: number;
  contentSha256: string;
  updatedAt?: string | null;
  updatedBy?: string | null;
}

export interface ConfigRevisionItem {
  id: string;
  providerCode: string;
  namespace: string;
  groupName: string;
  dataId: string;
  format: ConfigFormat;
  versionNo: number;
  content: string;
  contentSha256: string;
  action: string;
  changeSummary?: string | null;
  operatorId?: string | null;
  operatorName?: string | null;
  createdAt: string;
}

export interface ConfigDiffLine {
  type: 'UNCHANGED' | 'ADDED' | 'REMOVED';
  lineNumber: number;
  text: string;
}

export interface ConfigDiffView {
  fromVersion: number;
  toVersion: number;
  fromContent: string;
  toContent: string;
  lines: ConfigDiffLine[];
}

export interface InfraMonitoringSnapshot {
  totalServices: number;
  healthyServices: number;
  totalInstances: number;
  healthyInstances: number;
  rpcRouteCount: number;
  httpRouteCount: number;
  gatewayRouteCount: number;
  rpcTotalCalls: number;
  rpcFailedCalls: number;
  brokerOverview: BrokerOverview;
  eventLedger: EventLedgerSummary;
  recentConfigChangeCount: number;
  recentConfigChanges: ConfigRevisionItem[];
  services: ServiceSummaryRow[];
  collectedAt: string;
}

export type AlertMetricKey =
  'SERVICE_DOWN_COUNT' | 'MQ_READY_MESSAGES' | 'MQ_DLQ_MESSAGES' | 'OUTBOX_DEAD_COUNT' | 'ROUTE_ERROR_RATE';

export type AlertOperator = 'GT' | 'GTE' | 'EQ';
export type AlertSeverity = 'WARNING' | 'CRITICAL';
export type AlertEventStatus = 'FIRING' | 'RESOLVED' | 'ACKNOWLEDGED';
export type AlertNotifyChannel = 'IN_APP' | 'WEBHOOK';

export interface MetricSnapshotPoint {
  id: string;
  capturedAt: string;
  servicesTotal: number;
  servicesUp: number;
  servicesDegraded: number;
  servicesDown: number;
  routeCount: number;
  routeErrorRate: number;
  mqQueuesTotal: number;
  mqMessagesReady: number;
  mqMessagesUnacked: number;
  mqDlqMessages: number;
  outboxPending: number;
  outboxDead: number;
}

export interface AlertEvaluationSummary {
  snapshot: MetricSnapshotPoint;
  evaluatedRules: number;
  firedCount: number;
  resolvedCount: number;
  suppressedByCooldownCount: number;
  dispatchedNotifications: number;
}

export interface AlertRuleRow {
  id: string;
  code: string;
  name: string;
  metricKey: AlertMetricKey;
  operator: AlertOperator;
  thresholdValue: number;
  severity: AlertSeverity;
  cooldownMinutes: number;
  notifyChannels: string[];
  webhookUrl?: string | null;
  enabled: boolean;
  lastTriggeredAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface SaveAlertRulePayload {
  code: string;
  name: string;
  metricKey: AlertMetricKey;
  operator: AlertOperator;
  thresholdValue: number;
  severity: AlertSeverity;
  cooldownMinutes?: number;
  notifyChannels?: string[];
  webhookUrl?: string;
  enabled?: boolean;
}

export interface AlertEventRow {
  id: string;
  ruleId: string;
  ruleCode: string;
  ruleName: string;
  metricKey: AlertMetricKey;
  metricValue: number;
  thresholdValue: number;
  severity: AlertSeverity;
  status: AlertEventStatus;
  message: string;
  triggeredAt: string;
  resolvedAt?: string | null;
  acknowledgedBy?: string | null;
  acknowledgedAt?: string | null;
}

export interface AlertTableSchemaResponse {
  schema: Record<string, unknown>;
  buttons: Array<Record<string, unknown>>;
}

export const INFRA_ALERT_RULES_ENDPOINT = `${INFRA_BASE}/alerts/rules`;
export const INFRA_ALERT_EVENTS_ENDPOINT = `${INFRA_BASE}/alerts/events`;

export const fetchInfraCapabilities = (signal?: AbortSignal) =>
  get<InfraCapabilities>(`${INFRA_BASE}/capabilities`, undefined, {signal, notifyOnError: false});

export const fetchInfraAdapters = (category?: ProviderCategory, signal?: AbortSignal) =>
  get<ProviderAdapterDescriptor[]>(`${INFRA_BASE}/adapters`, category ? {category} : undefined, {
    signal,
    notifyOnError: false,
  });

export const fetchInfraSnapshot = (signal?: AbortSignal) =>
  get<InfraMonitoringSnapshot>(`${INFRA_BASE}/snapshot`, undefined, {signal, notifyOnError: false});

export const createInfraProvider = (payload: SaveProviderConfigPayload) =>
  post<ProviderConfigRow>(`${INFRA_BASE}/providers`, payload);

export const updateInfraProvider = (id: string, payload: SaveProviderConfigPayload) =>
  put<ProviderConfigRow>(`${INFRA_BASE}/providers/${encodeURIComponent(id)}`, payload);

export const deleteInfraProvider = (id: string) =>
  request<{deleted: boolean; id: string}>(`${INFRA_BASE}/providers/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  });

export const testInfraProvider = (id: string) =>
  post<ProviderConnectionTestResult>(`${INFRA_BASE}/providers/${encodeURIComponent(id)}/test`, {});

export const fetchServiceInstances = (serviceId: string, signal?: AbortSignal) =>
  get<ServiceInstanceRow[]>(`${INFRA_BASE}/services/${encodeURIComponent(serviceId)}/instances`, undefined, {
    signal,
    notifyOnError: false,
  });

export const probeServiceInstanceMetrics = (serviceId: string, instanceId: string, signal?: AbortSignal) =>
  get<ServiceInstanceMetrics>(
    `${INFRA_BASE}/services/${encodeURIComponent(serviceId)}/instances/${encodeURIComponent(instanceId)}/metrics`,
    undefined,
    {signal, notifyOnError: false},
  );

export const refreshServiceRouteCache = (reason: string) =>
  post<{refreshed: boolean; evictedEntries: number}>(`${INFRA_BASE}/routes/refresh-cache`, {reason});

export const fetchBrokerExchanges = (signal?: AbortSignal) =>
  get<BrokerExchangeRow[]>(`${INFRA_BASE}/mq/exchanges`, undefined, {signal, notifyOnError: false});

export const fetchBrokerBindings = (target?: string, signal?: AbortSignal) =>
  get<BrokerBindingRow[]>(`${INFRA_BASE}/mq/bindings`, target ? {target} : undefined, {signal, notifyOnError: false});

export const peekBrokerQueue = (vhost: string, queue: string, limit = 10, signal?: AbortSignal) =>
  get<BrokerMessageItem[]>(`${INFRA_BASE}/mq/peek`, {vhost, queue, limit}, {signal, notifyOnError: false});

export const publishBrokerMessage = (payload: {
  vhost?: string;
  exchange: string;
  routingKey: string;
  payload: string;
  contentType?: string;
  reason: string;
}) => post<{routed: boolean}>(`${INFRA_BASE}/mq/publish`, payload);

export const purgeBrokerQueue = (payload: {vhost?: string; queue: string; reason: string}) =>
  post<{purged: boolean; purgedCount: number}>(`${INFRA_BASE}/mq/purge`, payload);

export const fetchEventQuarantine = (page: number, size: number, signal?: AbortSignal) =>
  get<RawPage<EventQuarantineRow>>(`${INFRA_BASE}/events/quarantine`, {page, size}, {signal, notifyOnError: false});

export const fetchEventReplays = (page: number, size: number, signal?: AbortSignal) =>
  get<RawPage<EventReplayAuditRow>>(`${INFRA_BASE}/events/replays`, {page, size}, {signal, notifyOnError: false});

export const replayDeadEvents = (jobIds: string[], reason: string) =>
  post<{requested: number; replayed: number; replayedIds: string[]}>(`${INFRA_BASE}/events/replay`, {jobIds, reason});

export const fetchConfigItemDetail = (
  params: {providerCode?: string; namespace: string; groupName: string; dataId: string; revealSecrets?: boolean},
  signal?: AbortSignal,
) => get<ConfigItemDetail>(`${INFRA_BASE}/config/item`, params, {signal, notifyOnError: false});

export const saveConfigItem = (payload: {
  providerCode?: string;
  namespace: string;
  groupName: string;
  dataId: string;
  format: ConfigFormat;
  content: string;
  changeSummary: string;
}) => put<ConfigItemDetail>(`${INFRA_BASE}/config/item`, payload);

export const deleteConfigItem = (params: {
  providerCode?: string;
  namespace: string;
  groupName: string;
  dataId: string;
  reason: string;
}) =>
  request<{deleted: boolean; dataId: string}>(`${INFRA_BASE}/config/item`, {
    method: 'DELETE',
    params,
  });

export const fetchConfigRevisions = (
  params: {providerCode?: string; namespace: string; groupName: string; dataId: string},
  signal?: AbortSignal,
) => get<ConfigRevisionItem[]>(`${INFRA_BASE}/config/revisions`, params, {signal, notifyOnError: false});

export const fetchConfigDiff = (
  params: {
    providerCode?: string;
    namespace: string;
    groupName: string;
    dataId: string;
    fromVersion: number;
    toVersion: number;
  },
  signal?: AbortSignal,
) => get<ConfigDiffView>(`${INFRA_BASE}/config/diff`, params, {signal, notifyOnError: false});

export const rollbackConfigItem = (payload: {
  providerCode?: string;
  namespace: string;
  groupName: string;
  dataId: string;
  targetVersion: number;
  reason: string;
}) => post<ConfigItemDetail>(`${INFRA_BASE}/config/rollback`, payload);

export const triggerConfigRefresh = (payload: {providerCode?: string; targetService?: string; reason: string}) =>
  post<{providerCode: string; targetService?: string | null; accepted: boolean; message: string}>(
    `${INFRA_BASE}/config/refresh`,
    payload,
  );

export const fetchInfraCockpitHistory = (hours = 24, signal?: AbortSignal) =>
  get<MetricSnapshotPoint[]>(`${INFRA_BASE}/cockpit/history`, {hours}, {signal, notifyOnError: false});

export const evaluateInfraAlerts = () => post<AlertEvaluationSummary>(`${INFRA_BASE}/alerts/evaluate`, {});

export const fetchInfraAlertRules = (params?: Record<string, unknown>, signal?: AbortSignal) =>
  get<RawPage<AlertRuleRow>>(INFRA_ALERT_RULES_ENDPOINT, params, {signal, notifyOnError: false});

export const fetchInfraAlertRulesSchema = (signal?: AbortSignal) =>
  get<AlertTableSchemaResponse>(`${INFRA_ALERT_RULES_ENDPOINT}/schema`, undefined, {signal, notifyOnError: false});

export const createInfraAlertRule = (payload: SaveAlertRulePayload) =>
  post<AlertRuleRow>(INFRA_ALERT_RULES_ENDPOINT, payload);

export const updateInfraAlertRule = (id: string, payload: SaveAlertRulePayload) =>
  put<AlertRuleRow>(`${INFRA_ALERT_RULES_ENDPOINT}/${encodeURIComponent(id)}`, payload);

export const deleteInfraAlertRule = (id: string) =>
  request<{deleted: boolean; id: string}>(`${INFRA_ALERT_RULES_ENDPOINT}/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  });

export const fetchInfraAlertEvents = (params?: Record<string, unknown>, signal?: AbortSignal) =>
  get<RawPage<AlertEventRow>>(INFRA_ALERT_EVENTS_ENDPOINT, params, {signal, notifyOnError: false});

export const fetchInfraAlertEventsSchema = (signal?: AbortSignal) =>
  get<AlertTableSchemaResponse>(`${INFRA_ALERT_EVENTS_ENDPOINT}/schema`, undefined, {signal, notifyOnError: false});

export const acknowledgeInfraAlertEvent = (id: string, note?: string) =>
  post<AlertEventRow>(`${INFRA_ALERT_EVENTS_ENDPOINT}/${encodeURIComponent(id)}/acknowledge`, note ? {note} : {});
