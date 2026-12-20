import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntdApp, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  ANALYTICS_BASE,
  downloadCostAttributionCsv,
  fetchAnalyticsCapabilities,
  fetchCostAttribution,
  type CostAttributionGroupBy,
  type CostAttributionRow,
} from '@/api/analytics';
import {formatBillingAmount} from '../Billing/model';
import {CircuitHealthDrawer} from './CircuitHealthDrawer';

const PERIOD_OPTIONS = [7, 30, 90] as const;
const GROUP_BY_OPTIONS: CostAttributionGroupBy[] = ['MODEL', 'DEPARTMENT', 'DAY', 'PROVIDER'];

function groupByLabel(t: (key: string, fallback?: string) => string, dim: CostAttributionGroupBy): string {
  switch (dim) {
    case 'MODEL':
      return t('ai.analytics.groupBy.MODEL', '按模型');
    case 'DEPARTMENT':
      return t('ai.analytics.groupBy.DEPARTMENT', '按部门');
    case 'DAY':
      return t('ai.analytics.groupBy.DAY', '按日期');
    case 'PROVIDER':
      return t('ai.analytics.groupBy.PROVIDER', '按供应商');
    default:
      return dim;
  }
}

function groupColumnTitle(t: (key: string, fallback?: string) => string, dim: CostAttributionGroupBy): string {
  switch (dim) {
    case 'MODEL':
      return t('ai.billing.table.model', '模型');
    case 'DEPARTMENT':
      return t('ai.analytics.column.department', '部门');
    case 'DAY':
      return t('ai.analytics.column.day', '日期');
    case 'PROVIDER':
      return t('ai.analytics.column.provider', '供应商');
    default:
      return dim;
  }
}

function successRateTone(rate: number): StatusTone {
  if (rate >= 95) return 'success';
  if (rate >= 80) return 'warning';
  return 'error';
}

