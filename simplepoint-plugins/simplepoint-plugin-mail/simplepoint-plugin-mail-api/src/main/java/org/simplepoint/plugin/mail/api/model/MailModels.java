package org.simplepoint.plugin.mail.api.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure transportable DTO records for mail account management, template authoring, manual dispatch,
 * system mail remoting, and message history views.
 */
public final class MailModels {

  private MailModels() {}

  private static <T> List<T> immutableList(final List<T> source) {
    return source == null ? List.of() : List.copyOf(source);
  }

  private static <V> Map<String, V> immutableNullableValueMap(final Map<String, V> source) {
    if (source == null || source.isEmpty()) {
      return Map.of();
    }
    Map<String, V> copy = new LinkedHashMap<>();
    source.forEach(
        (key, value) -> {
          if (key != null) {
            copy.put(key, value);
          }
        });
    return Collections.unmodifiableMap(copy);
  }

  /**
   * Administrative view of a configured SMTP mail account; never exposes the stored password.
   *
   * @param id account identifier
   * @param code unique logical account code
   * @param name display name
   * @param description optional description
   * @param protocol transport protocol (e.g. SMTP)
   * @param host SMTP host
   * @param port SMTP port
   * @param username SMTP authentication username
   * @param hasPassword whether an encrypted password is stored
   * @param fromAddress default sender email address
   * @param fromName optional sender display name
   * @param replyTo optional default reply-to address
   * @param securityMode transport security mode
   * @param authEnabled whether SMTP authentication is enabled
   * @param connectionTimeoutMs TCP connect timeout in milliseconds
   * @param readTimeoutMs socket read timeout in milliseconds
   * @param writeTimeoutMs socket write timeout in milliseconds
   * @param enabled whether the account is enabled
   * @param defaultAccount whether this account is the unique default sender
   * @param dailyLimit max outbound messages per UTC day (0 means unlimited)
   * @param extraProperties additional JavaMail properties
   * @param lastTestStatus last connectivity test status
   * @param lastTestMessage last connectivity test diagnostic message
   * @param lastTestedAt timestamp of last connectivity test
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param createdBy creator user id
   * @param updatedBy last updater user id
   * @param version optimistic locking version
   */
  public record MailAccountView(
      String id,
      String code,
      String name,
      String description,
      String protocol,
      String host,
      int port,
      String username,
      boolean hasPassword,
      String fromAddress,
      String fromName,
      String replyTo,
      MailSecurityMode securityMode,
      boolean authEnabled,
      int connectionTimeoutMs,
      int readTimeoutMs,
      int writeTimeoutMs,
      boolean enabled,
      boolean defaultAccount,
      int dailyLimit,
      Map<String, String> extraProperties,
      String lastTestStatus,
      String lastTestMessage,
      Instant lastTestedAt,
      Instant createdAt,
      Instant updatedAt,
      String createdBy,
      String updatedBy,
      Long version) {

    /** Normalizes extra properties to an immutable map. */
    public MailAccountView {
      extraProperties = immutableNullableValueMap(extraProperties);
    }
  }

  /**
   * Safe sender-account option exposed to authorized SYSTEM, PLATFORM, and TENANT users without
   * leaking host, port, username, or secret credentials.
   *
   * @param id account identifier
   * @param code unique account code
   * @param name display name
   * @param fromAddress sender email address
   * @param fromName sender display name
   * @param defaultAccount whether this account is the default sender
   * @param enabled whether this account is enabled
   */
  public record MailAccountOption(
      String id,
      String code,
      String name,
      String fromAddress,
      String fromName,
      boolean defaultAccount,
      boolean enabled) {}

