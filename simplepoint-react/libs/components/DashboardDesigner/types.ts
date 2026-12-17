export type WidgetKind = 'KPI' | 'BREAKDOWN' | 'TREND' | 'GAUGE' | 'ALERT_LIST' | 'SECTION';

export type ChartType =
  | 'NUMBER'
  | 'SPARKLINE'
  | 'PROGRESS'
  | 'BAR'
  | 'HORIZONTAL_BAR'
  | 'PIE'
  | 'DONUT'
  | 'FUNNEL'
  | 'RADAR'
  | 'TREEMAP'
  | 'LINE'
  | 'AREA'
  | 'GAUGE'
  | 'RING';

export type TimeGranularity = 'DAY' | 'WEEK' | 'MONTH' | 'QUARTER' | 'YEAR';

export type DateRangePreset = 'ALL' | 'LAST_7_DAYS' | 'LAST_30_DAYS' | 'THIS_MONTH' | 'THIS_QUARTER' | 'THIS_YEAR';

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
  applicationId?: string | null;
  pageId?: string | null;
  aggregation?: Aggregation | null;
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
  chartType?: ChartType | null;
  timeFieldId?: string | null;
  timeGranularity?: TimeGranularity | null;
  targetValue?: number | string | null;
  subtitle?: string | null;
}

export interface DashboardDefinition {
  widgets: WidgetSpec[];
}

export interface DashboardMeta {
  code: string;
  name: string;
  description?: string | null;
  sortOrder?: number | null;
}

export interface SaveDashboardCommand extends DashboardMeta {
  definition: DashboardDefinition;
}

export type DashboardStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';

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
  status?: DashboardStatus;
  resourceId?: string | null;
  resourceCode?: string | null;
  managedKey?: string | null;
  lifecycleGeneration?: number;
  navDirectoryId?: string | null;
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
  applicationId?: string | null;
  pageId?: string | null;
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
  chartType?: ChartType | null;
  timeGranularity?: TimeGranularity | null;
  targetValue?: number | string | null;
  subtitle?: string | null;
  /** Optional plugin drill-through route (e.g. /invoice/pool, /invoice/risks). */
  drillRoute?: string | null;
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
  temporal?: boolean;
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

export interface DashboardDiagnostic {
  widgetId: string;
  widgetTitle: string;
  severity: 'error' | 'warning';
  message: string;
}

export function isTemporalField(field: AnalyticsFieldOption): boolean {
  return field.temporal === true || field.type === 'DATE' || field.type === 'DATETIME';
}

export function formatMetricNumber(value: number | string | null | undefined): string {
  if (value == null || value === '') return '0';
  const num = Number(value);
  if (!Number.isFinite(num)) return String(value);
  return new Intl.NumberFormat('zh-CN', {maximumFractionDigits: 2}).format(num);
}

export function formatCompactNumber(value: number | string | null | undefined): string {
  if (value == null || value === '') return '0';
  const num = Number(value);
  if (!Number.isFinite(num)) return String(value);
  const abs = Math.abs(num);
  if (abs >= 1e8) return `${(num / 1e8).toFixed(1).replace(/\.0$/, '')}亿`;
  if (abs >= 1e4) return `${(num / 1e4).toFixed(1).replace(/\.0$/, '')}万`;
  return formatMetricNumber(num);
}

export function targetKeyOf(applicationId?: string | null, pageId?: string | null): string {
  if (!applicationId || !pageId) return '';
  return `${applicationId}::${pageId}`;
}
