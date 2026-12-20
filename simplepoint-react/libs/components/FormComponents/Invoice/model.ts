export const INVOICE_COMPONENT = 'field.invoice';

export type InvoiceCategory =
  | 'DIGITAL_VAT_SPECIAL'
  | 'DIGITAL_VAT_NORMAL'
  | 'TRAD_VAT_SPECIAL'
  | 'TRAD_VAT_NORMAL'
  | 'RAIL'
  | 'AIR'
  | 'TOLL'
  | 'QUOTA'
  | 'FISCAL'
  | 'OTHER';

export type InvoiceUsageStatus = 'UNUSED' | 'PARTIALLY_USED' | 'FULLY_USED';

export type InvoiceVerifyStatus =
  | 'UNVERIFIED'
  | 'VERIFIED'
  | 'SANDBOX_VERIFIED'
  | 'FAILED'
  | 'VOIDED'
  | 'RED_FLUSHED'
  | 'PARTIAL_RED_FLUSHED'
  | 'ABNORMAL';

export type OwnershipScope = 'PRIVATE' | 'SHARED' | 'ENTERPRISE_POOL';

export type SplitMode = 'FULL' | 'BY_LINE' | 'BY_AMOUNT';

export type AllocationStatus = 'RESERVED' | 'CONSUMED' | 'RELEASED' | 'RISK_FLAGGED';

export type BudgetBasis = 'GROSS' | 'EXCL_DEDUCTIBLE_TAX';

export type BudgetBasisOverride = 'INHERIT_TENANT' | BudgetBasis;

export type RuleAction = 'OFF' | 'WARN' | 'BLOCK';

export type RequireVerifiedOverride = 'INHERIT_TENANT' | RuleAction;

export type InvoiceFieldSnapshot = {
  invoiceNo?: string | null;
  invoiceCode?: string | null;
  invoiceCategory?: InvoiceCategory | string | null;
  sellerName?: string | null;
  buyerName?: string | null;
  issueDate?: string | null;
  goodsSummary?: string | null;
  verifyStatus?: InvoiceVerifyStatus | string | null;
  buyerMatchStatus?: 'PASS' | 'WARN' | 'BLOCK' | string | null;
  totalAmount?: string | null;
  sharedMultiClaim?: boolean;
};

export type InvoiceAllocationSnapshotItem = {
  allocationId?: string | null;
  invoiceId: string;
  invoiceLineId?: string | null;
  splitMode: SplitMode;
  allocatedGross: string;
  allocatedNet: string;
  allocatedTax: string;
  taxDeductible: boolean;
  deductibleTaxAmount: string;
  budgetBasis: BudgetBasis;
  expenseBookAmount: string;
  tailAdjusted?: boolean;
  snapshot: InvoiceFieldSnapshot;
};

export type InvoiceTotals = {
  count: number;
  grossTotal: string;
  netTotal: string;
  taxTotal: string;
  deductibleTaxTotal: string;
  expenseBookTotal: string;
};

export type InvoiceFieldValue = {
  schemaVersion: 1;
  allocations: InvoiceAllocationSnapshotItem[];
  totals: InvoiceTotals;
};

export type InvoiceComponentOptions = {
  allowPartialSplit: boolean;
  allowMultiple: boolean;
  allowCrossUserShared: boolean;
  budgetBasisOverride: BudgetBasisOverride;
  requireVerifiedOverride: RequireVerifiedOverride;
  grossAmountFieldId?: string;
  expenseBookAmountFieldId?: string;
  deductibleTaxFieldId?: string;
  detailTargetId?: string;
  detailDateFieldId?: string;
  detailInvoiceNoFieldId?: string;
  detailAmountFieldId?: string;
  detailDescriptionFieldId?: string;
};

export type InvoiceLineItem = {
  id: string;
  invoiceId: string;
  lineNo: number;
  goodsName: string;
  specification?: string | null;
  unit?: string | null;
  quantity?: number | string | null;
  unitPrice?: number | string | null;
  taxClassCode?: string | null;
  taxRate?: number | string | null;
  deductibleDefault: boolean;
  lineNet: number | string;
  lineTax: number | string;
  lineGross: number | string;
  reservedGross: number | string;
  consumedGross: number | string;
  availableGross: number | string;
  availableNet: number | string;
  availableTax: number | string;
};

