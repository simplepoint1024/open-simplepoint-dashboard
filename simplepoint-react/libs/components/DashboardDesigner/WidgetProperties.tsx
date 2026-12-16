import {createIcon} from '@simplepoint/shared/types/icon';
import {
  Alert,
  Badge,
  Divider,
  Empty,
  Input,
  InputNumber,
  Segmented,
  Select,
  Slider,
  Tabs,
  Tag,
  Typography,
} from 'antd';
import {TONE_COLOR} from './charts';
import FilterBuilder from './FilterBuilder';
import {changeWidgetKind} from './model';
import {
  AGG_LABELS,
  CHART_TYPE_LABELS,
  GRANULARITY_LABELS,
  KIND_LABELS,
  SPAN_PRESETS,
  TONE_LABELS,
  allowedChartTypesFor,
} from './registry';
import {
  isTemporalField,
  targetKeyOf,
  type Aggregation,
  type AnalyticsTargetPage,
  type ChartType,
  type DashboardDiagnostic,
  type SortDirection,
  type TimeGranularity,
  type Tone,
  type WidgetKind,
  type WidgetSpec,
} from './types';

export interface WidgetPropertiesProps {
  widget?: WidgetSpec;
  targets: readonly AnalyticsTargetPage[];
  diagnostics: readonly DashboardDiagnostic[];
  disabled?: boolean;
  onUpdate: (widgetId: string, patch: Partial<WidgetSpec>) => void;
  onReplace: (widgetId: string, replacement: WidgetSpec) => void;
  onSelectWidget: (widgetId: string) => void;
}

const CHART_TYPE_ICONS: Record<ChartType, string> = {
  NUMBER: 'NumberOutlined',
  SPARKLINE: 'RiseOutlined',
  PROGRESS: 'AlignLeftOutlined',
  BAR: 'BarChartOutlined',
  HORIZONTAL_BAR: 'OrderedListOutlined',
  PIE: 'PieChartOutlined',
  DONUT: 'PieChartOutlined',
  FUNNEL: 'FunnelPlotOutlined',
  RADAR: 'RadarChartOutlined',
  TREEMAP: 'AppstoreOutlined',
  LINE: 'LineChartOutlined',
  AREA: 'AreaChartOutlined',
  GAUGE: 'DashboardOutlined',
  RING: 'FundOutlined',
};

