package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Accepted service command and its durable receipt, independent of broker delivery identity. */
@Entity
@Table(name = "simpoint_app_external_form_inputs",
    indexes = @Index(name = "idx_app_external_inputs_due", columnList = "next_attempt_at,id"))
@Getter
@Setter
public class FormExternalInvocation {
  @Id
  @Column(length = 64)
  private String id;
  @Column(name = "tenant_id", length = 64, nullable = false, updatable = false)
  private String tenantId;
  @Column(length = 64, nullable = false, updatable = false)
  private String producer;
  @Column(name = "client_id", length = 100, nullable = false, updatable = false)
  private String clientId;
  @Column(name = "request_id", length = 96, nullable = false, updatable = false)
  private String requestId;
  @Column(name = "grant_id", length = 64, nullable = false, updatable = false)
  private String grantId;
  @Column(name = "grant_revision", nullable = false, updatable = false)
  private long grantRevision;
  @Column(name = "page_id", length = 36, nullable = false, updatable = false)
  private String pageId;
  @Column(length = 64, nullable = false, updatable = false)
  private String fingerprint;
  @Column(name = "command_json", columnDefinition = "text")
  private String commandJson;
  @Column(length = 16, nullable = false)
  private String state;
  @Column(nullable = false)
  private int attempts;
  @Column(name = "write_started", nullable = false)
  private boolean writeStarted;
  @Column(name = "next_attempt_at")
  private Instant nextAttemptAt;
  @Column(name = "execution_token", length = 36)
  private String executionToken;
  @Column(name = "received_at", nullable = false, updatable = false)
  private Instant receivedAt;
  @Column(name = "receipt_reference", length = 64)
  private String receiptReference;
  @Column(name = "error_code", length = 80)
  private String errorCode;
}