  /**
   * Command payload for creating or updating an SMTP mail account.
   *
   * @param code unique account code
   * @param name display name
   * @param description optional description
   * @param protocol transport protocol (defaults to SMTP)
   * @param host SMTP server host
   * @param port SMTP server port
   * @param username SMTP username
   * @param password plaintext password to encrypt (blank keeps existing on update)
   * @param clearPassword when true clears any stored password on update
   * @param fromAddress sender email address
   * @param fromName optional sender display name
   * @param replyTo optional default reply-to address
   * @param securityMode transport encryption mode
   * @param authEnabled whether SMTP auth is enabled
   * @param connectionTimeoutMs connect timeout ms
   * @param readTimeoutMs read timeout ms
   * @param writeTimeoutMs write timeout ms
   * @param enabled whether the account is enabled
   * @param defaultAccount whether to mark this account as the unique default
   * @param dailyLimit daily message limit (0 means unlimited)
   * @param extraProperties optional additional JavaMail properties
   */
  public record MailAccountUpsertRequest(
      String code,
      String name,
      String description,
      String protocol,
      String host,
      Integer port,
      String username,
      String password,
      Boolean clearPassword,
      String fromAddress,
      String fromName,
      String replyTo,
      MailSecurityMode securityMode,
      Boolean authEnabled,
      Integer connectionTimeoutMs,
      Integer readTimeoutMs,
      Integer writeTimeoutMs,
      Boolean enabled,
      Boolean defaultAccount,
      Integer dailyLimit,
      Map<String, String> extraProperties) {

    /** Normalizes optional extra properties. */
    public MailAccountUpsertRequest {
      extraProperties = immutableNullableValueMap(extraProperties);
    }
  }

  /**
   * Request to test SMTP connectivity or send a test email using a configured account.
   *
   * @param testRecipient recipient email address required when {@code sendTestMail} is true
   * @param sendTestMail whether to send a test message in addition to verifying SMTP connectivity
   */
  public record MailAccountTestRequest(String testRecipient, Boolean sendTestMail) {}

  /**
   * Result of an SMTP connectivity or test-mail verification check.
   *
   * @param success whether the test succeeded
   * @param message diagnostic summary message
   * @param messageId persisted message id when a test email was sent
   * @param testedAt timestamp of the test execution
   */
  public record MailAccountTestResult(
      boolean success, String message, String messageId, Instant testedAt) {}

  /**
   * Variable specification declared by a reusable mail template.
   *
   * @param name variable key referenced in {@code {{name}}} placeholders
   * @param label human-readable label
   * @param required whether a value is required when rendering
   * @param defaultValue optional fallback value
   * @param exampleValue optional example value for previews
   */
  public record MailTemplateVariableSpec(
      String name, String label, boolean required, String defaultValue, String exampleValue) {}

  /**
   * View of a mail template including scope ownership and caller editability hints.
   *
   * @param id template id
   * @param scopeType owning scope type
   * @param tenantId owning tenant id (null for SYSTEM and PLATFORM)
   * @param code logical template code
   * @param name display name
   * @param category template category (e.g. AUTH, SECURITY, NOTIFICATION, CUSTOM)
   * @param description optional description
   * @param subjectTemplate subject template text
   * @param htmlBodyTemplate HTML body template
   * @param textBodyTemplate plain-text body template
   * @param contentType body format
   * @param preferredAccountCode optional preferred sender account code
   * @param variables declared variable specifications
   * @param builtIn whether this is a platform built-in template
   * @param enabled whether this template is enabled
   * @param editable whether the active actor may modify this template
   * @param deletable whether the active actor may delete this template
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param createdBy creator user id
   * @param updatedBy last updater user id
   * @param version optimistic locking version
   */
  public record MailTemplateView(
      String id,
      MailScopeType scopeType,
      String tenantId,
      String code,
      String name,
      String category,
      String description,
      String subjectTemplate,
      String htmlBodyTemplate,
      String textBodyTemplate,
      MailContentType contentType,
      String preferredAccountCode,
      List<MailTemplateVariableSpec> variables,
      boolean builtIn,
      boolean enabled,
      boolean editable,
      boolean deletable,
      Instant createdAt,
      Instant updatedAt,
      String createdBy,
      String updatedBy,
      Long version) {

    /** Normalizes variable list to an immutable copy. */
    public MailTemplateView {
      variables = immutableList(variables);
    }
  }

