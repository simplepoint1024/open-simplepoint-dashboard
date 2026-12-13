import {get, post, put} from '@simplepoint/shared/api/methods';
import {request} from '@simplepoint/shared/api/client';

export type WidgetKind = 'KPI' | 'BREAKDOWN' | 'ALERT_LIST';
export type Aggregation = 'COUNT' | 'SUM' | 'AVG' | 'MIN' | 'MAX';
export type Tone = 'DEFAULT' | 'PRIMARY' | 'SUCCESS' | 'WARNING' | 'DANGER';
export type SortDirection = 'ASC' | 'DESC';

export type RecordFilterOperator =
  | 'AND'
  | 'OR'
  | 'NOT'
  | 'EQUALS'
  | 'NOT_EQUALS'
  | 'IN'
  | 'NOT_IN'
  | 'LIKE'
  | 'NOT_LIKE'
  | 'GREATER_THAN'
  | 'LESS_THAN'
  | 'GREATER_THAN_OR_EQUAL'
  | 'LESS_THAN_OR_EQUAL'
  | 'BETWEEN'
  | 'NOT_BETWEEN'
  | 'IS_NULL'
  | 'IS_NOT_NULL';

export interface RecordFilter {
  operator: RecordFilterOperator;
  fieldId?: string | null;
  values?: unknown[];
  children?: RecordFilter[];
}

export interface WidgetSpec {
  widgetId: string;
  title: string;
  kind: WidgetKind;
  applicationId: string;
  pageId: string;
  aggregation?: Aggregation;
  metricFieldId?: string | null;
  groupByFieldId?: string | null;
  displayFieldIds?: string[];
  filter?: RecordFilter | null;
  sortFieldId?: string | null;
  sortDirection?: SortDirection | null;
  limit?: number | null;
  unit?: string | null;
  tone?: Tone | null;
  span?: number | null;
}

export interface DashboardDefinition {
  widgets: WidgetSpec[];
}

export interface SaveDashboardCommand {
  code: string;
  name: string;
  description?: string | null;
  sortOrder?: number | null;
  definition: DashboardDefinition;
}

export interface DashboardView {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  sortOrder: number;
  definition: DashboardDefinition;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface BreakdownBucket {
  key: string;
  label: string;
  count: number;
  value?: number | string | null;
  share?: number | string | null;
}

export interface ColumnMeta {
  fieldId: string;
  label: string;
  type: string;
}

export interface WidgetResult {
  widgetId: string;
  title: string;
  kind: WidgetKind;
  applicationId: string;
  pageId: string;
  applicationName?: string | null;
  pageName?: string | null;
  aggregation?: Aggregation | null;
  unit?: string | null;
  tone: Tone;
  span: number;
  accessible: boolean;
  errorReason?: string | null;
  recordCount: number;
  truncated: boolean;
  value?: number | string | null;
  buckets: BreakdownBucket[];
  columns: ColumnMeta[];
  rows: Record<string, unknown>[];
}

export interface DashboardEvaluationView {
  dashboardId: string;
  code: string;
  name: string;
  description?: string | null;
  evaluatedAt: string;
  widgets: WidgetResult[];
}

export interface AnalyticsChoiceOption {
  value: string;
  label: string;
}

export interface AnalyticsFieldOption {
  fieldId: string;
  label: string;
  type: string;
  numeric: boolean;
  groupable: boolean;
  choices?: AnalyticsChoiceOption[];
}

export interface AnalyticsTargetPage {
  applicationId: string;
  applicationName: string;
  pageId: string;
  pageName: string;
  formId: string;
  formName: string;
  fields: AnalyticsFieldOption[];
}

export interface AnalyticsCapabilities {
  canManage: boolean;
}

const BASE = '/app/analytics';

export function fetchAnalyticsCapabilities(signal?: AbortSignal) {
  return get<AnalyticsCapabilities>(`${BASE}/capabilities`, undefined, {signal, notifyOnError: false});
}

export function fetchDashboards(signal?: AbortSignal) {
  return get<DashboardView[]>(`${BASE}/dashboards`, undefined, {signal});
}

export function createDashboard(command: SaveDashboardCommand, signal?: AbortSignal) {
  return post<DashboardView>(`${BASE}/dashboards`, command, {signal, notifyOnError: false});
}

export function updateDashboard(id: string, command: SaveDashboardCommand, signal?: AbortSignal) {
  return put<DashboardView>(`${BASE}/dashboards/${encodeURIComponent(id)}`, command, {signal, notifyOnError: false});
}

export function deleteDashboard(id: string, signal?: AbortSignal) {
  return request<void>(`${BASE}/dashboards/${encodeURIComponent(id)}`, {method: 'DELETE', signal, notifyOnError: false});
}

export function evaluateDashboard(id: string, signal?: AbortSignal) {
  return post<DashboardEvaluationView>(`${BASE}/dashboards/${encodeURIComponent(id)}/evaluate`, {}, {signal});
}

export function fetchAnalyticsTargets(signal?: AbortSignal) {
  return get<AnalyticsTargetPage[]>(`${BASE}/targets`, undefined, {signal});
}

export function formatMetricNumber(value: number | string | null | undefined): string {
  if (value == null || value === '') return '0';
  const num = Number(value);
  if (!Number.isFinite(num)) return String(value);
  return new Intl.NumberFormat('zh-CN', {maximumFractionDigits: 2}).format(num);
}
