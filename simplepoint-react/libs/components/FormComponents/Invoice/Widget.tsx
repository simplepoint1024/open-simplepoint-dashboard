import type {WidgetProps} from '@rjsf/utils';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {FileTextOutlined} from '@simplepoint/shared/types/icon';
import {App, Card, Space, Tag, Typography, theme} from 'antd';
import {useCallback, useContext, useMemo, useState} from 'react';
import StatusTag from '../../StatusTag';
import TableActions from '../../Table/Actions';
import InvoiceFilePreviewDrawer from './FilePreviewDrawer';
import {
  buildDetailRowsFromAllocations,
  buildInvoiceFieldValue,
  formatInvoiceCategoryLabel,
  formatInvoiceMoney,
  getBuyerLampFromStatus,
  getReuseLamp,
  getVerifyStatusPresentation,
  type InvoiceAllocationSnapshotItem,
  type InvoiceFieldSnapshot,
  type InvoiceRecordView,
  parseInvoiceFieldValue,
  readInvoiceComponentOptions,
  serializeInvoiceFieldValue,
  toCents,
} from './model';
import InvoicePickerModal from './PickerModal';
import {InvoiceSiblingUpdateContext, type InvoiceSiblingUpdater} from './siblingContext';
import TraceabilityDrawer from './TraceabilityDrawer';

/**
 * Zero-friction runtime invoice picker & splitter widget for field.invoice@1.
 * Works identically in parent forms and detail rows, atomically updates auto-fill sibling fields
 * without RJSF stale-state overwrites, supports in-place split adjustment, original file preview,
 * one-click detail-row generation, and degrades cleanly to read-only snapshots.
 */
