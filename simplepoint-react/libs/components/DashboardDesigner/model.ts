import {
  allowedChartTypesFor,
  defaultChartTypeFor,
  defaultSpanFor,
  nextWidgetId,
} from './registry.ts';
import {
  isTemporalField,
  targetKeyOf,
  type AnalyticsTargetPage,
  type DashboardDiagnostic,
  type RecordFilter,
  type RecordFilterOperator,
  type WidgetKind,
  type WidgetSpec,
} from './types.ts';

export const MAX_WIDGETS = 24;
export const MAX_HISTORY = 50;

export interface DashboardHistory {
  past: WidgetSpec[][];
  present: WidgetSpec[];
  future: WidgetSpec[][];
}

export interface EditableFilterRule {
  id: string;
  fieldId: string;
  operator: Exclude<RecordFilterOperator, 'AND' | 'OR' | 'NOT'>;
  values: unknown[];
}

export interface EditableFilterGroup {
  logic: 'AND' | 'OR';
  rules: EditableFilterRule[];
  unsupported?: boolean;
}

export function createHistory(widgets: readonly WidgetSpec[]): DashboardHistory {
  return {past: [], present: [...widgets], future: []};
}

export function recordHistory(history: DashboardHistory, next: readonly WidgetSpec[]): DashboardHistory {
  const copy = [...next];
  const past = [...history.past, history.present].slice(-MAX_HISTORY);
  return {past, present: copy, future: []};
}

export function undoHistory(history: DashboardHistory): DashboardHistory {
  if (!history.past.length) return history;
  const previous = history.past[history.past.length - 1];
  return {
    past: history.past.slice(0, -1),
    present: previous,
    future: [history.present, ...history.future].slice(0, MAX_HISTORY),
  };
}

export function redoHistory(history: DashboardHistory): DashboardHistory {
  if (!history.future.length) return history;
  const [next, ...rest] = history.future;
  return {
    past: [...history.past, history.present].slice(-MAX_HISTORY),
    present: next,
    future: rest,
  };
}

export function insertWidget(
  widgets: readonly WidgetSpec[],
  widget: WidgetSpec,
  index?: number,
): WidgetSpec[] {
  if (widgets.length >= MAX_WIDGETS) {
    throw new Error(`单驾驶舱最多配置 ${MAX_WIDGETS} 个组件`);
  }
  const copy = [...widgets];
  const safeIndex = index == null ? copy.length : Math.max(0, Math.min(copy.length, index));
  copy.splice(safeIndex, 0, widget);
  return copy;
}

export function moveWidget(
  widgets: readonly WidgetSpec[],
  fromWidgetId: string,
  toWidgetId: string,
): WidgetSpec[] {
  if (fromWidgetId === toWidgetId) return [...widgets];
  const fromIndex = widgets.findIndex(w => w.widgetId === fromWidgetId);
  const toIndex = widgets.findIndex(w => w.widgetId === toWidgetId);
  if (fromIndex < 0 || toIndex < 0) return [...widgets];
  const copy = [...widgets];
  const [moved] = copy.splice(fromIndex, 1);
  copy.splice(toIndex, 0, moved);
  return copy;
}

export function updateWidget(
  widgets: readonly WidgetSpec[],
  widgetId: string,
  patch: Partial<WidgetSpec>,
): WidgetSpec[] {
  return widgets.map(w => (w.widgetId === widgetId ? {...w, ...patch} : w));
}

export function changeWidgetKind(
  widget: WidgetSpec,
  kind: WidgetKind,
  target?: AnalyticsTargetPage,
): WidgetSpec {
  const allowed = allowedChartTypesFor(kind);
  const nextChartType =
    widget.chartType && allowed.includes(widget.chartType)
      ? widget.chartType
      : defaultChartTypeFor(kind);
  if (kind === 'SECTION') {
    return {
      widgetId: widget.widgetId,
      title: widget.title || '新业务分区',
      subtitle: widget.subtitle ?? null,
      kind: 'SECTION',
      tone: widget.tone ?? 'PRIMARY',
      span: 24,
    };
  }
  const fields = target?.fields ?? [];
  const firstGroup = fields.find(f => f.groupable);
  const firstTemporal = fields.find(isTemporalField);
  const next: WidgetSpec = {
    ...widget,
    kind,
    chartType: nextChartType,
    span: widget.span ?? defaultSpanFor(kind),
    aggregation: widget.aggregation ?? 'COUNT',
    limit: kind === 'ALERT_LIST' ? Math.min(20, widget.limit ?? 10) : widget.limit ?? 12,
  };
  if (kind === 'BREAKDOWN' && !next.groupByFieldId && firstGroup) {
    next.groupByFieldId = firstGroup.fieldId;
  }
  if (kind === 'TREND') {
    next.timeFieldId = next.timeFieldId ?? firstTemporal?.fieldId ?? null;
    next.timeGranularity = next.timeGranularity ?? 'MONTH';
  }
  if (kind === 'GAUGE') {
    next.targetValue = Number(next.targetValue) > 0 ? next.targetValue : 100;
  }
  if (kind === 'ALERT_LIST' && (!next.displayFieldIds || next.displayFieldIds.length === 0)) {
    next.displayFieldIds = fields.slice(0, 6).map(f => f.fieldId);
  }
  return next;
}