/** Tabbed right-hand inspector for the currently selected analytics widget. */
export default function WidgetProperties({
  widget,
  targets,
  diagnostics,
  disabled = false,
  onUpdate,
  onReplace,
  onSelectWidget,
}: WidgetPropertiesProps) {
  const targetByKey = new Map(targets.map(t => [targetKeyOf(t.applicationId, t.pageId), t]));
  const selectedTarget = widget ? targetByKey.get(targetKeyOf(widget.applicationId, widget.pageId)) : undefined;
  const fields = selectedTarget?.fields ?? [];
  const numericFields = fields.filter(f => f.numeric);
  const groupableFields = fields.filter(f => f.groupable);
  const temporalFields = fields.filter(isTemporalField);

  const errorCount = diagnostics.filter(d => d.severity === 'error').length;
  const warnCount = diagnostics.length - errorCount;

  const groupedTargetOptions = (() => {
    const byApp = new Map<string, {label: string; options: {value: string; label: string}[]}>();
    for (const target of targets) {
      let group = byApp.get(target.applicationId);
      if (!group) {
        group = {label: target.applicationName, options: []};
        byApp.set(target.applicationId, group);
      }
      group.options.push({
        value: targetKeyOf(target.applicationId, target.pageId),
        label: target.pageName,
      });
    }
    return [...byApp.values()];
  })();

  const dataTab = !widget ? (
    <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="在画布中点击任意组件进行配置"/>
  ) : (
    <div className="sp-prop-stack">
      <div className="sp-prop-field">
        <label className="sp-prop-label">组件类型</label>
        <Select
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          value={widget.kind}
          options={(Object.keys(KIND_LABELS) as WidgetKind[]).map(k => ({value: k, label: KIND_LABELS[k]}))}
          onChange={kind => onReplace(widget.widgetId, changeWidgetKind(widget, kind as WidgetKind, selectedTarget))}
        />
      </div>

      {allowedChartTypesFor(widget.kind).length > 0 && (
        <div className="sp-prop-field">
          <label className="sp-prop-label">图表形态（即时切换）</label>
          <div className="sp-chart-picker-grid">
            {allowedChartTypesFor(widget.kind).map(ct => {
              const active = (widget.chartType ?? allowedChartTypesFor(widget.kind)[0]) === ct;
              return (
                <div
                  key={ct}
                  role="button"
                  tabIndex={disabled ? -1 : 0}
                  className={`sp-chart-picker-item${active ? ' is-active' : ''}`}
                  onClick={() => {
                    if (disabled) return;
                    const patch: Partial<WidgetSpec> = {chartType: ct};
                    if (widget.kind === 'KPI' && ct === 'SPARKLINE' && !widget.timeFieldId && temporalFields[0]) {
                      patch.timeFieldId = temporalFields[0].fieldId;
                      patch.timeGranularity = widget.timeGranularity ?? 'MONTH';
                    }
                    onUpdate(widget.widgetId, patch);
                  }}
                  onKeyDown={e => {
                    if (!disabled && (e.key === 'Enter' || e.key === ' ')) {
                      e.preventDefault();
                      onUpdate(widget.widgetId, {chartType: ct});
                    }
                  }}
                >
                  <span className="sp-chart-picker-icon">{createIcon(CHART_TYPE_ICONS[ct])}</span>
                  <span>{CHART_TYPE_LABELS[ct]}</span>
                </div>
              );
            })}
          </div>
        </div>
      )}

      {widget.kind === 'SECTION' ? (
        <Alert
          type="info"
          showIcon
          title="分区标题栏不绑定数据"
          description="请切换到「布局样式」标签页设置分区标题、副标题说明与强调色调。"
        />
      ) : (
        <>
          <div className="sp-prop-field">
            <label className="sp-prop-label">业务数据来源（已发布页面）</label>
            <Select
              size="small"
              style={{width: '100%'}}
              disabled={disabled}
              showSearch
              optionFilterProp="label"
              placeholder="选择跨应用已发布页面"
              value={targetKeyOf(widget.applicationId, widget.pageId) || undefined}
              options={groupedTargetOptions}
              onChange={key => {
                const nextTarget = targetByKey.get(key);
                if (!nextTarget) return;
                const nextFields = nextTarget.fields;
                const firstNum = nextFields.find(f => f.numeric);
                const firstGroup = nextFields.find(f => f.groupable && !isTemporalField(f)) ?? nextFields.find(f => f.groupable);
                const firstTime = nextFields.find(isTemporalField);
                const agg = widget.aggregation ?? 'COUNT';
                onUpdate(widget.widgetId, {
                  applicationId: nextTarget.applicationId,
                  pageId: nextTarget.pageId,
                  metricFieldId: agg !== 'COUNT' ? (firstNum?.fieldId ?? null) : null,
                  groupByFieldId: widget.kind === 'BREAKDOWN' ? (firstGroup?.fieldId ?? null) : null,
                  timeFieldId:
                    widget.kind === 'TREND' || (widget.kind === 'KPI' && widget.chartType === 'SPARKLINE')
                      ? (firstTime?.fieldId ?? null)
                      : null,
                  displayFieldIds: widget.kind === 'ALERT_LIST' ? nextFields.slice(0, 6).map(f => f.fieldId) : [],
                  sortFieldId: null,
                  filter: null,
                });
              }}
            />
          </div>

          {(widget.kind === 'KPI' || widget.kind === 'BREAKDOWN' || widget.kind === 'TREND' || widget.kind === 'GAUGE') && (
            <>
              <div className="sp-prop-field">
                <label className="sp-prop-label">聚合口径</label>
                <Select
                  size="small"
                  style={{width: '100%'}}
                  disabled={disabled}
                  value={widget.aggregation ?? 'COUNT'}
                  options={(Object.keys(AGG_LABELS) as Aggregation[]).map(a => ({value: a, label: AGG_LABELS[a]}))}
                  onChange={aggregation => {
                    const nextAgg = aggregation as Aggregation;
                    onUpdate(widget.widgetId, {
                      aggregation: nextAgg,
                      metricFieldId: nextAgg === 'COUNT' ? null : (widget.metricFieldId ?? numericFields[0]?.fieldId ?? null),
                    });
                  }}
                />
              </div>

              {(widget.aggregation ?? 'COUNT') !== 'COUNT' && (
                <div className="sp-prop-field">
                  <label className="sp-prop-label">统计数值字段</label>
                  <Select
                    size="small"
                    style={{width: '100%'}}
                    disabled={disabled}
                    placeholder="选择数值字段"
                    value={widget.metricFieldId ?? undefined}
                    options={numericFields.map(f => ({value: f.fieldId, label: `${f.label} (${f.fieldId})`}))}
                    onChange={metricFieldId => onUpdate(widget.widgetId, {metricFieldId})}
                  />
                </div>
              )}
            </>
          )}

          {widget.kind === 'BREAKDOWN' && (
            <>
              <div className="sp-prop-field">
                <label className="sp-prop-label">分组维度字段</label>
                <Select
                  size="small"
                  style={{width: '100%'}}
                  disabled={disabled}
                  showSearch
                  optionFilterProp="label"
                  placeholder="选择分组维度"
                  value={widget.groupByFieldId ?? undefined}
                  options={groupableFields.map(f => ({value: f.fieldId, label: `${f.label} (${f.fieldId})`}))}
                  onChange={groupByFieldId => onUpdate(widget.widgetId, {groupByFieldId})}
                />
              </div>
              <div className="sp-prop-field">
                <label className="sp-prop-label">最多展示分组数 (1~30)</label>
                <InputNumber
                  size="small"
                  min={1}
                  max={30}
                  style={{width: '100%'}}
                  disabled={disabled}
                  value={widget.limit ?? 12}
                  onChange={limit => onUpdate(widget.widgetId, {limit: limit ?? 12})}
                />
              </div>
            </>
          )}

          {(widget.kind === 'TREND' || (widget.kind === 'KPI' && widget.chartType === 'SPARKLINE')) && (
            <>
              <div className="sp-prop-field">
                <label className="sp-prop-label">时间维度字段（必填）</label>
                <Select
                  size="small"
                  style={{width: '100%'}}
                  disabled={disabled}
                  placeholder="选择日期/时间字段"
                  value={widget.timeFieldId ?? undefined}
                  options={temporalFields.map(f => ({value: f.fieldId, label: `${f.label} (${f.fieldId})`}))}
                  onChange={timeFieldId => onUpdate(widget.widgetId, {timeFieldId})}
                />
              </div>
              <div className="sp-prop-field">
                <label className="sp-prop-label">时间聚合粒度</label>
                <Segmented
                  size="small"
                  block
                  disabled={disabled}
                  value={widget.timeGranularity ?? 'MONTH'}
                  options={(Object.keys(GRANULARITY_LABELS) as TimeGranularity[]).map(g => ({
                    value: g,
                    label: GRANULARITY_LABELS[g],
                  }))}
                  onChange={g => onUpdate(widget.widgetId, {timeGranularity: g as TimeGranularity})}
                />
              </div>
              <div className="sp-prop-field">
                <label className="sp-prop-label">展示最近周期数 (2~60)</label>
                <InputNumber
                  size="small"
                  min={2}
                  max={60}
                  style={{width: '100%'}}
                  disabled={disabled}
                  value={widget.limit ?? 12}
                  onChange={limit => onUpdate(widget.widgetId, {limit: limit ?? 12})}
                />
              </div>
            </>
          )}

          {widget.kind !== 'TREND' && !(widget.kind === 'KPI' && widget.chartType === 'SPARKLINE') && temporalFields.length > 0 && (
            <div className="sp-prop-field">
              <label className="sp-prop-label">关联时间字段（可选，响应顶部快捷时间筛选）</label>
              <Select
                size="small"
                allowClear
                style={{width: '100%'}}
                disabled={disabled}
                placeholder="不绑定（按全量统计）"
                value={widget.timeFieldId ?? undefined}
                options={temporalFields.map(f => ({value: f.fieldId, label: `${f.label} (${f.fieldId})`}))}
                onChange={timeFieldId => onUpdate(widget.widgetId, {timeFieldId: timeFieldId ?? null})}
              />
            </div>
          )}

          {(widget.kind === 'GAUGE' || widget.kind === 'TREND' || (widget.kind === 'BREAKDOWN' && widget.chartType === 'BAR')) && (
            <div className="sp-prop-field">
              <label className="sp-prop-label">
                {widget.kind === 'GAUGE' ? '目标值（必填，> 0）' : '目标参考线值（可选）'}
              </label>
              <InputNumber
                size="small"
                min={0.01}
                style={{width: '100%'}}
                disabled={disabled}
                placeholder={widget.kind === 'GAUGE' ? '如：100000' : '留空则不显示目标线'}
                value={widget.targetValue != null && widget.targetValue !== '' ? Number(widget.targetValue) : undefined}
                onChange={v => onUpdate(widget.widgetId, {targetValue: v ?? null})}
              />
            </div>
          )}

          {widget.kind === 'ALERT_LIST' && (
            <>
              <div className="sp-prop-field">
                <label className="sp-prop-label">展示列字段（最多 10 列）</label>
                <Select
                  size="small"
                  mode="multiple"
                  maxCount={10}
                  style={{width: '100%'}}
                  disabled={disabled}
                  placeholder="留空则默认展示前 6 个可读字段"
                  value={widget.displayFieldIds ?? []}
                  options={fields.map(f => ({value: f.fieldId, label: f.label}))}
                  onChange={displayFieldIds => onUpdate(widget.widgetId, {displayFieldIds})}
                />
              </div>
              <div className="sp-prop-row-2">
                <div className="sp-prop-field">
                  <label className="sp-prop-label">排序字段</label>
                  <Select
                    size="small"
                    allowClear
                    style={{width: '100%'}}
                    disabled={disabled}
                    placeholder="默认排序"
                    value={widget.sortFieldId ?? undefined}
                    options={fields.map(f => ({value: f.fieldId, label: f.label}))}
                    onChange={sortFieldId => onUpdate(widget.widgetId, {sortFieldId: sortFieldId ?? null})}
                  />
                </div>
                <div className="sp-prop-field">
                  <label className="sp-prop-label">排序方向</label>
                  <Select
                    size="small"
                    style={{width: '100%'}}
                    disabled={disabled}
                    value={widget.sortDirection ?? 'DESC'}
                    options={[{value: 'DESC', label: '降序'}, {value: 'ASC', label: '升序'}]}
                    onChange={sortDirection => onUpdate(widget.widgetId, {sortDirection: sortDirection as SortDirection})}
                  />
                </div>
              </div>
              <div className="sp-prop-field">
                <label className="sp-prop-label">最大展示条数 (1~20)</label>
                <InputNumber
                  size="small"
                  min={1}
                  max={20}
                  style={{width: '100%'}}
                  disabled={disabled}
                  value={widget.limit ?? 10}
                  onChange={limit => onUpdate(widget.widgetId, {limit: limit ?? 10})}
                />
              </div>
            </>
          )}

          <Divider style={{margin: '10px 0'}}/>
          <div className="sp-prop-field">
            <label className="sp-prop-label">数据筛选条件</label>
            <FilterBuilder
              key={widget.widgetId}
              value={widget.filter}
              fields={fields}
              disabled={disabled || !selectedTarget}
              onChange={filter => onUpdate(widget.widgetId, {filter})}
            />
          </div>
        </>
      )}
    </div>
  );

  const styleTab = !widget ? (
    <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="在画布中点击任意组件调整样式"/>
  ) : (
    <div className="sp-prop-stack">
      <div className="sp-prop-field">
        <label className="sp-prop-label">组件标题</label>
        <Input
          size="small"
          maxLength={120}
          disabled={disabled}
          value={widget.title}
          placeholder="输入组件标题"
          onChange={e => onUpdate(widget.widgetId, {title: e.target.value})}
        />
      </div>

      <div className="sp-prop-field">
        <label className="sp-prop-label">副标题 / 说明（可选）</label>
        <Input.TextArea
          size="small"
          rows={2}
          maxLength={240}
          disabled={disabled}
          value={widget.subtitle ?? ''}
          placeholder="补充指标口径说明或业务分区描述"
          onChange={e => onUpdate(widget.widgetId, {subtitle: e.target.value || null})}
        />
      </div>

      {widget.kind !== 'ALERT_LIST' && widget.kind !== 'SECTION' && (
        <div className="sp-prop-field">
          <label className="sp-prop-label">数值单位后缀</label>
          <Input
            size="small"
            maxLength={24}
            disabled={disabled}
            value={widget.unit ?? ''}
            placeholder="如：元、万元、单、%"
            onChange={e => onUpdate(widget.widgetId, {unit: e.target.value || null})}
          />
        </div>
      )}

      <div className="sp-prop-field">
        <label className="sp-prop-label">语义色调</label>
        <div className="sp-tone-grid">
          {(Object.keys(TONE_LABELS) as Tone[]).map(tone => {
            const active = (widget.tone ?? 'DEFAULT') === tone;
            return (
              <div
                key={tone}
                role="button"
                tabIndex={disabled ? -1 : 0}
                className={`sp-tone-chip${active ? ' is-active' : ''}`}
                onClick={() => !disabled && onUpdate(widget.widgetId, {tone})}
                onKeyDown={e => {
                  if (!disabled && (e.key === 'Enter' || e.key === ' ')) {
                    e.preventDefault();
                    onUpdate(widget.widgetId, {tone});
                  }
                }}
              >
                <span className="sp-tone-dot" style={{background: TONE_COLOR[tone]}}/>
                <span>{TONE_LABELS[tone]}</span>
              </div>
            );
          })}
        </div>
      </div>

      <div className="sp-prop-field">
        <label className="sp-prop-label">栅格宽度（当前 {widget.span ?? 12} / 24 列）</label>
        <div className="sp-span-preset-row">
          {SPAN_PRESETS.map(preset => (
            <Tag
              key={preset.span}
              color={(widget.span ?? 12) === preset.span ? 'blue' : undefined}
              style={{cursor: disabled ? 'not-allowed' : 'pointer', marginInlineEnd: 0}}
              onClick={() => !disabled && onUpdate(widget.widgetId, {span: preset.span})}
            >
              {preset.shortLabel} ({preset.span})
            </Tag>
          ))}
        </div>
        <Slider
          min={4}
          max={24}
          step={1}
          disabled={disabled}
          value={widget.span ?? 12}
          marks={{6: '6', 12: '12', 18: '18', 24: '24'}}
          onChange={span => onUpdate(widget.widgetId, {span})}
        />
      </div>

      <Divider style={{margin: '10px 0'}}/>
      <div className="sp-prop-field">
        <label className="sp-prop-label">组件唯一编码 (widgetId)</label>
        <Input
          size="small"
          maxLength={64}
          disabled={disabled}
          value={widget.widgetId}
          onChange={e => {
            const nextId = e.target.value.trim();
            if (nextId) {
              onReplace(widget.widgetId, {...widget, widgetId: nextId});
            }
          }}
        />
      </div>
    </div>
  );

  const diagnosticsTab = diagnostics.length === 0 ? (
    <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="全部组件配置校验通过，可直接保存"/>
  ) : (
    <div className="sp-diag-list">
      {diagnostics.map((item, idx) => (
        <div
          key={`${item.widgetId}_${idx}`}
          role="button"
          tabIndex={0}
          className={`sp-diag-item is-${item.severity}`}
          onClick={() => onSelectWidget(item.widgetId)}
          onKeyDown={e => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              onSelectWidget(item.widgetId);
            }
          }}
        >
          <div className="sp-diag-head">
            <Tag color={item.severity === 'error' ? 'red' : 'orange'}>
              {item.severity === 'error' ? '错误' : '提醒'}
            </Tag>
            <Typography.Text strong ellipsis>{item.widgetTitle}</Typography.Text>
          </div>
          <Typography.Text type="secondary" style={{fontSize: 12}}>{item.message}</Typography.Text>
        </div>
      ))}
    </div>
  );

  return (
    <div className="sp-dashboard-inspector">
      <Tabs
        size="small"
        defaultActiveKey="data"
        items={[
          {key: 'data', label: '数据配置', children: dataTab},
          {key: 'style', label: '布局样式', children: styleTab},
          {
            key: 'diag',
            label: (
              <span>
                校验
                {errorCount > 0 ? (
                  <Badge count={errorCount} size="small" style={{marginLeft: 6}}/>
                ) : warnCount > 0 ? (
                  <Badge count={warnCount} size="small" color="#faad14" style={{marginLeft: 6}}/>
                ) : null}
              </span>
            ),
            children: diagnosticsTab,
          },
        ]}
      />
    </div>
  );
}
