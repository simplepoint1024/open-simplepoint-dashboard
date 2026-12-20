package org.simplepoint.plugin.content.api;

/** Stable, namespaced domain error codes for the Enterprise Content & Policy Center. */
public enum ContentErrorCode {
  CONTENT_INVALID_REQUEST(400, "content.error.invalidRequest", "请求参数无效"),
  CONTENT_ACCESS_DENIED(403, "content.error.accessDenied", "当前账号无权执行此操作"),
  CONTENT_NOT_FOUND(404, "content.error.notFound", "目标内容不存在或不可访问"),
  CONTENT_CONFLICT(409, "content.error.conflict", "内容状态冲突或编码重复，请刷新后重试"),
  CONTENT_INVALID_STATE(400, "content.error.invalidState", "当前状态不允许执行该操作"),
  CONTENT_KNOWLEDGE_SYNC_FAILED(502, "content.error.knowledgeSyncFailed", "同步至 AI 知识库失败"),
  CONTENT_INTERNAL_ERROR(500, "content.error.internal", "内容服务内部错误");

  private final int httpStatus;
  private final String messageKey;
  private final String defaultMessage;

  ContentErrorCode(final int httpStatus, final String messageKey, final String defaultMessage) {
    this.httpStatus = httpStatus;
    this.messageKey = messageKey;
    this.defaultMessage = defaultMessage;
  }

  /** Returns the stable string identifier for this error code. */
  public String code() {
    return name();
  }

  /** Returns the HTTP status code associated with this domain error. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the i18n message key for translating this error. */
  public String messageKey() {
    return messageKey;
  }

  /** Returns the default localized fallback message for this error. */
  public String defaultMessage() {
    return defaultMessage;
  }
}
