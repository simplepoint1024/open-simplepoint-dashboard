package org.simplepoint.plugin.notification.api.vo;

import java.time.Instant;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;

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
}
