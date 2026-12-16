import {Empty, Progress, Space, Tag, Typography, theme} from 'antd';
import {useId, useState} from 'react';
import {bucketValue, formatWithUnit, truncateLabel} from './chartMath.ts';
import {
  formatCompactNumber,
  type BreakdownBucket,
  type Tone,
} from './types.ts';

export const TONE_COLOR: Record<Tone, string> = {
  DEFAULT: '#334155',
  PRIMARY: '#1677ff',
  SUCCESS: '#16a34a',
  WARNING: '#d97706',
  DANGER: '#dc2626',
};

export const TONE_TAG: Record<Tone, string> = {
  DEFAULT: 'default',
  PRIMARY: 'blue',
  SUCCESS: 'green',
  WARNING: 'orange',
  DANGER: 'red',
};

export const SERIES_PALETTE: Record<Tone, readonly string[]> = {
  PRIMARY: ['#1677ff', '#06b6d4', '#6366f1', '#10b981', '#f59e0b', '#ec4899', '#8b5cf6', '#14b8a6', '#f97316', '#64748b'],
  SUCCESS: ['#16a34a', '#10b981', '#06b6d4', '#1677ff', '#84cc16', '#f59e0b', '#6366f1', '#14b8a6', '#ec4899', '#64748b'],
  WARNING: ['#d97706', '#f59e0b', '#f97316', '#ef4444', '#1677ff', '#10b981', '#8b5cf6', '#06b6d4', '#ec4899', '#64748b'],
  DANGER: ['#dc2626', '#f97316', '#f59e0b', '#ec4899', '#8b5cf6', '#1677ff', '#06b6d4', '#10b981', '#64748b', '#475569'],
  DEFAULT: ['#3b82f6', '#10b981', '#f59e0b', '#6366f1', '#ec4899', '#06b6d4', '#f97316', '#8b5cf6', '#14b8a6', '#64748b'],
};

export function ProgressListChart({
  buckets,
  tone,
  unit,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
}) {
  if (!buckets.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无符合条件的数据"/>;
  }
  const maxVal = Math.max(...buckets.map(b => Math.max(0, bucketValue(b))), 1);
  const strokeColor = TONE_COLOR[tone] ?? TONE_COLOR.PRIMARY;
  return (
    <Space direction="vertical" size={10} style={{width: '100%'}}>
      {buckets.map(bucket => {
        const numeric = bucketValue(bucket);
        const pct = Math.min(100, Math.round((Math.max(0, numeric) / maxVal) * 100));
        const sharePct = Math.round(Number(bucket.share ?? 0) * 100);
        return (
          <div key={bucket.key}>
            <Space style={{width: '100%', justifyContent: 'space-between', marginBottom: 2}}>
              <Typography.Text strong>{bucket.label}</Typography.Text>
              <Typography.Text type="secondary">
                {formatWithUnit(bucket.value ?? bucket.count, unit)} · {bucket.count} 条 ({sharePct}%)
              </Typography.Text>
            </Space>
            <Progress percent={pct} showInfo={false} strokeColor={strokeColor} size="small"/>
          </div>
        );
      })}
    </Space>
  );
}

