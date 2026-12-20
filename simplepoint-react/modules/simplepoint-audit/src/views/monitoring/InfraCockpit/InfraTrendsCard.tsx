import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {Alert, Card, Empty, Spin, Typography} from 'antd';
import {type MouseEvent, useCallback, useEffect, useId, useMemo, useState} from 'react';
import {fetchInfraCockpitHistory, type MetricSnapshotPoint} from '@/api/infra';

type HistoryRangeHours = 6 | 24 | 72 | 168;

interface TrendSeries {
  key: string;
  label: string;
  color: string;
  dashed?: boolean;
  area?: boolean;
  values: number[];
}

interface TrendPanelProps {
  title: string;
  summary: string;
  points: MetricSnapshotPoint[];
  series: TrendSeries[];
  formatValue: (value: number) => string;
  formatTime: (value?: string | null) => string;
  minMaxY?: number;
  maxCapY?: number;
  hoverIndex: number | null;
  onHoverIndex: (index: number | null) => void;
}

const SVG_WIDTH = 360;
const SVG_HEIGHT = 148;
const PAD_LEFT = 42;
const PAD_RIGHT = 12;
const PAD_TOP = 12;
const PAD_BOTTOM = 24;
const PLOT_WIDTH = SVG_WIDTH - PAD_LEFT - PAD_RIGHT;
const PLOT_HEIGHT = SVG_HEIGHT - PAD_TOP - PAD_BOTTOM;

function compactAxisTime(formatted: string): string {
  const parts = formatted.trim().split(/\s+/);
  if (parts.length >= 2) {
    const datePart = parts[0].replace(/^\d{4}[-/]/, '');
    const timePart = parts[1].slice(0, 5);
    return `${datePart} ${timePart}`;
  }
  return formatted.slice(-8);
}

