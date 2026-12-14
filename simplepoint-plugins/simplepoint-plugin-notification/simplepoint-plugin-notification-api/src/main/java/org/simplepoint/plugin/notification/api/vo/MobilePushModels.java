package org.simplepoint.plugin.notification.api.vo;

import java.time.Instant;
import java.util.List;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;

/** DTOs for authenticated mobile push device registration and inspection. */
public final class MobilePushModels {

  private MobilePushModels() {}

  /** Idempotent registration/refresh request sent by a native mobile client. */
  public record RegisterDeviceRequest(
      String deviceId,
      MobilePlatform platform,
      MobilePushChannel pushChannel,
      String pushToken,
      String appVersion,
      String osVersion,
      String locale
  ) {}

  /** Masked device summary returned to the authenticated owner (never echoes raw push tokens). */
  public record MobileDeviceView(
      String id,
      String deviceId,
      MobilePlatform platform,
      MobilePushChannel pushChannel,
      String tokenPreview,
      String appVersion,
      String osVersion,
      String locale,
      boolean active,
      Instant lastSeenAt
  ) {}

  /** Admin view of registered mobile devices with masked push tokens. */
  public record AdminMobileDeviceView(
      String id,
      String userId,
      String deviceId,
      MobilePlatform platform,
      MobilePushChannel pushChannel,
      String tokenPreview,
      String appVersion,
      String osVersion,
      String locale,
      boolean active,
      Instant lastSeenAt
  ) {}

  /** Admin view of transactional mobile push outbox delivery entries. */
  public record MobilePushOutboxView(
      String id,
      String userId,
      String tenantId,
      String source,
      NotificationPriority priority,
      String sanitizedTitle,
      String routePath,
      MobilePushOutboxStatus status,
      int attempts,
      Instant nextAttemptAt,
      Instant sentAt,
      String lastError,
      Instant createdAt
  ) {}

  /** Stable paginated envelope for mobile push ops listings. */
  public record MobilePushPage<T>(
      List<T> content,
      long totalElements,
      int page,
      int size
  ) {}
}
