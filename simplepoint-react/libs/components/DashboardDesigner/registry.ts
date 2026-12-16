import {
  isTemporalField,
  type Aggregation,
  type AnalyticsFieldOption,
  type AnalyticsTargetPage,
  type ChartType,
  type DateRangePreset,
  type TimeGranularity,
  type Tone,
  type WidgetKind,
  type WidgetSpec,
} from './types.ts';

export type PaletteGroup = 'metrics' | 'breakdown' | 'trend' | 'table';

export interface WidgetPreset {
  key: string;
  kind: WidgetKind;
  chartType?: ChartType;
  label: string;
  shortLabel: string;
  description: string;
  icon: string;
  group: PaletteGroup;
  defaultSpan: number;
}

export const PALETTE_GROUPS: readonly {key: PaletteGroup; label: string; icon: string}[] = [
  {key: 'metrics', label: '核心指标与目标', icon: 'DashboardOutlined'},
  {key: 'breakdown', label: '分布与对比图表', icon: 'PieChartOutlined'},
  {key: 'trend', label: '时间序列趋势图', icon: 'LineChartOutlined'},
  {key: 'table', label: '明细台账与分区', icon: 'TableOutlined'},
];

export const WIDGET_PRESETS: readonly WidgetPreset[] = [
  {
    key: 'kpi.number',
    kind: 'KPI',
    chartType: 'NUMBER',
    label: '核心指标卡',
    shortLabel: '指标卡',
    description: '汇总计数、金额或均值的大数字卡片',
    icon: 'NumberOutlined',
    group: 'metrics',
    defaultSpan: 6,
  },
  {
    key: 'kpi.sparkline',
    kind: 'KPI',
    chartType: 'SPARKLINE',
    label: '趋势指标卡',
    shortLabel: '趋势卡',
    description: '带迷你趋势折线图的核心指标卡',
    icon: 'RiseOutlined',
    group: 'metrics',
    defaultSpan: 6,
  },
  {
    key: 'gauge.gauge',
    kind: 'GAUGE',
    chartType: 'GAUGE',
    label: '目标仪表盘',
    shortLabel: '仪表盘',
    description: '半圆仪表盘展示目标达成率',
    icon: 'DashboardOutlined',
    group: 'metrics',
    defaultSpan: 6,
  },
  {
    key: 'gauge.ring',
    kind: 'GAUGE',
    chartType: 'RING',
    label: '达成率圆环',
    shortLabel: '进度环',
    description: '圆环展示业务目标完成进度',
    icon: 'FundOutlined',
    group: 'metrics',
    defaultSpan: 6,
  },
  {
    key: 'breakdown.bar',
    kind: 'BREAKDOWN',
    chartType: 'BAR',
    label: '纵向柱状图',
    shortLabel: '柱状图',
    description: '按业务维度分类对比数值高低',
    icon: 'BarChartOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'breakdown.horizontal_bar',
    kind: 'BREAKDOWN',
    chartType: 'HORIZONTAL_BAR',
    label: '横向条形排行',
    shortLabel: '条形图',
    description: '带序号排名的横向条形对比图',
    icon: 'OrderedListOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'breakdown.pie',
    kind: 'BREAKDOWN',
    chartType: 'PIE',
    label: '占比饼图',
    shortLabel: '饼图',
    description: '展示各维度类别在总量中的占比',
    icon: 'PieChartOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'breakdown.donut',
    kind: 'BREAKDOWN',
    chartType: 'DONUT',
    label: '环形分布图',
    shortLabel: '环形图',
    description: '中心汇总总量 + 外环分类占比',
    icon: 'PieChartOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'breakdown.funnel',
    kind: 'BREAKDOWN',
    chartType: 'FUNNEL',
    label: '转化漏斗图',
    shortLabel: '漏斗图',
    description: '展示销售/审批等阶段转化漏斗',
    icon: 'FunnelPlotOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'breakdown.radar',
    kind: 'BREAKDOWN',
    chartType: 'RADAR',
    label: '多维雷达图',
    shortLabel: '雷达图',
    description: '多维度指标均衡性雷达对比',
    icon: 'RadarChartOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'breakdown.treemap',
    kind: 'BREAKDOWN',
    chartType: 'TREEMAP',
    label: '矩形树图',
    shortLabel: '矩形树图',
    description: '按面积直观呈现大类占比分布',
    icon: 'AppstoreOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'breakdown.progress',
    kind: 'BREAKDOWN',
    chartType: 'PROGRESS',
    label: '进度条分布',
    shortLabel: '进度排行',
    description: '紧凑列表进度条展示各分类占比',
    icon: 'AlignLeftOutlined',
    group: 'breakdown',
    defaultSpan: 12,
  },
  {
    key: 'trend.line',
    kind: 'TREND',
    chartType: 'LINE',
    label: '折线趋势图',
    shortLabel: '折线图',
    description: '按日/周/月/季/年展示走势变化',
    icon: 'LineChartOutlined',
    group: 'trend',
    defaultSpan: 12,
  },
  {
    key: 'trend.area',
    kind: 'TREND',
    chartType: 'AREA',
    label: '面积趋势图',
    shortLabel: '面积图',
    description: '带渐变面积填充的时间趋势图',
    icon: 'AreaChartOutlined',
    group: 'trend',
    defaultSpan: 12,
  },
  {
    key: 'trend.bar',
    kind: 'TREND',
    chartType: 'BAR',
    label: '时间柱状图',
    shortLabel: '时段柱图',
    description: '按时间周期对比柱状增长',
    icon: 'BarChartOutlined',
    group: 'trend',
    defaultSpan: 12,
  },
  {
    key: 'alert_list',
    kind: 'ALERT_LIST',
    label: '明细预警台账',
    shortLabel: '预警台账',
    description: '展示重点跟踪或异常明细记录表',
    icon: 'TableOutlined',
    group: 'table',
    defaultSpan: 24,
  },
  {
    key: 'section',
    kind: 'SECTION',
    label: '分区标题栏',
    shortLabel: '分区标题',
    description: '用于分组归类驾驶舱板块的标题栏',
    icon: 'BorderHorizontalOutlined',
    group: 'table',
    defaultSpan: 24,
  },
];

