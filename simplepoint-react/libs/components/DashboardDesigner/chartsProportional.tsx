import {Empty, Tag, Typography, theme} from 'antd';
import {useId, useState} from 'react';
import {bucketValue, formatWithUnit, layoutTreemap, truncateLabel} from './chartMath.ts';
import {
  HorizontalBarChart,
  SERIES_PALETTE,
  TONE_COLOR,
  TONE_TAG,
} from './chartsCartesian.tsx';
import {
  formatCompactNumber,
  type BreakdownBucket,
  type Tone,
} from './types.ts';

export function PieDonutChart({
  buckets,
  tone,
  unit,
  donut,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
  donut: boolean;
}) {
  const {token} = theme.useToken();
  const [hoveredKey, setHoveredKey] = useState<string | null>(null);
  const positive = buckets.filter(b => bucketValue(b) > 0);
  if (!positive.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无可展示的正数分布数据"/>;
  }

  const palette = SERIES_PALETTE[tone] ?? SERIES_PALETTE.PRIMARY;
  const total = positive.reduce((sum, b) => sum + bucketValue(b), 0);
  const cx = 110;
  const cy = 110;
  const outerR = 88;
  const innerR = donut ? 54 : 0;

  let startAngle = -Math.PI / 2;
  const slices = positive.map((bucket, idx) => {
    const val = bucketValue(bucket);
    const ratio = total > 0 ? val / total : 0;
    const sweep = Math.min(Math.PI * 1.9999, ratio * Math.PI * 2);
    const endAngle = startAngle + sweep;
    const midAngle = startAngle + sweep / 2;
    const color = palette[idx % palette.length];
    const largeArc = sweep > Math.PI ? 1 : 0;
    const x1 = cx + outerR * Math.cos(startAngle);
    const y1 = cy + outerR * Math.sin(startAngle);
    const x2 = cx + outerR * Math.cos(endAngle);
    const y2 = cy + outerR * Math.sin(endAngle);
    let path: string;
    if (donut) {
      const ix1 = cx + innerR * Math.cos(endAngle);
      const iy1 = cy + innerR * Math.sin(endAngle);
      const ix2 = cx + innerR * Math.cos(startAngle);
      const iy2 = cy + innerR * Math.sin(startAngle);
      path = `M ${x1.toFixed(2)} ${y1.toFixed(2)} A ${outerR} ${outerR} 0 ${largeArc} 1 ${x2.toFixed(2)} ${y2.toFixed(2)} L ${ix1.toFixed(2)} ${iy1.toFixed(2)} A ${innerR} ${innerR} 0 ${largeArc} 0 ${ix2.toFixed(2)} ${iy2.toFixed(2)} Z`;
    } else {
      path = `M ${cx} ${cy} L ${x1.toFixed(2)} ${y1.toFixed(2)} A ${outerR} ${outerR} 0 ${largeArc} 1 ${x2.toFixed(2)} ${y2.toFixed(2)} Z`;
    }
    startAngle = endAngle;
    return {bucket, val, ratio, color, path, midAngle};
  });

  const activeSlice = slices.find(s => s.bucket.key === hoveredKey);

  return (
    <div className="sp-chart-pie-wrap">
      <svg viewBox="0 0 220 220" className="sp-chart-pie-svg" role="img" aria-label={donut ? '环形图' : '饼图'}>
        {slices.map(slice => {
          const isActive = hoveredKey === slice.bucket.key;
          const dx = isActive ? Math.cos(slice.midAngle) * 6 : 0;
          const dy = isActive ? Math.sin(slice.midAngle) * 6 : 0;
          return (
            <path
              key={slice.bucket.key}
              d={slice.path}
              fill={slice.color}
              stroke={token.colorBgContainer}
              strokeWidth="2"
              transform={`translate(${dx.toFixed(1)}, ${dy.toFixed(1)})`}
              opacity={hoveredKey && !isActive ? 0.45 : 1}
              className="sp-chart-interactive"
              onMouseEnter={() => setHoveredKey(slice.bucket.key)}
              onMouseLeave={() => setHoveredKey(null)}
            />
          );
        })}
        {donut && (
          <g>
            <text x={cx} y={cy - 6} textAnchor="middle" fontSize="11" fill={token.colorTextSecondary}>
              {activeSlice ? truncateLabel(activeSlice.bucket.label, 8) : '总计'}
            </text>
            <text x={cx} y={cy + 15} textAnchor="middle" fontSize="16" fontWeight="600" fill={token.colorText}>
              {formatCompactNumber(activeSlice ? activeSlice.val : total)}
            </text>
            <text x={cx} y={cy + 31} textAnchor="middle" fontSize="10" fill={token.colorTextTertiary}>
              {activeSlice ? `${Math.round(activeSlice.ratio * 100)}%` : (unit || `${positive.length} 项`)}
            </text>
          </g>
        )}
      </svg>
      <div className="sp-chart-legend">
        {slices.map(slice => {
          const isActive = hoveredKey === slice.bucket.key;
          return (
            <div
              key={slice.bucket.key}
              className={`sp-chart-legend-item${isActive ? ' is-active' : ''}`}
              onMouseEnter={() => setHoveredKey(slice.bucket.key)}
              onMouseLeave={() => setHoveredKey(null)}
            >
              <span className="sp-chart-legend-dot" style={{background: slice.color}}/>
              <span className="sp-chart-legend-label" title={slice.bucket.label}>{slice.bucket.label}</span>
              <span className="sp-chart-legend-val">
                {formatCompactNumber(slice.val)}{unit ? unit : ''} ({Math.round(slice.ratio * 100)}%)
              </span>
            </div>
          );
        })}
      </div>
    </div>
  );
}

