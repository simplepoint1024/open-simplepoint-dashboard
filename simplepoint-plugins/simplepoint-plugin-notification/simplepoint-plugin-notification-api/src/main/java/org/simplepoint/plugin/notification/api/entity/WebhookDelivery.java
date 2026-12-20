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
import org.simplepoint.plugin.notification.api.model.WebhookDeliveryStatus;

/** Durable delivery log and dead-letter record for an outbound webhook dispatch. */
@Data
@Entity
@Table(
    name = "simpoint_notification_webhook_deliveries",
    indexes = {
      @Index(name = "idx_simpoint_webhook_delivery_webhook", columnList = "webhook_id, created_at"),
      @Index(
          name = "idx_simpoint_webhook_delivery_tenant_status",
          columnList = "tenant_id, status, created_at"),
      @Index(name = "idx_simpoint_webhook_delivery_event", columnList = "event_type, created_at")
    })
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@TableQuery(
    value = {
      @QueryField("webhookId"),
      @QueryField("tenantId"),
      @QueryField("eventType"),
      @QueryField("eventId"),
      @QueryField("targetUrl"),
      @QueryField("httpStatus"),
      @QueryField("attemptCount"),
      @QueryField("status"),
      @QueryField("durationMillis"),
      @QueryField("deliveredAt"),
      @QueryField("createdAt")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public class WebhookDelivery extends BaseEntityImpl<String> {

  @Column(name = "webhook_id", length = 255, nullable = false)
  private String webhookId;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "event_type", length = 64, nullable = false)
  private String eventType;

  @Column(name = "event_id", length = 128, nullable = false)
  private String eventId;

  @Column(name = "target_url", length = 1024, nullable = false)
  private String targetUrl;

  @Column(name = "request_payload_json", columnDefinition = "text", nullable = false)
  private String requestPayloadJson;

  @Column(name = "signature_header", length = 160)
  private String signatureHeader;

  @Column(name = "http_status")
  private Integer httpStatus;

  @Column(name = "response_excerpt", length = 1000)
  private String responseExcerpt;

  @Column(name = "attempt_count", nullable = false)
  private int attemptCount;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 16, nullable = false)
  private WebhookDeliveryStatus status;

  @Column(name = "error_message", length = 1000)
  private String errorMessage;

  @Column(name = "duration_millis")
  private Long durationMillis;

  @Column(name = "delivered_at")
  private Instant deliveredAt;
}