export const KIND_LABELS: Record<WidgetKind, string> = {
  KPI: '核心指标卡',
  GAUGE: '目标仪表盘',
  BREAKDOWN: '维度分布图',
  TREND: '时间趋势图',
  ALERT_LIST: '明细预警台账',
  SECTION: '分区标题栏',
};

export const CHART_TYPE_LABELS: Record<ChartType, string> = {
  NUMBER: '标准数字卡',
  SPARKLINE: '迷你趋势卡',
  PROGRESS: '进度条排行',
  BAR: '纵向柱状图',
  HORIZONTAL_BAR: '横向条形图',
  PIE: '饼图',
  DONUT: '环形图',
  FUNNEL: '漏斗图',
  RADAR: '雷达图',
  TREEMAP: '矩形树图',
  LINE: '折线图',
  AREA: '面积图',
  GAUGE: '半圆仪表盘',
  RING: '达成率圆环',
};

export const GRANULARITY_LABELS: Record<TimeGranularity, string> = {
  DAY: '按天',
  WEEK: '按周',
  MONTH: '按月',
  QUARTER: '按季度',
  YEAR: '按年',
};

export const DATE_RANGE_LABELS: Record<DateRangePreset, string> = {
  ALL: '全部时间',
  LAST_7_DAYS: '近 7 天',
  LAST_30_DAYS: '近 30 天',
  THIS_MONTH: '本月',
  THIS_QUARTER: '本季度',
  THIS_YEAR: '本年',
};

export const AGG_LABELS: Record<Aggregation, string> = {
  COUNT: '记录计数 (COUNT)',
  SUM: '求和 (SUM)',
  AVG: '平均值 (AVG)',
  MIN: '最小值 (MIN)',
  MAX: '最大值 (MAX)',
};

export const TONE_LABELS: Record<Tone, string> = {
  DEFAULT: '默认中性',
  PRIMARY: '主题蓝',
  SUCCESS: '正常绿',
  WARNING: '预警橙',
  DANGER: '风险红',
};

