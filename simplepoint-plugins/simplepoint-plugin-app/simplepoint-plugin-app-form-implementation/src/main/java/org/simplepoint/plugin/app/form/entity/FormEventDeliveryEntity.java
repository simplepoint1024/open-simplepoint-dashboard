package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Reference and immutable wire fingerprint for a single authorized external delivery. */
@Entity
@Table(name = "simpoint_app_form_event_deliveries")
@Getter
@Setter
public class FormEventDeliveryEntity {
  @Id @Column(length = 64) private String id;
  @Column(name = "tenant_id", length = 64, nullable = false) private String tenantId;
  @Column(name = "subscription_id", length = 64, nullable = false) private String subscriptionId;
  @Column(name = "subscription_revision", nullable = false) private long subscriptionRevision;
  @Column(name = "submission_id", length = 64, nullable = false) private String submissionId;
  @Column(name = "fact", length = 16, nullable = false) private String fact;
  @Column(name = "audience", length = 96, nullable = false) private String audience;
  @Column(name = "state", length = 16, nullable = false) private String state;
  @Column(name = "wire_mode", length = 16) private String wireMode;
  @Column(name = "wire_fingerprint", length = 64) private String wireFingerprint;
  @Column(name = "confirmed_at") private Instant confirmedAt;
}
