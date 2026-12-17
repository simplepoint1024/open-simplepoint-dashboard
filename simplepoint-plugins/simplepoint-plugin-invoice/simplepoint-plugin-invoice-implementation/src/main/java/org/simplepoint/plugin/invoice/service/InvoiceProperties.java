package org.simplepoint.plugin.invoice.service;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties governing invoice credential encryption, bounded document parsing,
 * storage integration, and optional outbound webhook allowlists.
 */
@Component
@ConfigurationProperties(prefix = "simplepoint.invoice")
public class InvoiceProperties {

  /** Default maximum uploaded file size (10 MiB). */
  public static final long DEFAULT_MAX_UPLOAD_BYTES = 10L * 1024L * 1024L;

  /** Default maximum XML payload size (5 MiB). */
  public static final long DEFAULT_MAX_XML_BYTES = 5L * 1024L * 1024L;

  /** Default maximum entries inside one OFD ZIP container. */
  public static final int DEFAULT_MAX_OFD_ENTRIES = 200;

  /** Default maximum pages parsed from one PDF document. */
  public static final int DEFAULT_MAX_PDF_PAGES = 10;

  private String credentialEncryptionKey = "";
  private boolean allowDevFallbackKey = true;
  private long maxUploadBytes = DEFAULT_MAX_UPLOAD_BYTES;
  private long maxXmlBytes = DEFAULT_MAX_XML_BYTES;
  private int maxOfdEntries = DEFAULT_MAX_OFD_ENTRIES;
  private int maxPdfPages = DEFAULT_MAX_PDF_PAGES;
  private String sourceServiceName = "simplepoint-invoice";
  private List<String> allowedWebhookHosts = new ArrayList<>();
  private boolean aiVisionFallbackEnabled = true;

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

  public long getMaxUploadBytes() {
    return maxUploadBytes;
  }

  public void setMaxUploadBytes(final long maxUploadBytes) {
    this.maxUploadBytes = maxUploadBytes > 0 ? maxUploadBytes : DEFAULT_MAX_UPLOAD_BYTES;
  }

  public long getMaxXmlBytes() {
    return maxXmlBytes;
  }

  public void setMaxXmlBytes(final long maxXmlBytes) {
    this.maxXmlBytes = maxXmlBytes > 0 ? maxXmlBytes : DEFAULT_MAX_XML_BYTES;
  }

  public int getMaxOfdEntries() {
    return maxOfdEntries;
  }

  public void setMaxOfdEntries(final int maxOfdEntries) {
    this.maxOfdEntries = maxOfdEntries > 0 ? maxOfdEntries : DEFAULT_MAX_OFD_ENTRIES;
  }

  public int getMaxPdfPages() {
    return maxPdfPages;
  }

  public void setMaxPdfPages(final int maxPdfPages) {
    this.maxPdfPages = maxPdfPages > 0 ? maxPdfPages : DEFAULT_MAX_PDF_PAGES;
  }

  public String getSourceServiceName() {
    return sourceServiceName;
  }

  public void setSourceServiceName(final String sourceServiceName) {
    this.sourceServiceName =
        sourceServiceName == null || sourceServiceName.isBlank()
            ? "simplepoint-invoice"
            : sourceServiceName.trim();
  }

  public List<String> getAllowedWebhookHosts() {
    return List.copyOf(allowedWebhookHosts);
  }

  public void setAllowedWebhookHosts(final List<String> allowedWebhookHosts) {
    this.allowedWebhookHosts =
        allowedWebhookHosts == null ? new ArrayList<>() : new ArrayList<>(allowedWebhookHosts);
  }

  public boolean isAiVisionFallbackEnabled() {
    return aiVisionFallbackEnabled;
  }

  public void setAiVisionFallbackEnabled(final boolean aiVisionFallbackEnabled) {
    this.aiVisionFallbackEnabled = aiVisionFallbackEnabled;
  }
}
