import DataTable, {type ColumnsType} from '../DataTable';
import TableActions from '../Table/Actions';
import {Alert, Card, Empty, Spin, Statistic, Tag, Typography} from 'antd';
import './style.css';
import {
  FunnelChart,
  GaugeChart,
  HorizontalBarChart,
  LineAreaChart,
  PieDonutChart,
  ProgressListChart,
  RadarChart,
  SparklineChart,
  TONE_COLOR,
  TONE_TAG,
  TreemapChart,
  VerticalBarChart,
} from './charts';
import {CHART_TYPE_LABELS, KIND_LABELS} from './registry';
import {formatMetricNumber, type ChartType, type Tone, type WidgetResult, type WidgetSpec} from './types';

const STATUS_TAG_COLORS: Record<string, string> = {
  正常: 'green',
  已结清: 'green',
  已完成: 'green',
  已入库: 'green',
  低库存: 'orange',
  部分回款: 'orange',
  部分付款: 'orange',
  发货中: 'processing',
  进行中: 'processing',
  待回款: 'gold',
  待付款: 'gold',
  缺货: 'red',
  已逾期: 'red',
};

export interface AnalyticsWidgetCardProps {
  widget?: WidgetResult;
  spec?: WidgetSpec;
  loading?: boolean;
  designMode?: boolean;
  onOpenPage?: (applicationId: string, pageId: string) => void;
  onDrillRoute?: (route: string) => void;
}

