import {Tooltip} from 'antd';
import {post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {resolveLocalizedText, type LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import type {recordPageQuery} from './recordTableModel';

type FieldSummary = {
  fieldId: string;
  label: string;
  labelLocalization?: LocalizedText;
  count: number;
  sum: string;
  average: string;
  min?: string;
  max?: string;
};

type SummaryResponse = {
  totalCount: number;
  scannedCount: number;
  truncated: boolean;
  fields: FieldSummary[];
};

function formatMetricNumber(raw: string, locale: string) {
  const numeric = Number(raw);
  if (!Number.isFinite(numeric)) return raw;
  return new Intl.NumberFormat(locale, {maximumFractionDigits: 4}).format(numeric);
}

export default function RecordSummaryBar({
  url,
  filter,
  refreshToken,
  enabled,
}: {
  url: string;
  filter?: ReturnType<typeof recordPageQuery>['filter'];
  refreshToken: number;
  enabled: boolean;
}) {
  const {t, locale} = useI18n();
  const selected = usePageSelected();
  const summary = useOwnedData<SummaryResponse>(
    ['app-record-summary', url, filter, refreshToken],
    ({signal}) => post<SummaryResponse>(url, {filter: filter ?? null}, {signal, notifyOnError: false}),
    {enabled: enabled && selected, retry: false, staleTime: 10_000},
  );

  if (!enabled || summary.error || !summary.data) {
    return null;
  }

  const data = summary.data;
  if (!data.fields.length) {
    return null;
  }

  return <div className="sp-runtime-summary" role="region" aria-label={t('app.runtime.summary.label', '汇总指标')}>
    <div className="sp-runtime-metric">
      <span className="sp-runtime-metric-label">{t('app.runtime.summary.totalRecords', '匹配记录数')}</span>
      <span className="sp-runtime-metric-value">{formatMetricNumber(String(data.totalCount), locale)}</span>
      {data.truncated && (
        <span className="sp-runtime-metric-sub">
          {t('app.runtime.summary.scannedCap', '已统计前 {count} 条', {count: data.scannedCount})}
        </span>
      )}
    </div>
    {data.fields.map(field => {
      const label = resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
      const tip = [
        `${t('app.runtime.summary.average', '均值')}: ${formatMetricNumber(field.average, locale)}`,
        field.min != null ? `${t('app.runtime.summary.min', '最小')}: ${formatMetricNumber(field.min, locale)}` : undefined,
        field.max != null ? `${t('app.runtime.summary.max', '最大')}: ${formatMetricNumber(field.max, locale)}` : undefined,
      ].filter(Boolean).join(' · ');
      return <Tooltip key={field.fieldId} title={tip}>
        <div className="sp-runtime-metric">
          <span className="sp-runtime-metric-label">{label}</span>
          <span className="sp-runtime-metric-value">{formatMetricNumber(field.sum, locale)}</span>
          <span className="sp-runtime-metric-sub">
            {t('app.runtime.summary.avgShort', '均值 {value}', {value: formatMetricNumber(field.average, locale)})}
          </span>
        </div>
      </Tooltip>;
    })}
  </div>;
}
