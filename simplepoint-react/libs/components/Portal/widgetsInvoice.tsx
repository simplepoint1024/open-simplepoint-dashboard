import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {Alert, Col, Empty, Row, Skeleton, Space, Statistic, Tag, theme, Typography} from 'antd';
import {useCallback, useEffect, useState} from 'react';
import {formatInvoiceMoney} from '../FormComponents/Invoice/model';
import StatusTag, {type StatusTone} from '../StatusTag';
import {resolvePortalText} from './model';
import PortalWidgetFrame from './PortalWidgetFrame';
import type {PortalRouteItem, PortalWidgetRendererProps} from './types';

interface InvoiceWalletSummary {
  totalOwnCount: number;
  unusedCount: number;
  partiallyUsedCount: number;
  fullyUsedCount: number;
  ownAvailableGross: number | string;
  sharedWithMeCount: number;
  sharedAvailableGross: number | string;
  enterprisePoolCount: number;
  openRiskAlertCount: number;
}

interface InvoiceRiskAlertItem {
  id: string;
  invoiceId: string;
  alertType: string;
  severity: string;
  status: string;
  title: string;
  description?: string | null;
  affectedRecordIds?: string[];
  createdAt?: string | null;
}

interface InvoiceRiskPage {
  content: InvoiceRiskAlertItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

const RISK_TYPE_LABELS: Record<string, string> = {
  RED_FLUSHED: '已红冲',
  VOIDED: '已作废',
  PARTIAL_RED_FLUSHED: '部分红冲',
  SUSPECTED_DUPLICATE: '疑似重复',
  BUYER_MISMATCH: '抬头不符',
  SENSITIVE_GOODS: '敏感品名',
  VERIFY_FAILED: '验真失败',
};

function normalizeRoutePath(path: string): string {
  const trimmed = path.trim();
  if (trimmed.length > 1 && trimmed.endsWith('/')) {
    return trimmed.slice(0, -1);
  }
  return trimmed;
}

function hasRoute(routes: readonly PortalRouteItem[] | undefined, targetPath: string): boolean {
  if (!routes || routes.length === 0) return false;
  const expected = normalizeRoutePath(targetPath);
  return routes.some((route) => normalizeRoutePath(route.path) === expected);
}

function severityTone(severity?: string): {label: string; tone: StatusTone} {
  switch (String(severity ?? '').toUpperCase()) {
    case 'HIGH':
      return {label: '高危', tone: 'error'};
    case 'MEDIUM':
      return {label: '中危', tone: 'warning'};
    default:
      return {label: '低危', tone: 'processing'};
  }
}

/**
 * Portal widget `invoice.my_wallet` / `invoice.my_wallet@1`.
 * Displays personal & shared available invoice counts and amounts with route-gated navigation to `/invoice/wallet`.
 */
export function InvoiceMyWalletPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const {token} = theme.useToken();
  const title =
    resolvePortalText(instance.titleLocalization, instance.title, context.locale) ||
    context.t('invoice.portal.walletTitle', '我的票夹');
  const showSharedCount = instance.config?.showSharedCount !== false;
  const canOpenWallet = hasRoute(context.routes, '/invoice/wallet');

  const [summary, setSummary] = useState<InvoiceWalletSummary | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      if (context.designMode) return;
      setLoading(true);
      setError(null);
      try {
        const res = await get<InvoiceWalletSummary>('/common/invoice/wallet/summary', undefined, {
          signal,
          notifyOnError: false,
        });
        if (signal?.aborted) return;
        setSummary(res);
        setLastUpdatedAt(new Date().toISOString());
      } catch (cause) {
        if (signal?.aborted) return;
        if (isHttpError(cause) && (cause.status === 403 || cause.status === 404 || cause.status === 503)) {
          setError(context.t('invoice.portal.unavailable', '发票管理插件未启用或当前账号暂无票夹权限'));
        } else {
          setError(resolveApiErrorMessage(cause, context.t('invoice.portal.walletLoadFailed', '票夹汇总加载失败')));
        }
        setSummary(null);
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [context],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load, context.tenantId]);

  const availableCount = summary ? summary.unusedCount + summary.partiallyUsedCount : 0;

  const summaryContent = summary ? (
    <>
      <Row gutter={[12, 12]}>
        <Col span={12}>
          <Statistic
            title={context.t('invoice.portal.availableCount', '可用票据数')}
            value={availableCount}
            suffix={context.t('invoice.unit.sheet', '张')}
          />
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            未使用 {summary.unusedCount} · 部分复用 {summary.partiallyUsedCount}
          </Typography.Text>
        </Col>
        <Col span={12}>
          <Statistic
            title={context.t('invoice.portal.availableGross', '剩余可报销总额')}
            value={formatInvoiceMoney(summary.ownAvailableGross)}
            styles={{content: {color: token.colorPrimary, fontSize: 20}}}
          />
        </Col>
      </Row>
      {showSharedCount ? (
        <Space wrap size={8} style={{marginTop: 10}}>
          <Tag color="purple">
            同事共享给我 {summary.sharedWithMeCount} 张 ({formatInvoiceMoney(summary.sharedAvailableGross)})
          </Tag>
          {summary.enterprisePoolCount > 0 ? (
            <Tag color="cyan">企业收票池 {summary.enterprisePoolCount} 张可用</Tag>
          ) : null}
        </Space>
      ) : null}
    </>
  ) : null;

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="FileTextOutlined"
      title={title}
      badge={
        !context.designMode && summary && availableCount > 0 ? (
          <Tag color="blue">{availableCount} 张可用</Tag>
        ) : undefined
      }
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load()}
      extraButtons={
        canOpenWallet
          ? [
              {
                key: 'openWallet',
                sort: 1,
                icon: 'ExportOutlined',
                text: context.t('invoice.portal.openWallet', '进入票夹'),
                onClick: () => context.navigate('/invoice/wallet'),
              },
            ]
          : undefined
      }
    >
      {context.designMode ? (
        <Row gutter={[12, 12]}>
          <Col span={12}>
            <Statistic title="可用票据" value={6} suffix="张" />
          </Col>
          <Col span={12}>
            <Statistic title="剩余可报销" value="¥3,280.00" />
          </Col>
          <Col span={24}>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              运行时实时统计未报销、部分复用及同事共享发票余额，点击直达我的票夹
            </Typography.Text>
          </Col>
        </Row>
      ) : error ? (
        <Alert type="info" showIcon title={error} />
      ) : loading && !summary ? (
        <Skeleton active paragraph={{rows: 2}} />
      ) : summary ? (
        canOpenWallet ? (
          <div
            role="button"
            tabIndex={0}
            style={{cursor: 'pointer'}}
            onClick={() => context.navigate('/invoice/wallet')}
            onKeyDown={(e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                context.navigate('/invoice/wallet');
              }
            }}
          >
            {summaryContent}
          </div>
        ) : (
          <div>{summaryContent}</div>
        )
      ) : null}
    </PortalWidgetFrame>
  );
}

