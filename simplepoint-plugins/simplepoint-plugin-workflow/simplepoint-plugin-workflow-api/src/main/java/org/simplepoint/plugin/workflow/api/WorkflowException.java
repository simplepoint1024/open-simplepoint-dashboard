package org.simplepoint.plugin.workflow.api;

/** Stable workflow-domain failure exposed through the service REST adapter. */
public class WorkflowException extends org.simplepoint.remoting.RemoteBusinessException {

  private final Code code;

  private final String messageKey;

  /** Creates a domain exception without a transport dependency. */
  public WorkflowException(final Code code, final String message) {
    super(message);
    this.code = code;
    this.messageKey = null;
  }

  /** Creates a domain exception while retaining its internal cause. */
  public WorkflowException(final Code code, final String message, final Throwable cause) {
    this(code, null, message, cause);
  }

  /** Creates a domain exception with an explicit public localization key. */
  public WorkflowException(
      final Code code, final String messageKey, final String message, final Throwable cause) {
    super(message, cause);
    this.code = code;
    this.messageKey = messageKey;
  }

  @Override
  public String remoteErrorCode() {
    return "WORKFLOW:" + code.name();
  }

  public Code getCode() {
    return code;
  }

  public String getMessageKey() {
    return messageKey;
  }

  /** HTTP-neutral error categories. */
  public enum Code {
    VALIDATION,
    NOT_FOUND,
    CONFLICT,
    DEFINITION_DELETE_BLOCKED,
    HISTORY_REMOVAL_BLOCKED,
    FORBIDDEN,
    ENGINE_FAILURE,
    DIRECTORY_PREPARING,
    DIRECTORY_UNAVAILABLE
  }
}
