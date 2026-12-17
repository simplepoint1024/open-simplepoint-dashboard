package org.simplepoint.plugin.invoice.api;

/**
 * Stable domain error codes for invoice ingestion, deduplication, allocation, verification,
 * sharing, compliance, and channel administration.
 */
public enum InvoiceErrorCode {

  INVOICE_QUOTA_EXCEEDED(409, "invoice.error.quotaExceeded", "发票剩余可用额度不足"),
  INVOICE_DUPLICATE_EXISTS(
      409, "invoice.error.duplicateExists", "该发票已由同事登记，如需合用请联系持票人发起共享"),
  INVOICE_SHARED_REUSE_AVAILABLE(
      200, "invoice.error.sharedReuseAvailable", "该发票已在您的可用票夹中，可直接复用剩余额度"),
  INVOICE_SPLIT_MODE_CONFLICT(
      409, "invoice.error.splitModeConflict", "该发票已按其他分拆模式占用，不可混用按行与按金额模式"),
  INVOICE_ACCESS_DENIED(403, "invoice.error.accessDenied", "当前用户无权访问或使用该发票"),
  INVOICE_RISK_BLOCKED(409, "invoice.error.riskBlocked", "该发票已作废、红冲或存在高风险拦截，禁止继续使用"),
  INVOICE_COMPLIANCE_BLOCKED(422, "invoice.error.complianceBlocked", "发票未通过税务合规规则校验"),
  INVOICE_PARSE_FAILED(422, "invoice.error.parseFailed", "发票原件解析失败"),
  INVOICE_NOT_FOUND(404, "invoice.error.notFound", "未找到指定的发票或关联记录"),
  INVOICE_PROVIDER_NOT_FOUND(404, "invoice.error.providerNotFound", "未找到指定的发票识别或验真通道"),
  INVOICE_CREDENTIAL_ERROR(500, "invoice.error.credentialError", "发票通道凭据加解密失败"),
  INVOICE_INVALID_REQUEST(400, "invoice.error.invalidRequest", "发票请求参数无效"),
  INVOICE_CONFLICT(409, "invoice.error.conflict", "发票数据冲突或已变更，请刷新后重试"),
  INVOICE_IDEMPOTENCY_KEY_CONFLICT(
      409, "invoice.error.idempotencyKeyConflict", "该幂等键已被其他申领请求占用，请更换幂等键后重试"),
  INVOICE_SCOPE_UNSUPPORTED(403, "invoice.error.scopeUnsupported", "当前授权作用域不支持该发票管理操作"),
  INVOICE_SHARE_LIMIT_EXCEEDED(409, "invoice.error.shareLimitExceeded", "超出该发票的共享使用额度上限"),
  INVOICE_SHARE_DISABLED(403, "invoice.error.shareDisabled", "当前租户未开启跨人共享发票功能"),
  INVOICE_IN_USE(409, "invoice.error.inUse", "该发票存在在途预占或已核销记录，不可修改金额或删除"),
  INVOICE_PROVIDER_UNSAFE_ENDPOINT(400, "invoice.error.providerUnsafeEndpoint", "外部通道地址不合法或存在安全风险"),
  INVOICE_JSON_ERROR(500, "invoice.error.jsonError", "发票数据序列化处理失败"),
  INVOICE_PATROL_UNAVAILABLE(503, "invoice.error.patrolUnavailable", "发票红冲定时巡检服务暂不可用"),
  INVOICE_INTERNAL_ERROR(500, "invoice.error.internalError", "发票服务处理失败，请稍后重试");

  private final int httpStatus;
  private final String messageKey;
  private final String defaultMessage;

  InvoiceErrorCode(final int httpStatus, final String messageKey, final String defaultMessage) {
    this.httpStatus = httpStatus;
    this.messageKey = messageKey;
    this.defaultMessage = defaultMessage;
  }

  /** Returns the HTTP status code associated with this error code. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the stable machine-readable code string. */
  public String code() {
    return name();
  }

  /** Returns the namespaced {@code invoice.error.*} i18n message key. */
  public String messageKey() {
    return messageKey;
  }

  /** Returns the default Chinese diagnostic message. */
  public String defaultMessage() {
    return defaultMessage;
  }
}
