package org.simplepoint.plugin.mail.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Configuration properties for outbound mail security, rendering defaults, and attachment bounds. */
@Component
@ConfigurationProperties(prefix = "simplepoint.mail")
public class MailProperties {

  /** Default maximum total size across all attachments on one email (20 MiB). */
  public static final long DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES = 20L * 1024L * 1024L;

  private String credentialEncryptionKey = "";

  private boolean allowDevFallbackKey = true;

  private String defaultAppName = "SimplePoint";

  private long maxTotalAttachmentBytes = DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES;

  private String attachmentSourceServiceName = "simplepoint-mail";

  public String getCredentialEncryptionKey() {
    return credentialEncryptionKey;
  }

  public void setCredentialEncryptionKey(final String credentialEncryptionKey) {
    this.credentialEncryptionKey =
        credentialEncryptionKey == null ? "" : credentialEncryptionKey.trim();
  }

  public boolean isAllowDevFallbackKey() {
    return allowDevFallbackKey;
  }

  public void setAllowDevFallbackKey(final boolean allowDevFallbackKey) {
    this.allowDevFallbackKey = allowDevFallbackKey;
  }

  public String getDefaultAppName() {
    return defaultAppName;
  }

  public void setDefaultAppName(final String defaultAppName) {
    this.defaultAppName =
        defaultAppName == null || defaultAppName.isBlank()
            ? "SimplePoint"
            : defaultAppName.trim();
  }

  public long getMaxTotalAttachmentBytes() {
    return maxTotalAttachmentBytes;
  }

  public void setMaxTotalAttachmentBytes(final long maxTotalAttachmentBytes) {
    this.maxTotalAttachmentBytes =
        maxTotalAttachmentBytes > 0 ? maxTotalAttachmentBytes : DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES;
  }

  public String getAttachmentSourceServiceName() {
    return attachmentSourceServiceName;
  }

  public void setAttachmentSourceServiceName(final String attachmentSourceServiceName) {
    this.attachmentSourceServiceName =
        attachmentSourceServiceName == null || attachmentSourceServiceName.isBlank()
            ? "simplepoint-mail"
            : attachmentSourceServiceName.trim();
  }
}
