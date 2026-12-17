package org.simplepoint.plugin.notification.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.simplepoint.core.base.entity.impl.BaseEntityImpl;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;

/**
 * Durable outbox record for sanitized mobile push wakeups.
 *
 * <p>Stores only sanitized titles and validated in-app route paths, never field-scoped sensitive
 * business record payloads.
 */
@Data
@Entity
@Table(
    name = "simpoint_notification_mobile_push_outbox",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_simpoint_mobile_push_outbox_dedupe",
        columnNames = {"dedupe_key"}),
    indexes = @Index(
        name = "idx_simpoint_mobile_push_outbox_due",
        columnList = "status, next_attempt_at"))
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@TableQuery(
    value = {
      @QueryField("status"),
      @QueryField("priority"),
      @QueryField("source"),
      @QueryField("userId"),
      @QueryField("tenantId"),
      @QueryField("sanitizedTitle"),
      @QueryField("routePath"),
      @QueryField("attempts"),
      @QueryField("nextAttemptAt"),
      @QueryField("sentAt"),
      @QueryField("createdAt")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public class MobilePushOutbox extends BaseEntityImpl<String> {

  @Column(name = "dedupe_key", length = 128, nullable = false)
  private String dedupeKey;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "source", length = 64, nullable = false)
  private String source;

  @Enumerated(EnumType.STRING)
  @Column(name = "priority", length = 16, nullable = false)
  private NotificationPriority priority;

  @Column(name = "sanitized_title", length = 120, nullable = false)
  private String sanitizedTitle;

  @Column(name = "route_path", length = 512)
  private String routePath;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 16, nullable = false)
  private MobilePushOutboxStatus status;

  @Column(name = "attempts", nullable = false)
  private int attempts;

  @Column(name = "next_attempt_at", nullable = false)
  private Instant nextAttemptAt;

  @Column(name = "last_error", length = 500)
  private String lastError;

  @Column(name = "sent_at")
  private Instant sentAt;
}
