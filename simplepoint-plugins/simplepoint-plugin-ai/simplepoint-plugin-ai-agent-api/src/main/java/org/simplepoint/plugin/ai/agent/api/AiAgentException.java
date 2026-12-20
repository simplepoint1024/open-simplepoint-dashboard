package org.simplepoint.plugin.ai.agent.api;

/** Typed domain exception for AI Tool, Skill, Agent, and Conversation services. */
public final class AiAgentException extends RuntimeException {

  private final AiAgentErrorCode errorCode;

  /** Creates an exception using the default message of the given error code. */
  public AiAgentException(final AiAgentErrorCode errorCode) {
    this(errorCode, errorCode.defaultMessage());
  }

  /** Creates an exception with the given error code and optional detail message. */
  public AiAgentException(final AiAgentErrorCode errorCode, final String message) {
    super(message == null || message.isBlank() ? errorCode.defaultMessage() : message);
    this.errorCode = errorCode;
  }

  /** Returns the stable machine-readable error code. */
  public String code() {
    return errorCode.code();
  }

  /** Returns the HTTP status code associated with this exception. */
  public int httpStatus() {
    return errorCode.httpStatus();
  }

  /** Returns the namespaced i18n message key for this exception. */
  public String messageKey() {
    return errorCode.messageKey();
  }
}
