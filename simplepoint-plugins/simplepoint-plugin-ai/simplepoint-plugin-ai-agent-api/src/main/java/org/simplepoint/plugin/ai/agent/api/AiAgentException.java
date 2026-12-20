package org.simplepoint.plugin.ai.agent.api;

/** Typed domain exception for AI Tool, Skill, Agent, and Conversation services. */
public final class AiAgentException extends RuntimeException {

  private final AiAgentErrorCode errorCode;

  public AiAgentException(final AiAgentErrorCode errorCode) {
    this(errorCode, errorCode.defaultMessage());
  }

  public AiAgentException(final AiAgentErrorCode errorCode, final String message) {
    super(message == null || message.isBlank() ? errorCode.defaultMessage() : message);
    this.errorCode = errorCode;
  }

  public String code() {
    return errorCode.code();
  }

  public int httpStatus() {
    return errorCode.httpStatus();
  }

  public String messageKey() {
    return errorCode.messageKey();
  }
}