function formatCompactCount(value: number): string {
  if (!Number.isFinite(value)) return '0';
  if (Math.abs(value) >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`;
  if (Math.abs(value) >= 1_000) return `${(value / 1_000).toFixed(1)}k`;
  return Number.isInteger(value) ? String(value) : value.toFixed(1);
}

function formatPercent(value: number): string {
  if (!Number.isFinite(value)) return '0%';
  return `${value.toFixed(value >= 10 || Number.isInteger(value) ? 1 : 2)}%`;
}

function computeUpperBound(series: TrendSeries[], minMaxY: number, maxCapY?: number): number {
  let maxVal = 0;
  for (const item of series) {
    for (const v of item.values) {
      if (Number.isFinite(v) && v > maxVal) maxVal = v;
    }
  }
  const padded = maxVal <= 0 ? minMaxY : Math.max(minMaxY, maxVal * 1.15);
  const rounded = padded <= 10 ? Math.ceil(padded) : Math.ceil(padded / 5) * 5;
  return maxCapY != null ? Math.min(maxCapY, Math.max(rounded, maxVal)) : rounded;
}

function TrendPanel({
  title,
  summary,
  points,
  series,
  formatValue,
  formatTime,
  minMaxY = 4,
  maxCapY,
  hoverIndex,
  onHoverIndex,
}: TrendPanelProps) {
  const gradientId = useId();
  const count = points.length;
  const upperY = useMemo(() => computeUpperBound(series, minMaxY, maxCapY), [series, minMaxY, maxCapY]);

  const xAt = useCallback(
    (index: number): number => {
      if (count <= 1) return PAD_LEFT + PLOT_WIDTH / 2;
      return PAD_LEFT + (index / (count - 1)) * PLOT_WIDTH;
    },
    [count],
  );

  const yAt = useCallback(
    (value: number): number => {
      const safe = Number.isFinite(value) ? Math.max(0, value) : 0;
      const ratio = upperY > 0 ? Math.min(1, safe / upperY) : 0;
      return PAD_TOP + PLOT_HEIGHT * (1 - ratio);
    },
    [upperY],
  );

  const handleMouseMove = (event: MouseEvent<SVGSVGElement>) => {
    if (count === 0) return;
    const rect = event.currentTarget.getBoundingClientRect();
    if (rect.width <= 0) return;
    const svgX = ((event.clientX - rect.left) / rect.width) * SVG_WIDTH;
    const ratio = Math.max(0, Math.min(1, (svgX - PAD_LEFT) / PLOT_WIDTH));
    const idx = count === 1 ? 0 : Math.round(ratio * (count - 1));
    onHoverIndex(idx);
  };

  const activeIdx = hoverIndex != null && hoverIndex >= 0 && hoverIndex < count ? hoverIndex : null;
  const activePoint = activeIdx != null ? points[activeIdx] : null;
  const primaryAreaSeries = series.find((item) => item.area);

  const axisTickIndices = useMemo(() => {
    if (count === 0) return [];
    if (count === 1) return [0];
    if (count === 2) return [0, 1];
    return [0, Math.floor((count - 1) / 2), count - 1];
  }, [count]);

  const yTicks = [0, upperY / 2, upperY];

  return (
    <div className="infra-trend-panel">
      <div className="infra-trend-header">
        <Typography.Text strong>{title}</Typography.Text>
        <span className="infra-trend-meta">{activePoint ? formatTime(activePoint.capturedAt) : summary}</span>
      </div>

      <svg
        className="infra-trend-svg"
        viewBox={`0 0 ${SVG_WIDTH} ${SVG_HEIGHT}`}
        role="img"
        aria-label={title}
        onMouseMove={handleMouseMove}
        onMouseLeave={() => onHoverIndex(null)}
      >
        <defs>
          {primaryAreaSeries && (
            <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={primaryAreaSeries.color} stopOpacity="0.24" />
              <stop offset="100%" stopColor={primaryAreaSeries.color} stopOpacity="0.02" />
            </linearGradient>
          )}
        </defs>

        {yTicks.map((tick) => {
          const y = yAt(tick);
          return (
            <g key={tick}>
              <line
                x1={PAD_LEFT}
                y1={y}
                x2={SVG_WIDTH - PAD_RIGHT}
                y2={y}
                stroke="currentColor"
                strokeOpacity={0.12}
                strokeDasharray="3 3"
              />
              <text x={PAD_LEFT - 6} y={y + 3} textAnchor="end" fontSize={10} fill="currentColor" fillOpacity={0.55}>
                {formatValue(tick)}
              </text>
            </g>
          );
        })}

        {primaryAreaSeries && count >= 2 && (
          <path
            d={`M ${xAt(0)} ${yAt(0)} ${primaryAreaSeries.values
              .map((v, idx) => `L ${xAt(idx)} ${yAt(v)}`)
              .join(' ')} L ${xAt(count - 1)} ${yAt(0)} Z`}
            fill={`url(#${gradientId})`}
          />
        )}

        {series.map((item) => {
          if (count === 0) return null;
          if (count === 1) {
            const cx = xAt(0);
            const cy = yAt(item.values[0] ?? 0);
            return (
              <g key={item.key}>
                <line
                  x1={PAD_LEFT}
                  y1={cy}
                  x2={SVG_WIDTH - PAD_RIGHT}
                  y2={cy}
                  stroke={item.color}
                  strokeOpacity={0.35}
                  strokeWidth={1.25}
                  strokeDasharray={item.dashed ? '4 3' : undefined}
                />
                <circle cx={cx} cy={cy} r={3.5} fill={item.color} />
              </g>
            );
          }
          const polylinePoints = item.values.map((v, idx) => `${xAt(idx)},${yAt(v)}`).join(' ');
          return (
            <polyline
              key={item.key}
              fill="none"
              stroke={item.color}
              strokeWidth={item.dashed ? 1.5 : 2}
              strokeDasharray={item.dashed ? '4 3' : undefined}
              strokeLinejoin="round"
              strokeLinecap="round"
              points={polylinePoints}
            />
          );
        })}

        {activeIdx != null && (
          <g>
            <line
              x1={xAt(activeIdx)}
              y1={PAD_TOP}
              x2={xAt(activeIdx)}
              y2={PAD_TOP + PLOT_HEIGHT}
              stroke="currentColor"
              strokeOpacity={0.28}
              strokeDasharray="2 2"
            />
            {series.map((item) => (
              <circle
                key={`${item.key}-pt`}
                cx={xAt(activeIdx)}
                cy={yAt(item.values[activeIdx] ?? 0)}
                r={3.5}
                fill={item.color}
                stroke="#ffffff"
                strokeWidth={1.5}
              />
            ))}
          </g>
        )}

        {axisTickIndices.map((idx, pos) => {
          const anchor =
            axisTickIndices.length === 1
              ? 'middle'
              : pos === 0
                ? 'start'
                : pos === axisTickIndices.length - 1
                  ? 'end'
                  : 'middle';
          return (
            <text
              key={`${idx}-${pos}`}
              x={xAt(idx)}
              y={SVG_HEIGHT - 6}
              textAnchor={anchor}
              fontSize={10}
              fill="currentColor"
              fillOpacity={0.55}
            >
              {compactAxisTime(formatTime(points[idx]?.capturedAt))}
            </text>
          );
        })}
      </svg>

      <div className="infra-trend-legend">
        {series.map((item) => {
          const shownIndex = activeIdx ?? count - 1;
          const currentVal = shownIndex >= 0 ? item.values[shownIndex] : undefined;
          return (
            <span key={item.key} className="infra-trend-legend-item">
              <span
                className={item.dashed ? 'infra-trend-swatch infra-trend-swatch--dashed' : 'infra-trend-swatch'}
                style={item.dashed ? {borderTopColor: item.color} : {backgroundColor: item.color}}
              />
              <span>{item.label}</span>
              {currentVal !== undefined && (
                <Typography.Text strong style={{fontSize: 12}}>
                  {formatValue(currentVal)}
                </Typography.Text>
              )}
            </span>
          );
        })}
      </div>
    </div>
  );
}

