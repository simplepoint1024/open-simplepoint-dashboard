import type {
  AnalyticsTargetPage,
  DashboardDefinition,
  DashboardEvaluationView,
  DashboardView,
  DateRangePreset,
  SaveDashboardCommand,
  WidgetResult,
  WidgetSpec,
} from '@simplepoint/components/DashboardDesigner/types';
import type {LocalizedText as LocalizedTextValue} from '@simplepoint/shared/i18n/localizedText';
import {request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';

export type {
  Aggregation,
  AnalyticsChoiceOption,
  AnalyticsFieldOption,
  AnalyticsTargetPage,
  BreakdownBucket,
  ChartType,
  ColumnMeta,
  DashboardDefinition,
  DashboardEvaluationView,
  DashboardMeta,
  DashboardStatus,
  DashboardView,
  DateRangePreset,
  RecordFilter,
  RecordFilterOperator,
  SaveDashboardCommand,
  SortDirection,
  TimeGranularity,
  Tone,
  WidgetKind,
  WidgetResult,
  WidgetSpec,
} from '@simplepoint/components/DashboardDesigner/types';
export {formatMetricNumber} from '@simplepoint/components/DashboardDesigner/types';

export interface AnalyticsCapabilities {
  canView?: boolean;
  canManage: boolean;
  canCreate?: boolean;
  canEdit?: boolean;
  canDelete?: boolean;
  canPublish?: boolean;
  canNavigate?: boolean;
}

export interface AnalyticsNavDirectoryView {
  id: string;
  parentId?: string | null;
  code: string;
  name: string;
  nameLocalization?: LocalizedTextValue | null;
  icon?: string | null;
  sortOrder: number;
}

export interface AnalyticsNavPlacementView {
  dashboardId: string;
  code: string;
  name: string;
  resourceCode?: string | null;
  directoryId?: string | null;
  sortOrder: number;
}

export interface AnalyticsNavigationView {
  rootName: string;
  rootNameLocalization?: LocalizedTextValue | null;
  rootIcon?: string | null;
  tenantParentCode?: string | null;
  navigationRevision: number;
  directories: AnalyticsNavDirectoryView[];
  placements: AnalyticsNavPlacementView[];
}

export interface SaveAnalyticsNavigationCommand {
  rootName: string;
  rootNameLocalization?: LocalizedTextValue | null;
  rootIcon?: string | null;
  tenantParentCode?: string | null;
  directories: Array<{
    id?: string | null;
    parentId?: string | null;
    name: string;
    nameLocalization?: LocalizedTextValue | null;
    icon?: string | null;
    sortOrder?: number | null;
  }>;
  placements: Array<{
    dashboardId: string;
    directoryId?: string | null;
    sortOrder?: number | null;
  }>;
}

export interface AnalyticsParentDirectoryOptionView {
  id: string;
  code: string;
  name: string;
  nameLocalization?: LocalizedTextValue | null;
  icon?: string | null;
}

const BASE = '/app/analytics';

export function fetchAnalyticsCapabilities(signal?: AbortSignal) {
  return get<AnalyticsCapabilities>(`${BASE}/capabilities`, undefined, {signal, notifyOnError: false});
}

export function fetchDashboards(signal?: AbortSignal) {
  return get<DashboardView[]>(`${BASE}/dashboards`, undefined, {signal});
}

export function fetchDashboard(id: string, signal?: AbortSignal) {
  return get<DashboardView>(`${BASE}/dashboards/${encodeURIComponent(id)}`, undefined, {
    signal,
    notifyOnError: false,
  });
}

export function createDashboard(command: SaveDashboardCommand, signal?: AbortSignal) {
  return post<DashboardView>(`${BASE}/dashboards`, command, {signal, notifyOnError: false});
}

export function updateDashboard(id: string, command: SaveDashboardCommand, signal?: AbortSignal) {
  return put<DashboardView>(`${BASE}/dashboards/${encodeURIComponent(id)}`, command, {signal, notifyOnError: false});
}

export function publishDashboard(id: string, signal?: AbortSignal) {
  return post<DashboardView>(
    `${BASE}/dashboards/${encodeURIComponent(id)}/publish`,
    {},
    {signal, notifyOnError: false},
  );
}

export function archiveDashboard(id: string, signal?: AbortSignal) {
  return post<DashboardView>(
    `${BASE}/dashboards/${encodeURIComponent(id)}/archive`,
    {},
    {signal, notifyOnError: false},
  );
}

export function deleteDashboard(id: string, signal?: AbortSignal) {
  return request<void>(`${BASE}/dashboards/${encodeURIComponent(id)}`, {method: 'DELETE', signal, notifyOnError: false});
}

export function evaluateDashboard(id: string, dateRange: DateRangePreset = 'ALL', signal?: AbortSignal) {
  return post<DashboardEvaluationView>(
    `${BASE}/dashboards/${encodeURIComponent(id)}/evaluate`,
    {dateRange},
    {signal},
  );
}

export function previewWidget(spec: WidgetSpec, signal?: AbortSignal) {
  return post<WidgetResult>(`${BASE}/widgets/preview`, spec, {signal, notifyOnError: false});
}

export function previewDashboard(definition: DashboardDefinition, signal?: AbortSignal) {
  return post<DashboardEvaluationView>(`${BASE}/dashboards/preview`, definition, {signal, notifyOnError: false});
}

export function fetchAnalyticsTargets(signal?: AbortSignal) {
  return get<AnalyticsTargetPage[]>(`${BASE}/targets`, undefined, {signal});
}

export function fetchAnalyticsNavigation(signal?: AbortSignal) {
  return get<AnalyticsNavigationView>(`${BASE}/navigation`, undefined, {signal, notifyOnError: false});
}

export function saveAnalyticsNavigation(command: SaveAnalyticsNavigationCommand, signal?: AbortSignal) {
  return put<AnalyticsNavigationView>(`${BASE}/navigation`, command, {signal, notifyOnError: false});
}

export function searchAnalyticsParentDirectories(keyword?: string, signal?: AbortSignal) {
  return get<AnalyticsParentDirectoryOptionView[]>(
    `${BASE}/navigation/directories`,
    keyword ? {keyword} : undefined,
    {signal, notifyOnError: false},
  );
}