export function FunnelChart({
  buckets,
  tone,
  unit,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
}) {
  const {token} = theme.useToken();
  const [hoveredKey, setHoveredKey] = useState<string | null>(null);
  if (!buckets.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无漏斗数据"/>;
  }
  const stages = buckets.slice(0, 8);
  const maxVal = Math.max(...stages.map(b => Math.max(0, bucketValue(b))), 1);
  const palette = SERIES_PALETTE[tone] ?? SERIES_PALETTE.PRIMARY;
  const width = 480;
  const rowH = 34;
  const gap = 4;
  const height = stages.length * (rowH + gap) + 8;
  const centerX = 175;
  const maxBarW = 300;
  const minBarW = 54;

  return (
    <div className="sp-chart-shell">
      <svg viewBox={`0 0 ${width} ${height}`} className="sp-chart-svg" role="img" aria-label="漏斗图">
        {stages.map((stage, idx) => {
          const val = Math.max(0, bucketValue(stage));
          const nextVal = idx < stages.length - 1 ? Math.max(0, bucketValue(stages[idx + 1])) : val * 0.72;
          const topW = minBarW + (val / maxVal) * (maxBarW - minBarW);
          const bottomW = minBarW + (Math.min(val, nextVal) / maxVal) * (maxBarW - minBarW);
          const y = 4 + idx * (rowH + gap);
          const pts = [
            `${(centerX - topW / 2).toFixed(1)},${y}`,
            `${(centerX + topW / 2).toFixed(1)},${y}`,
            `${(centerX + bottomW / 2).toFixed(1)},${y + rowH}`,
            `${(centerX - bottomW / 2).toFixed(1)},${y + rowH}`,
          ].join(' ');
          const color = palette[idx % palette.length];
          const prevVal = idx > 0 ? Math.max(0, bucketValue(stages[idx - 1])) : 0;
          const conv = idx > 0 && prevVal > 0 ? `${Math.round((val / prevVal) * 100)}%` : '100%';
          const isActive = hoveredKey === stage.key;
          return (
            <g
              key={stage.key}
              className="sp-chart-interactive"
              onMouseEnter={() => setHoveredKey(stage.key)}
              onMouseLeave={() => setHoveredKey(null)}
            >
              <polygon
                points={pts}
                fill={color}
                opacity={hoveredKey && !isActive ? 0.5 : 0.92}
              />
              <text
                x={centerX}
                y={y + rowH / 2 + 4}
                textAnchor="middle"
                fontSize="12"
                fontWeight="600"
                fill="#ffffff"
              >
                {truncateLabel(stage.label, 12)}
              </text>
              <text
                x={centerX + maxBarW / 2 + 12}
                y={y + rowH / 2 + 4}
                fontSize="11"
                fill={isActive ? token.colorText : token.colorTextSecondary}
              >
                {formatCompactNumber(val)}{unit ? unit : ''} · 转化 {conv}
              </text>
            </g>
          );
        })}
      </svg>
    </div>
  );
}

