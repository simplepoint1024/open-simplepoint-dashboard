import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Empty, Radio, Segmented, Space, Tag, Typography} from 'antd';
import {useMemo, useState} from 'react';
import type {SqlQueryResult} from './types';

type ChartKind = 'bar' | 'line' | 'pie';

const PALETTE = [
  '#1677ff', '#13c2c2', '#52c41a', '#fa8c16', '#722ed1',
  '#eb2f96', '#2f54eb', '#faad14', '#a0d911', '#f5222d',
];

const toNumber = (value: unknown): number | null => {
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
};

const formatCompact = (value: number): string => {
  if (Math.abs(value) >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`;
  if (Math.abs(value) >= 1_000) return `${(value / 1_000).toFixed(1)}k`;
  return Number.isInteger(value) ? String(value) : value.toFixed(2);
};

export const SqlResultChart = ({queryResult}: {queryResult: SqlQueryResult | null}) => {
  const {t} = useI18n();
  const [chartKind, setChartKind] = useState<ChartKind>('bar');
  const [selectedLabelIdx, setSelectedLabelIdx] = useState<number | null>(null);
  const [selectedValueIdx, setSelectedValueIdx] = useState<number | null>(null);

  const analysis = useMemo(() => {
    if (!queryResult || !queryResult.columns.length || !queryResult.rows.length) {
      return {numericColumns: [] as number[], labelColumns: [] as number[]};
    }
    const sample = queryResult.rows.slice(0, 50);
    const numericColumns: number[] = [];
    const labelColumns: number[] = [];
    queryResult.columns.forEach((_col, colIdx) => {
      let nonNull = 0;
      let numeric = 0;
      for (const row of sample) {
        const val = row?.[colIdx];
        if (val === null || val === undefined || val === '') continue;
        nonNull += 1;
        if (toNumber(val) !== null) numeric += 1;
      }
      if (nonNull > 0 && numeric === nonNull) {
        numericColumns.push(colIdx);
      } else {
        labelColumns.push(colIdx);
      }
    });
    return {numericColumns, labelColumns};
  }, [queryResult]);

  if (!queryResult || !queryResult.rows.length) {
    return <Empty description={t('dna.federation.sqlConsole.page.chart.empty', '执行查询返回数据后可一键生成图表')} />;
  }

  if (analysis.numericColumns.length === 0) {
    return (
      <Empty description={t('dna.federation.sqlConsole.page.chart.noNumeric', '当前结果集未包含数值列，无法绘制图表')} />
    );
  }

  const valueIdx = selectedValueIdx != null && analysis.numericColumns.includes(selectedValueIdx)
    ? selectedValueIdx
    : analysis.numericColumns[0];
  const defaultLabel = analysis.labelColumns[0] ?? (queryResult.columns.length > 1 ? (valueIdx === 0 ? 1 : 0) : 0);
  const labelIdx = selectedLabelIdx != null && selectedLabelIdx < queryResult.columns.length
    ? selectedLabelIdx
    : defaultLabel;

  const points = queryResult.rows.slice(0, 30).map((row, idx) => ({
    label: row?.[labelIdx] == null ? `#${idx + 1}` : String(row[labelIdx]),
    value: toNumber(row?.[valueIdx]) ?? 0,
  }));

  const maxValue = Math.max(...points.map(p => p.value), 0);
  const minValue = Math.min(...points.map(p => p.value), 0);
  const range = Math.max(maxValue - minValue, 1);

  const width = 760;
  const height = 270;
  const padLeft = 58;
  const padRight = 24;
  const padTop = 20;
  const padBottom = 56;
  const plotW = width - padLeft - padRight;
  const plotH = height - padTop - padBottom;
  const zeroY = padTop + ((maxValue - 0) / range) * plotH;

  const pieTotal = points.reduce((sum, p) => sum + Math.max(0, p.value), 0);

  return (
    <Space orientation="vertical" size={12} style={{display: 'flex', padding: '4px 0'}}>
      <Space wrap size={12} align="center">
        <Segmented
          size="small"
          value={chartKind}
          onChange={value => setChartKind(value as ChartKind)}
          options={[
            {label: t('dna.federation.sqlConsole.page.chart.bar', '柱状图'), value: 'bar'},
            {label: t('dna.federation.sqlConsole.page.chart.line', '折线图'), value: 'line'},
            {label: t('dna.federation.sqlConsole.page.chart.pie', '饼图'), value: 'pie'},
          ]}
        />
        <Space size={4} wrap>
          <Typography.Text type="secondary">{t('dna.federation.sqlConsole.page.chart.xAxis', '维度')}:</Typography.Text>
          <Radio.Group
            size="small"
            optionType="button"
            value={labelIdx}
            onChange={event => setSelectedLabelIdx(event.target.value as number)}
            options={queryResult.columns.slice(0, 8).map((col, idx) => ({label: col.name, value: idx}))}
          />
        </Space>
        <Space size={4} wrap>
          <Typography.Text type="secondary">{t('dna.federation.sqlConsole.page.chart.yAxis', '指标')}:</Typography.Text>
          <Radio.Group
            size="small"
            optionType="button"
            value={valueIdx}
            onChange={event => setSelectedValueIdx(event.target.value as number)}
            options={analysis.numericColumns.slice(0, 8).map(idx => ({label: queryResult.columns[idx]?.name ?? `#${idx + 1}`, value: idx}))}
          />
        </Space>
        {queryResult.rows.length > 30 ? (
          <Tag color="blue">{t('dna.federation.sqlConsole.page.chart.top30', '仅展示前 30 条记录')}</Tag>
        ) : null}
      </Space>

      {chartKind === 'pie' ? (
        pieTotal <= 0 ? (
          <Empty description={t('dna.federation.sqlConsole.page.chart.piePositiveOnly', '饼图需要大于 0 的数值数据')} />
        ) : (
          <div className="dna-sql-chart-pie-wrap">
            <svg viewBox="0 0 260 260" width="240" height="240" role="img" aria-label="Pie chart">
              {(() => {
                let cumulative = 0;
                const cx = 130;
                const cy = 130;
                const r = 105;
                return points.filter(p => p.value > 0).map((point, idx) => {
                  const startAngle = (cumulative / pieTotal) * Math.PI * 2 - Math.PI / 2;
                  cumulative += point.value;
                  const endAngle = (cumulative / pieTotal) * Math.PI * 2 - Math.PI / 2;
                  const largeArc = endAngle - startAngle > Math.PI ? 1 : 0;
                  const x1 = cx + r * Math.cos(startAngle);
                  const y1 = cy + r * Math.sin(startAngle);
                  const x2 = cx + r * Math.cos(endAngle);
                  const y2 = cy + r * Math.sin(endAngle);
                  const pct = ((point.value / pieTotal) * 100).toFixed(1);
                  const d = points.filter(p => p.value > 0).length === 1
                    ? `M ${cx} ${cy - r} A ${r} ${r} 0 1 1 ${cx - 0.01} ${cy - r} Z`
                    : `M ${cx} ${cy} L ${x1} ${y1} A ${r} ${r} 0 ${largeArc} 1 ${x2} ${y2} Z`;
                  return (
                    <path key={`${point.label}-${idx}`} d={d} fill={PALETTE[idx % PALETTE.length]} stroke="#fff" strokeWidth={1.5}>
                      <title>{`${point.label}: ${point.value} (${pct}%)`}</title>
                    </path>
                  );
                });
              })()}
            </svg>
            <div className="dna-sql-chart-legend">
              {points.filter(p => p.value > 0).slice(0, 15).map((point, idx) => (
                <div key={`${point.label}-${idx}`} className="dna-sql-chart-legend-item">
                  <span className="dna-sql-chart-swatch" style={{background: PALETTE[idx % PALETTE.length]}} />
                  <Typography.Text ellipsis style={{maxWidth: 180}}>{point.label}</Typography.Text>
                  <Typography.Text type="secondary">
                    {formatCompact(point.value)} ({((point.value / pieTotal) * 100).toFixed(1)}%)
                  </Typography.Text>
                </div>
              ))}
            </div>
          </div>
        )
      ) : (
        <div className="dna-sql-chart-canvas">
          <svg viewBox={`0 0 ${width} ${height}`} width="100%" height={height} role="img" aria-label={`${chartKind} chart`}>
            {[0, 0.25, 0.5, 0.75, 1].map((ratio, idx) => {
              const y = padTop + ratio * plotH;
              const val = maxValue - ratio * range;
              return (
                <g key={idx}>
                  <line x1={padLeft} y1={y} x2={width - padRight} y2={y} stroke="var(--sql-border, #e5e7eb)" strokeDasharray="3 3" />
                  <text x={padLeft - 8} y={y + 4} textAnchor="end" fontSize="11" fill="var(--sql-muted, #666)">
                    {formatCompact(val)}
                  </text>
                </g>
              );
            })}
            <line x1={padLeft} y1={zeroY} x2={width - padRight} y2={zeroY} stroke="var(--sql-muted, #999)" strokeWidth={1} />
            {chartKind === 'bar' ? points.map((point, idx) => {
              const slotW = plotW / points.length;
              const barW = Math.max(8, Math.min(42, slotW * 0.64));
              const x = padLeft + idx * slotW + (slotW - barW) / 2;
              const valY = padTop + ((maxValue - point.value) / range) * plotH;
              const barY = Math.min(valY, zeroY);
              const barH = Math.max(2, Math.abs(zeroY - valY));
              const shortLabel = point.label.length > 10 ? `${point.label.slice(0, 9)}…` : point.label;
              return (
                <g key={`${point.label}-${idx}`}>
                  <rect x={x} y={barY} width={barW} height={barH} rx={3} fill={PALETTE[idx % PALETTE.length]}>
                    <title>{`${point.label}: ${point.value}`}</title>
                  </rect>
                  <text
                    x={x + barW / 2}
                    y={height - padBottom + 16}
                    textAnchor="middle"
                    fontSize="10"
                    fill="var(--sql-muted, #666)"
                  >
                    {shortLabel}
                  </text>
                </g>
              );
            }) : (
              <>
                <polyline
                  fill="none"
                  stroke="#1677ff"
                  strokeWidth={2.2}
                  points={points.map((point, idx) => {
                    const x = padLeft + (points.length === 1 ? plotW / 2 : (idx / (points.length - 1)) * plotW);
                    const y = padTop + ((maxValue - point.value) / range) * plotH;
                    return `${x},${y}`;
                  }).join(' ')}
                />
                {points.map((point, idx) => {
                  const x = padLeft + (points.length === 1 ? plotW / 2 : (idx / (points.length - 1)) * plotW);
                  const y = padTop + ((maxValue - point.value) / range) * plotH;
                  const shortLabel = point.label.length > 10 ? `${point.label.slice(0, 9)}…` : point.label;
                  return (
                    <g key={`${point.label}-${idx}`}>
                      <circle cx={x} cy={y} r={4} fill="#1677ff" stroke="#fff" strokeWidth={1.5}>
                        <title>{`${point.label}: ${point.value}`}</title>
                      </circle>
                      {points.length <= 15 || idx % Math.ceil(points.length / 12) === 0 ? (
                        <text x={x} y={height - padBottom + 16} textAnchor="middle" fontSize="10" fill="var(--sql-muted, #666)">
                          {shortLabel}
                        </text>
                      ) : null}
                    </g>
                  );
                })}
              </>
            )}
          </svg>
        </div>
      )}
    </Space>
  );
};