  /**
   * Command payload for creating or updating a mail template.
   *
   * @param code logical template code
   * @param name display name
   * @param category category label (defaults to CUSTOM)
   * @param description optional description
   * @param subjectTemplate subject template
   * @param htmlBodyTemplate HTML body template
   * @param textBodyTemplate plain-text body template
   * @param contentType content type (defaults to HTML)
   * @param preferredAccountCode optional preferred sender account code
   * @param variables variable specifications
   * @param enabled whether enabled (defaults to true)
   */
  public record MailTemplateUpsertRequest(
      String code,
      String name,
      String category,
      String description,
      String subjectTemplate,
      String htmlBodyTemplate,
      String textBodyTemplate,
      MailContentType contentType,
      String preferredAccountCode,
      List<MailTemplateVariableSpec> variables,
      Boolean enabled) {

    /** Normalizes variable list to an immutable copy. */
    public MailTemplateUpsertRequest {
      variables = immutableList(variables);
    }
  }

  /**
   * Request to render a live preview of an existing or unsaved mail template.
   *
   * @param templateId optional existing template id
   * @param templateCode optional existing template code
   * @param subjectTemplate optional inline subject template override
   * @param htmlBodyTemplate optional inline HTML body template override
   * @param textBodyTemplate optional inline text body template override
   * @param contentType optional content type override
   * @param accountCode optional explicit account code to resolve sender metadata
   * @param variables variable values for placeholder interpolation
   */
  public record MailTemplatePreviewRequest(
      String templateId,
      String templateCode,
      String subjectTemplate,
      String htmlBodyTemplate,
      String textBodyTemplate,
      MailContentType contentType,
      String accountCode,
      Map<String, Object> variables) {

    /** Normalizes variables map. */
    public MailTemplatePreviewRequest {
      variables = immutableNullableValueMap(variables);
    }
  }

  /**
   * Attachment descriptor referencing an object stored in object storage.
   *
   * @param storageObjectId object storage record id
   * @param fileName attachment filename
   * @param contentType MIME content type
   * @param sizeBytes file size in bytes
   */
  public record MailAttachmentSpec(
      String storageObjectId, String fileName, String contentType, Long sizeBytes) {}

  /**
   * Interactive manual email compose and send request.
   *
   * @param accountCode optional explicit account code (defaults to template preferred or default)
   * @param templateCode optional template code
   * @param templateVariables template interpolation values
   * @param to primary recipients (required)
   * @param cc carbon-copy recipients
   * @param bcc blind carbon-copy recipients
   * @param replyTo optional reply-to address override
   * @param subject optional subject (overrides template subject if non-blank)
   * @param htmlBody optional HTML body (overrides template HTML if non-blank)
   * @param textBody optional text body (overrides template text if non-blank)
   * @param contentType optional content type
   * @param attachments optional object-storage attachments
   * @param customHeaders optional safe custom SMTP headers
   * @param priority optional delivery priority
   * @param triggerKey optional caller-defined business trigger tag
   * @param correlationId optional caller-defined correlation identifier
   */
  public record MailSendRequest(
      String accountCode,
      String templateCode,
      Map<String, Object> templateVariables,
      List<String> to,
      List<String> cc,
      List<String> bcc,
      String replyTo,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      List<MailAttachmentSpec> attachments,
      Map<String, String> customHeaders,
      MailPriority priority,
      String triggerKey,
      String correlationId) {

    /** Normalizes collections and maps. */
    public MailSendRequest {
      templateVariables = immutableNullableValueMap(templateVariables);
      to = immutableList(to);
      cc = immutableList(cc);
      bcc = immutableList(bcc);
      attachments = immutableList(attachments);
      customHeaders = immutableNullableValueMap(customHeaders);
    }
  }

