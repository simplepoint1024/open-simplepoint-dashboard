import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {SafetyCertificateOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App, Card, Checkbox, Divider, InputNumber, Radio, Space, Spin, Tag, Typography, theme} from 'antd';
import {useEffect, useMemo, useRef, useState} from 'react';
import TableActions from '../../Table/Actions';
import {
  type AllocationPreviewResponse,
  centsToMoneyString,
  formatInvoiceMoney,
  type InvoiceAllocationSnapshotItem,
  type InvoiceComponentOptions,
  type InvoiceRecordView,
  type SplitMode,
  toCents,
  toMoneyString,
} from './model';

interface LineSelectionDraft {
  checked: boolean;
  amount: number;
}

interface InvoiceSplitEditorProps {
  invoice: InvoiceRecordView;
  config: InvoiceComponentOptions;
  initialAllocations?: readonly InvoiceAllocationSnapshotItem[];
  onPreviewFile?: (invoice: InvoiceRecordView) => void;
  onCancel: () => void;
  onConfirm: (items: InvoiceAllocationSnapshotItem[], options?: {keepOpen?: boolean}) => void;
}

/**
 * 3-mode invoice split configurator (FULL / BY_LINE / BY_AMOUNT) with live debounced
 * backend dry-run calculation and compliance preview.
 */
