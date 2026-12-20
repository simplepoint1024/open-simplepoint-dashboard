package org.simplepoint.plugin.notification.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.simplepoint.core.base.entity.impl.BaseEntityImpl;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.notification.api.model.WebhookScopeType;

/** Platform- or tenant-scoped outbound webhook subscription definition. */
@Data
@Entity
@Table(
    name = "simpoint_notification_webhooks",
    indexes = {
      @Index(
          name = "idx_simpoint_webhook_scope_tenant",
          columnList = "scope_type, tenant_id, deleted_at, created_at"),
      @Index(
          name = "idx_simpoint_webhook_enabled_tenant",
          columnList = "tenant_id, enabled, deleted_at"),
      @Index(
          name = "idx_simpoint_webhook_code",
          columnList = "scope_type, tenant_id, code, deleted_at")
    })
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@TableQuery(
    value = {
      @QueryField("scopeType"),
      @QueryField("tenantId"),
      @QueryField("code"),
      @QueryField("name"),
      @QueryField("targetUrl"),
      @QueryField("timeoutMillis"),
      @QueryField("maxRetries"),
      @QueryField("enabled"),
      @QueryField("lastStatus"),
      @QueryField("lastDeliveredAt"),
      @QueryField("createdAt"),
      @QueryField("updatedAt")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public class WebhookSubscription extends BaseEntityImpl<String> {

  @Enumerated(EnumType.STRING)
  @Column(name = "scope_type", length = 16, nullable = false)
  private WebhookScopeType scopeType;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "target_url", length = 1024, nullable = false)
  private String targetUrl;

  @Column(name = "encrypted_signing_secret", columnDefinition = "text")
  private String encryptedSigningSecret;

  @Column(name = "event_types_json", columnDefinition = "text", nullable = false)
  private String eventTypesJson;

  @Column(name = "custom_headers_json", columnDefinition = "text")
  private String customHeadersJson;

  @Column(name = "timeout_millis", nullable = false)
  private int timeoutMillis;

  @Column(name = "max_retries", nullable = false)
  private int maxRetries;

  @Column(name = "enabled", nullable = false)
  private boolean enabled;

  @Column(name = "last_status", length = 24)
  private String lastStatus;

  @Column(name = "last_delivered_at")
  private Instant lastDeliveredAt;
}