export function RadarChart({
  buckets,
  tone,
  unit,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
}) {
  const {token} = theme.useToken();
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null);
  if (buckets.length < 3) {
    return <HorizontalBarChart buckets={buckets} tone={tone} unit={unit}/>;
  }
  const axes = buckets.slice(0, 10);
  const maxVal = Math.max(...axes.map(b => Math.max(0, bucketValue(b))), 1);
  const primary = TONE_COLOR[tone] ?? TONE_COLOR.PRIMARY;
  const cx = 190;
  const cy = 125;
  const radius = 86;
  const rings = [0.25, 0.5, 0.75, 1];

  const coord = (index: number, r: number) => {
    const angle = -Math.PI / 2 + (index / axes.length) * Math.PI * 2;
    return {x: cx + r * Math.cos(angle), y: cy + r * Math.sin(angle)};
  };

  const dataPts = axes.map((b, idx) => {
    const ratio = Math.max(0, bucketValue(b)) / maxVal;
    return {...coord(idx, radius * ratio), bucket: b};
  });
  const polygon = dataPts.map(pt => `${pt.x.toFixed(1)},${pt.y.toFixed(1)}`).join(' ');
  const hovered = hoveredIdx != null ? axes[hoveredIdx] : null;

  return (
    <div className="sp-chart-shell">
      {hovered && (
        <div className="sp-chart-readout">
          <Tag color={TONE_TAG[tone]}>{hovered.label}</Tag>
          <Typography.Text strong>{formatWithUnit(hovered.value ?? hovered.count, unit)}</Typography.Text>
        </div>
      )}
      <svg viewBox="0 0 380 250" className="sp-chart-svg" role="img" aria-label="雷达图">
        {rings.map(ratio => {
          const pts = axes.map((_, i) => {
            const p = coord(i, radius * ratio);
            return `${p.x.toFixed(1)},${p.y.toFixed(1)}`;
          }).join(' ');
          return (
            <polygon
              key={ratio}
              points={pts}
              fill="none"
              stroke={token.colorBorderSecondary}
              strokeWidth="1"
            />
          );
        })}
        {axes.map((axis, idx) => {
          const end = coord(idx, radius);
          const labelPt = coord(idx, radius + 18);
          const anchor = labelPt.x < cx - 8 ? 'end' : labelPt.x > cx + 8 ? 'start' : 'middle';
          return (
            <g key={axis.key}>
              <line x1={cx} y1={cy} x2={end.x} y2={end.y} stroke={token.colorBorderSecondary}/>
              <text
                x={labelPt.x}
                y={labelPt.y + 4}
                textAnchor={anchor}
                fontSize="11"
                fill={hoveredIdx === idx ? token.colorText : token.colorTextSecondary}
              >
                {truncateLabel(axis.label, 8)}
              </text>
            </g>
          );
        })}
        <polygon points={polygon} fill={primary} fillOpacity="0.22" stroke={primary} strokeWidth="2"/>
        {dataPts.map((pt, idx) => (
          <circle
            key={pt.bucket.key}
            cx={pt.x}
            cy={pt.y}
            r={hoveredIdx === idx ? 5.5 : 3.5}
            fill={token.colorBgContainer}
            stroke={primary}
            strokeWidth="2.2"
            className="sp-chart-interactive"
            onMouseEnter={() => setHoveredIdx(idx)}
            onMouseLeave={() => setHoveredIdx(null)}
          />
        ))}
      </svg>
    </div>
  );
}