export type ComplianceCheckItem = {
  ruleCode: string;
  level: 'PASS' | 'WARN' | 'BLOCK' | string;
  messageKey?: string | null;
  message: string;
  suggestion?: string | null;
};

export type InvoiceComplianceReport = {
  overallLevel: 'PASS' | 'WARNING' | 'BLOCKED' | string;
  items: ComplianceCheckItem[];
};

export type InvoiceRecordView = {
  id: string;
  tenantId: string;
  dedupKey?: string | null;
  invoiceCategory: InvoiceCategory;
  invoiceNo: string;
  invoiceCode?: string | null;
  checkCode?: string | null;
  issueDate?: string | null;
  buyerName?: string | null;
  buyerTaxNo?: string | null;
  sellerName?: string | null;
  sellerTaxNo?: string | null;
  totalAmount: number | string;
  amountExclTax: number | string;
  taxAmount: number | string;
  reservedGross: number | string;
  consumedGross: number | string;
  reservedNet?: number | string;
  consumedNet?: number | string;
  reservedTax?: number | string;
  consumedTax?: number | string;
  availableGross: number | string;
  availableNet: number | string;
  availableTax: number | string;
  usageStatus: InvoiceUsageStatus;
  verifyStatus: InvoiceVerifyStatus;
  lastVerifiedAt?: string | null;
  ownershipScope: OwnershipScope;
  ownerUserId?: string | null;
  storageObjectId?: string | null;
  fileName?: string | null;
  fileSha256?: string | null;
  extractionConfidence?: string | null;
  extractionSource?: string | null;
  remark?: string | null;
  lines: InvoiceLineItem[];
  complianceReport?: InvoiceComplianceReport | null;
  activeShareCount: number;
  activeAllocationCount: number;
  canEdit: boolean;
  canShare: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
  version?: number | null;
};

export type InvoiceUploadParseResult = {
  duplicateReusable: boolean;
  existingInvoiceId?: string | null;
  existingAvailableGross?: number | string | null;
  existingInvoice?: InvoiceRecordView | null;
  savedInvoices: InvoiceRecordView[];
  drafts: Array<Record<string, unknown>>;
  fileSha256?: string | null;
  storageObjectId?: string | null;
  fileName?: string | null;
  warnings: string[];
};

export type AllocationCalculationResult = {
  invoiceId: string;
  invoiceLineId?: string | null;
  splitMode: SplitMode;
  allocatedGross: number | string;
  allocatedNet: number | string;
  allocatedTax: number | string;
  taxDeductible: boolean;
  deductibleTaxAmount: number | string;
  budgetBasis: BudgetBasis;
  expenseBookAmount: number | string;
  tailAdjusted: boolean;
};

export type AllocationPreviewResponse = {
  items: AllocationCalculationResult[];
  grossTotal: number | string;
  netTotal: number | string;
  taxTotal: number | string;
  deductibleTaxTotal: number | string;
  expenseBookTotal: number | string;
  complianceReport?: InvoiceComplianceReport | null;
  blocked: boolean;
};

export type AllocationLedgerRow = {
  id: string;
  tenantId: string;
  invoiceId: string;
  invoiceLineId?: string | null;
  idempotencyKey?: string | null;
  splitMode: SplitMode;
  sourceAppId?: string | null;
  sourceFormId?: string | null;
  sourcePageId?: string | null;
  sourceRecordId?: string | null;
  sourceBillNo?: string | null;
  sourceTitle?: string | null;
  sourceDetailRowId?: string | null;
  workflowInstanceId?: string | null;
  claimantUserId?: string | null;
  claimantDisplayName?: string | null;
  expenseSubjectCode?: string | null;
  budgetLedgerId?: string | null;
  allocatedGross: number | string;
  allocatedNet: number | string;
  allocatedTax: number | string;
  taxDeductible: boolean;
  deductibleTaxAmount: number | string;
  budgetBasis: BudgetBasis;
  expenseBookAmount: number | string;
  allocationStatus: AllocationStatus;
  reason?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
};

