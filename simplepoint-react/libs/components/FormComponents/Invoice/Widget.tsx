import type {WidgetProps} from '@rjsf/utils';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {FileTextOutlined} from '@simplepoint/shared/types/icon';
import {Card, Space, Tag, theme, Typography} from 'antd';
import {useCallback, useContext, useMemo, useState} from 'react';
import StatusTag from '../../StatusTag';
import TableActions from '../../Table/Actions';
import InvoicePickerModal from './PickerModal';
import TraceabilityDrawer from './TraceabilityDrawer';
import {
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
import {InvoiceSiblingUpdateContext} from './siblingContext';

/**
 * Zero-friction runtime invoice picker & splitter widget for field.invoice@1.
 * Works identically in parent forms and detail rows, and degrades to crisp read-only
 * embedded snapshots when read-only or when the invoice plugin is uninstalled.
 */
export default function InvoiceWidget({value, disabled, readonly, options, registry, onChange}: WidgetProps) {
  const {t} = useI18n();
  const {token} = theme.useToken();
  const pageSelected = usePageSelected();
  const siblingContext = useContext(InvoiceSiblingUpdateContext);

  const compProps = (options?.componentProperties ?? undefined) as
    | Record<string, {kind?: string; value?: string | null} | undefined>
    | undefined;
  const config = useMemo(() => readInvoiceComponentOptions(compProps), [compProps]);
  const isReadOnly = Boolean(disabled || readonly);

  const parsed = useMemo(() => parseInvoiceFieldValue(value), [value]);
  const allocations = parsed?.allocations ?? [];
  const totals = parsed?.totals;

  const [pickerOpen, setPickerOpen] = useState(false);
  const [traceTarget, setTraceTarget] = useState<{
    invoiceId: string;
    snapshot?: InvoiceFieldSnapshot | null;
  } | null>(null);

  const applyAutoFill = useCallback(
    (nextAllocations: readonly InvoiceAllocationSnapshotItem[]) => {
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
      if (Object.keys(patch).length === 0) return;
      const updater =
        siblingContext.updateSiblingFields ??
        (registry?.formContext as {updateSiblingFields?: (p: Record<string, unknown>) => void} | undefined)
          ?.updateSiblingFields;
      updater?.(patch);
    },
    [
      config.grossAmountFieldId,
      config.expenseBookAmountFieldId,
      config.deductibleTaxFieldId,
      siblingContext,
      registry?.formContext,
    ],
  );

  const commitAllocations = useCallback(
    (nextAllocations: readonly InvoiceAllocationSnapshotItem[]) => {
      const nextValue = nextAllocations.length > 0 ? buildInvoiceFieldValue(nextAllocations) : null;
      onChange(serializeInvoiceFieldValue(nextValue));
      applyAutoFill(nextAllocations);
    },
    [onChange, applyAutoFill],
  );

  const handleConfirmInvoice = useCallback(
    (selectedInvoice: InvoiceRecordView, newItems: InvoiceAllocationSnapshotItem[]) => {
      const filteredExisting = config.allowMultiple
        ? allocations.filter((item) => item.invoiceId !== selectedInvoice.id)
        : [];
      commitAllocations([...filteredExisting, ...newItems]);
      setPickerOpen(false);
    },
    [allocations, commitAllocations, config.allowMultiple],
  );

  const handleRemoveItem = (indexToRemove: number) => {
    if (isReadOnly) return;
    commitAllocations(allocations.filter((_, idx) => idx !== indexToRemove));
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
                    onClick: () => setPickerOpen(true),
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
                        <Typography.Text strong>
                          {item.snapshot.sellerName || item.snapshot.invoiceNo || item.invoiceId}
                        </Typography.Text>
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
                          key: 'trace',
                          sort: 0,
                          icon: 'BranchesOutlined',
                          text: t('invoice.widget.trace', '整票去向溯源'),
                          onClick: () => setTraceTarget({invoiceId: item.invoiceId, snapshot: item.snapshot}),
                        },
                        ...(!isReadOnly
                          ? [
                              {
                                key: 'remove',
                                sort: 1,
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
                    {
                      key: 'addMore',
                      sort: 0,
                      type: 'primary',
                      icon: 'PlusOutlined',
                      text: config.allowMultiple
                        ? t('invoice.widget.addInvoice', '添加 / 选择发票')
                        : t('invoice.widget.replaceInvoice', '更换发票'),
                      onClick: () => setPickerOpen(true),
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
        onClose={() => setPickerOpen(false)}
        onConfirm={handleConfirmInvoice}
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
