import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, Card, Descriptions, Divider, Empty, Space, Spin, Tag, Timeline, Typography} from 'antd';
import {useEffect, useState} from 'react';
import DataTable, {type ColumnsType} from '../../DataTable';
import ReferenceLabel from '../../ReferenceLabel';
import ResourceDrawer from '../../ResourceDrawer';
import StatusTag, {type StatusPresentation} from '../../StatusTag';
import TableActions from '../../Table/Actions';
import InvoiceFilePreviewDrawer from './FilePreviewDrawer';
import {
  type AllocationLedgerRow,
  formatInvoiceCategoryLabel,
  formatInvoiceMoney,
  getVerifyStatusPresentation,
  type InvoiceFieldSnapshot,
  type InvoiceTraceabilityView,
} from './model';

export interface InvoiceTraceabilityDrawerProps {
  open: boolean;
  invoiceId?: string | null;
  fallbackSnapshot?: InvoiceFieldSnapshot | null;
  onClose: () => void;
}

const ALLOCATION_STATUS_MAP: Record<string, StatusPresentation> = {
  RESERVED: {label: '审批预占中', tone: 'processing'},
  CONSUMED: {label: '已审批核销', tone: 'success'},
  RELEASED: {label: '已驳回释放', tone: 'neutral'},
  RISK_FLAGGED: {label: '风险拦截', tone: 'error'},
};

const SPLIT_MODE_LABELS: Record<string, string> = {
  FULL: '整票',
  BY_LINE: '按明细行',
  BY_AMOUNT: '部分金额',
};

const EVENT_TYPE_LABELS: Record<string, {label: string; color: string}> = {
  RESERVE: {label: '提交预占', color: 'blue'},
  CONSUME: {label: '审批核销', color: 'green'},
  RELEASE: {label: '退回释放', color: 'gray'},
  RED_FLUSH_MARK: {label: '红冲/作废标记', color: 'red'},
};

/**
 * Cross-workflow invoice traceability & mathematical balance drawer.
 * Gracefully degrades to embedded snapshot view if the invoice plugin is unavailable/uninstalled.
 */