export type AllocationEventRow = {
  id: string;
  allocationId: string;
  invoiceId: string;
  eventType: string;
  actorUserId?: string | null;
  sourceRecordId?: string | null;
  workflowInstanceId?: string | null;
  deltaGross: number | string;
  deltaNet: number | string;
  deltaTax: number | string;
  beforeStatus?: string | null;
  afterStatus?: string | null;
  reason?: string | null;
  createdAt?: string | null;
};

export type InvoiceTraceabilityView = {
  invoice: InvoiceRecordView;
  allocations: AllocationLedgerRow[];
  events: AllocationEventRow[];
  reservedTotal: number | string;
  consumedTotal: number | string;
  releasedTotal: number | string;
  availableTotal: number | string;
  balanced: boolean;
  balanceSummary: string;
};

export function initializeInvoiceComponent<
  T extends {properties: Record<string, {kind: string; value?: string | null}>},
>(node: T): T {
  return {
    ...node,
    properties: {
      ...node.properties,
      allowPartialSplit: node.properties.allowPartialSplit ?? {kind: 'BOOLEAN', value: 'true'},
      allowMultiple: node.properties.allowMultiple ?? {kind: 'BOOLEAN', value: 'true'},
      allowCrossUserShared: node.properties.allowCrossUserShared ?? {kind: 'BOOLEAN', value: 'true'},
      budgetBasisOverride: node.properties.budgetBasisOverride ?? {kind: 'STRING', value: 'INHERIT_TENANT'},
      requireVerifiedOverride: node.properties.requireVerifiedOverride ?? {kind: 'STRING', value: 'INHERIT_TENANT'},
    },
  };
}

export function readInvoiceComponentOptions(
  properties?: Record<string, {kind?: string; value?: string | null} | undefined> | null,
): InvoiceComponentOptions {
  const prop = (key: string) => properties?.[key]?.value?.trim() || undefined;
  const rawBasis = prop('budgetBasisOverride')?.toUpperCase();
  const budgetBasisOverride: BudgetBasisOverride =
    rawBasis === 'GROSS' || rawBasis === 'EXCL_DEDUCTIBLE_TAX' ? rawBasis : 'INHERIT_TENANT';
  const rawVerify = prop('requireVerifiedOverride')?.toUpperCase();
  const requireVerifiedOverride: RequireVerifiedOverride =
    rawVerify === 'OFF' || rawVerify === 'WARN' || rawVerify === 'BLOCK' ? rawVerify : 'INHERIT_TENANT';

  return {
    allowPartialSplit: properties?.allowPartialSplit?.value !== 'false',
    allowMultiple: properties?.allowMultiple?.value !== 'false',
    allowCrossUserShared: properties?.allowCrossUserShared?.value !== 'false',
    budgetBasisOverride,
    requireVerifiedOverride,
    grossAmountFieldId: prop('grossAmountFieldId'),
    expenseBookAmountFieldId: prop('expenseBookAmountFieldId'),
    deductibleTaxFieldId: prop('deductibleTaxFieldId'),
    detailTargetId: prop('detailTargetId'),
    detailDateFieldId: prop('detailDateFieldId'),
    detailInvoiceNoFieldId: prop('detailInvoiceNoFieldId'),
    detailAmountFieldId: prop('detailAmountFieldId'),
    detailDescriptionFieldId: prop('detailDescriptionFieldId'),
  };
}

export function getInvoiceFileUrl(invoiceId: string, download = false): string {
  return `/common/invoice/wallet/${encodeURIComponent(invoiceId)}/file${download ? '?download=true' : ''}`;
}

export function buildDetailRowsFromAllocations(
  allocations: readonly InvoiceAllocationSnapshotItem[],
  options: InvoiceComponentOptions,
): Array<Record<string, unknown>> {
  if (!options.detailTargetId || allocations.length === 0) return [];
  const rows: Array<Record<string, unknown>> = [];
  for (const item of allocations) {
    const row: Record<string, unknown> = {};
    if (options.detailDateFieldId && item.snapshot.issueDate) {
      row[options.detailDateFieldId] = item.snapshot.issueDate;
    }
    if (options.detailInvoiceNoFieldId && item.snapshot.invoiceNo) {
      row[options.detailInvoiceNoFieldId] = item.snapshot.invoiceNo;
    }
    if (options.detailAmountFieldId) {
      row[options.detailAmountFieldId] = toMoneyString(item.allocatedGross);
    }
    if (options.detailDescriptionFieldId) {
      const desc = [item.snapshot.sellerName, item.snapshot.goodsSummary].filter(Boolean).join(' · ');
      if (desc) row[options.detailDescriptionFieldId] = desc;
    }
    if (Object.keys(row).length > 0) {
      rows.push(row);
    }
  }
  return rows;
}