export default function InvoiceSplitEditor({
  invoice,
  config,
  initialAllocations,
  onPreviewFile,
  onCancel,
  onConfirm,
}: InvoiceSplitEditorProps) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();

  const [splitMode, setSplitMode] = useState<SplitMode>('FULL');
  const [lineDrafts, setLineDrafts] = useState<Record<string, LineSelectionDraft>>({});
  const [partialAmount, setPartialAmount] = useState<number>(0);

  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewData, setPreviewData] = useState<AllocationPreviewResponse | null>(null);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const previewTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    setPreviewData(null);
    setPreviewError(null);
    const matchedInitial = (initialAllocations ?? []).filter((item) => item.invoiceId === invoice.id);
    const availableLines = (invoice.lines ?? []).filter((line) => toCents(line.availableGross) > 0);
    const defaultMode: SplitMode =
      matchedInitial.length > 0 && (config.allowPartialSplit || matchedInitial[0].splitMode === 'FULL')
        ? matchedInitial[0].splitMode
        : config.allowPartialSplit && availableLines.length >= 2
          ? 'BY_LINE'
          : 'FULL';
    setSplitMode(defaultMode);

    const initialByLine = new Map<string, InvoiceAllocationSnapshotItem>();
    for (const item of matchedInitial) {
      if (item.invoiceLineId) initialByLine.set(item.invoiceLineId, item);
    }
    const drafts: Record<string, LineSelectionDraft> = {};
    for (const line of invoice.lines ?? []) {
      const avail = Number(toMoneyString(line.availableGross));
      const existingLine = initialByLine.get(line.id);
      if (matchedInitial.length > 0 && defaultMode === 'BY_LINE') {
        drafts[line.id] = {
          checked: Boolean(existingLine) && avail > 0,
          amount: existingLine ? Math.min(avail, Number(toMoneyString(existingLine.allocatedGross))) : avail,
        };
      } else {
        drafts[line.id] = {
          checked: avail > 0 && (availableLines.length === 1 || line.lineNo === availableLines[0]?.lineNo),
          amount: avail,
        };
      }
    }
    setLineDrafts(drafts);
    const initialAmount =
      matchedInitial.length > 0 && defaultMode === 'BY_AMOUNT'
        ? Math.min(
            Number(toMoneyString(invoice.availableGross)),
            Number(toMoneyString(matchedInitial[0].allocatedGross)),
          )
        : Number(toMoneyString(invoice.availableGross));
    setPartialAmount(initialAmount > 0 ? initialAmount : Number(toMoneyString(invoice.availableGross)));
  }, [invoice, config.allowPartialSplit, initialAllocations]);

  const draftPreviewItems = useMemo(() => {
    const availCents = toCents(invoice.availableGross);
    if (availCents <= 0) return [];
    if (splitMode === 'FULL') {
      return [
        {
          invoiceId: invoice.id,
          splitMode: 'FULL' as SplitMode,
          requestedGross: toMoneyString(invoice.availableGross),
        },
      ];
    }
    if (splitMode === 'BY_AMOUNT') {
      const clampedCents = Math.min(availCents, Math.max(0, toCents(partialAmount)));
      if (clampedCents <= 0) return [];
      return [
        {
          invoiceId: invoice.id,
          splitMode: 'BY_AMOUNT' as SplitMode,
          requestedGross: centsToMoneyString(clampedCents),
        },
      ];
    }
    return (invoice.lines ?? [])
      .filter((line) => {
        const draft = lineDrafts[line.id];
        return draft?.checked && toCents(draft.amount) > 0 && toCents(line.availableGross) > 0;
      })
      .map((line) => {
        const draft = lineDrafts[line.id];
        const clamped = Math.min(toCents(line.availableGross), Math.max(0, toCents(draft.amount)));
        return {
          invoiceId: invoice.id,
          invoiceLineId: line.id,
          splitMode: 'BY_LINE' as SplitMode,
          requestedGross: centsToMoneyString(clamped),
        };
      });
  }, [invoice, splitMode, partialAmount, lineDrafts]);

  useEffect(() => {
    if (previewTimerRef.current) clearTimeout(previewTimerRef.current);
    if (draftPreviewItems.length === 0) {
      setPreviewData(null);
      setPreviewError(null);
      setPreviewLoading(false);
      return;
    }
    const controller = new AbortController();
    previewTimerRef.current = setTimeout(() => {
      setPreviewLoading(true);
      setPreviewError(null);
      post<AllocationPreviewResponse>(
        '/common/invoice/allocations/preview',
        {
          budgetBasisOverride: config.budgetBasisOverride === 'INHERIT_TENANT' ? undefined : config.budgetBasisOverride,
          requireVerifiedOverride:
            config.requireVerifiedOverride === 'INHERIT_TENANT' ? undefined : config.requireVerifiedOverride,
          items: draftPreviewItems,
        },
        {signal: controller.signal, notifyOnError: false},
      )
        .then((res) => {
          if (!controller.signal.aborted) {
            setPreviewData(res);
          }
        })
        .catch((cause) => {
          if (!controller.signal.aborted) {
            setPreviewData(null);
            setPreviewError(resolveApiErrorMessage(cause, t('invoice.widget.previewFailed', '分摊预检计算失败')));
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) setPreviewLoading(false);
        });
    }, 220);

    return () => {
      if (previewTimerRef.current) clearTimeout(previewTimerRef.current);
      controller.abort();
    };
  }, [draftPreviewItems, config.budgetBasisOverride, config.requireVerifiedOverride, t]);

  const remainingAfterSplitCents = Math.max(
    0,
    toCents(invoice.availableGross) -
      toCents(previewData?.grossTotal ?? (splitMode === 'BY_AMOUNT' ? partialAmount : 0)),
  );

  const handleConfirm = (keepOpen = false) => {
    if (!previewData || previewData.items.length === 0) return;
    if (previewData.blocked) {
      message.error(t('invoice.widget.blockedByCompliance', '存在拦截级合规规则未通过，请查看下方提示'));
      return;
    }
    const buyerCheck = invoice.complianceReport?.items?.find(
      (it) => it.ruleCode === 'BUYER_NAME_TAX_MATCH' || it.ruleCode === 'BUYER_MATCH',
    );
    const lineById = new Map((invoice.lines ?? []).map((line) => [line.id, line]));
    const isMultiClaim =
      invoice.activeAllocationCount > 0 || toCents(previewData.grossTotal) < toCents(invoice.totalAmount);

    const newItems: InvoiceAllocationSnapshotItem[] = previewData.items.map((calc) => {
      const matchedLine = calc.invoiceLineId ? lineById.get(calc.invoiceLineId) : undefined;
      const goodsSummary = matchedLine?.goodsName ?? invoice.lines?.[0]?.goodsName ?? invoice.remark ?? null;
      return {
        allocationId: null,
        invoiceId: calc.invoiceId,
        invoiceLineId: calc.invoiceLineId ?? null,
        splitMode: calc.splitMode,
        allocatedGross: toMoneyString(calc.allocatedGross),
        allocatedNet: toMoneyString(calc.allocatedNet),
        allocatedTax: toMoneyString(calc.allocatedTax),
        taxDeductible: calc.taxDeductible,
        deductibleTaxAmount: toMoneyString(calc.deductibleTaxAmount),
        budgetBasis: calc.budgetBasis,
        expenseBookAmount: toMoneyString(calc.expenseBookAmount),
        tailAdjusted: calc.tailAdjusted,
        snapshot: {
          invoiceNo: invoice.invoiceNo,
          invoiceCode: invoice.invoiceCode ?? null,
          invoiceCategory: invoice.invoiceCategory,
          sellerName: invoice.sellerName ?? null,
          buyerName: invoice.buyerName ?? null,
          issueDate: invoice.issueDate ?? null,
          goodsSummary,
          verifyStatus: invoice.verifyStatus,
          buyerMatchStatus: buyerCheck?.level ?? 'PASS',
          totalAmount: toMoneyString(invoice.totalAmount),
          sharedMultiClaim: isMultiClaim,
        },
      };
    });

    onConfirm(newItems, {keepOpen});
  };

  return (
    <Card
      size="small"
      title={
        <Space size={6}>
          <SafetyCertificateOutlined style={{color: token.colorPrimary}} />
          <span>{invoice.sellerName || invoice.invoiceNo}</span>
        </Space>
      }
      extra={
        <Space size={8}>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {t('invoice.widget.remainingAvailable', '剩余可用 {amount}', {
              amount: formatInvoiceMoney(invoice.availableGross),
            })}
          </Typography.Text>
          {onPreviewFile && (invoice.fileSha256 || invoice.storageObjectId) ? (
            <TableActions
              appearance="row"
              selectedKeys={[invoice.id]}
              selectedRows={[invoice]}
              buttons={[
                {
                  key: 'previewOriginal',
                  sort: 0,
                  icon: 'EyeOutlined',
                  text: t('invoice.widget.viewOriginal', '查看原票'),
                  onClick: () => onPreviewFile(invoice),
                },
              ]}
            />
          ) : null}
        </Space>
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        <div>
          <Typography.Text type="secondary" style={{display: 'block', marginBottom: 6, fontSize: 12}}>
            {t('invoice.widget.splitModeLabel', '报销方式')}
          </Typography.Text>
          <Radio.Group
            value={splitMode}
            onChange={(e) => setSplitMode(e.target.value as SplitMode)}
            optionType="button"
            buttonStyle="solid"
            size="small"
            options={[
              {label: t('invoice.split.full', '整票报销'), value: 'FULL'},
              ...(config.allowPartialSplit && (invoice.lines?.length ?? 0) > 0
                ? [{label: t('invoice.split.byLine', '按发票明细勾选'), value: 'BY_LINE'}]
                : []),
              ...(config.allowPartialSplit
                ? [{label: t('invoice.split.byAmount', '仅报销部分金额'), value: 'BY_AMOUNT'}]
                : []),
            ]}
          />
        </div>

        {config.allowPartialSplit && splitMode === 'BY_LINE' && (invoice.lines?.length ?? 0) >= 2 ? (
          <Alert
            type="info"
            showIcon
            title={t(
              'invoice.widget.multiLineHint',
              '检测到该票含多条商品/服务明细，可按行勾选分拆到不同费用科目或审批流',
            )}
          />
        ) : null}

        {splitMode === 'BY_LINE' ? (
          <Space orientation="vertical" size={8} style={{width: '100%', maxHeight: 200, overflowY: 'auto'}}>
            {(invoice.lines ?? []).map((line) => {
              const maxAvail = Number(toMoneyString(line.availableGross));
              const exhausted = maxAvail <= 0;
              const draft = lineDrafts[line.id] ?? {checked: false, amount: maxAvail};
              return (
                <div
                  key={line.id}
                  style={{
                    padding: '8px 10px',
                    borderRadius: token.borderRadius,
                    border: `1px solid ${token.colorBorderSecondary}`,
                    opacity: exhausted ? 0.55 : 1,
                  }}
                >
                  <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8}}>
                    <Checkbox
                      disabled={exhausted}
                      checked={!exhausted && draft.checked}
                      onChange={(e) =>
                        setLineDrafts((prev) => ({
                          ...prev,
                          [line.id]: {
                            checked: e.target.checked,
                            amount: draft.amount > 0 ? draft.amount : maxAvail,
                          },
                        }))
                      }
                    >
                      <Typography.Text strong>
                        {line.lineNo}. {line.goodsName}
                      </Typography.Text>
                    </Checkbox>
                    <Space size={4}>
                      {line.taxRate != null ? <Tag>{`${Math.round(Number(line.taxRate) * 100)}%`}</Tag> : null}
                      <Tag color={line.deductibleDefault ? 'green' : 'default'}>
                        {line.deductibleDefault
                          ? t('invoice.widget.deductible', '可抵扣')
                          : t('invoice.widget.nonDeductible', '不可抵扣')}
                      </Tag>
                    </Space>
                  </div>
                  <div
                    style={{
                      marginTop: 6,
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                      gap: 8,
                      fontSize: 12,
                    }}
                  >
                    <Typography.Text type="secondary">
                      {t('invoice.widget.lineQuota', '行总额 {total} · 剩余 {avail}', {
                        total: formatInvoiceMoney(line.lineGross),
                        avail: formatInvoiceMoney(line.availableGross),
                      })}
                    </Typography.Text>
                    {!exhausted && draft.checked ? (
                      <Space size={4}>
                        <span>{t('invoice.widget.currentClaim', '本次申领')}</span>
                        <InputNumber
                          size="small"
                          min={0.01}
                          max={maxAvail}
                          precision={2}
                          style={{width: 110}}
                          value={draft.amount}
                          onChange={(val) =>
                            setLineDrafts((prev) => ({
                              ...prev,
                              [line.id]: {checked: true, amount: Number(val ?? 0)},
                            }))
                          }
                        />
                      </Space>
                    ) : null}
                  </div>
                </div>
              );
            })}
          </Space>
        ) : null}

        {splitMode === 'BY_AMOUNT' ? (
          <Space orientation="vertical" size={6} style={{width: '100%'}}>
            <Space align="center">
              <Typography.Text>{t('invoice.widget.partialAmountLabel', '本次申领含税金额（元）：')}</Typography.Text>
              <InputNumber
                min={0.01}
                max={Number(toMoneyString(invoice.availableGross))}
                precision={2}
                style={{width: 160}}
                value={partialAmount}
                onChange={(val) => setPartialAmount(Number(val ?? 0))}
              />
            </Space>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {t('invoice.widget.remainingAfterSplit', '提交后本票仍剩 {amount} 可在其他流程继续复用', {
                amount: formatInvoiceMoney(centsToMoneyString(remainingAfterSplitCents)),
              })}
            </Typography.Text>
          </Space>
        ) : null}

        <Divider style={{margin: '4px 0'}} />

        <Spin spinning={previewLoading}>
          {previewError ? <Alert type="error" showIcon title={previewError} /> : null}
          {previewData ? (
            <Space orientation="vertical" size={8} style={{width: '100%'}}>
              <div
                style={{
                  padding: '8px 10px',
                  borderRadius: token.borderRadius,
                  background: token.colorPrimaryBg,
                  fontSize: 12,
                }}
              >
                <div>
                  {t('invoice.widget.previewGrossLine', '本次占用含税 {gross}（不含税 {net} + 税 {tax}）', {
                    gross: formatInvoiceMoney(previewData.grossTotal),
                    net: formatInvoiceMoney(previewData.netTotal),
                    tax: formatInvoiceMoney(previewData.taxTotal),
                  })}
                </div>
                <div style={{marginTop: 4}}>
                  {t('invoice.widget.expenseBookLabel', '计入费用/预算')}{' '}
                  <Typography.Text strong style={{color: token.colorPrimary}}>
                    {formatInvoiceMoney(previewData.expenseBookTotal)}
                  </Typography.Text>
                  {' · '}
                  {t('invoice.widget.deductibleTaxLabel', '可抵扣进项税')}{' '}
                  <Typography.Text strong style={{color: token.colorSuccess}}>
                    {formatInvoiceMoney(previewData.deductibleTaxTotal)}
                  </Typography.Text>
                </div>
                {remainingAfterSplitCents > 0 ? (
                  <Typography.Text type="secondary" style={{display: 'block', marginTop: 4}}>
                    {t('invoice.widget.remainingAfterSplit', '提交后本票仍剩 {amount} 可在其他流程继续复用', {
                      amount: formatInvoiceMoney(centsToMoneyString(remainingAfterSplitCents)),
                    })}
                  </Typography.Text>
                ) : null}
              </div>

              {(previewData.complianceReport?.items ?? [])
                .filter((it) => it.level === 'WARN' || it.level === 'BLOCK')
                .map((it, idx) => (
                  <Alert
                    key={`${it.ruleCode}:${idx}`}
                    type={it.level === 'BLOCK' ? 'error' : 'warning'}
                    showIcon
                    title={it.message}
                    description={it.suggestion || undefined}
                  />
                ))}
            </Space>
          ) : null}
        </Spin>

        <div style={{display: 'flex', justifyContent: 'flex-end'}}>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancelSplit',
                sort: 0,
                text: t('cancel', '取消'),
                onClick: onCancel,
              },
              ...(config.allowMultiple
                ? [
                    {
                      key: 'confirmAndContinue',
                      sort: 1,
                      icon: 'PlusOutlined',
                      text: t('invoice.widget.confirmAndContinue', '确认并继续选票'),
                      disabled: previewLoading || !previewData || previewData.items.length === 0 || previewData.blocked,
                      onClick: () => handleConfirm(true),
                    },
                  ]
                : []),
              {
                key: 'confirmSplit',
                sort: 2,
                type: 'primary',
                icon: 'CheckOutlined',
                text: t('invoice.widget.confirmAllocation', '确认关联该金额'),
                disabled: previewLoading || !previewData || previewData.items.length === 0 || previewData.blocked,
                onClick: () => handleConfirm(false),
              },
            ]}
          />
        </div>
      </Space>
    </Card>
  );
}