export function TreemapChart({
  buckets,
  tone,
  unit,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
  unit?: string | null;
}) {
  const {token} = theme.useToken();
  const [hoveredKey, setHoveredKey] = useState<string | null>(null);
  const palette = SERIES_PALETTE[tone] ?? SERIES_PALETTE.PRIMARY;
  const positive = buckets
    .filter(b => bucketValue(b) > 0)
    .slice(0, 14)
    .map((bucket, idx) => ({bucket, val: bucketValue(bucket), color: palette[idx % palette.length]}));
  if (!positive.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无可展示的矩形树图数据"/>;
  }
  const rects = layoutTreemap(positive, 2, 2, 556, 216);
  const hovered = rects.find(r => r.bucket.key === hoveredKey);

  return (
    <div className="sp-chart-shell">
      {hovered && (
        <div className="sp-chart-readout">
          <Tag color={TONE_TAG[tone]}>{hovered.bucket.label}</Tag>
          <Typography.Text strong>{formatWithUnit(hovered.bucket.value ?? hovered.bucket.count, unit)}</Typography.Text>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            · 占比 {Math.round(Number(hovered.bucket.share ?? 0) * 100)}%
          </Typography.Text>
        </div>
      )}
      <svg viewBox="0 0 560 220" className="sp-chart-svg" role="img" aria-label="矩形树图">
        {rects.map(rect => {
          const active = hoveredKey === rect.bucket.key;
          const showLabel = rect.w >= 58 && rect.h >= 34;
          const showVal = rect.w >= 68 && rect.h >= 52;
          return (
            <g
              key={rect.bucket.key}
              className="sp-chart-interactive"
              onMouseEnter={() => setHoveredKey(rect.bucket.key)}
              onMouseLeave={() => setHoveredKey(null)}
            >
              <rect
                x={rect.x + 1.5}
                y={rect.y + 1.5}
                width={Math.max(2, rect.w - 3)}
                height={Math.max(2, rect.h - 3)}
                rx={6}
                fill={rect.color}
                stroke={token.colorBgContainer}
                strokeWidth="1.5"
                opacity={hoveredKey && !active ? 0.52 : 0.92}
              />
              {showLabel && (
                <text
                  x={rect.x + 10}
                  y={rect.y + 22}
                  fontSize="12"
                  fontWeight="600"
                  fill="#ffffff"
                >
                  {truncateLabel(rect.bucket.label, Math.max(4, Math.floor((rect.w - 18) / 11)))}
                </text>
              )}
              {showVal && (
                <text
                  x={rect.x + 10}
                  y={rect.y + 40}
                  fontSize="11"
                  fill="rgba(255,255,255,0.88)"
                >
                  {formatCompactNumber(rect.bucket.value ?? rect.bucket.count)} ({Math.round(Number(rect.bucket.share ?? 0) * 100)}%)
                </text>
              )}
            </g>
          );
        })}
      </svg>
    </div>
  );
}

