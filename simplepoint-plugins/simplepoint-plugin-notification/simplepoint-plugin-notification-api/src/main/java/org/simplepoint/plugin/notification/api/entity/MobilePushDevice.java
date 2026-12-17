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
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;

/** Registered native mobile push device belonging to an authenticated user. */
@Data
@Entity
@Table(
    name = "simpoint_notification_mobile_devices",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_simpoint_mobile_device_user_device",
        columnNames = {"user_id", "device_id"}),
    indexes = {
      @Index(
          name = "idx_simpoint_mobile_device_user_active",
          columnList = "user_id, active"),
      @Index(
          name = "idx_simpoint_mobile_device_token",
          columnList = "push_token")
    })
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@TableQuery(
    value = {
      @QueryField("platform"),
      @QueryField("pushChannel"),
      @QueryField("userId"),
      @QueryField("deviceId"),
      @QueryField("appVersion"),
      @QueryField("osVersion"),
      @QueryField("locale"),
      @QueryField("active"),
      @QueryField("lastSeenAt"),
      @QueryField("createdAt")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public class MobilePushDevice extends BaseEntityImpl<String> {

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "device_id", length = 128, nullable = false)
  private String deviceId;

  @Enumerated(EnumType.STRING)
  @Column(name = "platform", length = 16, nullable = false)
  private MobilePlatform platform;

  @Enumerated(EnumType.STRING)
  @Column(name = "push_channel", length = 16, nullable = false)
  private MobilePushChannel pushChannel;

  @Column(name = "push_token", length = 512, nullable = false)
  private String pushToken;

  @Column(name = "app_version", length = 32)
  private String appVersion;

  @Column(name = "os_version", length = 32)
  private String osVersion;

  @Column(name = "locale", length = 32)
  private String locale;

  @Column(name = "active", nullable = false)
  private boolean active;

  @Column(name = "last_seen_at", nullable = false)
  private Instant lastSeenAt;
}
