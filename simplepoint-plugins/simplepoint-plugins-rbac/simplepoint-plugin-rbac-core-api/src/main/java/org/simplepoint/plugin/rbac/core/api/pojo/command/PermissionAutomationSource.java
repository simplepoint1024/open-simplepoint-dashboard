package org.simplepoint.plugin.rbac.core.api.pojo.command;

/** Structured provenance attached to every automated permission change for auditability. */
public record PermissionAutomationSource(
    String module,
    String applicationId,
    String pageId,
    String formId,
    Integer formVersion,
    String recordId,
    String submissionId,
    Integer ruleVersion,
    String stepKey,
    String relatedRecordId,
    String reason) {

  /** Normalizes optional source metadata to bounded strings without secrets. */
  public PermissionAutomationSource {
    module = trimBounded(module, 64);
    applicationId = trimBounded(applicationId, 64);
    pageId = trimBounded(pageId, 64);
    formId = trimBounded(formId, 64);
    recordId = trimBounded(recordId, 64);
    submissionId = trimBounded(submissionId, 128);
    stepKey = trimBounded(stepKey, 64);
    relatedRecordId = trimBounded(relatedRecordId, 64);
    reason = trimBounded(reason, 256);
  }

  private static String trimBounded(String value, int maxLength) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      return null;
    }
    return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
  }
}