export function resizeWidget(
  widgets: readonly WidgetSpec[],
  widgetId: string,
  span: number,
): WidgetSpec[] {
  const clamped = Math.max(4, Math.min(24, Math.round(span)));
  return updateWidget(widgets, widgetId, {span: clamped});
}

export function duplicateWidget(
  widgets: readonly WidgetSpec[],
  widgetId: string,
): {widgets: WidgetSpec[]; duplicatedId: string} {
  if (widgets.length >= MAX_WIDGETS) {
    throw new Error(`单驾驶舱最多配置 ${MAX_WIDGETS} 个组件`);
  }
  const index = widgets.findIndex(w => w.widgetId === widgetId);
  if (index < 0) return {widgets: [...widgets], duplicatedId: widgetId};
  const source = widgets[index];
  const duplicatedId = nextWidgetId(source.kind.toLowerCase(), widgets);
  const copy: WidgetSpec = {
    ...structuredClone(source),
    widgetId: duplicatedId,
    title: `${source.title} (副本)`,
  };
  const next = [...widgets];
  next.splice(index + 1, 0, copy);
  return {widgets: next, duplicatedId};
}

export function removeWidget(widgets: readonly WidgetSpec[], widgetId: string): WidgetSpec[] {
  return widgets.filter(w => w.widgetId !== widgetId);
}

/**
 * Computes a stable signature covering ONLY server-evaluated properties so UI-only edits
 * (title, subtitle, tone, span, bar->pie chart switch) do not trigger unnecessary preview RPCs.
 */
export function widgetPreviewKey(spec: WidgetSpec): string {
  if (spec.kind === 'SECTION') return `SECTION:${spec.widgetId}`;
  return JSON.stringify({
    kind: spec.kind,
    sparkline: spec.kind === 'KPI' && spec.chartType === 'SPARKLINE',
    applicationId: spec.applicationId ?? null,
    pageId: spec.pageId ?? null,
    aggregation: spec.aggregation ?? 'COUNT',
    metricFieldId: spec.metricFieldId ?? null,
    groupByFieldId: spec.groupByFieldId ?? null,
    displayFieldIds: spec.displayFieldIds ?? [],
    filter: spec.filter ?? null,
    sortFieldId: spec.sortFieldId ?? null,
    sortDirection: spec.sortDirection ?? 'DESC',
    limit: spec.limit ?? null,
    timeFieldId: spec.timeFieldId ?? null,
    timeGranularity: spec.timeGranularity ?? null,
    targetValue: spec.targetValue ?? null,
  });
}

export function isWidgetReadyForPreview(spec: WidgetSpec): boolean {
  if (spec.kind === 'SECTION') return true;
  if (!spec.widgetId?.trim() || !spec.title?.trim()) return false;
  if (!spec.applicationId || !spec.pageId) return false;
  const agg = spec.aggregation ?? 'COUNT';
  if (
    (spec.kind === 'KPI' || spec.kind === 'BREAKDOWN' || spec.kind === 'TREND' || spec.kind === 'GAUGE') &&
    agg !== 'COUNT' &&
    !spec.metricFieldId
  ) {
    return false;
  }
  if (spec.kind === 'BREAKDOWN' && !spec.groupByFieldId) return false;
  if (spec.kind === 'TREND' && !spec.timeFieldId) return false;
  if (spec.kind === 'KPI' && spec.chartType === 'SPARKLINE' && !spec.timeFieldId) return false;
  if (spec.kind === 'GAUGE' && !(Number(spec.targetValue) > 0)) return false;
  return true;
}