  /**
   * Request to preview a composed email before manual sending.
   *
   * @param accountCode optional explicit account code
   * @param templateCode optional template code
   * @param templateVariables template interpolation values
   * @param subject optional subject override
   * @param htmlBody optional HTML body override
   * @param textBody optional text body override
   * @param contentType optional content type
   */
  public record MailPreviewRequest(
      String accountCode,
      String templateCode,
      Map<String, Object> templateVariables,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType) {

    /** Normalizes template variables map. */
    public MailPreviewRequest {
      templateVariables = immutableNullableValueMap(templateVariables);
    }
  }

  /**
   * Rendered email preview response including resolved sender metadata and warnings.
   *
   * @param subject rendered subject
   * @param htmlBody rendered and sanitized HTML body
   * @param textBody rendered plain-text body
   * @param contentType effective content type
   * @param resolvedAccountCode resolved sender account code
   * @param resolvedAccountName resolved sender account display name
   * @param resolvedFromAddress resolved sender email address
   * @param resolvedFromName resolved sender display name
   * @param unresolvedVariables placeholder keys that had no supplied or default value
   * @param warnings non-fatal preview warnings
   */
  public record MailPreviewResponse(
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      String resolvedAccountCode,
      String resolvedAccountName,
      String resolvedFromAddress,
      String resolvedFromName,
      List<String> unresolvedVariables,
      List<String> warnings) {

    /** Normalizes lists to immutable copies. */
    public MailPreviewResponse {
      unresolvedVariables = immutableList(unresolvedVariables);
      warnings = immutableList(warnings);
    }
  }

  /**
   * Detailed view of a persisted mail message record.
   *
   * @param id message identifier
   * @param scopeType owning scope type
   * @param tenantId owning tenant id (null for SYSTEM/PLATFORM)
   * @param accountId sender account id
   * @param accountCode sender account code
   * @param accountName sender account display name
   * @param sendSource SYSTEM or MANUAL dispatch origin
   * @param triggerKey business trigger identifier
   * @param templateCode template code used if any
   * @param fromAddress resolved sender email address
   * @param fromName resolved sender display name
   * @param to primary recipients
   * @param cc carbon-copy recipients
   * @param bcc blind carbon-copy recipients
   * @param replyTo reply-to address
   * @param subject rendered subject
   * @param htmlBody rendered HTML body
   * @param textBody rendered plain-text body
   * @param contentType content type
   * @param attachments attachment metadata list
   * @param customHeaders custom headers map
   * @param priority message priority
   * @param status delivery status
   * @param retryCount number of resend retries performed
   * @param providerMessageId SMTP provider message id
   * @param errorCode diagnostic error code when failed
   * @param errorMessage diagnostic error message when failed
   * @param sentAt delivery completion timestamp
   * @param operatorId initiating user or system identifier
   * @param operatorName initiating operator display name
   * @param correlationId caller-supplied correlation identifier
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   */
  public record MailMessageView(
      String id,
      MailScopeType scopeType,
      String tenantId,
      String accountId,
      String accountCode,
      String accountName,
      MailSendSource sendSource,
      String triggerKey,
      String templateCode,
      String fromAddress,
      String fromName,
      List<String> to,
      List<String> cc,
      List<String> bcc,
      String replyTo,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      List<MailAttachmentSpec> attachments,
      Map<String, String> customHeaders,
      MailPriority priority,
      MailMessageStatus status,
      int retryCount,
      String providerMessageId,
      String errorCode,
      String errorMessage,
      Instant sentAt,
      String operatorId,
      String operatorName,
      String correlationId,
      Instant createdAt,
      Instant updatedAt) {

    /** Normalizes collections and maps. */
    public MailMessageView {
      to = immutableList(to);
      cc = immutableList(cc);
      bcc = immutableList(bcc);
      attachments = immutableList(attachments);
      customHeaders = immutableNullableValueMap(customHeaders);
    }
  }