export function HorizontalBarChart({
  buckets,
  tone,
  unit,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
}) {
  const {token} = theme.useToken();
  const [hovered, setHovered] = useState<string | null>(null);
  if (!buckets.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无符合条件的数据"/>;
  }
  const palette = SERIES_PALETTE[tone] ?? SERIES_PALETTE.PRIMARY;
  const maxVal = Math.max(...buckets.map(b => Math.max(0, bucketValue(b))), 1);

  return (
    <div className="sp-chart-hbar-list">
      {buckets.map((bucket, idx) => {
        const numeric = bucketValue(bucket);
        const pct = Math.max(2, Math.min(100, (Math.max(0, numeric) / maxVal) * 100));
        const sharePct = Math.round(Number(bucket.share ?? 0) * 100);
        const active = hovered === bucket.key;
        const barColor = idx < 3 ? palette[idx % palette.length] : palette[0];
        return (
          <div
            key={bucket.key}
            className={`sp-chart-hbar-row${active ? ' is-active' : ''}`}
            onMouseEnter={() => setHovered(bucket.key)}
            onMouseLeave={() => setHovered(null)}
          >
            <span
              className="sp-chart-rank-badge"
              style={{
                background: idx < 3 ? barColor : token.colorFillSecondary,
                color: idx < 3 ? '#fff' : token.colorTextSecondary,
              }}
            >
              {idx + 1}
            </span>
            <div className="sp-chart-hbar-body">
              <div className="sp-chart-hbar-meta">
                <span className="sp-chart-hbar-label" title={bucket.label}>{bucket.label}</span>
                <span className="sp-chart-hbar-value">
                  <strong>{formatWithUnit(bucket.value ?? bucket.count, unit)}</strong>
                  <span className="sp-chart-muted"> ({sharePct}%)</span>
                </span>
              </div>
              <div className="sp-chart-hbar-track" style={{background: token.colorFillTertiary}}>
                <div
                  className="sp-chart-hbar-fill"
                  style={{width: `${pct}%`, background: barColor, opacity: hovered && !active ? 0.55 : 1}}
                />
              </div>
            </div>
          </div>
        );
      })}
    </div>
  );
}

export function VerticalBarChart({
  buckets,
  tone,
  unit,
  targetValue,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
  targetValue?: number | string | null;
}) {
  const {token} = theme.useToken();
  const gradId = useId();
  const [hoveredIndex, setHoveredIndex] = useState<number | null>(null);
  if (!buckets.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无符合条件的数据"/>;
  }

  const width = 560;
  const height = 230;
  const pad = {top: 24, right: 18, bottom: 42, left: 52};
  const plotW = width - pad.left - pad.right;
  const plotH = height - pad.top - pad.bottom;

  const targetNum = targetValue != null && Number(targetValue) > 0 ? Number(targetValue) : null;
  const rawMax = Math.max(...buckets.map(b => Math.max(0, bucketValue(b))), targetNum ?? 0, 1);
  const yMax = rawMax * 1.15;
  const primary = TONE_COLOR[tone] ?? TONE_COLOR.PRIMARY;
  const palette = SERIES_PALETTE[tone] ?? SERIES_PALETTE.PRIMARY;
  const slotW = plotW / buckets.length;
  const barW = Math.max(10, Math.min(40, slotW * 0.58));
  const yTicks = [0, 0.25, 0.5, 0.75, 1];
  const hovered = hoveredIndex != null ? buckets[hoveredIndex] : null;

  return (
    <div className="sp-chart-shell">
      {hovered && (
        <div className="sp-chart-readout">
          <Tag color={TONE_TAG[tone]}>{hovered.label}</Tag>
          <Typography.Text strong>{formatWithUnit(hovered.value ?? hovered.count, unit)}</Typography.Text>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            · {hovered.count} 条 ({Math.round(Number(hovered.share ?? 0) * 100)}%)
          </Typography.Text>
        </div>
      )}
      <svg viewBox={`0 0 ${width} ${height}`} className="sp-chart-svg" role="img" aria-label="柱状图">
        <defs>
          <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor={primary} stopOpacity="0.95"/>
            <stop offset="100%" stopColor={primary} stopOpacity="0.55"/>
          </linearGradient>
        </defs>
        {yTicks.map(ratio => {
          const y = pad.top + plotH * (1 - ratio);
          return (
            <g key={ratio}>
              <line
                x1={pad.left}
                x2={width - pad.right}
                y1={y}
                y2={y}
                stroke={token.colorBorderSecondary}
                strokeDasharray={ratio === 0 ? undefined : '3 3'}
              />
              <text
                x={pad.left - 8}
                y={y + 4}
                textAnchor="end"
                fontSize="11"
                fill={token.colorTextTertiary}
              >
                {formatCompactNumber(yMax * ratio)}
              </text>
            </g>
          );
        })}
        {targetNum != null && (
          <g>
            <line
              x1={pad.left}
              x2={width - pad.right}
              y1={pad.top + plotH * (1 - targetNum / yMax)}
              y2={pad.top + plotH * (1 - targetNum / yMax)}
              stroke="#ef4444"
              strokeWidth="1.5"
              strokeDasharray="5 4"
            />
            <text
              x={width - pad.right}
              y={pad.top + plotH * (1 - targetNum / yMax) - 4}
              textAnchor="end"
              fontSize="10"
              fill="#ef4444"
            >
              目标 {formatCompactNumber(targetNum)}
            </text>
          </g>
        )}
        {buckets.map((bucket, idx) => {
          const val = Math.max(0, bucketValue(bucket));
          const h = Math.max(2, (val / yMax) * plotH);
          const x = pad.left + idx * slotW + (slotW - barW) / 2;
          const y = pad.top + plotH - h;
          const active = hoveredIndex === idx;
          const fill = buckets.length <= 8 ? palette[idx % palette.length] : `url(#${gradId})`;
          return (
            <g
              key={bucket.key}
              className="sp-chart-interactive"
              onMouseEnter={() => setHoveredIndex(idx)}
              onMouseLeave={() => setHoveredIndex(null)}
            >
              <rect
                x={pad.left + idx * slotW}
                y={pad.top}
                width={slotW}
                height={plotH}
                fill="transparent"
              />
              <rect
                x={x}
                y={y}
                width={barW}
                height={h}
                rx={4}
                fill={fill}
                opacity={hoveredIndex != null && !active ? 0.45 : 1}
              />
              {(active || buckets.length <= 8) && (
                <text
                  x={x + barW / 2}
                  y={Math.max(12, y - 5)}
                  textAnchor="middle"
                  fontSize="10"
                  fontWeight={active ? 600 : 400}
                  fill={active ? token.colorText : token.colorTextSecondary}
                >
                  {formatCompactNumber(val)}
                </text>
              )}
              <text
                x={x + barW / 2}
                y={height - 14}
                textAnchor="middle"
                fontSize="11"
                fill={active ? token.colorText : token.colorTextSecondary}
              >
                {truncateLabel(bucket.label, buckets.length > 8 ? 5 : 8)}
              </text>
            </g>
          );
        })}
      </svg>
    </div>
  );
}

