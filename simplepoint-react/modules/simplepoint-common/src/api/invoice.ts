import {contextPath} from '@/services';
import type {StatusPresentation} from '@simplepoint/components/StatusTag';
import {
  formatInvoiceCategoryLabel,
  formatInvoiceMoney,
  getBuyerLampFromReport,
  getReuseLamp,
  getVerifyLamp,
  INVOICE_CATEGORY_LABELS,
  toCents,
  toMoneyString,
  type AllocationPreviewResponse,
  type BudgetBasis,
  type InvoiceCategory,
  type InvoiceComplianceReport,
  type InvoiceRecordView,
  type InvoiceTraceabilityView,
  type InvoiceUploadParseResult,
  type InvoiceUsageStatus,
  type InvoiceVerifyStatus,
  type OwnershipScope,
  type RuleAction,
  type SplitMode,
} from '@simplepoint/components/FormComponents/Invoice/model';
import {type QueryParams, request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {RawPage} from '@simplepoint/shared/types/request';

export {
  formatInvoiceCategoryLabel,
  formatInvoiceMoney,
  getBuyerLampFromReport,
  getReuseLamp,
  getVerifyLamp,
  INVOICE_CATEGORY_LABELS,
  toCents,
  toMoneyString,
};

export type {
  AllocationPreviewResponse,
  BudgetBasis,
  InvoiceCategory,
  InvoiceComplianceReport,
  InvoiceRecordView,
  InvoiceTraceabilityView,
  InvoiceUploadParseResult,
  InvoiceUsageStatus,
  InvoiceVerifyStatus,
  OwnershipScope,
  RuleAction,
  SplitMode,
};

export type ShareTargetType = 'USER' | 'DEPARTMENT' | 'TENANT_POOL';
export type ProviderCategory = 'OCR' | 'VERIFICATION';
export type ProviderScope = 'PLATFORM' | 'TENANT';
export type VerifyStage = 'INITIAL' | 'PRE_PAYMENT' | 'SCHEDULED_RECHECK' | 'MANUAL';
export type RiskAlertType =
  | 'RED_FLUSHED'
  | 'VOIDED'
  | 'PARTIAL_RED_FLUSHED'
  | 'SUSPECTED_DUPLICATE'
  | 'BUYER_MISMATCH'
  | 'SENSITIVE_GOODS'
  | 'VERIFY_FAILED';
export type RiskAlertStatus = 'OPEN' | 'ACKNOWLEDGED' | 'RESOLVED';
export type TaxpayerType = 'GENERAL' | 'SMALL_SCALE';

export interface InvoiceCapabilitiesView {
  canUploadWallet: boolean;
  canEditWallet: boolean;
  canShareWallet: boolean;
  canVerify: boolean;
  canViewPool: boolean;
  canManagePool: boolean;
  canViewRisks: boolean;
  canManageRisks: boolean;
  canViewEntities: boolean;
  canManageEntities: boolean;
  canViewProviders: boolean;
  canManageProviders: boolean;
  canManagePlatformProviders: boolean;
  canManageSettings: boolean;
  scopeType: string;
}

export interface InvoicePageView<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface InvoiceWalletSummaryView {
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

export interface InvoiceLineInput {
  lineNo?: number | null;
  goodsName: string;
  specification?: string | null;
  unit?: string | null;
  quantity?: number | string | null;
  unitPrice?: number | string | null;
  taxClassCode?: string | null;
  taxRate?: number | string | null;
  deductibleDefault?: boolean | null;
  lineNet?: number | string | null;
  lineTax?: number | string | null;
  lineGross?: number | string | null;
}

export interface CreateManualInvoiceRequest {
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
  amountExclTax?: number | string | null;
  taxAmount?: number | string | null;
  ownershipScope?: OwnershipScope | null;
  storageObjectId?: string | null;
  fileName?: string | null;
  fileSha256?: string | null;
  remark?: string | null;
  autoVerify?: boolean | null;
  lines?: InvoiceLineInput[];
}

export interface ShareGrantView {
  id: string;
  invoiceId: string;
  grantTargetType: ShareTargetType;
  grantTargetId?: string | null;
  grantTargetName?: string | null;
  maxShareGross?: number | string | null;
  grantStatus: 'ACTIVE' | 'REVOKED' | string;
  grantedBy?: string | null;
  grantedAt?: string | null;
  revokedBy?: string | null;
  revokedAt?: string | null;
}

export interface CreateShareGrantRequest {
  grantTargetType: ShareTargetType;
  grantTargetId?: string | null;
  grantTargetName?: string | null;
  maxShareGross?: number | string | null;
}

export interface VerificationView {
  id: string;
  invoiceId: string;
  verifyStage: VerifyStage;
  providerId?: string | null;
  providerCode?: string | null;
  providerType?: string | null;
  verifyStatus: InvoiceVerifyStatus;
  providerStatus?: string | null;
  sandbox: boolean;
  message?: string | null;
  verifiedBy?: string | null;
  verifiedAt?: string | null;
}

export interface RiskAlertView {
  id: string;
  tenantId: string;
  invoiceId: string;
  alertType: RiskAlertType;
  severity: 'HIGH' | 'MEDIUM' | 'LOW' | string;
  status: RiskAlertStatus;
  title: string;
  description?: string | null;
  relatedInvoiceId?: string | null;
  affectedRecordIds: string[];
  affectedAllocationIds: string[];
  resolutionNote?: string | null;
  resolvedBy?: string | null;
  resolvedAt?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ResolveRiskAlertRequest {
  status: RiskAlertStatus;
  resolutionNote?: string | null;
}

export interface InvoiceEntityView {
  id: string;
  tenantId: string;
  entityName: string;
  taxNo: string;
  taxpayerType: TaxpayerType;
  defaultBudgetBasis: BudgetBasis;
  defaultEntity: boolean;
  enabled: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
  version?: number | null;
}

export interface UpsertInvoiceEntityRequest {
  entityName: string;
  taxNo: string;
  taxpayerType: TaxpayerType;
  defaultBudgetBasis: BudgetBasis;
  defaultEntity?: boolean | null;
  enabled?: boolean | null;
}

export interface ComplianceRuleConfigView {
  id: string;
  tenantId: string;
  buyerMatchAction: RuleAction;
  requireVerifiedAction: RuleAction;
  allowSandboxAsVerified: boolean;
  issueDateMaxDays: number;
  issueDateAction: RuleAction;
  crossYearAction: RuleAction;
  sensitiveGoodsAction: RuleAction;
  sensitiveGoodsKeywords: string[];
  requireOriginalArchiveAction: RuleAction;
  prePaymentReverifyEnabled: boolean;
  prePaymentReverifyMinAmount: number | string;
  prePaymentReverifyIntervalDays: number;
  allowCrossUserShare: boolean;
  defaultBudgetBasis: BudgetBasis;
  updatedAt?: string | null;
  version?: number | null;
}

export interface UpdateComplianceRuleConfigRequest {
  buyerMatchAction?: RuleAction;
  requireVerifiedAction?: RuleAction;
  allowSandboxAsVerified?: boolean;
  issueDateMaxDays?: number;
  issueDateAction?: RuleAction;
  crossYearAction?: RuleAction;
  sensitiveGoodsAction?: RuleAction;
  sensitiveGoodsKeywords?: string[];
  requireOriginalArchiveAction?: RuleAction;
  prePaymentReverifyEnabled?: boolean;
  prePaymentReverifyMinAmount?: number | string;
  prePaymentReverifyIntervalDays?: number;
  allowCrossUserShare?: boolean;
  defaultBudgetBasis?: BudgetBasis;
}

export interface ProviderConfigView {
  id: string;
  scopeType: ProviderScope;
  tenantId?: string | null;
  category: ProviderCategory;
  code: string;
  name: string;
  providerType: string;
  endpointUrl?: string | null;
  appId?: string | null;
  appKey?: string | null;
  maskedSecret?: string | null;
  hasSecret: boolean;
  extraConfig?: Record<string, string>;
  timeoutMs: number;
  enabled: boolean;
  defaultProvider: boolean;
  lastTestStatus?: string | null;
  lastTestMessage?: string | null;
  lastTestedAt?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  version?: number | null;
}

export interface UpsertProviderConfigRequest {
  scopeType?: ProviderScope;
  category: ProviderCategory;
  code: string;
  name: string;
  providerType: string;
  endpointUrl?: string | null;
  appId?: string | null;
  appKey?: string | null;
  appSecret?: string | null;
  clearSecret?: boolean;
  extraConfig?: Record<string, string>;
  timeoutMs?: number;
  enabled?: boolean;
  defaultProvider?: boolean;
}

export interface ProviderTestResult {
  success: boolean;
  providerType: string;
  message: string;
  latencyMs: number;
  testedAt?: string | null;
}

export interface AiVisionModelOption {
  modelDefinitionId: string;
  modelId: string;
  displayName: string;
  providerId: string;
  providerName?: string | null;
  modelType: string;
  scopeType: string;
  multimodal: boolean;
}

export interface InvoicePatrolScheduleView {
  enabled: boolean;
  cronExpression: string;
  zoneId: string;
  lookbackDays: number;
  minAmount: number | string;
  recheckIntervalDays: number;
  batchSize: number;
  jobId?: string | null;
  status: string;
  nextFireAt?: string | null;
  lastFireAt?: string | null;
  lastExecutionSummary?: string | null;
}

export interface UpdateInvoicePatrolScheduleRequest {
  enabled?: boolean | null;
  cronExpression?: string | null;
  zoneId?: string | null;
  lookbackDays?: number | null;
  minAmount?: number | string | null;
  recheckIntervalDays?: number | null;
  batchSize?: number | null;
}

export interface InvoicePatrolExecutionResult {
  scannedCount: number;
  verifiedCount: number;
  riskFlaggedCount: number;
  alertsCreatedCount: number;
  failedCount: number;
  summary: string;
}

export interface InvoiceTaxAnalyticsView {
  tenantId: string;
  dateRange: string;
  invoiceCount: number;
  totalGrossAmount: number | string;
  totalNetAmount: number | string;
  totalTaxAmount: number | string;
  verifiedDeductibleTaxTotal: number | string;
  nonDeductibleTaxTotal: number | string;
  grossByCategory: Record<string, number | string>;
  taxByCategory: Record<string, number | string>;
}

export interface InvoiceComplianceAnalyticsView {
  tenantId: string;
  dateRange: string;
  totalInvoices: number;
  verifiedCount: number;
  verificationRate: number | string;
  redFlushedOrVoidedCount: number;
  multiClaimInvoiceCount: number;
  activeReservationCount: number;
  openRiskAlerts: number;
  riskAlertsByType: Record<string, number>;
}

const baseUrl = `${contextPath}/invoice`;

export const invoicePageUrls = {
  wallet: `${baseUrl}/wallet/page`,
  pool: `${baseUrl}/pool/page`,
  risks: `${baseUrl}/risks/page`,
  entities: `${baseUrl}/entities/page`,
  providers: `${baseUrl}/providers/page`,
} as const;

export const invoiceSchemaUrls = {
  wallet: `${baseUrl}/wallet/schema`,
  pool: `${baseUrl}/pool/schema`,
  risks: `${baseUrl}/risks/schema`,
  entities: `${baseUrl}/entities/schema`,
  providers: `${baseUrl}/providers/schema`,
} as const;

export function fetchInvoiceCapabilities(signal?: AbortSignal): Promise<InvoiceCapabilitiesView> {
  return get<InvoiceCapabilitiesView>(`${baseUrl}/capabilities`, undefined, {
    signal,
    notifyOnError: false,
  });
}

export const invoiceApi = {
  // ---- Capabilities ----
  fetchCapabilities: fetchInvoiceCapabilities,

  // ---- Wallet & Upload ----
  uploadInvoice: (
    file: File,
    options?: {providerCode?: string; ownershipScope?: OwnershipScope; autoVerify?: boolean},
    signal?: AbortSignal,
  ) => {
    const body = new FormData();
    body.append('file', file);
    const params = new URLSearchParams();
    if (options?.providerCode) params.set('providerCode', options.providerCode);
    if (options?.ownershipScope) params.set('ownershipScope', options.ownershipScope);
    params.set('autoVerify', String(options?.autoVerify !== false));
    return request<InvoiceUploadParseResult>(`${baseUrl}/wallet/upload?${params.toString()}`, {
      method: 'POST',
      body,
      signal,
      notifyOnError: false,
    });
  },

  createManualInvoice: (payload: CreateManualInvoiceRequest, signal?: AbortSignal) =>
    post<InvoiceRecordView>(`${baseUrl}/wallet/manual`, payload, {signal, notifyOnError: false}),

  listWallet: (
    params: {
      scope?: 'MINE' | 'SHARED' | 'POOL' | 'ALL';
      keyword?: string;
      availableOnly?: boolean;
      usageStatus?: InvoiceUsageStatus;
      verifyStatus?: InvoiceVerifyStatus;
      category?: InvoiceCategory;
      page?: number;
      size?: number;
    },
    signal?: AbortSignal,
  ) => get<InvoicePageView<InvoiceRecordView>>(`${baseUrl}/wallet`, params, {signal, notifyOnError: false}),

  walletPage: (params?: QueryParams, signal?: AbortSignal) =>
    get<RawPage<InvoiceRecordView>>(invoicePageUrls.wallet, params, {signal, notifyOnError: false}),

  poolPage: (params?: QueryParams, signal?: AbortSignal) =>
    get<RawPage<InvoiceRecordView>>(invoicePageUrls.pool, params, {signal, notifyOnError: false}),

  getWalletSummary: (signal?: AbortSignal) =>
    get<InvoiceWalletSummaryView>(`${baseUrl}/wallet/summary`, undefined, {signal, notifyOnError: false}),

  getInvoice: (id: string, signal?: AbortSignal) =>
    get<InvoiceRecordView>(`${baseUrl}/wallet/${encodeURIComponent(id)}`, undefined, {
      signal,
      notifyOnError: false,
    }),

  updateInvoice: (id: string, payload: CreateManualInvoiceRequest, signal?: AbortSignal) =>
    put<InvoiceRecordView>(`${baseUrl}/wallet/${encodeURIComponent(id)}`, payload, {
      signal,
      notifyOnError: false,
    }),

  deleteInvoice: (id: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/wallet/${encodeURIComponent(id)}`, {
      method: 'DELETE',
      signal,
      notifyOnError: false,
    }),

  // ---- Cross-User Sharing ----
  listShares: (invoiceId: string, signal?: AbortSignal) =>
    get<ShareGrantView[]>(`${baseUrl}/${encodeURIComponent(invoiceId)}/shares`, undefined, {
      signal,
      notifyOnError: false,
    }),

  createShare: (invoiceId: string, payload: CreateShareGrantRequest, signal?: AbortSignal) =>
    post<ShareGrantView>(`${baseUrl}/${encodeURIComponent(invoiceId)}/shares`, payload, {
      signal,
      notifyOnError: false,
    }),

  revokeShare: (invoiceId: string, grantId: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/${encodeURIComponent(invoiceId)}/shares/${encodeURIComponent(grantId)}`, {
      method: 'DELETE',
      signal,
      notifyOnError: false,
    }),

  // ---- Allocations & Traceability ----
  traceByInvoice: (invoiceId: string, signal?: AbortSignal) =>
    get<InvoiceTraceabilityView>(`${baseUrl}/allocations/trace/invoice/${encodeURIComponent(invoiceId)}`, undefined, {
      signal,
      notifyOnError: false,
    }),

  // ---- Verification & Risk Alerts ----
  verifyInvoice: (invoiceId: string, payload?: {stage?: VerifyStage; providerCode?: string}, signal?: AbortSignal) =>
    post<VerificationView>(`${baseUrl}/${encodeURIComponent(invoiceId)}/verify`, payload ?? {stage: 'MANUAL'}, {
      signal,
      notifyOnError: false,
    }),

  listVerifications: (invoiceId: string, signal?: AbortSignal) =>
    get<VerificationView[]>(`${baseUrl}/${encodeURIComponent(invoiceId)}/verifications`, undefined, {
      signal,
      notifyOnError: false,
    }),

  listRisks: (
    params: {status?: RiskAlertStatus; alertType?: RiskAlertType; page?: number; size?: number},
    signal?: AbortSignal,
  ) => get<InvoicePageView<RiskAlertView>>(`${baseUrl}/risks`, params, {signal, notifyOnError: false}),

  risksPage: (params?: QueryParams, signal?: AbortSignal) =>
    get<RawPage<RiskAlertView>>(invoicePageUrls.risks, params, {signal, notifyOnError: false}),

  resolveRisk: (alertId: string, payload: ResolveRiskAlertRequest, signal?: AbortSignal) =>
    post<RiskAlertView>(`${baseUrl}/risks/${encodeURIComponent(alertId)}/resolve`, payload, {
      signal,
      notifyOnError: false,
    }),

  // ---- Settings: Entities, Compliance Rules, Providers & Analytics ----
  listEntities: (signal?: AbortSignal) =>
    get<InvoiceEntityView[]>(`${baseUrl}/entities`, undefined, {signal, notifyOnError: false}),

  entitiesPage: (params?: QueryParams, signal?: AbortSignal) =>
    get<RawPage<InvoiceEntityView>>(invoicePageUrls.entities, params, {signal, notifyOnError: false}),

  createEntity: (payload: UpsertInvoiceEntityRequest, signal?: AbortSignal) =>
    post<InvoiceEntityView>(`${baseUrl}/entities`, payload, {signal, notifyOnError: false}),

  updateEntity: (id: string, payload: UpsertInvoiceEntityRequest, signal?: AbortSignal) =>
    put<InvoiceEntityView>(`${baseUrl}/entities/${encodeURIComponent(id)}`, payload, {
      signal,
      notifyOnError: false,
    }),

  deleteEntity: (id: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/entities/${encodeURIComponent(id)}`, {
      method: 'DELETE',
      signal,
      notifyOnError: false,
    }),

  getComplianceRules: (signal?: AbortSignal) =>
    get<ComplianceRuleConfigView>(`${baseUrl}/compliance-rules`, undefined, {
      signal,
      notifyOnError: false,
    }),

  updateComplianceRules: (payload: UpdateComplianceRuleConfigRequest, signal?: AbortSignal) =>
    put<ComplianceRuleConfigView>(`${baseUrl}/compliance-rules`, payload, {
      signal,
      notifyOnError: false,
    }),

  listProviders: (category?: ProviderCategory, signal?: AbortSignal) =>
    get<ProviderConfigView[]>(`${baseUrl}/providers`, category ? {category} : undefined, {
      signal,
      notifyOnError: false,
    }),

  providersPage: (params?: QueryParams, signal?: AbortSignal) =>
    get<RawPage<ProviderConfigView>>(invoicePageUrls.providers, params, {signal, notifyOnError: false}),

  createProvider: (payload: UpsertProviderConfigRequest, signal?: AbortSignal) =>
    post<ProviderConfigView>(`${baseUrl}/providers`, payload, {signal, notifyOnError: false}),

  updateProvider: (id: string, payload: UpsertProviderConfigRequest, signal?: AbortSignal) =>
    put<ProviderConfigView>(`${baseUrl}/providers/${encodeURIComponent(id)}`, payload, {
      signal,
      notifyOnError: false,
    }),

  deleteProvider: (id: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/providers/${encodeURIComponent(id)}`, {
      method: 'DELETE',
      signal,
      notifyOnError: false,
    }),

  testProvider: (id: string, signal?: AbortSignal) =>
    post<ProviderTestResult>(
      `${baseUrl}/providers/${encodeURIComponent(id)}/test`,
      {},
      {
        signal,
        notifyOnError: false,
      },
    ),

  setDefaultProvider: (id: string, signal?: AbortSignal) =>
    post<ProviderConfigView>(
      `${baseUrl}/providers/${encodeURIComponent(id)}/default`,
      {},
      {
        signal,
        notifyOnError: false,
      },
    ),

  listAiVisionModels: (signal?: AbortSignal) =>
    get<AiVisionModelOption[]>(`${baseUrl}/providers/ai-vision-models`, undefined, {
      signal,
      notifyOnError: false,
    }),

  getPatrolSchedule: (signal?: AbortSignal) =>
    get<InvoicePatrolScheduleView>(`${baseUrl}/patrol/schedule`, undefined, {
      signal,
      notifyOnError: false,
    }),

  updatePatrolSchedule: (payload: UpdateInvoicePatrolScheduleRequest, signal?: AbortSignal) =>
    put<InvoicePatrolScheduleView>(`${baseUrl}/patrol/schedule`, payload, {
      signal,
      notifyOnError: false,
    }),

  runPatrolNow: (signal?: AbortSignal) =>
    post<InvoicePatrolExecutionResult>(
      `${baseUrl}/patrol/run-now`,
      {},
      {
        signal,
        notifyOnError: false,
      },
    ),

  getTaxSummary: (dateRange = 'THIS_MONTH', signal?: AbortSignal) =>
    get<InvoiceTaxAnalyticsView>(
      `${baseUrl}/analytics/tax-summary`,
      {dateRange},
      {
        signal,
        notifyOnError: false,
      },
    ),

  getComplianceMetrics: (dateRange = 'THIS_MONTH', signal?: AbortSignal) =>
    get<InvoiceComplianceAnalyticsView>(
      `${baseUrl}/analytics/compliance`,
      {dateRange},
      {
        signal,
        notifyOnError: false,
      },
    ),
};

// ---- Domain Presentation Helpers ----

export function getVerifyStatusPresentation(status?: string | null): StatusPresentation {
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
      return {label: '异常票', tone: 'warning'};
    default:
      return {label: '待验真', tone: 'neutral'};
  }
}

export function getUsageStatusPresentation(status?: string | null): StatusPresentation {
  switch (String(status ?? '').toUpperCase()) {
    case 'UNUSED':
      return {label: '未使用', tone: 'success'};
    case 'PARTIALLY_USED':
      return {label: '部分复用', tone: 'processing'};
    case 'FULLY_USED':
      return {label: '已用完', tone: 'neutral'};
    default:
      return {label: status || '未知', tone: 'neutral'};
  }
}

export function getRiskStatusPresentation(status?: string | null): StatusPresentation {
  switch (String(status ?? '').toUpperCase()) {
    case 'OPEN':
      return {label: '待处理', tone: 'error'};
    case 'ACKNOWLEDGED':
      return {label: '已确认跟踪', tone: 'warning'};
    case 'RESOLVED':
      return {label: '已解决闭环', tone: 'success'};
    default:
      return {label: status || '未知', tone: 'neutral'};
  }
}

export function getPatrolStatusPresentation(status?: string | null): StatusPresentation {
  switch (String(status ?? '').toUpperCase()) {
    case 'ACTIVE':
      return {label: '运行中', tone: 'success'};
    case 'PAUSED':
      return {label: '已暂停', tone: 'warning'};
    case 'NOT_CONFIGURED':
      return {label: '未配置', tone: 'neutral'};
    case 'CANCELLED':
    case 'DISABLED':
      return {label: '已停用', tone: 'neutral'};
    case 'UNAVAILABLE':
      return {label: '调度服务未就绪', tone: 'warning'};
    default:
      return {label: status || '未知状态', tone: 'neutral'};
  }
}

export const RISK_ALERT_TYPE_LABELS: Record<RiskAlertType, string> = {
  RED_FLUSHED: '已红冲',
  VOIDED: '已作废',
  PARTIAL_RED_FLUSHED: '部分红冲',
  SUSPECTED_DUPLICATE: '疑似重复',
  BUYER_MISMATCH: '抬头不符',
  SENSITIVE_GOODS: '敏感品名',
  VERIFY_FAILED: '验真失败',
};

export const OWNERSHIP_SCOPE_LABELS: Record<OwnershipScope, string> = {
  PRIVATE: '个人私有',
  SHARED: '跨人共享',
  ENTERPRISE_POOL: '企业收票池',
};

export const SHARE_TARGET_LABELS: Record<ShareTargetType, string> = {
  USER: '指定同事',
  DEPARTMENT: '指定部门',
  TENANT_POOL: '企业公共收票池',
};

export const VERIFY_STAGE_LABELS: Record<VerifyStage, string> = {
  INITIAL: '收票初验',
  PRE_PAYMENT: '付款前复验',
  SCHEDULED_RECHECK: '定时红冲巡检',
  MANUAL: '手工触发复验',
};

export const INVOICE_CATEGORY_OPTIONS: Array<{const: InvoiceCategory; title: string}> = (
  Object.keys(INVOICE_CATEGORY_LABELS) as InvoiceCategory[]
).map((key) => ({const: key, title: INVOICE_CATEGORY_LABELS[key]}));
