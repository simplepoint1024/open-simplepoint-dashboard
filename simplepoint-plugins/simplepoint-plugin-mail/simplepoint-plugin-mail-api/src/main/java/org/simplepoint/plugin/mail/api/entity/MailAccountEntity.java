package org.simplepoint.plugin.mail.api.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Outbound SMTP mail account configuration managed by system administrators.
 *
 * <p>Stores encrypted SMTP credentials, connection parameters, daily quota limits, and the unique
 * default account flag.
 */
@Entity
@Table(
    name = "simpoint_mail_accounts",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_mail_accounts_code", columnNames = {"code"})
    },
    indexes = {
      @Index(
          name = "idx_mail_accounts_enabled_default",
          columnList = "enabled, default_account, deleted_at")
    })
public class MailAccountEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "description", length = 500)
  private String description;

  @Column(name = "protocol", length = 16, nullable = false)
  private String protocol = "SMTP";

  @Column(name = "host", length = 255, nullable = false)
  private String host;

  @Column(name = "port", nullable = false)
  private int port = 587;

  @Column(name = "username", length = 255)
  private String username;

  @JsonIgnore
  @Column(name = "encrypted_password", length = 1024)
  private String encryptedPassword;

  @Column(name = "from_address", length = 255, nullable = false)
  private String fromAddress;

  @Column(name = "from_name", length = 120)
  private String fromName;

  @Column(name = "reply_to", length = 255)
  private String replyTo;

  @Column(name = "security_mode", length = 16, nullable = false)
  private String securityMode = "STARTTLS";

  @Column(name = "auth_enabled", nullable = false)
  private boolean authEnabled = true;

  @Column(name = "connection_timeout_ms", nullable = false)
  private int connectionTimeoutMs = 10000;

  @Column(name = "read_timeout_ms", nullable = false)
  private int readTimeoutMs = 15000;

  @Column(name = "write_timeout_ms", nullable = false)
  private int writeTimeoutMs = 15000;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "default_account", nullable = false)
  private boolean defaultAccount;

  @Column(name = "daily_limit", nullable = false)
  private int dailyLimit;

  @Column(name = "extra_properties_json", columnDefinition = "text")
  private String extraPropertiesJson;

  @Column(name = "last_test_status", length = 16)
  private String lastTestStatus;

  @Column(name = "last_test_message", length = 500)
  private String lastTestMessage;

  @Column(name = "last_tested_at")
  private Instant lastTestedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Version
  @Column(name = "version")
  private Long version;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getCode() {
    return code;
  }

  public void setCode(final String code) {
    this.code = code;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(final String description) {
    this.description = description;
  }

  public String getProtocol() {
    return protocol;
  }

  public void setProtocol(final String protocol) {
    this.protocol = protocol;
  }

  public String getHost() {
    return host;
  }

  public void setHost(final String host) {
    this.host = host;
  }

  public int getPort() {
    return port;
  }

  public void setPort(final int port) {
    this.port = port;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(final String username) {
    this.username = username;
  }

  public String getEncryptedPassword() {
    return encryptedPassword;
  }

  public void setEncryptedPassword(final String encryptedPassword) {
    this.encryptedPassword = encryptedPassword;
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

  public String getReplyTo() {
    return replyTo;
  }

  public void setReplyTo(final String replyTo) {
    this.replyTo = replyTo;
  }

  public String getSecurityMode() {
    return securityMode;
  }

  public void setSecurityMode(final String securityMode) {
    this.securityMode = securityMode;
  }

  public boolean isAuthEnabled() {
    return authEnabled;
  }

  public void setAuthEnabled(final boolean authEnabled) {
    this.authEnabled = authEnabled;
  }

  public int getConnectionTimeoutMs() {
    return connectionTimeoutMs;
  }

  public void setConnectionTimeoutMs(final int connectionTimeoutMs) {
    this.connectionTimeoutMs = connectionTimeoutMs;
  }

  public int getReadTimeoutMs() {
    return readTimeoutMs;
  }

  public void setReadTimeoutMs(final int readTimeoutMs) {
    this.readTimeoutMs = readTimeoutMs;
  }

  public int getWriteTimeoutMs() {
    return writeTimeoutMs;
  }

  public void setWriteTimeoutMs(final int writeTimeoutMs) {
    this.writeTimeoutMs = writeTimeoutMs;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
  }

  public boolean isDefaultAccount() {
    return defaultAccount;
  }

  public void setDefaultAccount(final boolean defaultAccount) {
    this.defaultAccount = defaultAccount;
  }

  public int getDailyLimit() {
    return dailyLimit;
  }

  public void setDailyLimit(final int dailyLimit) {
    this.dailyLimit = dailyLimit;
  }

  public String getExtraPropertiesJson() {
    return extraPropertiesJson;
  }

  public void setExtraPropertiesJson(final String extraPropertiesJson) {
    this.extraPropertiesJson = extraPropertiesJson;
  }

  public String getLastTestStatus() {
    return lastTestStatus;
  }

  public void setLastTestStatus(final String lastTestStatus) {
    this.lastTestStatus = lastTestStatus;
  }

  public String getLastTestMessage() {
    return lastTestMessage;
  }

  public void setLastTestMessage(final String lastTestMessage) {
    this.lastTestMessage = lastTestMessage;
  }

  public Instant getLastTestedAt() {
    return lastTestedAt;
  }

  public void setLastTestedAt(final Instant lastTestedAt) {
    this.lastTestedAt = lastTestedAt;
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

  public Instant getDeletedAt() {
    return deletedAt;
  }

  public void setDeletedAt(final Instant deletedAt) {
    this.deletedAt = deletedAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(final String updatedBy) {
    this.updatedBy = updatedBy;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