export default function InvoiceTraceabilityDrawer({
  open,
  invoiceId,
  fallbackSnapshot,
  onClose,
}: InvoiceTraceabilityDrawerProps) {
  const {t, locale} = useI18n();
  const [loading, setLoading] = useState(false);
  const [data, setData] = useState<InvoiceTraceabilityView | null>(null);
  const [degradedMessage, setDegradedMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [previewOpen, setPreviewOpen] = useState(false);

  useEffect(() => {
    if (!open || !invoiceId) {
      setData(null);
      setDegradedMessage(null);
      setErrorMessage(null);
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setDegradedMessage(null);
    setErrorMessage(null);
    get<InvoiceTraceabilityView>(
      `/common/invoice/allocations/trace/invoice/${encodeURIComponent(invoiceId)}`,
      undefined,
      {signal: controller.signal, notifyOnError: false},
    )
      .then((result) => {
        if (!controller.signal.aborted) {
          setData(result);
        }
      })
      .catch((cause) => {
        if (controller.signal.aborted) return;
        if (isHttpError(cause) && (cause.status === 403 || cause.status === 404 || cause.status === 503)) {
          setDegradedMessage(
            t(
              'invoice.trace.degraded',
              '发票服务当前未安装、已停用或无权实时穿透查询，已降级为单据内嵌只读凭证快照展示。',
            ),
          );
        } else {
          setErrorMessage(resolveApiErrorMessage(cause, t('invoice.trace.loadFailed', '加载整票去向溯源失败')));
        }
        setData(null);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [open, invoiceId, t]);

  const columns: ColumnsType<AllocationLedgerRow> = [
    {
      title: t('invoice.trace.sourceRecord', '关联业务单据'),
      dataIndex: 'sourceRecordId',
      key: 'sourceRecordId',
      width: 210,
      render: (val: string | null | undefined, row) => {
        const displayNo = row.sourceBillNo || val || '—';
        const canDrillThrough = Boolean(
          row.sourceAppId && row.sourcePageId && row.sourceRecordId && !row.sourceRecordId.startsWith('op:'),
        );
        const drillToRecord = () => {
          if (!canDrillThrough || !row.sourceAppId || !row.sourcePageId || !row.sourceRecordId) return;
          onClose();
          window.location.hash = `#/app/runtime/${encodeURIComponent(row.sourceAppId)}/${encodeURIComponent(row.sourcePageId)}?recordId=${encodeURIComponent(row.sourceRecordId)}`;
        };
        return (
          <Space orientation="vertical" size={0}>
            {canDrillThrough ? (
              <Typography.Link strong onClick={drillToRecord}>
                {displayNo}
              </Typography.Link>
            ) : (
              <Typography.Text strong copyable={Boolean(val)}>
                {displayNo}
              </Typography.Text>
            )}
            {row.sourceTitle && (
              <Typography.Text type="secondary" ellipsis style={{fontSize: 12, maxWidth: 195}}>
                {row.sourceTitle}
              </Typography.Text>
            )}
            {row.workflowInstanceId && (
              <Typography.Text type="secondary" style={{fontSize: 11}}>
                流程: {row.workflowInstanceId}
              </Typography.Text>
            )}
          </Space>
        );
      },
    },
    {
      title: t('invoice.trace.splitMode', '分摊方式'),
      dataIndex: 'splitMode',
      key: 'splitMode',
      width: 96,
      render: (mode: string) => <Tag>{SPLIT_MODE_LABELS[mode] ?? mode}</Tag>,
    },
    {
      title: t('invoice.trace.claimant', '报销/申领人'),
      dataIndex: 'claimantDisplayName',
      key: 'claimantDisplayName',
      width: 120,
      render: (val: string | null | undefined, row) =>
        row.claimantUserId ? (
          <ReferenceLabel value={row.claimantUserId} projection={{id: row.claimantUserId, label: val || null}} />
        ) : (
          val || '—'
        ),
    },
    {
      title: t('invoice.trace.allocatedGross', '含税占用'),
      dataIndex: 'allocatedGross',
      key: 'allocatedGross',
      align: 'right',
      width: 115,
      render: (val: number | string) => <Typography.Text strong>{formatInvoiceMoney(val)}</Typography.Text>,
    },
    {
      title: t('invoice.trace.taxAndBook', '计入费用 / 可抵扣税'),
      key: 'taxAndBook',
      width: 175,
      render: (_, row) => (
        <Space orientation="vertical" size={0}>
          <span>计费: {formatInvoiceMoney(row.expenseBookAmount)}</span>
          <Typography.Text type="secondary" style={{fontSize: 11}}>
            {row.taxDeductible ? `可抵扣税 ${formatInvoiceMoney(row.deductibleTaxAmount)}` : '进项税不可抵扣'}
          </Typography.Text>
        </Space>
      ),
    },
    {
      title: t('invoice.trace.status', '台账状态'),
      dataIndex: 'allocationStatus',
      key: 'allocationStatus',
      width: 115,
      render: (status: string) => {
        const meta = ALLOCATION_STATUS_MAP[status] ?? {label: status, tone: 'neutral' as const};
        return <StatusTag label={meta.label} tone={meta.tone} />;
      },
    },
    {
      title: t('invoice.trace.updatedAt', '更新时间'),
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      width: 160,
      render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
    },
  ];

  const verifyStatus = getVerifyStatusPresentation(data?.invoice.verifyStatus ?? fallbackSnapshot?.verifyStatus);

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={860}
      title={t('invoice.trace.title', '整票去向溯源与额度账本')}
      onClose={onClose}
    >
      <Spin spinning={loading}>
        {degradedMessage && (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <Alert type="info" showIcon title={degradedMessage} />
            {fallbackSnapshot ? (
              <Card size="small" title={t('invoice.trace.snapshotTitle', '单据内嵌不可变发票快照')}>
                <Descriptions size="small" column={2} bordered>
                  <Descriptions.Item label="销方名称">{fallbackSnapshot.sellerName || '—'}</Descriptions.Item>
                  <Descriptions.Item label="发票种类">
                    {formatInvoiceCategoryLabel(fallbackSnapshot.invoiceCategory)}
                  </Descriptions.Item>
                  <Descriptions.Item label="发票号码">{fallbackSnapshot.invoiceNo || '—'}</Descriptions.Item>
                  <Descriptions.Item label="开票日期">{fallbackSnapshot.issueDate || '—'}</Descriptions.Item>
                  <Descriptions.Item label="票面总额">
                    {fallbackSnapshot.totalAmount ? formatInvoiceMoney(fallbackSnapshot.totalAmount) : '—'}
                  </Descriptions.Item>
                  <Descriptions.Item label="验真状态">
                    <StatusTag label={verifyStatus.label} tone={verifyStatus.tone} />
                  </Descriptions.Item>
                  <Descriptions.Item label="品名摘要" span={2}>
                    {fallbackSnapshot.goodsSummary || '—'}
                  </Descriptions.Item>
                </Descriptions>
              </Card>
            ) : (
              <Empty description={t('invoice.trace.noSnapshot', '暂无快照信息')} />
            )}
          </Space>
        )}

        {errorMessage && <Alert type="error" showIcon title={errorMessage} style={{marginBottom: 12}} />}

        {data && (
          <Space orientation="vertical" size={14} style={{width: '100%'}}>
            <Card
              size="small"
              title={data.invoice.sellerName || data.invoice.invoiceNo}
              extra={
                data.invoice.fileSha256 || data.invoice.storageObjectId ? (
                  <TableActions
                    appearance="row"
                    selectedKeys={[data.invoice.id]}
                    selectedRows={[data.invoice]}
                    buttons={[
                      {
                        key: 'previewOriginal',
                        sort: 0,
                        icon: 'EyeOutlined',
                        text: t('invoice.widget.viewOriginal', '查看原票'),
                        onClick: () => setPreviewOpen(true),
                      },
                    ]}
                  />
                ) : undefined
              }
            >
              <Descriptions size="small" column={2}>
                <Descriptions.Item label="发票种类">
                  <Tag color="blue">{formatInvoiceCategoryLabel(data.invoice.invoiceCategory)}</Tag>
                </Descriptions.Item>
                <Descriptions.Item label="验真状态">
                  <StatusTag label={verifyStatus.label} tone={verifyStatus.tone} />
                </Descriptions.Item>
                <Descriptions.Item label="发票号码">{data.invoice.invoiceNo}</Descriptions.Item>
                <Descriptions.Item label="开票日期">{data.invoice.issueDate || '—'}</Descriptions.Item>
                <Descriptions.Item label="购方抬头">{data.invoice.buyerName || '—'}</Descriptions.Item>
                <Descriptions.Item label="票面价税合计">
                  <Typography.Text strong>{formatInvoiceMoney(data.invoice.totalAmount)}</Typography.Text>
                  <Typography.Text type="secondary" style={{marginLeft: 8, fontSize: 12}}>
                    (不含税 {formatInvoiceMoney(data.invoice.amountExclTax)} + 税{' '}
                    {formatInvoiceMoney(data.invoice.taxAmount)})
                  </Typography.Text>
                </Descriptions.Item>
              </Descriptions>
            </Card>

            <Alert
              type={data.balanced ? 'success' : 'warning'}
              showIcon
              title={
                data.balanced
                  ? t('invoice.trace.balancedTitle', '总额守恒校验通过（账目绝对平衡）')
                  : t('invoice.trace.unbalancedTitle', '检测到账目差异，请财务核对')
              }
              description={
                data.balanceSummary ||
                `已核销 ${formatInvoiceMoney(data.consumedTotal)} + 审批预占 ${formatInvoiceMoney(data.reservedTotal)} + 剩余可用 ${formatInvoiceMoney(data.availableTotal)} = 票面 ${formatInvoiceMoney(data.invoice.totalAmount)}`
              }
            />

            <div>
              <Typography.Text strong style={{display: 'block', marginBottom: 8}}>
                {t('invoice.trace.allocationsTitle', '跨流程分摊台账')}（{data.allocations.length}）
              </Typography.Text>
              <DataTable<AllocationLedgerRow>
                rowKey="id"
                size="small"
                settings={false}
                selectable={false}
                cards={false}
                pagination={false}
                defaultOrder="provided"
                scroll={{x: 820, y: 260}}
                columns={columns}
                dataSource={data.allocations}
                query={{
                  mode: 'local',
                  scope: 'complete',
                  contextKey: invoiceId ?? '',
                  fields: {
                    sourceRecordId: {type: 'string'},
                    splitMode: {type: 'string'},
                    claimantUserId: {type: 'string'},
                    allocatedGross: {type: 'number'},
                    allocationStatus: {type: 'string'},
                    updatedAt: {type: 'date'},
                  },
                }}
              />
            </div>

            {data.events.length > 0 && (
              <>
                <Divider style={{margin: '4px 0'}} />
                <div>
                  <Typography.Text strong style={{display: 'block', marginBottom: 10}}>
                    {t('invoice.trace.eventsTitle', '不可变额度变动审计流水')}
                  </Typography.Text>
                  <Timeline
                    items={data.events.map((ev) => {
                      const meta = EVENT_TYPE_LABELS[ev.eventType] ?? {label: ev.eventType, color: 'blue'};
                      return {
                        color: meta.color,
                        content: (
                          <Space orientation="vertical" size={2}>
                            <Space size={6} wrap>
                              <Tag color={meta.color}>{meta.label}</Tag>
                              <Typography.Text strong>{formatInvoiceMoney(ev.deltaGross)}</Typography.Text>
                              {ev.sourceRecordId && (
                                <Typography.Text type="secondary">单据: {ev.sourceRecordId}</Typography.Text>
                              )}
                              {ev.createdAt && (
                                <Typography.Text type="secondary" style={{fontSize: 12}}>
                                  {formatDateTime(ev.createdAt, locale)}
                                </Typography.Text>
                              )}
                            </Space>
                            {ev.reason && (
                              <Typography.Text type="secondary" style={{fontSize: 12}}>
                                {ev.reason}
                              </Typography.Text>
                            )}
                          </Space>
                        ),
                      };
                    })}
                  />
                </div>
              </>
            )}
          </Space>
        )}
      </Spin>

      <InvoiceFilePreviewDrawer
        open={previewOpen}
        invoiceId={data?.invoice.id ?? invoiceId}
        title={data?.invoice.sellerName || data?.invoice.invoiceNo || fallbackSnapshot?.invoiceNo}
        onClose={() => setPreviewOpen(false)}
      />
    </ResourceDrawer>
  );
}
