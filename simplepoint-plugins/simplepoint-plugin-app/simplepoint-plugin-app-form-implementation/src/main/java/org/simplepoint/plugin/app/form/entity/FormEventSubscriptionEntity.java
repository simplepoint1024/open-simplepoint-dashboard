package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Changes to the grant or selection advance its authorization revision. */
@Entity
@Table(name = "simpoint_app_form_event_subscriptions")
@Getter
@Setter
public class FormEventSubscriptionEntity {
  @Id @Column(length = 64) private String id;
  @Column(name = "tenant_id", length = 64, nullable = false) private String tenantId;
  @Column(name = "client_id", length = 100, nullable = false) private String clientId;
  @Column(name = "application_id", length = 36, nullable = false) private String applicationId;
  @Column(name = "page_id", length = 36, nullable = false) private String pageId;
  @Column(name = "form_id", length = 36, nullable = false) private String formId;
  @Column(name = "form_version", nullable = false) private int formVersion;
  @Column(name = "revision", nullable = false) private long revision;
  @Column(name = "grant_json", columnDefinition = "text") private String grantJson;
  @Column(name = "selection_json", columnDefinition = "text") private String selectionJson;
  @Column(name = "changed_at", nullable = false) private Instant changedAt;
}