export function LineAreaChart({
  buckets,
  tone,
  unit,
  area,
  targetValue,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
  area: boolean;
  targetValue?: number | string | null;
}) {
  const {token} = theme.useToken();
  const gradId = useId();
  const [hoveredIndex, setHoveredIndex] = useState<number | null>(null);
  if (!buckets.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无时间趋势数据"/>;
  }

  const width = 560;
  const height = 230;
  const pad = {top: 22, right: 20, bottom: 40, left: 52};
  const plotW = width - pad.left - pad.right;
  const plotH = height - pad.top - pad.bottom;

  const targetNum = targetValue != null && Number(targetValue) > 0 ? Number(targetValue) : null;
  const rawMax = Math.max(...buckets.map(b => Math.max(0, bucketValue(b))), targetNum ?? 0, 1);
  const yMax = rawMax * 1.15;
  const primary = TONE_COLOR[tone] ?? TONE_COLOR.PRIMARY;

  const points = buckets.map((bucket, idx) => {
    const val = Math.max(0, bucketValue(bucket));
    const x = buckets.length === 1 ? pad.left + plotW / 2 : pad.left + (idx / (buckets.length - 1)) * plotW;
    const y = pad.top + plotH - (val / yMax) * plotH;
    return {x, y, val, bucket};
  });

  const linePath = points.map((pt, idx) => `${idx === 0 ? 'M' : 'L'} ${pt.x.toFixed(1)} ${pt.y.toFixed(1)}`).join(' ');
  const areaPath =
    points.length > 0
      ? `${linePath} L ${points[points.length - 1].x.toFixed(1)} ${(pad.top + plotH).toFixed(1)} L ${points[0].x.toFixed(1)} ${(pad.top + plotH).toFixed(1)} Z`
      : '';
  const yTicks = [0, 0.25, 0.5, 0.75, 1];
  const labelStride = Math.max(1, Math.ceil(buckets.length / 7));
  const hovered = hoveredIndex != null ? points[hoveredIndex] : null;

  return (
    <div className="sp-chart-shell">
      {hovered && (
        <div className="sp-chart-readout">
          <Tag color={TONE_TAG[tone]}>{hovered.bucket.label}</Tag>
          <Typography.Text strong>{formatWithUnit(hovered.bucket.value ?? hovered.bucket.count, unit)}</Typography.Text>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            · {hovered.bucket.count} 条记录
          </Typography.Text>
        </div>
      )}
      <svg viewBox={`0 0 ${width} ${height}`} className="sp-chart-svg" role="img" aria-label={area ? '面积趋势图' : '折线趋势图'}>
        <defs>
          <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor={primary} stopOpacity="0.34"/>
            <stop offset="100%" stopColor={primary} stopOpacity="0.02"/>
          </linearGradient>
        </defs>
        {yTicks.map(ratio => {
          const y = pad.top + plotH * (1 - ratio);
          return (
            <g key={ratio}>
              <line
                x1={pad.left}
                x2={width - pad.right}
                y1={y}
                y2={y}
                stroke={token.colorBorderSecondary}
                strokeDasharray={ratio === 0 ? undefined : '3 3'}
              />
              <text x={pad.left - 8} y={y + 4} textAnchor="end" fontSize="11" fill={token.colorTextTertiary}>
                {formatCompactNumber(yMax * ratio)}
              </text>
            </g>
          );
        })}
        {targetNum != null && (
          <g>
            <line
              x1={pad.left}
              x2={width - pad.right}
              y1={pad.top + plotH * (1 - targetNum / yMax)}
              y2={pad.top + plotH * (1 - targetNum / yMax)}
              stroke="#ef4444"
              strokeWidth="1.5"
              strokeDasharray="5 4"
            />
            <text
              x={width - pad.right}
              y={pad.top + plotH * (1 - targetNum / yMax) - 4}
              textAnchor="end"
              fontSize="10"
              fill="#ef4444"
            >
              目标 {formatCompactNumber(targetNum)}
            </text>
          </g>
        )}
        {area && areaPath && <path d={areaPath} fill={`url(#${gradId})`}/>}
        {linePath && (
          <path d={linePath} fill="none" stroke={primary} strokeWidth="2.5" strokeLinejoin="round" strokeLinecap="round"/>
        )}
        {hovered && (
          <line
            x1={hovered.x}
            x2={hovered.x}
            y1={pad.top}
            y2={pad.top + plotH}
            stroke={primary}
            strokeOpacity="0.45"
            strokeDasharray="3 3"
          />
        )}
        {points.map((pt, idx) => {
          const active = hoveredIndex === idx;
          const hitW = plotW / Math.max(buckets.length, 1);
          return (
            <g
              key={pt.bucket.key}
              className="sp-chart-interactive"
              onMouseEnter={() => setHoveredIndex(idx)}
              onMouseLeave={() => setHoveredIndex(null)}
            >
              <rect
                x={pt.x - hitW / 2}
                y={pad.top}
                width={hitW}
                height={plotH}
                fill="transparent"
              />
              <circle
                cx={pt.x}
                cy={pt.y}
                r={active ? 5.5 : 3.5}
                fill={token.colorBgContainer}
                stroke={primary}
                strokeWidth={active ? 3 : 2}
              />
              {(idx % labelStride === 0 || idx === points.length - 1) && (
                <text
                  x={pt.x}
                  y={height - 14}
                  textAnchor="middle"
                  fontSize="11"
                  fill={active ? token.colorText : token.colorTextSecondary}
                >
                  {truncateLabel(pt.bucket.label, 10)}
                </text>
              )}
            </g>
          );
        })}
      </svg>
    </div>
  );
}