export function GaugeChart({
  value,
  targetValue,
  tone,
  unit,
  ring,
}: {
  value: number | string | null | undefined;
  targetValue: number | string | null | undefined;
  tone: Tone;
  unit?: string | null;
  ring: boolean;
}) {
  const {token} = theme.useToken();
  const actual = Number(value ?? 0);
  const target = Number(targetValue ?? 0);
  const rawPct = target > 0 ? (actual / target) * 100 : 0;
  const clampedRatio = Math.max(0, Math.min(1, rawPct / 100));
  const color = TONE_COLOR[tone] ?? TONE_COLOR.SUCCESS;

  if (ring) {
    const r = 64;
    const circumference = 2 * Math.PI * r;
    const offset = circumference * (1 - clampedRatio);
    return (
      <div className="sp-chart-gauge-wrap">
        <svg viewBox="0 0 180 180" className="sp-chart-gauge-svg" role="img" aria-label="目标达成率圆环">
          <circle cx="90" cy="90" r={r} fill="none" stroke={token.colorFillTertiary} strokeWidth="14"/>
          <circle
            cx="90"
            cy="90"
            r={r}
            fill="none"
            stroke={color}
            strokeWidth="14"
            strokeLinecap="round"
            strokeDasharray={circumference}
            strokeDashoffset={offset}
            transform="rotate(-90 90 90)"
          />
          <text x="90" y="88" textAnchor="middle" fontSize="24" fontWeight="700" fill={color}>
            {Math.round(rawPct)}%
          </text>
          <text x="90" y="108" textAnchor="middle" fontSize="11" fill={token.colorTextSecondary}>
            达成率
          </text>
        </svg>
        <div className="sp-chart-gauge-footer">
          <span>当前 <strong>{formatWithUnit(actual, unit)}</strong></span>
          <span>目标 {formatWithUnit(target, unit)}</span>
        </div>
      </div>
    );
  }

  const r = 74;
  const arcLen = Math.PI * r;
  const offset = arcLen * (1 - clampedRatio);
  return (
    <div className="sp-chart-gauge-wrap">
      <svg viewBox="0 0 200 124" className="sp-chart-gauge-semi-svg" role="img" aria-label="目标仪表盘">
        <path
          d={`M ${100 - r} 102 A ${r} ${r} 0 0 1 ${100 + r} 102`}
          fill="none"
          stroke={token.colorFillTertiary}
          strokeWidth="14"
          strokeLinecap="round"
        />
        <path
          d={`M ${100 - r} 102 A ${r} ${r} 0 0 1 ${100 + r} 102`}
          fill="none"
          stroke={color}
          strokeWidth="14"
          strokeLinecap="round"
          strokeDasharray={arcLen}
          strokeDashoffset={offset}
        />
        <text x="100" y="84" textAnchor="middle" fontSize="24" fontWeight="700" fill={color}>
          {Math.round(rawPct)}%
        </text>
        <text x="100" y="102" textAnchor="middle" fontSize="11" fill={token.colorTextSecondary}>
          目标达成进度
        </text>
      </svg>
      <div className="sp-chart-gauge-footer">
        <span>实际 <strong>{formatWithUnit(actual, unit)}</strong></span>
        <span>目标 {formatWithUnit(target, unit)}</span>
      </div>
    </div>
  );
}

export function SparklineChart({
  buckets,
  tone,
}: {
  buckets: readonly BreakdownBucket[];
  tone: Tone;
}) {
  const gradId = useId();
  if (buckets.length < 2) return null;
  const width = 220;
  const height = 44;
  const pad = 4;
  const vals = buckets.map(b => Math.max(0, bucketValue(b)));
  const max = Math.max(...vals, 1);
  const min = Math.min(...vals, 0);
  const span = Math.max(max - min, 1);
  const color = TONE_COLOR[tone] ?? TONE_COLOR.PRIMARY;
  const pts = vals.map((v, idx) => {
    const x = pad + (idx / (vals.length - 1)) * (width - pad * 2);
    const y = pad + (1 - (v - min) / span) * (height - pad * 2);
    return {x, y};
  });
  const line = pts.map((p, i) => `${i === 0 ? 'M' : 'L'} ${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(' ');
  const area = `${line} L ${pts[pts.length - 1].x.toFixed(1)} ${height} L ${pts[0].x.toFixed(1)} ${height} Z`;

  return (
    <svg viewBox={`0 0 ${width} ${height}`} className="sp-chart-sparkline" role="img" aria-label="迷你趋势图">
      <defs>
        <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stopColor={color} stopOpacity="0.28"/>
          <stop offset="100%" stopColor={color} stopOpacity="0.02"/>
        </linearGradient>
      </defs>
      <path d={area} fill={`url(#${gradId})`}/>
      <path d={line} fill="none" stroke={color} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"/>
      <circle cx={pts[pts.length - 1].x} cy={pts[pts.length - 1].y} r="3" fill={color}/>
    </svg>
  );
}