function AnalyticsSession() {
  const {t, ensure, locale} = useI18n();
  const {message} = AntdApp.useApp();
  const pageSelected = usePageSelected();

  useEffect(() => {
    void ensure(['ai-billing', 'ai-common', 'common']);
  }, [ensure, locale]);

  const [days, setDays] = useState<number>(30);
  const [groupBy, setGroupBy] = useState<CostAttributionGroupBy>('MODEL');
  const [circuitOpen, setCircuitOpen] = useState(false);
  const [exporting, setExporting] = useState(false);

  usePageRetention(!circuitOpen && !exporting, circuitOpen || exporting);

  const capsQuery = useData(
    [ANALYTICS_BASE, 'capabilities'],
    ({signal}) => fetchAnalyticsCapabilities(signal),
    {enabled: pageSelected, retry: false, staleTime: 30_000},
  );

  const costQuery = useData(
    [ANALYTICS_BASE, 'cost-attribution', days, groupBy],
    ({signal}) => fetchCostAttribution(days, groupBy, signal),
    {enabled: pageSelected, retry: false},
  );

  const caps = capsQuery.data;
  const report = costQuery.error ? undefined : costQuery.data;
  const rows = useMemo(() => report?.groups ?? [], [report]);

  const handleExportCsv = useCallback(async () => {
    setExporting(true);
    try {
      await downloadCostAttributionCsv(days, groupBy);
      message.success(t('ai.analytics.action.exportCsv', '导出 CSV'));
    } catch (err) {
      message.error(
        resolveApiErrorMessage(err, t('ai.analytics.error.exportFailed', '成本归因 CSV 导出失败，请稍后重试')),
      );
    } finally {
      setExporting(false);
    }
  }, [days, groupBy, message, t]);

  const columns = useMemo<ColumnsType<CostAttributionRow>>(
    () => [
      {
        title: groupColumnTitle(t, groupBy),
        dataIndex: 'groupLabel',
        key: 'groupLabel',
        width: 220,
        ellipsis: true,
        render: (val: string, row) => <Typography.Text strong>{val || row.groupKey}</Typography.Text>,
      },
      {
        title: t('ai.billing.table.invocations', '调用数'),
        dataIndex: 'calls',
        key: 'calls',
        width: 96,
      },
      {
        title: t('ai.analytics.column.succeededCalls', '成功'),
        dataIndex: 'succeededCalls',
        key: 'succeededCalls',
        width: 88,
      },
      {
        title: t('ai.analytics.column.failedCalls', '失败'),
        dataIndex: 'failedCalls',
        key: 'failedCalls',
        width: 88,
        render: (val: number) => (val > 0 ? <Typography.Text type="danger">{val}</Typography.Text> : 0),
      },
      {
        title: t('ai.analytics.column.fallbackCalls', '降级次数'),
        dataIndex: 'fallbackCalls',
        key: 'fallbackCalls',
        width: 96,
        render: (val: number) => (val > 0 ? <Tag color="orange">{val}</Tag> : 0),
      },
      {
        title: t('ai.analytics.column.successRate', '成功率'),
        dataIndex: 'successRate',
        key: 'successRate',
        width: 106,
        render: (val: number) => (
          <StatusTag
            tone={successRateTone(val)}
            label={`${Number.isFinite(val) ? val.toFixed(2) : '0.00'}%`}
          />
        ),
      },
      {
        title: t('ai.analytics.column.avgLatencyMs', '平均延迟'),
        dataIndex: 'avgLatencyMs',
        key: 'avgLatencyMs',
        width: 112,
        render: (val: number) => (Number.isFinite(val) ? `${Math.round(val)} ms` : '—'),
      },
      {
        title: t('ai.billing.table.inputTokens', '输入 Token'),
        dataIndex: 'inputTokens',
        key: 'inputTokens',
        width: 120,
      },
      {
        title: t('ai.billing.table.outputTokens', '输出 Token'),
        dataIndex: 'outputTokens',
        key: 'outputTokens',
        width: 120,
      },
      {
        title: t('ai.analytics.column.totalTokens', '总 Token'),
        dataIndex: 'totalTokens',
        key: 'totalTokens',
        width: 124,
      },
      {
        title: t('ai.billing.table.totalCost', '估算费用'),
        dataIndex: 'estimatedCost',
        key: 'estimatedCost',
        width: 150,
        render: (val: number | string, row) => formatBillingAmount(String(val ?? '0'), row.currency, locale),
      },
      {
        title: t('ai.billing.table.currency', '币种'),
        dataIndex: 'currency',
        key: 'currency',
        width: 84,
      },
    ],
    [groupBy, locale, t],
  );

  const periodLabel = t('ai.analytics.period.days', `近 ${days} 天`, {days});

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        minWidth: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 10,
        overflow: 'hidden',
      }}
    >
      {costQuery.error ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={resolveApiErrorMessage(
            costQuery.error,
            t('ai.analytics.error.queryFailed', '成本归因统计查询失败，请稍后重试'),
          )}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  size: 'small',
                  text: t('table.retry', '重试'),
                  loading: costQuery.isFetching,
                  onClick: () => void costQuery.refetch(),
                },
              ]}
            />
          }
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
        <DataTable<CostAttributionRow>
          fitContainer
          storageKey="ai-workbench-analytics-cost"
          rowKey={row => `${row.groupKey}:${row.currency}`}
          selectable={false}
          defaultOrder="provided"
          loading={costQuery.isFetching}
          columns={columns}
          dataSource={rows}
          refresh={() => {
            void costQuery.refetch();
          }}
          query={{
            mode: 'local',
            scope: 'result',
            contextKey: `${days}:${groupBy}:${report?.to ?? ''}`,
            fields: {
              groupLabel: {type: 'string'},
              calls: {type: 'integer'},
              succeededCalls: {type: 'integer'},
              failedCalls: {type: 'integer'},
              fallbackCalls: {type: 'integer'},
              successRate: {type: 'number'},
              avgLatencyMs: {type: 'number'},
              inputTokens: {type: 'integer'},
              outputTokens: {type: 'integer'},
              totalTokens: {type: 'integer'},
              estimatedCost: {type: 'number'},
              currency: {type: 'string'},
            },
          }}
          scroll={{x: 1320}}
          toolbarExtra={
            <Space size={8} wrap>
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                menu={{
                  trigger: 'click',
                  showLabel: true,
                  label: `${t('ai.analytics.dimensionLabel', '维度')}: ${groupByLabel(t, groupBy)}`,
                  disabled: costQuery.isFetching,
                }}
                buttons={GROUP_BY_OPTIONS.map((dim, idx) => ({
                  key: dim,
                  sort: idx,
                  icon: dim === groupBy ? 'CheckOutlined' : 'PieChartOutlined',
                  text: groupByLabel(t, dim),
                  onClick: () => setGroupBy(dim),
                }))}
              />
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                menu={{
                  trigger: 'click',
                  showLabel: true,
                  label: `${t('ai.analytics.periodLabel', '周期')}: ${periodLabel}`,
                  disabled: costQuery.isFetching,
                }}
                buttons={PERIOD_OPTIONS.map((d, idx) => ({
                  key: `days-${d}`,
                  sort: idx,
                  icon: d === days ? 'CheckOutlined' : 'CalendarOutlined',
                  text: t('ai.analytics.period.days', `近 ${d} 天`, {days: d}),
                  onClick: () => setDays(d),
                }))}
              />
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'circuitHealth',
                    sort: 0,
                    type: 'primary',
                    icon: 'SafetyCertificateOutlined',
                    text: t('ai.analytics.circuit.drawerTitle', '模型熔断与降级路由'),
                    onClick: () => setCircuitOpen(true),
                  },
                  ...(caps?.canExport !== false
                    ? [
                        {
                          key: 'exportCsv',
                          sort: 1,
                          icon: 'DownloadOutlined',
                          loading: exporting,
                          disabled: costQuery.isFetching || !caps?.canExport,
                          text: t('ai.analytics.action.exportCsv', '导出 CSV'),
                          onClick: () => void handleExportCsv(),
                        },
                      ]
                    : []),
                ]}
              />
            </Space>
          }
        />
      </div>

      <CircuitHealthDrawer
        open={circuitOpen && pageSelected}
        canManageResilience={Boolean(caps?.canManageResilience)}
        onClose={() => setCircuitOpen(false)}
      />
    </div>
  );
}

export default function AiAnalyticsPage() {
  const scope = useQueryScope();
  return <AnalyticsSession key={JSON.stringify(scope)} />;
}