/** Shared widget renderer used identically by runtime Analytics view and DashboardDesigner canvas. */
export default function AnalyticsWidgetCard({
  widget,
  spec,
  loading = false,
  designMode = false,
  onOpenPage,
  onDrillRoute,
}: AnalyticsWidgetCardProps) {
  const kind = widget?.kind ?? spec?.kind ?? 'KPI';
  const tone: Tone = widget?.tone ?? spec?.tone ?? 'PRIMARY';
  const title = widget?.title ?? spec?.title ?? KIND_LABELS[kind];
  const subtitle = widget?.subtitle ?? spec?.subtitle ?? null;
  const chartType: ChartType | null | undefined = widget?.chartType ?? spec?.chartType;
  const unit = widget?.unit ?? spec?.unit ?? null;
  const targetValue = widget?.targetValue ?? spec?.targetValue ?? null;
  const color = TONE_COLOR[tone] ?? TONE_COLOR.DEFAULT;

  if (kind === 'SECTION') {
    return (
      <div className="sp-analytics-section" style={{borderLeftColor: color}}>
        <div className="sp-analytics-section-title">{title}</div>
        {subtitle && <div className="sp-analytics-section-subtitle">{subtitle}</div>}
      </div>
    );
  }

  if (!widget) {
    return (
      <Card size="small" title={title} style={{height: '100%', borderTop: `3px solid ${color}`}}>
        <Spin spinning={loading}>
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={
              loading
                ? '正在加载实时试算数据…'
                : `${KIND_LABELS[kind]}${chartType ? ` · ${CHART_TYPE_LABELS[chartType]}` : ''}（请在右侧配置数据来源与字段）`
            }
          />
        </Spin>
      </Card>
    );
  }

  const sourceBadge =
    widget.applicationName && widget.pageName ? `${widget.applicationName} · ${widget.pageName}` : undefined;

  const canOpenPage = !designMode && widget.accessible && Boolean(widget.applicationId && widget.pageId && onOpenPage);
  const canOpenRoute = !designMode && widget.accessible && Boolean(widget.drillRoute && onDrillRoute);
  const triggerDrill = () => {
    if (canOpenRoute && widget.drillRoute && onDrillRoute) {
      onDrillRoute(widget.drillRoute);
    } else if (canOpenPage && widget.applicationId && widget.pageId && onOpenPage) {
      onOpenPage(widget.applicationId, widget.pageId);
    }
  };

  const extra =
    canOpenRoute || canOpenPage ? (
      <TableActions
        appearance="row"
        selectedKeys={[widget.widgetId]}
        selectedRows={[widget]}
        buttons={[
          {key: 'drill', sort: 0, text: '进入台账', icon: 'ExportOutlined', argumentMinSize: 1, argumentMaxSize: 1},
        ]}
        onButtonEvents={{
          drill: triggerDrill,
        }}
      />
    ) : null;

  if (!widget.accessible) {
    const uninstalled = widget.errorReason === 'PLUGIN_UNINSTALLED';
    return (
      <Card size="small" title={title} style={{height: '100%'}}>
        <Spin spinning={loading}>
          <Alert
            showIcon
            type={uninstalled ? 'info' : 'warning'}
            title={uninstalled ? '关联插件已停用或卸载' : '当前账号无权查看该数据指标'}
            description={
              uninstalled
                ? '该指标由扩展插件提供，插件停用或卸载后自动降级，不影响其他驾驶舱卡片正常展示。'
                : `受服务端页面/字段权限策略保护 (${widget.errorReason ?? 'ACCESS_DENIED'})`
            }
          />
        </Spin>
      </Card>
    );
  }

  if (kind === 'KPI') {
    const canDrill = canOpenRoute || canOpenPage;
    return (
      <Card
        size="small"
        hoverable={canDrill}
        onClick={canDrill ? triggerDrill : undefined}
        style={{height: '100%', borderTop: `3px solid ${color}`}}
      >
        <Spin spinning={loading}>
          <div className="sp-kpi-card-body">
            <div className="sp-kpi-card-head">
              <Typography.Text type="secondary" ellipsis={{tooltip: title}}>
                {title}
              </Typography.Text>
              {widget.applicationName && <Tag color={TONE_TAG[tone]}>{widget.applicationName}</Tag>}
            </div>
            <Statistic
              value={formatMetricNumber(widget.value)}
              suffix={unit ?? undefined}
              valueStyle={{color, fontWeight: 600}}
            />
            {chartType === 'SPARKLINE' && widget.buckets.length >= 2 && (
              <SparklineChart buckets={widget.buckets} tone={tone} />
            )}
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {subtitle ||
                `${widget.pageName ?? ''} · 统计 ${widget.recordCount} 条记录${widget.truncated ? '（已达上限抽样）' : ''}`}
            </Typography.Text>
          </div>
        </Spin>
      </Card>
    );
  }

  if (kind === 'GAUGE') {
    return (
      <Card
        size="small"
        title={
          <span className="sp-widget-card-title">
            <span>{title}</span>
            {sourceBadge && <Tag>{sourceBadge}</Tag>}
          </span>
        }
        extra={extra}
        style={{height: '100%'}}
      >
        <Spin spinning={loading}>
          <GaugeChart
            value={widget.value}
            targetValue={targetValue}
            tone={tone}
            unit={unit}
            ring={chartType === 'RING'}
          />
        </Spin>
      </Card>
    );
  }

  if (kind === 'TREND') {
    return (
      <Card
        size="small"
        title={
          <span className="sp-widget-card-title">
            <span>{title}</span>
            {sourceBadge && <Tag>{sourceBadge}</Tag>}
          </span>
        }
        extra={extra}
        style={{height: '100%'}}
      >
        <Spin spinning={loading}>
          {chartType === 'BAR' ? (
            <VerticalBarChart buckets={widget.buckets} tone={tone} unit={unit} targetValue={targetValue} />
          ) : (
            <LineAreaChart
              buckets={widget.buckets}
              tone={tone}
              unit={unit}
              area={chartType === 'AREA'}
              targetValue={targetValue}
            />
          )}
        </Spin>
      </Card>
    );
  }

  if (kind === 'BREAKDOWN') {
    return (
      <Card
        size="small"
        title={
          <span className="sp-widget-card-title">
            <span>{title}</span>
            {sourceBadge && <Tag>{sourceBadge}</Tag>}
          </span>
        }
        extra={extra}
        style={{height: '100%'}}
      >
        <Spin spinning={loading}>{renderBreakdownChart(chartType ?? 'PROGRESS', widget, tone, unit, targetValue)}</Spin>
      </Card>
    );
  }

  const alertColumns: ColumnsType<Record<string, unknown>> = (widget.columns ?? []).map((col) => ({
    title: col.label,
    dataIndex: col.fieldId,
    key: col.fieldId,
    ellipsis: true,
    render: (value: unknown) => {
      if (value == null || value === '') return '—';
      const str = String(value);
      if (STATUS_TAG_COLORS[str]) {
        return <Tag color={STATUS_TAG_COLORS[str]}>{str}</Tag>;
      }
      if (col.type === 'DECIMAL' || col.type === 'INT32' || col.type === 'INT64') {
        return formatMetricNumber(value as number | string);
      }
      return str;
    },
  }));

  return (
    <Card
      size="small"
      title={
        <span className="sp-widget-card-title">
          <span>{title}</span>
          <Tag color={TONE_TAG[tone]}>{widget.recordCount} 条</Tag>
          {sourceBadge && <Tag>{sourceBadge}</Tag>}
        </span>
      }
      extra={extra}
      style={{height: '100%'}}
    >
      <Spin spinning={loading}>
        <DataTable<Record<string, unknown>>
          rowKey="_recordId"
          size="small"
          columns={alertColumns}
          dataSource={widget.rows ?? []}
          settings={false}
          pagination={false}
          defaultOrder="provided"
          scroll={{x: 'max-content', y: 260}}
        />
      </Spin>
    </Card>
  );
}

function renderBreakdownChart(
  chartType: ChartType,
  widget: WidgetResult,
  tone: Tone,
  unit: string | null,
  targetValue: number | string | null,
) {
  switch (chartType) {
    case 'BAR':
      return <VerticalBarChart buckets={widget.buckets} tone={tone} unit={unit} targetValue={targetValue} />;
    case 'HORIZONTAL_BAR':
      return <HorizontalBarChart buckets={widget.buckets} tone={tone} unit={unit} />;
    case 'PIE':
      return <PieDonutChart buckets={widget.buckets} tone={tone} unit={unit} donut={false} />;
    case 'DONUT':
      return <PieDonutChart buckets={widget.buckets} tone={tone} unit={unit} donut />;
    case 'FUNNEL':
      return <FunnelChart buckets={widget.buckets} tone={tone} unit={unit} />;
    case 'RADAR':
      return <RadarChart buckets={widget.buckets} tone={tone} unit={unit} />;
    case 'TREEMAP':
      return <TreemapChart buckets={widget.buckets} tone={tone} unit={unit} />;
    default:
      return <ProgressListChart buckets={widget.buckets} tone={tone} unit={unit} />;
  }
}