export default function InvoiceWidget({id, name, value, disabled, readonly, options, registry, onChange}: WidgetProps) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();
  const pageSelected = usePageSelected();
  const siblingContext = useContext(InvoiceSiblingUpdateContext);
  const formContextUpdater = registry?.formContext as InvoiceSiblingUpdater | undefined;

  const fieldId = name?.trim() || (typeof id === 'string' ? id.split('_').pop() : undefined);
  const compProps = (options?.componentProperties ?? undefined) as
    | Record<string, {kind?: string; value?: string | null} | undefined>
    | undefined;
  const config = useMemo(() => readInvoiceComponentOptions(compProps), [compProps]);
  const isReadOnly = Boolean(disabled || readonly);

  const parsed = useMemo(() => parseInvoiceFieldValue(value), [value]);
  const allocations = parsed?.allocations ?? [];
  const totals = parsed?.totals;

  const [pickerOpen, setPickerOpen] = useState(false);
  const [editingInvoice, setEditingInvoice] = useState<InvoiceRecordView | null>(null);
  const [loadingInvoiceId, setLoadingInvoiceId] = useState<string | null>(null);
  const [previewTarget, setPreviewTarget] = useState<{invoiceId: string; title: string} | null>(null);
  const [traceTarget, setTraceTarget] = useState<{
    invoiceId: string;
    snapshot?: InvoiceFieldSnapshot | null;
  } | null>(null);

  const buildSiblingPatch = useCallback(
    (nextAllocations: readonly InvoiceAllocationSnapshotItem[]): Record<string, unknown> => {
      const nextVal = buildInvoiceFieldValue(nextAllocations);
      const patch: Record<string, unknown> = {};
      if (config.grossAmountFieldId) {
        patch[config.grossAmountFieldId] = nextAllocations.length > 0 ? nextVal.totals.grossTotal : null;
      }
      if (config.expenseBookAmountFieldId) {
        patch[config.expenseBookAmountFieldId] = nextAllocations.length > 0 ? nextVal.totals.expenseBookTotal : null;
      }
      if (config.deductibleTaxFieldId) {
        patch[config.deductibleTaxFieldId] = nextAllocations.length > 0 ? nextVal.totals.deductibleTaxTotal : null;
      }
      return patch;
    },
    [config.grossAmountFieldId, config.expenseBookAmountFieldId, config.deductibleTaxFieldId],
  );

  const commitAllocations = useCallback(
    (nextAllocations: readonly InvoiceAllocationSnapshotItem[]) => {
      const nextValue = nextAllocations.length > 0 ? buildInvoiceFieldValue(nextAllocations) : null;
      const serialized = serializeInvoiceFieldValue(nextValue);
      const patch = buildSiblingPatch(nextAllocations);
      const atomicUpdater = siblingContext.updateFieldAndSiblings ?? formContextUpdater?.updateFieldAndSiblings;
      if (fieldId && atomicUpdater && Object.keys(patch).length > 0) {
        atomicUpdater(fieldId, serialized, patch);
        return;
      }
      onChange(serialized);
      if (Object.keys(patch).length > 0) {
        const legacyUpdater = siblingContext.updateSiblingFields ?? formContextUpdater?.updateSiblingFields;
        legacyUpdater?.(patch);
      }
    },
    [
      fieldId,
      buildSiblingPatch,
      siblingContext.updateFieldAndSiblings,
      siblingContext.updateSiblingFields,
      formContextUpdater?.updateFieldAndSiblings,
      formContextUpdater?.updateSiblingFields,
      onChange,
    ],
  );

  const handleConfirmInvoice = useCallback(
    (selectedInvoice: InvoiceRecordView, newItems: InvoiceAllocationSnapshotItem[], opts?: {keepOpen?: boolean}) => {
      const filteredExisting = config.allowMultiple
        ? allocations.filter((item) => item.invoiceId !== selectedInvoice.id)
        : [];
      commitAllocations([...filteredExisting, ...newItems]);
      setEditingInvoice(null);
      if (!opts?.keepOpen) {
        setPickerOpen(false);
      } else {
        message.success(
          t('invoice.widget.addedAndContinue', '已关联 {name}，可继续选择下一张发票', {
            name: selectedInvoice.sellerName || selectedInvoice.invoiceNo,
          }),
        );
      }
    },
    [allocations, commitAllocations, config.allowMultiple, message, t],
  );

  const handleEditSplit = useCallback(
    async (invoiceId: string) => {
      if (isReadOnly || loadingInvoiceId) return;
      setLoadingInvoiceId(invoiceId);
      try {
        const detail = await get<InvoiceRecordView>(
          `/common/invoice/wallet/${encodeURIComponent(invoiceId)}`,
          undefined,
          {
            notifyOnError: false,
          },
        );
        setEditingInvoice(detail);
        setPickerOpen(true);
      } catch (cause) {
        message.error(resolveApiErrorMessage(cause, t('invoice.widget.loadInvoiceFailed', '加载发票详情失败')));
      } finally {
        setLoadingInvoiceId(null);
      }
    },
    [isReadOnly, loadingInvoiceId, message, t],
  );

  const handleRemoveItem = (indexToRemove: number) => {
    if (isReadOnly) return;
    commitAllocations(allocations.filter((_, idx) => idx !== indexToRemove));
  };

  const detailAppender = siblingContext.appendDetailRows ?? formContextUpdater?.appendDetailRows;
  const canGenerateDetailRows = Boolean(
    !isReadOnly && config.detailTargetId && detailAppender && allocations.length > 0,
  );

  const handleGenerateDetailRows = () => {
    if (!config.detailTargetId || !detailAppender) return;
    const rows = buildDetailRowsFromAllocations(allocations, config);
    if (rows.length === 0) return;
    const added = detailAppender(config.detailTargetId, rows);
    if (added > 0) {
      message.success(
        t('invoice.widget.generatedDetailRows', '已根据关联发票生成 {count} 条费用明细行', {count: added}),
      );
    } else {
      message.warning(t('invoice.widget.detailRowsLimitReached', '明细行数已达上限，无法继续自动生成'));
    }
  };

  return (
    <div style={{width: '100%'}}>
      <Space orientation="vertical" size={8} style={{width: '100%'}}>
        {allocations.length === 0 ? (
          <div
            style={{
              padding: '10px 12px',
              borderRadius: token.borderRadius,
              border: `1px dashed ${token.colorBorder}`,
              background: token.colorFillAlter,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              gap: 12,
              flexWrap: 'wrap',
            }}
          >
            <Space size={8}>
              <FileTextOutlined style={{color: token.colorPrimary}} />
              <Typography.Text type="secondary">
                {isReadOnly
                  ? t('invoice.widget.emptyReadonly', '未关联发票凭证')
                  : t('invoice.widget.emptyEditable', '尚未选择发票，支持直接上传或从票夹/同事共享中选票拆报')}
              </Typography.Text>
            </Space>
            {!isReadOnly ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'pick',
                    sort: 0,
                    type: 'primary',
                    icon: 'PlusOutlined',
                    text: t('invoice.widget.addInvoice', '添加 / 选择发票'),
                    onClick: () => {
                      setEditingInvoice(null);
                      setPickerOpen(true);
                    },
                  },
                ]}
              />
            ) : null}
          </div>
        ) : (
          <>
            {allocations.map((item, idx) => {
              const verifyStatus = getVerifyStatusPresentation(item.snapshot.verifyStatus);
              const buyerLamp = getBuyerLampFromStatus(item.snapshot.buyerMatchStatus);
              const reuseLamp = getReuseLamp(Boolean(item.snapshot.sharedMultiClaim), item.splitMode);
              const displayTitle = item.snapshot.sellerName || item.snapshot.invoiceNo || item.invoiceId;
              return (
                <Card
                  key={`${item.invoiceId}:${item.invoiceLineId ?? 'all'}:${idx}`}
                  size="small"
                  styles={{body: {padding: '10px 12px'}}}
                >
                  <div
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'flex-start',
                      gap: 12,
                      flexWrap: 'wrap',
                    }}
                  >
                    <Space orientation="vertical" size={4} style={{flex: 1, minWidth: 220}}>
                      <Space wrap size={6}>
                        <FileTextOutlined style={{color: token.colorPrimary}} />
                        <Typography.Text strong>{displayTitle}</Typography.Text>
                        <Tag>{formatInvoiceCategoryLabel(item.snapshot.invoiceCategory)}</Tag>
                        <StatusTag label={verifyStatus.label} tone={verifyStatus.tone} />
                        <Tag color={buyerLamp.color}>{buyerLamp.label}</Tag>
                        <Tag color={reuseLamp.color}>{reuseLamp.label}</Tag>
                      </Space>
                      <Typography.Text type="secondary" style={{fontSize: 12}}>
                        {[
                          item.snapshot.invoiceNo ? `${item.snapshot.invoiceNo}` : null,
                          item.snapshot.issueDate,
                          item.snapshot.goodsSummary,
                        ]
                          .filter(Boolean)
                          .join(' · ')}
                      </Typography.Text>
                      <Space wrap size={12} style={{fontSize: 12}}>
                        <Typography.Text>
                          {t('invoice.widget.grossLabel', '含税')}{' '}
                          <Typography.Text strong>{formatInvoiceMoney(item.allocatedGross)}</Typography.Text>
                        </Typography.Text>
                        <Typography.Text type="secondary">
                          {t('invoice.widget.expenseBookLabel', '计入费用/预算')}{' '}
                          {formatInvoiceMoney(item.expenseBookAmount)}
                        </Typography.Text>
                        {toCents(item.deductibleTaxAmount) > 0 ? (
                          <Typography.Text type="success">
                            {t('invoice.widget.deductibleTaxLabel', '可抵扣进项税')}{' '}
                            {formatInvoiceMoney(item.deductibleTaxAmount)}
                          </Typography.Text>
                        ) : null}
                      </Space>
                    </Space>
                    <TableActions
                      appearance="row"
                      selectedKeys={[item.invoiceId]}
                      selectedRows={[item]}
                      buttons={[
                        {
                          key: 'previewFile',
                          sort: 0,
                          icon: 'EyeOutlined',
                          text: t('invoice.widget.viewOriginal', '查看原票'),
                          onClick: () => setPreviewTarget({invoiceId: item.invoiceId, title: displayTitle}),
                        },
                        {
                          key: 'trace',
                          sort: 1,
                          icon: 'BranchesOutlined',
                          text: t('invoice.widget.trace', '整票去向溯源'),
                          onClick: () => setTraceTarget({invoiceId: item.invoiceId, snapshot: item.snapshot}),
                        },
                        ...(!isReadOnly
                          ? [
                              {
                                key: 'adjustSplit',
                                sort: 2,
                                icon: 'EditOutlined',
                                text: t('invoice.widget.adjustSplit', '调整分摊'),
                                disabled: loadingInvoiceId === item.invoiceId,
                                onClick: () => void handleEditSplit(item.invoiceId),
                              },
                              {
                                key: 'remove',
                                sort: 3,
                                danger: true,
                                icon: 'DeleteOutlined',
                                text: t('action.remove', '移除'),
                                onClick: () => handleRemoveItem(idx),
                              },
                            ]
                          : []),
                      ]}
                    />
                  </div>
                </Card>
              );
            })}

            <div
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                flexWrap: 'wrap',
                gap: 8,
                padding: '6px 10px',
                borderRadius: token.borderRadius,
                background: token.colorPrimaryBg,
              }}
            >
              <Space wrap size={12} style={{fontSize: 12}}>
                <Typography.Text strong>
                  {t('invoice.widget.totalsSummary', '共 {count} 笔 · 含税合计 {gross}', {
                    count: totals?.count ?? allocations.length,
                    gross: formatInvoiceMoney(totals?.grossTotal),
                  })}
                </Typography.Text>
                <Typography.Text type="secondary">
                  {t('invoice.widget.expenseBookLabel', '计入费用/预算')} {formatInvoiceMoney(totals?.expenseBookTotal)}
                </Typography.Text>
                {toCents(totals?.deductibleTaxTotal) > 0 ? (
                  <Typography.Text type="success">
                    {t('invoice.widget.deductibleTaxLabel', '可抵扣进项税')}{' '}
                    {formatInvoiceMoney(totals?.deductibleTaxTotal)}
                  </Typography.Text>
                ) : null}
              </Space>
              {!isReadOnly ? (
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    ...(canGenerateDetailRows
                      ? [
                          {
                            key: 'generateDetails',
                            sort: 0,
                            icon: 'FileAddOutlined',
                            text: t('invoice.widget.generateDetailRows', '按发票生成明细'),
                            onClick: handleGenerateDetailRows,
                          },
                        ]
                      : []),
                    {
                      key: 'addMore',
                      sort: 1,
                      type: 'primary',
                      icon: 'PlusOutlined',
                      text: config.allowMultiple
                        ? t('invoice.widget.addInvoice', '添加 / 选择发票')
                        : t('invoice.widget.replaceInvoice', '更换发票'),
                      onClick: () => {
                        setEditingInvoice(null);
                        setPickerOpen(true);
                      },
                    },
                  ]}
                />
              ) : null}
            </div>
          </>
        )}
      </Space>

      <InvoicePickerModal
        open={pickerOpen}
        config={config}
        existingAllocations={allocations}
        initialInvoice={editingInvoice}
        onClose={() => {
          setPickerOpen(false);
          setEditingInvoice(null);
        }}
        onConfirm={handleConfirmInvoice}
      />

      <InvoiceFilePreviewDrawer
        open={Boolean(previewTarget)}
        invoiceId={previewTarget?.invoiceId}
        title={previewTarget?.title}
        onClose={() => setPreviewTarget(null)}
      />

      <TraceabilityDrawer
        open={Boolean(traceTarget) && pageSelected}
        invoiceId={traceTarget?.invoiceId}
        fallbackSnapshot={traceTarget?.snapshot}
        onClose={() => setTraceTarget(null)}
      />
    </div>
  );
}
