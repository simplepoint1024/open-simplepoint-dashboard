package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Arrays;

/**
 * Tenant-scoped deduplicated binary archive of uploaded original invoice documents (XML, OFD, PDF,
 * or image scans) stored separately from {@link InvoiceEntity} so list/table queries never hydrate
 * binary payloads.
 */
@Entity
@Table(
    name = "simpoint_inv_files",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_inv_file_tenant_sha256",
          columnNames = {"tenant_id", "file_sha256"})
    })
public class InvoiceFileEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "file_sha256", length = 64, nullable = false)
  private String fileSha256;

  @Column(name = "file_name", length = 255)
  private String fileName;

  @Column(name = "content_type", length = 128, nullable = false)
  private String contentType;

  @Column(name = "file_size", nullable = false)
  private long fileSize;

  @Column(name = "content_bytes", nullable = false)
  private byte[] contentBytes;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getFileSha256() {
    return fileSha256;
  }

  public void setFileSha256(final String fileSha256) {
    this.fileSha256 = fileSha256;
  }

  public String getFileName() {
    return fileName;
  }

  public void setFileName(final String fileName) {
    this.fileName = fileName;
  }

  public String getContentType() {
    return contentType;
  }

  public void setContentType(final String contentType) {
    this.contentType = contentType;
  }

  public long getFileSize() {
    return fileSize;
  }

  public void setFileSize(final long fileSize) {
    this.fileSize = fileSize;
  }

  public byte[] getContentBytes() {
    return contentBytes == null ? new byte[0] : Arrays.copyOf(contentBytes, contentBytes.length);
  }

  public void setContentBytes(final byte[] contentBytes) {
    this.contentBytes =
        contentBytes == null ? new byte[0] : Arrays.copyOf(contentBytes, contentBytes.length);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }
}