export const SPAN_PRESETS: readonly {span: number; label: string; shortLabel: string}[] = [
  {span: 6, label: '1/4 宽 (6 列)', shortLabel: '1/4'},
  {span: 8, label: '1/3 宽 (8 列)', shortLabel: '1/3'},
  {span: 12, label: '半宽 (12 列)', shortLabel: '1/2'},
  {span: 16, label: '2/3 宽 (16 列)', shortLabel: '2/3'},
  {span: 24, label: '整行 (24 列)', shortLabel: '整行'},
];

export function allowedChartTypesFor(kind: WidgetKind): readonly ChartType[] {
  switch (kind) {
    case 'KPI':
      return ['NUMBER', 'SPARKLINE'];
    case 'GAUGE':
      return ['GAUGE', 'RING'];
    case 'BREAKDOWN':
      return ['BAR', 'HORIZONTAL_BAR', 'PIE', 'DONUT', 'FUNNEL', 'RADAR', 'TREEMAP', 'PROGRESS'];
    case 'TREND':
      return ['LINE', 'AREA', 'BAR'];
    case 'ALERT_LIST':
    case 'SECTION':
      return [];
  }
}

export function defaultChartTypeFor(kind: WidgetKind): ChartType | null {
  switch (kind) {
    case 'KPI':
      return 'NUMBER';
    case 'GAUGE':
      return 'GAUGE';
    case 'BREAKDOWN':
      return 'PROGRESS';
    case 'TREND':
      return 'LINE';
    case 'ALERT_LIST':
    case 'SECTION':
      return null;
  }
}

export function defaultSpanFor(kind: WidgetKind): number {
  switch (kind) {
    case 'KPI':
    case 'GAUGE':
      return 6;
    case 'BREAKDOWN':
    case 'TREND':
      return 12;
    case 'ALERT_LIST':
    case 'SECTION':
      return 24;
  }
}

export function nextWidgetId(prefix: string, existing: readonly WidgetSpec[]): string {
  const taken = new Set(existing.map(w => w.widgetId));
  const cleanPrefix = prefix.replace(/[^A-Za-z0-9_-]/g, '_').replace(/^[^A-Za-z0-9]+/, '') || 'w';
  for (let i = existing.length + 1; i < 10_000; i++) {
    const candidate = `${cleanPrefix}_${i}`;
    if (!taken.has(candidate)) return candidate;
  }
  return `w_${Date.now().toString(36)}`;
}

export function createWidgetFromPreset(
  preset: WidgetPreset,
  existing: readonly WidgetSpec[],
  defaultTarget?: AnalyticsTargetPage,
): WidgetSpec {
  const widgetId = nextWidgetId(preset.kind.toLowerCase(), existing);
  if (preset.kind === 'SECTION') {
    return {
      widgetId,
      title: '新业务分区',
      subtitle: '可配置该分区的经营主题说明',
      kind: 'SECTION',
      tone: 'PRIMARY',
      span: 24,
    };
  }
  const fields = defaultTarget?.fields ?? [];
  const firstNumeric = fields.find(f => f.numeric);
  const firstGroupable = fields.find(f => f.groupable && !isTemporalField(f)) ?? fields.find(f => f.groupable);
  const firstTemporal = fields.find(isTemporalField);

  const base: WidgetSpec = {
    widgetId,
    title: defaultTarget ? `${defaultTarget.pageName} · ${preset.shortLabel}` : preset.label,
    kind: preset.kind,
    chartType: preset.chartType ?? defaultChartTypeFor(preset.kind),
    applicationId: defaultTarget?.applicationId ?? null,
    pageId: defaultTarget?.pageId ?? null,
    aggregation: 'COUNT',
    metricFieldId: null,
    groupByFieldId: null,
    displayFieldIds: [],
    filter: null,
    sortFieldId: null,
    sortDirection: 'DESC',
    limit: preset.kind === 'ALERT_LIST' ? 10 : 12,
    unit: null,
    tone: 'PRIMARY',
    span: preset.defaultSpan,
    timeFieldId: null,
    timeGranularity: null,
    targetValue: null,
    subtitle: null,
  };

  if (preset.kind === 'KPI' && preset.chartType === 'SPARKLINE') {
    base.timeFieldId = firstTemporal?.fieldId ?? null;
    base.timeGranularity = 'MONTH';
    if (firstNumeric) {
      base.aggregation = 'SUM';
      base.metricFieldId = firstNumeric.fieldId;
    }
  } else if (preset.kind === 'GAUGE') {
    base.targetValue = 100;
    base.tone = 'SUCCESS';
    if (firstNumeric) {
      base.aggregation = 'SUM';
      base.metricFieldId = firstNumeric.fieldId;
    }
  } else if (preset.kind === 'BREAKDOWN') {
    base.groupByFieldId = firstGroupable?.fieldId ?? null;
    if (firstNumeric) {
      base.aggregation = 'SUM';
      base.metricFieldId = firstNumeric.fieldId;
    }
  } else if (preset.kind === 'TREND') {
    base.timeFieldId = firstTemporal?.fieldId ?? null;
    base.timeGranularity = 'MONTH';
    if (firstNumeric) {
      base.aggregation = 'SUM';
      base.metricFieldId = firstNumeric.fieldId;
    }
  } else if (preset.kind === 'ALERT_LIST') {
    base.displayFieldIds = fields.slice(0, 6).map(f => f.fieldId);
    base.tone = 'WARNING';
  }
  return base;
}