  /**
   * Paginated mail message history slice.
   *
   * @param content message records on the current page
   * @param page zero-based page index
   * @param size page size
   * @param totalElements total matching records
   * @param totalPages total pages
   */
  public record MailMessagePageView(
      List<MailMessageView> content, int page, int size, long totalElements, int totalPages) {

    /** Normalizes content list to an immutable copy. */
    public MailMessagePageView {
      content = immutableList(content);
    }
  }

  /**
   * Scope-aware outbound mail delivery statistics and global mail readiness summary.
   *
   * @param totalCount total messages visible in active scope
   * @param sentCount sent messages in active scope
   * @param failedCount failed messages in active scope
   * @param pendingCount pending or sending messages in active scope
   * @param systemCount system-dispatched messages in active scope
   * @param manualCount manually-dispatched messages in active scope
   * @param enabledAccountCount count of enabled SMTP accounts
   * @param defaultAccountCode code of the active default account (null if none)
   * @param mailConfigured whether outbound mail is ready to send
   */
  public record MailStatisticsView(
      long totalCount,
      long sentCount,
      long failedCount,
      long pendingCount,
      long systemCount,
      long manualCount,
      long enabledAccountCount,
      String defaultAccountCode,
      boolean mailConfigured) {}

  /**
   * Availability status returned to remote callers checking outbound mail readiness.
   *
   * @param configured whether the requested or default account is available
   * @param accountCode resolved account code
   * @param accountName resolved account name
   * @param fromAddress resolved sender email address
   * @param reason unavailability reason code when {@code configured} is false
   */
  public record MailAvailabilityView(
      boolean configured,
      String accountCode,
      String accountName,
      String fromAddress,
      String reason) {}

  /**
   * Pure transportable request sent over {@link org.simplepoint.plugin.mail.api.service.MailDispatchContract}
   * by platform/system modules to dispatch automated emails.
   *
   * @param accountCode optional explicit account code
   * @param templateCode optional template code
   * @param templateVariables template interpolation variables
   * @param to primary recipients (required)
   * @param cc carbon-copy recipients
   * @param bcc blind carbon-copy recipients
   * @param replyTo optional reply-to address
   * @param subject optional subject override
   * @param htmlBody optional HTML body override
   * @param textBody optional plain-text body override
   * @param contentType optional content type
   * @param priority optional delivery priority
   * @param triggerKey automated trigger identifier (e.g. {@code auth.email_login_code})
   * @param correlationId optional tracing/correlation id
   * @param tenantId optional tenant id when the system email belongs to a tenant workflow
   */
  public record SystemMailDispatchRequest(
      String accountCode,
      String templateCode,
      Map<String, Object> templateVariables,
      List<String> to,
      List<String> cc,
      List<String> bcc,
      String replyTo,
      String subject,
      String htmlBody,
      String textBody,
      MailContentType contentType,
      MailPriority priority,
      String triggerKey,
      String correlationId,
      String tenantId) {

    /** Normalizes collections and maps. */
    public SystemMailDispatchRequest {
      templateVariables = immutableNullableValueMap(templateVariables);
      to = immutableList(to);
      cc = immutableList(cc);
      bcc = immutableList(bcc);
    }
  }

  /**
   * Result returned after a system mail dispatch attempt.
   *
   * @param messageId persisted message record id
   * @param status delivery status
   * @param accountCode account code used for dispatch
   * @param providerMessageId SMTP provider message id if sent
   * @param errorCode diagnostic error code if failed
   * @param errorMessage diagnostic error message if failed
   * @param sentAt delivery completion timestamp if sent
   */
  public record MailSendResult(
      String messageId,
      MailMessageStatus status,
      String accountCode,
      String providerMessageId,
      String errorCode,
      String errorMessage,
      Instant sentAt) {}
}
