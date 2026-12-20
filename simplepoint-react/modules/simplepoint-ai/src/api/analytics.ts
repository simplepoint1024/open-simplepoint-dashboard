import {get, post, put} from '@simplepoint/shared/api/methods';
import {contextPath} from '@/services';

export type CostAttributionGroupBy = 'MODEL' | 'DEPARTMENT' | 'DAY' | 'PROVIDER';
export type ModelCircuitState = 'CLOSED' | 'OPEN' | 'HALF_OPEN';

export interface AiAnalyticsCapabilitiesView {
  scopeType: string;
  tenantId?: string | null;
  canView: boolean;
  canExport: boolean;
  canManageResilience: boolean;
}

export interface CostAttributionRow {
  groupKey: string;
  groupLabel: string;
  calls: number;
  succeededCalls: number;
  failedCalls: number;
  fallbackCalls: number;
  successRate: number;
  avgLatencyMs: number;
  inputTokens: number;
  outputTokens: number;
  totalTokens: number;
  estimatedCost: number | string;
  currency: string;
}

export interface CostAttributionReport {
  scopeType: string;
  tenantId?: string | null;
  days: number;
  groupBy: CostAttributionGroupBy;
  from: string;
  to: string;
  totalCalls: number;
  succeededCalls: number;
  failedCalls: number;
  fallbackCalls: number;
  successRate: number;
  avgLatencyMs: number;
  totalInputTokens: number;
  totalOutputTokens: number;
  totalTokens: number;
  estimatedCost: number | string;
  currency: string;
  groups: CostAttributionRow[];
}

export interface ModelCircuitHealthView {
  modelDefinitionId: string;
  modelId: string;
  displayName: string;
  providerId: string;
  providerName: string;
  modelType: string;
  enabled: boolean;
  available: boolean;
  state: ModelCircuitState;
  healthStatus: string;
  consecutiveFailures: number;
  totalFailures: number;
  totalSuccesses: number;
  slowCallCount: number;
  lastLatencyMs?: number | null;
  openUntil?: string | null;
  lastFailureAt?: string | null;
  lastErrorSummary?: string | null;
  fallbackModelIds: string[];
  circuitErrorThreshold: number;
  circuitOpenSeconds: number;
  latencyThresholdMs: number;
}

export interface ModelResilienceUpdateRequest {
  fallbackModelIds?: string[] | null;
  circuitErrorThreshold?: number | null;
  circuitOpenSeconds?: number | null;
  latencyThresholdMs?: number | null;
}

export const ANALYTICS_BASE = `${contextPath}/analytics`;

export const fetchAnalyticsCapabilities = (signal?: AbortSignal) =>
  get<AiAnalyticsCapabilitiesView>(`${ANALYTICS_BASE}/capabilities`, undefined, {signal, notifyOnError: false});

export const fetchCostAttribution = (
  days: number,
  groupBy: CostAttributionGroupBy,
  signal?: AbortSignal,
) =>
  get<CostAttributionReport>(
    `${ANALYTICS_BASE}/cost-attribution`,
    {days, groupBy},
    {signal, notifyOnError: false},
  );

export async function downloadCostAttributionCsv(
  days: number,
  groupBy: CostAttributionGroupBy,
): Promise<void> {
  const blob = await get<Blob>(
    `${ANALYTICS_BASE}/cost-attribution/export`,
    {days, groupBy},
    {responseType: 'blob', notifyOnError: false},
  );
  const fileName = `ai-cost-attribution-${groupBy.toLowerCase()}-${Math.max(1, days)}d.csv`;
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = fileName;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export const fetchCircuitHealth = (signal?: AbortSignal) =>
  get<ModelCircuitHealthView[]>(`${ANALYTICS_BASE}/circuit-health`, undefined, {
    signal,
    notifyOnError: false,
  });

export const updateModelResilience = (
  modelDefinitionId: string,
  payload: ModelResilienceUpdateRequest,
) =>
  put<ModelCircuitHealthView>(
    `${ANALYTICS_BASE}/circuit-health/${encodeURIComponent(modelDefinitionId)}/resilience`,
    payload,
    {notifyOnError: false},
  );

export const resetModelCircuit = (modelDefinitionId: string) =>
  post<ModelCircuitHealthView>(
    `${ANALYTICS_BASE}/circuit-health/${encodeURIComponent(modelDefinitionId)}/reset`,
    {},
    {notifyOnError: false},
  );
