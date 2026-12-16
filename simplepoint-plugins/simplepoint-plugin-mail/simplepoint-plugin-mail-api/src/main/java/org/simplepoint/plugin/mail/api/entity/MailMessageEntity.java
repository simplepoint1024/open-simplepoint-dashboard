package org.simplepoint.plugin.mail.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Persisted outbound mail dispatch record tracking recipients, rendered payload, source
 * ({@code SYSTEM} vs {@code MANUAL}), delivery outcome, and retry count.
 */
@Entity
@Table(
    name = "simpoint_mail_messages",
    indexes = {
      @Index(
          name = "idx_mail_messages_scope_tenant_created",
          columnList = "scope_type, tenant_id, created_at"),
      @Index(
          name = "idx_mail_messages_source_status_created",
          columnList = "send_source, status, created_at"),
      @Index(
          name = "idx_mail_messages_account_created",
          columnList = "account_code, created_at")
    })
public class MailMessageEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 16, nullable = false)
  private String scopeType;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "account_id", length = 64)
  private String accountId;

  @Column(name = "account_code", length = 64)
  private String accountCode;

  @Column(name = "account_name", length = 120)
  private String accountName;

  @Column(name = "send_source", length = 16, nullable = false)
  private String sendSource;

  @Column(name = "trigger_key", length = 100)
  private String triggerKey;

  @Column(name = "template_code", length = 80)
  private String templateCode;

  @Column(name = "from_address", length = 255)
  private String fromAddress;

  @Column(name = "from_name", length = 120)
  private String fromName;

  @Column(name = "to_recipients_json", columnDefinition = "text", nullable = false)
  private String toRecipientsJson;

  @Column(name = "cc_recipients_json", columnDefinition = "text")
  private String ccRecipientsJson;

  @Column(name = "bcc_recipients_json", columnDefinition = "text")
  private String bccRecipientsJson;

  @Column(name = "reply_to", length = 255)
  private String replyTo;

  @Column(name = "subject", length = 500, nullable = false)
  private String subject;

  @Column(name = "html_body", columnDefinition = "text")
  private String htmlBody;

  @Column(name = "text_body", columnDefinition = "text")
  private String textBody;

  @Column(name = "content_type", length = 16, nullable = false)
  private String contentType;

  @Column(name = "attachments_json", columnDefinition = "text")
  private String attachmentsJson;

  @Column(name = "custom_headers_json", columnDefinition = "text")
  private String customHeadersJson;

  @Column(name = "priority", length = 16, nullable = false)
  private String priority = "NORMAL";

  @Column(name = "status", length = 16, nullable = false)
  private String status;

  @Column(name = "retry_count", nullable = false)
  private int retryCount;

  @Column(name = "provider_message_id", length = 255)
  private String providerMessageId;

  @Column(name = "error_code", length = 64)
  private String errorCode;

  @Column(name = "error_message", columnDefinition = "text")
  private String errorMessage;

  @Column(name = "sent_at")
  private Instant sentAt;

  @Column(name = "operator_id", length = 128)
  private String operatorId;

  @Column(name = "operator_name", length = 128)
  private String operatorName;

  @Column(name = "correlation_id", length = 128)
  private String correlationId;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "version")
  private Long version;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getScopeType() {
    return scopeType;
  }

  public void setScopeType(final String scopeType) {
    this.scopeType = scopeType;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getAccountId() {
    return accountId;
  }

  public void setAccountId(final String accountId) {
    this.accountId = accountId;
  }

  public String getAccountCode() {
    return accountCode;
  }

  public void setAccountCode(final String accountCode) {
    this.accountCode = accountCode;
  }

  public String getAccountName() {
    return accountName;
  }

  public void setAccountName(final String accountName) {
    this.accountName = accountName;
  }

  public String getSendSource() {
    return sendSource;
  }

  public void setSendSource(final String sendSource) {
    this.sendSource = sendSource;
  }

  public String getTriggerKey() {
    return triggerKey;
  }

  public void setTriggerKey(final String triggerKey) {
    this.triggerKey = triggerKey;
  }

  public String getTemplateCode() {
    return templateCode;
  }

  public void setTemplateCode(final String templateCode) {
    this.templateCode = templateCode;
  }

  public String getFromAddress() {
    return fromAddress;
  }

  public void setFromAddress(final String fromAddress) {
    this.fromAddress = fromAddress;
  }

  public String getFromName() {
    return fromName;
  }

  public void setFromName(final String fromName) {
    this.fromName = fromName;
  }

  public String getToRecipientsJson() {
    return toRecipientsJson;
  }

  public void setToRecipientsJson(final String toRecipientsJson) {
    this.toRecipientsJson = toRecipientsJson;
  }

  public String getCcRecipientsJson() {
    return ccRecipientsJson;
  }

  public void setCcRecipientsJson(final String ccRecipientsJson) {
    this.ccRecipientsJson = ccRecipientsJson;
  }

  public String getBccRecipientsJson() {
    return bccRecipientsJson;
  }

  public void setBccRecipientsJson(final String bccRecipientsJson) {
    this.bccRecipientsJson = bccRecipientsJson;
  }

  public String getReplyTo() {
    return replyTo;
  }

  public void setReplyTo(final String replyTo) {
    this.replyTo = replyTo;
  }

  public String getSubject() {
    return subject;
  }

  public void setSubject(final String subject) {
    this.subject = subject;
  }

  public String getHtmlBody() {
    return htmlBody;
  }

  public void setHtmlBody(final String htmlBody) {
    this.htmlBody = htmlBody;
  }

  public String getTextBody() {
    return textBody;
  }

  public void setTextBody(final String textBody) {
    this.textBody = textBody;
  }

  public String getContentType() {
    return contentType;
  }

  public void setContentType(final String contentType) {
    this.contentType = contentType;
  }

  public String getAttachmentsJson() {
    return attachmentsJson;
  }

  public void setAttachmentsJson(final String attachmentsJson) {
    this.attachmentsJson = attachmentsJson;
  }

  public String getCustomHeadersJson() {
    return customHeadersJson;
  }

  public void setCustomHeadersJson(final String customHeadersJson) {
    this.customHeadersJson = customHeadersJson;
  }

  public String getPriority() {
    return priority;
  }

  public void setPriority(final String priority) {
    this.priority = priority;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(final String status) {
    this.status = status;
  }

  public int getRetryCount() {
    return retryCount;
  }

  public void setRetryCount(final int retryCount) {
    this.retryCount = retryCount;
  }

  public String getProviderMessageId() {
    return providerMessageId;
  }

  public void setProviderMessageId(final String providerMessageId) {
    this.providerMessageId = providerMessageId;
  }

  public String getErrorCode() {
    return errorCode;
  }

  public void setErrorCode(final String errorCode) {
    this.errorCode = errorCode;
  }

  public String getErrorMessage() {
    return errorMessage;
  }

  public void setErrorMessage(final String errorMessage) {
    this.errorMessage = errorMessage;
  }

  public Instant getSentAt() {
    return sentAt;
  }

  public void setSentAt(final Instant sentAt) {
    this.sentAt = sentAt;
  }

  public String getOperatorId() {
    return operatorId;
  }

  public void setOperatorId(final String operatorId) {
    this.operatorId = operatorId;
  }

  public String getOperatorName() {
    return operatorName;
  }

  public void setOperatorName(final String operatorName) {
    this.operatorName = operatorName;
  }

  public String getCorrelationId() {
    return correlationId;
  }

  public void setCorrelationId(final String correlationId) {
    this.correlationId = correlationId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(final Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
