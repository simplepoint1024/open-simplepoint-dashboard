package org.simplepoint.plugin.ai.agent.api;

/** Stable, namespaced error codes for AI Tool, Skill, Agent, and Assistant orchestration. */
public enum AiAgentErrorCode {
  AI_AGENT_INVALID_REQUEST(400, "ai.agent.error.invalidRequest", "请求参数无效"),
  AI_AGENT_ACCESS_DENIED(403, "ai.agent.error.accessDenied", "当前账号无权执行此 AI 操作"),
  AI_AGENT_NOT_FOUND(404, "ai.agent.error.notFound", "目标 AI 工具、技能、智能体或会话不存在"),
  AI_AGENT_CONFLICT(409, "ai.agent.error.conflict", "编码已存在或状态冲突，请刷新后重试"),
  AI_AGENT_MODEL_UNAVAILABLE(400, "ai.agent.error.modelUnavailable", "所选模型未启用或不在智能体允许切换范围内"),
  AI_AGENT_TOOL_DENIED(403, "ai.agent.error.toolDenied", "当前工具已被策略禁用或缺少调用权限"),
  AI_AGENT_ACTION_INVALID(400, "ai.agent.error.actionInvalid", "待确认操作不存在或已处理"),
  AI_AGENT_EXECUTION_FAILED(502, "ai.agent.error.executionFailed", "智能体执行失败，请稍后重试");

  private final int httpStatus;
  private final String messageKey;
  private final String defaultMessage;

  AiAgentErrorCode(final int httpStatus, final String messageKey, final String defaultMessage) {
    this.httpStatus = httpStatus;
    this.messageKey = messageKey;
    this.defaultMessage = defaultMessage;
  }

  /** Returns the stable machine-readable error code. */
  public String code() {
    return name();
  }

  /** Returns the HTTP status code associated with this error. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the namespaced i18n message key for this error. */
  public String messageKey() {
    return messageKey;
  }

  /** Returns the fallback human-readable error message. */
  public String defaultMessage() {
    return defaultMessage;
  }
}