export interface InfraTrendsCardProps {
  t: TranslateFn;
  active: boolean;
  selected: boolean;
  canEvaluate: boolean;
  evaluating: boolean;
  refreshToken: number;
  formatTime: (value?: string | null) => string;
  onEvaluateNow: () => Promise<void>;
}

export default function InfraTrendsCard({
  t,
  active,
  selected,
  canEvaluate,
  evaluating,
  refreshToken,
  formatTime,
  onEvaluateNow,
}: InfraTrendsCardProps) {
  const [hours, setHours] = useState<HistoryRangeHours>(24);
  const [points, setPoints] = useState<MetricSnapshotPoint[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [hoverIndex, setHoverIndex] = useState<number | null>(null);

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    fetchInfraCockpitHistory(hours, controller.signal)
      .then((rows) => {
        if (!controller.signal.aborted) {
          setPoints(Array.isArray(rows) ? rows : []);
          setHoverIndex(null);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setError(resolveApiErrorMessage(err, t('infra.trends.loadFailed', '历史趋势加载失败，请重试')));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [active, hours, refreshToken, t]);

  const headerButtons = useMemo<TableButtonProps[]>(() => {
    const rangeOptions: ReadonlyArray<{hours: HistoryRangeHours; label: string}> = [
      {hours: 6, label: t('infra.trends.range.6h', '近 6 小时')},
      {hours: 24, label: t('infra.trends.range.24h', '近 24 小时')},
      {hours: 72, label: t('infra.trends.range.72h', '近 72 小时')},
      {hours: 168, label: t('infra.trends.range.7d', '近 7 天')},
    ];
    const buttons: TableButtonProps[] = rangeOptions.map((option, idx) => ({
      key: `range-${option.hours}`,
      sort: idx,
      type: hours === option.hours ? 'primary' : 'default',
      text: option.label,
      disabled: !selected || evaluating,
      onClick: () => setHours(option.hours),
    }));
    if (canEvaluate) {
      buttons.push({
        key: 'evaluate-now',
        sort: rangeOptions.length + 1,
        icon: 'ThunderboltOutlined',
        type: 'primary',
        text: t('infra.alert.action.evaluateNow', '立即采集并评估告警'),
        loading: evaluating,
        disabled: !selected || evaluating,
        onClick: () => {
          void onEvaluateNow();
        },
      });
    }
    return buttons;
  }, [canEvaluate, evaluating, hours, onEvaluateNow, selected, t]);

  const latest = points.length > 0 ? points[points.length - 1] : null;

  const serviceSeries = useMemo<TrendSeries[]>(
    () => [
      {
        key: 'servicesUp',
        label: t('infra.trends.series.servicesUp', '健康服务'),
        color: '#16a34a',
        area: true,
        values: points.map((p) => p.servicesUp),
      },
      {
        key: 'servicesTotal',
        label: t('infra.trends.series.servicesTotal', '服务总数'),
        color: '#2563eb',
        dashed: true,
        values: points.map((p) => p.servicesTotal),
      },
      {
        key: 'servicesDown',
        label: t('infra.trends.series.servicesDown', '宕机服务'),
        color: '#dc2626',
        values: points.map((p) => p.servicesDown),
      },
    ],
    [points, t],
  );

  const mqSeries = useMemo<TrendSeries[]>(
    () => [
      {
        key: 'mqMessagesReady',
        label: t('infra.trends.series.mqReady', 'MQ 就绪积压'),
        color: '#d97706',
        area: true,
        values: points.map((p) => p.mqMessagesReady),
      },
      {
        key: 'mqDlqMessages',
        label: t('infra.trends.series.mqDlq', 'MQ 死信'),
        color: '#dc2626',
        values: points.map((p) => p.mqDlqMessages),
      },
      {
        key: 'outboxDead',
        label: t('infra.trends.series.outboxDead', 'Outbox 死信'),
        color: '#7c3aed',
        dashed: true,
        values: points.map((p) => p.outboxDead),
      },
    ],
    [points, t],
  );

  const routeSeries = useMemo<TrendSeries[]>(
    () => [
      {
        key: 'routeErrorRate',
        label: t('infra.trends.series.routeErrorRate', '路由错误率'),
        color: '#e11d48',
        area: true,
        values: points.map((p) => p.routeErrorRate),
      },
    ],
    [points, t],
  );

  return (
    <Card
      size="small"
      title={t('infra.trends.title', '历史时序监控趋势（Time-Series Trends）')}
      extra={<TableActions selectedKeys={[]} selectedRows={[]} buttons={headerButtons} />}
    >
      {error && <Alert type="error" showIcon title={error} style={{marginBottom: 12}} />}
      <Spin spinning={loading}>
        {points.length > 0 ? (
          <div className="infra-trends-grid">
            <TrendPanel
              title={t('infra.trends.panel.services', '服务健康数')}
              summary={latest ? `${latest.servicesUp} / ${latest.servicesTotal}` : '—'}
              points={points}
              series={serviceSeries}
              formatValue={formatCompactCount}
              formatTime={formatTime}
              minMaxY={4}
              hoverIndex={hoverIndex}
              onHoverIndex={setHoverIndex}
            />
            <TrendPanel
              title={t('infra.trends.panel.mq', 'MQ 积压与死信数')}
              summary={
                latest
                  ? `${formatCompactCount(latest.mqMessagesReady)} / DLQ ${formatCompactCount(latest.mqDlqMessages)}`
                  : '—'
              }
              points={points}
              series={mqSeries}
              formatValue={formatCompactCount}
              formatTime={formatTime}
              minMaxY={10}
              hoverIndex={hoverIndex}
              onHoverIndex={setHoverIndex}
            />
            <TrendPanel
              title={t('infra.trends.panel.routeErrorRate', '路由错误率')}
              summary={
                latest
                  ? `${formatPercent(latest.routeErrorRate)} · ${t('infra.trends.routeCount', '路由数')} ${latest.routeCount}`
                  : '—'
              }
              points={points}
              series={routeSeries}
              formatValue={formatPercent}
              formatTime={formatTime}
              minMaxY={5}
              maxCapY={100}
              hoverIndex={hoverIndex}
              onHoverIndex={setHoverIndex}
            />
          </div>
        ) : (
          !loading && (
            <Empty
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              description={t(
                'infra.trends.empty',
                '当前时间窗口内尚无历史时序快照，可点击“立即采集并评估告警”生成首条记录',
              )}
            />
          )
        )}
      </Spin>
    </Card>
  );
}
