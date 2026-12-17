import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import TraceabilityDrawer from '@simplepoint/components/FormComponents/Invoice/TraceabilityDrawer';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {FileTextOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App, Progress, Space, Tag, theme, Typography} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useState} from 'react';
import {
  formatInvoiceCategoryLabel,
  formatInvoiceMoney,
  getBuyerLampFromReport,
  getReuseLamp,
  getUsageStatusPresentation,
  getVerifyStatusPresentation,
  type InvoiceRecordView,
  invoiceApi,
  invoicePageUrls,
  OWNERSHIP_SCOPE_LABELS,
  toCents,
  VERIFY_STAGE_LABELS,
  type VerificationView,
  type VerifyStage,
} from '@/api/invoice';
import {buildInvoiceRecordEnumOptions} from '../components/invoiceColumns';
import {enrichQuerySchemaEnums} from '../components/invoiceSchema';
import {useInvoiceCapabilities} from '../components/useInvoiceCapabilities';

const I18N_NAMESPACES = ['invoice', 'table', 'common'];

function InvoicePoolSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(invoicePageUrls.pool);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const {capabilities, loading: loadingCaps} = useInvoiceCapabilities(pageSelected);
  const list = useRemoteList<InvoiceRecordView>(invoicePageUrls.pool, pageSelected);

  const [selectedKeys, setSelectedKeys] = useState<Key[]>([]);
  const [selectedRows, setSelectedRows] = useState<InvoiceRecordView[]>([]);
  const [batchVerifying, setBatchVerifying] = useState(false);

  const [traceInvoiceId, setTraceInvoiceId] = useState<string | null>(null);
  const [historyInvoice, setHistoryInvoice] = useState<InvoiceRecordView | null>(null);
  const [verifications, setVerifications] = useState<VerificationView[]>([]);
  const [loadingHistory, setLoadingHistory] = useState(false);

  const hasActiveOverlay = Boolean(traceInvoiceId) || Boolean(historyInvoice);
  const busy = batchVerifying || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const canVerify = capabilities.canVerify || capabilities.canManagePool;

  const enrichedQuery = useMemo(() => {
    const baseQuery = list.tableProps.query;
    if (!baseQuery || baseQuery.mode !== 'remote') return baseQuery;
    const schema = enrichQuerySchemaEnums(baseQuery.schema, buildInvoiceRecordEnumOptions());
    return schema ? {...baseQuery, schema} : baseQuery;
  }, [list.tableProps.query]);

  useEffect(() => {
    if (!historyInvoice) {
      setVerifications([]);
      setLoadingHistory(false);
      return;
    }
    const controller = new AbortController();
    setLoadingHistory(true);
    invoiceApi
      .listVerifications(historyInvoice.id, controller.signal)
      .then((items) => {
        if (!controller.signal.aborted) setVerifications(items ?? []);
      })
      .catch((cause) => {
        if (!controller.signal.aborted && pageSelected) {
          message.error(resolveApiErrorMessage(cause, t('invoice.pool.historyFailed', '加载验真历史失败')));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoadingHistory(false);
      });
    return () => controller.abort();
  }, [historyInvoice, message, pageSelected, t]);

  const handleVerifyInvoices = useCallback(
    async (targets: InvoiceRecordView[]) => {
      if (!targets.length || !canVerify) return;
      const req = operation.begin();
      if (!req) return;
      setBatchVerifying(true);
      let succeeded = 0;
      let failed = 0;
      try {
        for (const inv of targets) {
          if (req.signal.aborted) break;
          try {
            await invoiceApi.verifyInvoice(inv.id, {stage: 'MANUAL'}, req.signal);
            succeeded++;
          } catch {
            failed++;
          }
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          if (failed === 0) {
            message.success(
              t('invoice.pool.batchVerifySuccess', '已完成 {count} 张发票复验真伪', {
                count: succeeded,
              }),
            );
          } else {
            message.warning(
              t('invoice.pool.batchVerifyPartial', '复验完成：成功 {ok} 张，失败 {fail} 张', {
                ok: succeeded,
                fail: failed,
              }),
            );
          }
        }
        setSelectedKeys([]);
        setSelectedRows([]);
        await list.refresh();
      } finally {
        operation.finish(req);
        if (operation.current()) setBatchVerifying(false);
      }
    },
    [canVerify, list, message, operation, t],
  );

  const columns = useMemo<ColumnsType<InvoiceRecordView>>(
    () => [
      {
        title: t('invoice.field.invoiceNo', '发票号码'),
        dataIndex: 'invoiceNo',
        key: 'invoiceNo',
        width: 195,
        render: (val: string) => (
          <Space size={6}>
            <FileTextOutlined style={{color: token.colorPrimary}} />
            <Typography.Text code>{val}</Typography.Text>
          </Space>
        ),
      },
      {
        title: t('invoice.field.invoiceCategory', '发票种类'),
        dataIndex: 'invoiceCategory',
        key: 'invoiceCategory',
        width: 115,
        render: (val: InvoiceRecordView['invoiceCategory']) => (
          <Tag color="blue">{formatInvoiceCategoryLabel(val)}</Tag>
        ),
      },
      {
        title: t('invoice.field.sellerName', '销方名称'),
        dataIndex: 'sellerName',
        key: 'sellerName',
        width: 205,
        render: (val: string | null | undefined) => (
          <Typography.Text strong ellipsis={{tooltip: val || '—'}} style={{maxWidth: 185}}>
            {val || '—'}
          </Typography.Text>
        ),
      },
      {
        title: t('invoice.field.buyerName', '购方抬头'),
        dataIndex: 'buyerName',
        key: 'buyerName',
        width: 210,
        render: (val: string | null | undefined, row) => (
          <Space orientation="vertical" size={0}>
            <Typography.Text ellipsis={{tooltip: val || '—'}} style={{maxWidth: 190}}>
              {val || '—'}
            </Typography.Text>
            {row.buyerTaxNo ? (
              <Typography.Text type="secondary" style={{fontSize: 11}}>
                {row.buyerTaxNo}
              </Typography.Text>
            ) : null}
          </Space>
        ),
      },
      {
        title: t('invoice.field.issueDate', '开票日期'),
        dataIndex: 'issueDate',
        key: 'issueDate',
        width: 115,
        render: (val: string | null | undefined) => val || '—',
      },
      {
        title: t('invoice.field.totalAmount', '价税合计'),
        dataIndex: 'totalAmount',
        key: 'totalAmount',
        align: 'right',
        width: 145,
        render: (_, row) => (
          <Space orientation="vertical" size={0} style={{width: '100%'}}>
            <Typography.Text strong>{formatInvoiceMoney(row.totalAmount)}</Typography.Text>
            <Typography.Text type="secondary" style={{fontSize: 11}}>
              {t('invoice.pool.exclTaxShort', '不含税')} {formatInvoiceMoney(row.amountExclTax)}
            </Typography.Text>
          </Space>
        ),
      },
      {
        title: t('invoice.field.taxAmount', '税额'),
        dataIndex: 'taxAmount',
        key: 'taxAmount',
        align: 'right',
        width: 110,
        render: (val: number | string) => formatInvoiceMoney(val),
      },
      {
        title: t('invoice.field.availableGross', '剩余可用额度'),
        dataIndex: 'availableGross',
        key: 'availableGross',
        width: 195,
        render: (_, row) => {
          const totalCents = Math.max(1, toCents(row.totalAmount));
          const usedCents = toCents(row.reservedGross) + toCents(row.consumedGross);
          const pct = Math.min(100, Math.round((usedCents / totalCents) * 100));
          return (
            <Space orientation="vertical" size={2} style={{width: '100%'}}>
              <div style={{display: 'flex', justifyContent: 'space-between', fontSize: 11}}>
                <Typography.Text
                  strong
                  style={{color: toCents(row.availableGross) > 0 ? token.colorPrimary : token.colorTextTertiary}}
                >
                  {formatInvoiceMoney(row.availableGross)}
                </Typography.Text>
                <Typography.Text type="secondary">{pct}%</Typography.Text>
              </div>
              <Progress percent={pct} size="small" showInfo={false} />
            </Space>
          );
        },
      },
      {
        title: t('invoice.field.verifyStatus', '验真与体检'),
        dataIndex: 'verifyStatus',
        key: 'verifyStatus',
        width: 215,
        render: (_, row) => {
          const verify = getVerifyStatusPresentation(row.verifyStatus);
          const buyer = getBuyerLampFromReport(row.complianceReport);
          return (
            <Space orientation="vertical" size={2}>
              <Space wrap size={4}>
                <StatusTag label={verify.label} tone={verify.tone} />
                <Tag color={buyer.color}>{buyer.label}</Tag>
              </Space>
              {row.lastVerifiedAt ? (
                <Typography.Text type="secondary" style={{fontSize: 11}}>
                  {formatDateTime(row.lastVerifiedAt, locale)}
                </Typography.Text>
              ) : null}
            </Space>
          );
        },
      },
      {
        title: t('invoice.field.usageStatus', '复用状态'),
        dataIndex: 'usageStatus',
        key: 'usageStatus',
        width: 165,
        render: (_, row) => {
          const usage = getUsageStatusPresentation(row.usageStatus);
          const reuse = getReuseLamp(row.activeAllocationCount > 1 || row.usageStatus === 'PARTIALLY_USED');
          return (
            <Space wrap size={4}>
              <StatusTag label={usage.label} tone={usage.tone} />
              {row.activeAllocationCount > 0 ? (
                <Tag color={reuse.color}>{`${reuse.label}(${row.activeAllocationCount})`}</Tag>
              ) : null}
            </Space>
          );
        },
      },
      {
        title: t('invoice.field.ownershipScope', '归属范围'),
        dataIndex: 'ownershipScope',
        key: 'ownershipScope',
        width: 110,
        render: (val: InvoiceRecordView['ownershipScope']) => <Tag>{OWNERSHIP_SCOPE_LABELS[val] ?? val}</Tag>,
      },
      {
        title: t('invoice.field.createdAt', '录入时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 170,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        fixed: 'right',
        width: 245,
        render: (_, row) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {
                key: 'trace',
                sort: 0,
                icon: 'BranchesOutlined',
                text: t('invoice.pool.action.trace', '整票溯源'),
                disabled: hasActiveOverlay,
                onClick: () => setTraceInvoiceId(row.id),
              },
              ...(canVerify
                ? [
                    {
                      key: 'reverify',
                      sort: 1,
                      icon: 'SafetyCertificateOutlined',
                      text: t('invoice.pool.action.reverify', '复验真伪'),
                      disabled: busy || hasActiveOverlay,
                      onClick: () => void handleVerifyInvoices([row]),
                    },
                  ]
                : []),
              {
                key: 'history',
                sort: 2,
                icon: 'HistoryOutlined',
                text: t('invoice.pool.action.history', '验真存证'),
                disabled: hasActiveOverlay,
                onClick: () => setHistoryInvoice(structuredClone(row)),
              },
            ]}
          />
        ),
      },
    ],
    [busy, canVerify, handleVerifyInvoices, hasActiveOverlay, locale, t, token.colorPrimary, token.colorTextTertiary],
  );

  const historyColumns = useMemo<ColumnsType<VerificationView>>(
    () => [
      {
        title: t('invoice.pool.history.stage', '查验阶段'),
        dataIndex: 'verifyStage',
        key: 'verifyStage',
        width: 120,
        render: (stage: VerifyStage) => <Tag>{VERIFY_STAGE_LABELS[stage] ?? stage}</Tag>,
      },
      {
        title: t('invoice.pool.history.provider', '查验通道'),
        dataIndex: 'providerCode',
        key: 'providerCode',
        width: 165,
        render: (_, v) => (
          <Space wrap size={4}>
            <span>{v.providerCode || v.providerType || '—'}</span>
            {v.sandbox ? <Tag color="default">{t('invoice.pool.history.sandbox', '沙箱')}</Tag> : null}
          </Space>
        ),
      },
      {
        title: t('invoice.pool.history.result', '查验结果'),
        dataIndex: 'verifyStatus',
        key: 'verifyStatus',
        width: 110,
        render: (status: string) => {
          const st = getVerifyStatusPresentation(status);
          return <StatusTag label={st.label} tone={st.tone} />;
        },
      },
      {
        title: t('invoice.pool.history.message', '存证说明'),
        dataIndex: 'message',
        key: 'message',
        ellipsis: true,
      },
      {
        title: t('invoice.pool.history.verifiedAt', '查验时间'),
        dataIndex: 'verifiedAt',
        key: 'verifiedAt',
        width: 165,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
    ],
    [locale, t],
  );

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
      {list.error ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={resolveApiErrorMessage(list.error, t('invoice.pool.loadFailed', '加载企业进项台账失败'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  text: t('table.retry', '重试'),
                  disabled: busy,
                  onClick: list.retry,
                },
              ]}
            />
          }
        />
      ) : null}

      <DataTable<InvoiceRecordView>
        {...list.tableProps}
        fitContainer
        defaultOrder="provided"
        selectable={canVerify}
        rowKey="id"
        storageKey="invoice.pool"
        query={enrichedQuery}
        loading={Boolean(list.tableProps.loading) || loadingCaps}
        columns={list.columns(columns)}
        scroll={{x: 2160}}
        rowSelection={
          canVerify
            ? {
                selectedRowKeys: selectedKeys,
                onChange: (keys, items) => {
                  setSelectedKeys(keys);
                  setSelectedRows(items);
                },
              }
            : undefined
        }
        refresh={() => {
          if (!busy) void list.refresh();
        }}
        toolbarExtra={
          canVerify ? (
            <TableActions
              appearance="toolbar"
              selectedKeys={selectedKeys}
              selectedRows={selectedRows}
              buttons={[
                {
                  key: 'batchVerify',
                  sort: 0,
                  type: 'primary',
                  icon: 'SafetyCertificateOutlined',
                  text:
                    selectedRows.length > 0
                      ? t('invoice.pool.batchVerifyCount', '批量复验真伪 ({count})', {
                          count: selectedRows.length,
                        })
                      : t('invoice.pool.batchVerify', '批量复验真伪'),
                  argumentMinSize: 1,
                  loading: batchVerifying,
                  disabled: busy || hasActiveOverlay || selectedRows.length === 0,
                  onClick: () => void handleVerifyInvoices(selectedRows),
                },
              ]}
            />
          ) : undefined
        }
      />

      <TraceabilityDrawer
        open={Boolean(traceInvoiceId) && pageSelected}
        invoiceId={traceInvoiceId}
        onClose={() => setTraceInvoiceId(null)}
      />

      <ResourceDrawer
        open={Boolean(historyInvoice)}
        placement="right"
        defaultWidth={760}
        title={t('invoice.pool.historyTitle', '验真历史存证快照 · {invoiceNo}', {
          invoiceNo: historyInvoice?.invoiceNo ?? '',
        })}
        onClose={() => setHistoryInvoice(null)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'close',
                sort: 0,
                text: t('close', '关闭'),
                onClick: () => setHistoryInvoice(null),
              },
            ]}
          />
        }
      >
        <DataTable<VerificationView>
          rowKey="id"
          size="small"
          settings={false}
          selectable={false}
          cards={false}
          pagination={false}
          defaultOrder="provided"
          loading={loadingHistory}
          dataSource={verifications}
          columns={historyColumns}
          scroll={{x: 700, y: 360}}
          query={{
            mode: 'local',
            scope: 'complete',
            contextKey: historyInvoice?.id ?? '',
            fields: {
              verifyStage: {type: 'string'},
              providerCode: {type: 'string'},
              verifyStatus: {type: 'string'},
              message: {type: 'string'},
              verifiedAt: {type: 'date'},
            },
          }}
        />
      </ResourceDrawer>
    </div>
  );
}

export default function InvoicePoolPage() {
  const scope = useQueryScope();
  return <InvoicePoolSession key={JSON.stringify(scope)} />;
}