export function toMoneyString(value: number | string | null | undefined): string {
  const num = typeof value === 'number' ? value : Number(String(value ?? '').trim());
  if (!Number.isFinite(num)) return '0.00';
  return (Math.round((num + Number.EPSILON) * 100) / 100).toFixed(2);
}

export function toCents(value: number | string | null | undefined): number {
  const num = typeof value === 'number' ? value : Number(String(value ?? '').trim());
  if (!Number.isFinite(num)) return 0;
  return Math.round((num + Number.EPSILON) * 100);
}

export function centsToMoneyString(cents: number): string {
  return (cents / 100).toFixed(2);
}

export function formatInvoiceMoney(value: number | string | null | undefined): string {
  const num = typeof value === 'number' ? value : Number(String(value ?? '').trim());
  if (!Number.isFinite(num)) return '¥0.00';
  return `¥${num.toLocaleString('zh-CN', {minimumFractionDigits: 2, maximumFractionDigits: 2})}`;
}

export const INVOICE_CATEGORY_LABELS: Record<InvoiceCategory, string> = {
  DIGITAL_VAT_SPECIAL: '数电专票',
  DIGITAL_VAT_NORMAL: '数电普票',
  TRAD_VAT_SPECIAL: '增值税专票',
  TRAD_VAT_NORMAL: '增值税普票',
  RAIL: '铁路客票',
  AIR: '航空行程单',
  TOLL: '通行费票',
  QUOTA: '定额发票',
  FISCAL: '财政票据',
  OTHER: '其他票据',
};

export function formatInvoiceCategoryLabel(category?: string | null): string {
  if (!category) return '电子发票';
  return INVOICE_CATEGORY_LABELS[category as InvoiceCategory] ?? category;
}

export function recomputeInvoiceTotals(allocations: readonly InvoiceAllocationSnapshotItem[]): InvoiceTotals {
  let grossCents = 0;
  let netCents = 0;
  let taxCents = 0;
  let deductibleCents = 0;
  let expenseBookCents = 0;
  for (const item of allocations) {
    grossCents += toCents(item.allocatedGross);
    netCents += toCents(item.allocatedNet);
    taxCents += toCents(item.allocatedTax);
    deductibleCents += toCents(item.deductibleTaxAmount);
    expenseBookCents += toCents(item.expenseBookAmount);
  }
  return {
    count: allocations.length,
    grossTotal: centsToMoneyString(grossCents),
    netTotal: centsToMoneyString(netCents),
    taxTotal: centsToMoneyString(taxCents),
    deductibleTaxTotal: centsToMoneyString(deductibleCents),
    expenseBookTotal: centsToMoneyString(expenseBookCents),
  };
}

export function buildInvoiceFieldValue(allocations: readonly InvoiceAllocationSnapshotItem[]): InvoiceFieldValue {
  const list = allocations.map((item) => ({
    ...item,
    allocatedGross: toMoneyString(item.allocatedGross),
    allocatedNet: toMoneyString(item.allocatedNet),
    allocatedTax: toMoneyString(item.allocatedTax),
    deductibleTaxAmount: toMoneyString(item.deductibleTaxAmount),
    expenseBookAmount: toMoneyString(item.expenseBookAmount),
  }));
  return {
    schemaVersion: 1,
    allocations: list,
    totals: recomputeInvoiceTotals(list),
  };
}