export function createWidgetFromField(
  target: AnalyticsTargetPage,
  field: AnalyticsFieldOption,
  existing: readonly WidgetSpec[],
): WidgetSpec {
  if (isTemporalField(field)) {
    const numeric = target.fields.find(f => f.numeric);
    return {
      widgetId: nextWidgetId('trend', existing),
      title: `${target.pageName} · ${numeric ? `${numeric.label}趋势` : '数量趋势'}`,
      kind: 'TREND',
      chartType: 'AREA',
      applicationId: target.applicationId,
      pageId: target.pageId,
      aggregation: numeric ? 'SUM' : 'COUNT',
      metricFieldId: numeric?.fieldId ?? null,
      timeFieldId: field.fieldId,
      timeGranularity: 'MONTH',
      limit: 12,
      tone: 'PRIMARY',
      span: 12,
      displayFieldIds: [],
      filter: null,
    };
  }
  if (field.numeric) {
    return {
      widgetId: nextWidgetId('kpi', existing),
      title: `${target.pageName} · ${field.label}合计`,
      kind: 'KPI',
      chartType: 'NUMBER',
      applicationId: target.applicationId,
      pageId: target.pageId,
      aggregation: 'SUM',
      metricFieldId: field.fieldId,
      limit: 12,
      tone: 'PRIMARY',
      span: 6,
      displayFieldIds: [],
      filter: null,
    };
  }
  const numeric = target.fields.find(f => f.numeric);
  const useDonut = (field.choices?.length ?? 0) > 0 && (field.choices?.length ?? 0) <= 6;
  return {
    widgetId: nextWidgetId('bd', existing),
    title: `${target.pageName} · 按${field.label}分布`,
    kind: 'BREAKDOWN',
    chartType: useDonut ? 'DONUT' : 'BAR',
    applicationId: target.applicationId,
    pageId: target.pageId,
    aggregation: numeric ? 'SUM' : 'COUNT',
    metricFieldId: numeric?.fieldId ?? null,
    groupByFieldId: field.fieldId,
    limit: 12,
    tone: 'PRIMARY',
    span: 12,
    displayFieldIds: [],
    filter: null,
  };
}

export function createWidgetFromPage(
  target: AnalyticsTargetPage,
  existing: readonly WidgetSpec[],
): WidgetSpec {
  return {
    widgetId: nextWidgetId('list', existing),
    title: `${target.pageName}明细台账`,
    kind: 'ALERT_LIST',
    chartType: null,
    applicationId: target.applicationId,
    pageId: target.pageId,
    aggregation: 'COUNT',
    displayFieldIds: target.fields.slice(0, 6).map(f => f.fieldId),
    sortDirection: 'DESC',
    limit: 10,
    tone: 'PRIMARY',
    span: 24,
    filter: null,
  };
}