export function diagnoseDashboard(
  widgets: readonly WidgetSpec[],
  targets: readonly AnalyticsTargetPage[],
): DashboardDiagnostic[] {
  const diagnostics: DashboardDiagnostic[] = [];
  const targetMap = new Map<string, AnalyticsTargetPage>();
  for (const t of targets) {
    targetMap.set(targetKeyOf(t.applicationId, t.pageId), t);
  }
  const seenIds = new Set<string>();
  for (const w of widgets) {
    const title = w.title?.trim() || w.widgetId || '未命名组件';
    if (!w.widgetId || !/^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$/.test(w.widgetId)) {
      diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: '组件编码格式不合法（仅允许字母/数字/_/-）'});
    } else if (seenIds.has(w.widgetId)) {
      diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: `组件编码 ${w.widgetId} 重复`});
    } else {
      seenIds.add(w.widgetId);
    }
    if (!w.title?.trim()) {
      diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: '请填写组件标题'});
    }
    if (w.kind === 'SECTION') continue;

    if (!w.applicationId || !w.pageId) {
      diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: '尚未绑定跨应用业务数据来源页面'});
      continue;
    }
    const target = targetMap.get(targetKeyOf(w.applicationId, w.pageId));
    if (!target) {
      diagnostics.push({
        widgetId: w.widgetId,
        widgetTitle: title,
        severity: 'warning',
        message: '引用的数据来源页面未发布、已下线或当前账号无权查看',
      });
      continue;
    }
    const fieldMap = new Map(target.fields.map(f => [f.fieldId, f]));
    const agg = w.aggregation ?? 'COUNT';
    if (
      (w.kind === 'KPI' || w.kind === 'BREAKDOWN' || w.kind === 'TREND' || w.kind === 'GAUGE') &&
      agg !== 'COUNT'
    ) {
      if (!w.metricFieldId) {
        diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: `${agg} 聚合必须选择数值统计字段`});
      } else if (!fieldMap.has(w.metricFieldId)) {
        diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'warning', message: `统计字段 ${w.metricFieldId} 不存在或不可读`});
      }
    }
    if (w.kind === 'BREAKDOWN') {
      if (!w.groupByFieldId) {
        diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: '维度分布图必须选择分组维度字段'});
      } else if (!fieldMap.has(w.groupByFieldId)) {
        diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'warning', message: `分组字段 ${w.groupByFieldId} 不存在或不可读`});
      }
    }
    if (w.kind === 'TREND' || (w.kind === 'KPI' && w.chartType === 'SPARKLINE')) {
      if (!w.timeFieldId) {
        diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: '趋势图必须选择日期/时间字段'});
      } else {
        const tf = fieldMap.get(w.timeFieldId);
        if (!tf || !isTemporalField(tf)) {
          diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: `时间字段 ${w.timeFieldId} 无效或不是日期类型`});
        }
      }
    }
    if (w.kind === 'GAUGE' && !(Number(w.targetValue) > 0)) {
      diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'error', message: '目标仪表盘必须设置大于 0 的目标值'});
    }
    for (const fieldId of collectFilterFieldIds(w.filter)) {
      if (!fieldMap.has(fieldId)) {
        diagnostics.push({widgetId: w.widgetId, widgetTitle: title, severity: 'warning', message: `筛选条件引用了不可读字段 ${fieldId}`});
      }
    }
  }
  return diagnostics;
}

function collectFilterFieldIds(filter?: RecordFilter | null): string[] {
  if (!filter) return [];
  const ids: string[] = [];
  if (filter.fieldId) ids.push(filter.fieldId);
  for (const child of filter.children ?? []) {
    ids.push(...collectFilterFieldIds(child));
  }
  return ids;
}

function isLeafOperator(op: RecordFilterOperator): op is EditableFilterRule['operator'] {
  return op !== 'AND' && op !== 'OR' && op !== 'NOT';
}

export function extractEditableFilter(filter?: RecordFilter | null): EditableFilterGroup {
  if (!filter) return {logic: 'AND', rules: []};
  if (isLeafOperator(filter.operator)) {
    return {
      logic: 'AND',
      rules: [
        {
          id: 'r_0',
          fieldId: filter.fieldId ?? '',
          operator: filter.operator,
          values: [...(filter.values ?? [])],
        },
      ],
    };
  }
  if (filter.operator === 'AND' || filter.operator === 'OR') {
    const children = filter.children ?? [];
    if (children.every(child => isLeafOperator(child.operator))) {
      return {
        logic: filter.operator,
        rules: children.map((child, idx) => ({
          id: `r_${idx}`,
          fieldId: child.fieldId ?? '',
          operator: child.operator as EditableFilterRule['operator'],
          values: [...(child.values ?? [])],
        })),
      };
    }
  }
  return {logic: 'AND', rules: [], unsupported: true};
}

export function compileEditableFilter(group: EditableFilterGroup): RecordFilter | null {
  const valid = group.rules
    .filter(rule => rule.fieldId.trim().length > 0)
    .map<RecordFilter | null>(rule => {
      if (rule.operator === 'IS_NULL' || rule.operator === 'IS_NOT_NULL') {
        return {operator: rule.operator, fieldId: rule.fieldId, values: [], children: []};
      }
      const cleaned = rule.values.filter(v => v !== '' && v != null);
      if (rule.operator === 'BETWEEN' || rule.operator === 'NOT_BETWEEN') {
        if (cleaned.length < 2) return null;
        return {operator: rule.operator, fieldId: rule.fieldId, values: cleaned.slice(0, 2), children: []};
      }
      if (!cleaned.length) return null;
      return {operator: rule.operator, fieldId: rule.fieldId, values: cleaned, children: []};
    })
    .filter((item): item is RecordFilter => item != null);

  if (!valid.length) return null;
  if (valid.length === 1) return valid[0];
  return {operator: group.logic, fieldId: null, values: [], children: valid};
}