export function parseInvoiceFieldValue(raw: unknown): InvoiceFieldValue | null {
  let obj: Record<string, unknown> | null = null;
  if (raw && typeof raw === 'object' && !Array.isArray(raw)) {
    obj = raw as Record<string, unknown>;
  } else if (typeof raw === 'string' && raw.trim().startsWith('{')) {
    try {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        obj = parsed as Record<string, unknown>;
      }
    } catch {
      return null;
    }
  }
  if (!obj || !Array.isArray(obj.allocations)) return null;

  const allocations: InvoiceAllocationSnapshotItem[] = [];
  for (const entry of obj.allocations) {
    if (!entry || typeof entry !== 'object' || Array.isArray(entry)) continue;
    const rec = entry as Record<string, unknown>;
    const invoiceId = typeof rec.invoiceId === 'string' ? rec.invoiceId.trim() : '';
    if (!invoiceId) continue;
    const rawSplit = typeof rec.splitMode === 'string' ? rec.splitMode.toUpperCase() : 'FULL';
    const splitMode: SplitMode = rawSplit === 'BY_LINE' || rawSplit === 'BY_AMOUNT' ? rawSplit : 'FULL';
    const rawBasis = typeof rec.budgetBasis === 'string' ? rec.budgetBasis.toUpperCase() : 'GROSS';
    const budgetBasis: BudgetBasis = rawBasis === 'EXCL_DEDUCTIBLE_TAX' ? 'EXCL_DEDUCTIBLE_TAX' : 'GROSS';
    const snapRaw =
      rec.snapshot && typeof rec.snapshot === 'object' && !Array.isArray(rec.snapshot)
        ? (rec.snapshot as Record<string, unknown>)
        : {};
    const allocatedGross = toMoneyString(
      (rec.allocatedGross ?? rec.requestedGross ?? snapRaw.totalAmount) as string | number | undefined,
    );
    const allocatedNet = toMoneyString((rec.allocatedNet ?? allocatedGross) as string | number | undefined);
    const allocatedTax = toMoneyString((rec.allocatedTax ?? '0.00') as string | number | undefined);
    const taxDeductible = rec.taxDeductible === true;
    const deductibleTaxAmount = toMoneyString(
      (rec.deductibleTaxAmount ?? (taxDeductible ? allocatedTax : '0.00')) as string | number | undefined,
    );
    const expenseBookAmount = toMoneyString(
      (rec.expenseBookAmount ??
        (budgetBasis === 'EXCL_DEDUCTIBLE_TAX' && taxDeductible ? allocatedNet : allocatedGross)) as
        | string
        | number
        | undefined,
    );

    allocations.push({
      allocationId: typeof rec.allocationId === 'string' ? rec.allocationId : null,
      invoiceId,
      invoiceLineId: typeof rec.invoiceLineId === 'string' ? rec.invoiceLineId : null,
      splitMode,
      allocatedGross,
      allocatedNet,
      allocatedTax,
      taxDeductible,
      deductibleTaxAmount,
      budgetBasis,
      expenseBookAmount,
      tailAdjusted: rec.tailAdjusted === true,
      snapshot: {
        invoiceNo: typeof snapRaw.invoiceNo === 'string' ? snapRaw.invoiceNo : null,
        invoiceCode: typeof snapRaw.invoiceCode === 'string' ? snapRaw.invoiceCode : null,
        invoiceCategory: typeof snapRaw.invoiceCategory === 'string' ? snapRaw.invoiceCategory : null,
        sellerName: typeof snapRaw.sellerName === 'string' ? snapRaw.sellerName : null,
        buyerName: typeof snapRaw.buyerName === 'string' ? snapRaw.buyerName : null,
        issueDate: typeof snapRaw.issueDate === 'string' ? snapRaw.issueDate : null,
        goodsSummary: typeof snapRaw.goodsSummary === 'string' ? snapRaw.goodsSummary : null,
        verifyStatus: typeof snapRaw.verifyStatus === 'string' ? snapRaw.verifyStatus : null,
        buyerMatchStatus: typeof snapRaw.buyerMatchStatus === 'string' ? snapRaw.buyerMatchStatus : null,
        totalAmount: snapRaw.totalAmount != null ? toMoneyString(snapRaw.totalAmount as string | number) : null,
        sharedMultiClaim: snapRaw.sharedMultiClaim === true,
      },
    });
  }

  return buildInvoiceFieldValue(allocations);
}

export function serializeInvoiceFieldValue(value: InvoiceFieldValue | null): string | undefined {
  if (!value || value.allocations.length === 0) return undefined;
  return JSON.stringify(buildInvoiceFieldValue(value.allocations));
}