/**
 * Portal widget `invoice.risk_alerts` / `invoice.risk_alerts@1`.
 * Surfaces open red-flush, voided, buyer-mismatch, and duplicate invoice risk alerts with route-gated navigation to `/invoice/risks`.
 */
export function InvoiceRiskAlertsPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title =
    resolvePortalText(instance.titleLocalization, instance.title, context.locale) ||
    context.t('invoice.portal.risksTitle', '发票风险预警');
  const limit = Math.max(1, Math.min(10, Number(instance.config?.limit ?? 5) || 5));
  const canOpenRisks = hasRoute(context.routes, '/invoice/risks');

  const [alerts, setAlerts] = useState<InvoiceRiskAlertItem[]>([]);
  const [totalOpen, setTotalOpen] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      if (context.designMode) return;
      setLoading(true);
      setError(null);
      try {
        const res = await get<InvoiceRiskPage>(
          '/common/invoice/risks',
          {status: 'OPEN', page: 0, size: limit},
          {signal, notifyOnError: false},
        );
        if (signal?.aborted) return;
        setAlerts(res?.content ?? []);
        setTotalOpen(res?.totalElements ?? res?.content?.length ?? 0);
        setLastUpdatedAt(new Date().toISOString());
      } catch (cause) {
        if (signal?.aborted) return;
        if (isHttpError(cause) && (cause.status === 403 || cause.status === 404 || cause.status === 503)) {
          setError(context.t('invoice.portal.risksUnavailable', '发票插件未启用或当前账号暂无风险预警查看权限'));
        } else {
          setError(resolveApiErrorMessage(cause, context.t('invoice.portal.risksLoadFailed', '风险预警加载失败')));
        }
        setAlerts([]);
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [context, limit],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load, context.tenantId]);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="WarningOutlined"
      title={title}
      badge={
        !context.designMode ? (
          <Tag color={totalOpen > 0 ? 'error' : 'success'}>{totalOpen > 0 ? `${totalOpen} 条待处理` : '无异常'}</Tag>
        ) : undefined
      }
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load()}
      extraButtons={
        canOpenRisks
          ? [
              {
                key: 'openRisks',
                sort: 1,
                icon: 'ExportOutlined',
                text: context.t('invoice.portal.openRisks', '风险中心'),
                onClick: () => context.navigate('/invoice/risks'),
              },
            ]
          : undefined
      }
    >
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t(
            'invoice.portal.risksDesignHint',
            '运行时实时展示待处理的红冲、作废、抬头异常与疑似重复发票风险工单，点击进入风险中心处置',
          )}
        </Typography.Text>
      ) : error ? (
        <Alert type="info" showIcon title={error} />
      ) : loading && alerts.length === 0 ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : alerts.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('invoice.portal.noOpenRisks', '当前暂无待处理的发票风险预警')}
        />
      ) : (
        <div className="sp-portal-list">
          {alerts.map((item) => {
            const sev = severityTone(item.severity);
            const affectedCount = item.affectedRecordIds?.length ?? 0;
            const rowBody = (
              <div className="sp-portal-list-main">
                <div className="sp-portal-list-title">
                  <StatusTag label={sev.label} tone={sev.tone} />
                  <Tag>{RISK_TYPE_LABELS[item.alertType] ?? item.alertType}</Tag>
                  <Typography.Text ellipsis strong style={{maxWidth: 220}}>
                    {item.title}
                  </Typography.Text>
                </div>
                <div className="sp-portal-list-meta">
                  {affectedCount > 0 ? <span>影响 {affectedCount} 笔单据</span> : null}
                  {item.createdAt ? (
                    <span>{formatTemporal(item.createdAt, {locale: context.locale, kind: 'datetime'})}</span>
                  ) : null}
                </div>
              </div>
            );
            return canOpenRisks ? (
              <div
                key={item.id}
                role="button"
                tabIndex={0}
                className="sp-portal-list-row"
                style={{cursor: 'pointer'}}
                onClick={() => context.navigate('/invoice/risks')}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    context.navigate('/invoice/risks');
                  }
                }}
              >
                {rowBody}
              </div>
            ) : (
              <div key={item.id} className="sp-portal-list-row">
                {rowBody}
              </div>
            );
          })}
        </div>
      )}
    </PortalWidgetFrame>
  );
}