/**
 * Human-readable fallback summary used in list columns, detail cells, print preview,
 * and degraded read-only rendering when the invoice plugin is uninstalled.
 */
export function formatInvoiceFieldSummary(raw: unknown): string {
  const parsed = parseInvoiceFieldValue(raw);
  if (!parsed || parsed.allocations.length === 0) return '—';
  const {allocations, totals} = parsed;
  const deductibleCents = toCents(totals.deductibleTaxTotal);
  const taxPart = deductibleCents > 0 ? ` (可抵扣税 ${formatInvoiceMoney(totals.deductibleTaxTotal)})` : '';
  if (allocations.length === 1) {
    const first = allocations[0];
    const cat = formatInvoiceCategoryLabel(first.snapshot.invoiceCategory);
    return `${cat} · 含税 ${formatInvoiceMoney(totals.grossTotal)}${taxPart}`;
  }
  const uniqueInvoices = new Set(allocations.map((a) => a.invoiceId)).size;
  return `${uniqueInvoices} 张发票(${allocations.length} 笔) · 含税 ${formatInvoiceMoney(totals.grossTotal)}${taxPart}`;
}

export type LampPresentation = {
  label: string;
  color: string;
};

export type VerifyStatusPresentation = {
  label: string;
  tone: 'neutral' | 'success' | 'error' | 'warning' | 'processing';
};

export function getVerifyStatusPresentation(status?: string | null): VerifyStatusPresentation {
  switch (String(status ?? '').toUpperCase()) {
    case 'VERIFIED':
      return {label: '已验真', tone: 'success'};
    case 'SANDBOX_VERIFIED':
      return {label: '沙箱已验', tone: 'processing'};
    case 'RED_FLUSHED':
      return {label: '已红冲', tone: 'error'};
    case 'PARTIAL_RED_FLUSHED':
      return {label: '部分红冲', tone: 'error'};
    case 'VOIDED':
      return {label: '已作废', tone: 'error'};
    case 'FAILED':
      return {label: '验真失败', tone: 'error'};
    case 'ABNORMAL':
      return {label: '票面异常', tone: 'warning'};
    default:
      return {label: '待验真', tone: 'neutral'};
  }
}

export function getVerifyLamp(status?: string | null): LampPresentation {
  switch (String(status ?? '').toUpperCase()) {
    case 'VERIFIED':
      return {label: '已验真', color: 'success'};
    case 'SANDBOX_VERIFIED':
      return {label: '沙箱已验', color: 'default'};
    case 'RED_FLUSHED':
      return {label: '已红冲', color: 'error'};
    case 'PARTIAL_RED_FLUSHED':
      return {label: '部分红冲', color: 'error'};
    case 'VOIDED':
      return {label: '已作废', color: 'error'};
    case 'FAILED':
      return {label: '验真失败', color: 'error'};
    case 'ABNORMAL':
      return {label: '票面异常', color: 'warning'};
    default:
      return {label: '待验真', color: 'default'};
  }
}

export function getBuyerLampFromReport(report?: InvoiceComplianceReport | null): LampPresentation {
  const check = report?.items?.find(
    (item) => item.ruleCode === 'BUYER_NAME_TAX_MATCH' || item.ruleCode === 'BUYER_MATCH',
  );
  if (!check) return {label: '抬头正常', color: 'success'};
  if (check.level === 'BLOCK') return {label: '抬头不符', color: 'error'};
  if (check.level === 'WARN') return {label: '抬头存疑', color: 'warning'};
  return {label: '抬头一致', color: 'success'};
}

export function getBuyerLampFromStatus(status?: string | null): LampPresentation {
  const upper = String(status ?? '').toUpperCase();
  if (upper === 'BLOCK' || upper === 'MISMATCH') return {label: '抬头不符', color: 'error'};
  if (upper === 'WARN') return {label: '抬头存疑', color: 'warning'};
  return {label: '抬头一致', color: 'success'};
}

export function getReuseLamp(sharedMultiClaim: boolean, splitMode?: SplitMode): LampPresentation {
  if (sharedMultiClaim || splitMode === 'BY_LINE' || splitMode === 'BY_AMOUNT') {
    return {label: '多单复用', color: 'purple'};
  }
  return {label: '整票独享', color: 'blue'};
}
