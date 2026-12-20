package org.simplepoint.plugin.notification.api.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.api.schema.ReferenceLabelField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.notification.api.constants.NotificationDictionaryCodes;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.springframework.core.annotation.Order;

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
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = "i18n:notifications.mobile.action.deactivate",
        key = "deactivate",
        icon = "StopOutlined",
        color = "danger",
        danger = true,
        sort = 0,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "notifications.publish")
  })
  @Schema(title = "i18n:notifications.mobile.tab.devices")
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
  public record AdminMobileDeviceView(
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
      String id,
      @Order(0)
      @ReferenceLabelField
      @Schema(
          title = "i18n:notifications.mobile.device.userId",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String userId,
      @Order(1)
      @Schema(
          title = "i18n:notifications.mobile.device.deviceId",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String deviceId,
      @Order(2)
      @DictionaryField(NotificationDictionaryCodes.MOBILE_PLATFORM)
      @Schema(
          title = "i18n:notifications.mobile.device.platform",
          accessMode = Schema.AccessMode.READ_ONLY,
          allowableValues = {"ANDROID", "IOS"},
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      MobilePlatform platform,
      @Order(3)
      @DictionaryField(NotificationDictionaryCodes.MOBILE_CHANNEL)
      @Schema(
          title = "i18n:notifications.mobile.device.channel",
          accessMode = Schema.AccessMode.READ_ONLY,
          allowableValues = {"APNS", "FCM", "HMS", "XIAOMI", "OPPO", "VIVO", "HONOR", "SSE"},
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      MobilePushChannel pushChannel,
      @Order(4)
      @Schema(
          title = "i18n:notifications.mobile.device.token",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String tokenPreview,
      @Order(5)
      @Schema(
          title = "i18n:notifications.mobile.device.appVersion",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String appVersion,
      @Order(6)
      @Schema(
          title = "i18n:notifications.mobile.device.osVersion",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String osVersion,
      @Order(7)
      @Schema(
          title = "i18n:form.localized.language",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String locale,
      @Order(8)
      @Schema(
          title = "i18n:notifications.mobile.device.active",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      boolean active,
      @Order(9)
      @Schema(
          title = "i18n:notifications.mobile.device.lastSeenAt",
          format = "date-time",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      Instant lastSeenAt,
      @Order(10)
      @Schema(
          title = "i18n:notifications.mobile.outbox.createdAt",
          format = "date-time",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      Instant createdAt,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
      @JsonProperty("$displayLabels")
      @JsonInclude(JsonInclude.Include.NON_EMPTY)
      Map<String, ReferenceLabel> displayLabels
  ) {
    /** Backward-compatible constructor omitting {@code createdAt} and {@code displayLabels}. */
    public AdminMobileDeviceView(
        final String id,
        final String userId,
        final String deviceId,
        final MobilePlatform platform,
        final MobilePushChannel pushChannel,
        final String tokenPreview,
        final String appVersion,
        final String osVersion,
        final String locale,
        final boolean active,
        final Instant lastSeenAt) {
      this(
          id,
          userId,
          deviceId,
          platform,
          pushChannel,
          tokenPreview,
          appVersion,
          osVersion,
          locale,
          active,
          lastSeenAt,
          null,
          null);
    }

    /** Backward-compatible constructor omitting {@code displayLabels}. */
    public AdminMobileDeviceView(
        final String id,
        final String userId,
        final String deviceId,
        final MobilePlatform platform,
        final MobilePushChannel pushChannel,
        final String tokenPreview,
        final String appVersion,
        final String osVersion,
        final String locale,
        final boolean active,
        final Instant lastSeenAt,
        final Instant createdAt) {
      this(
          id,
          userId,
          deviceId,
          platform,
          pushChannel,
          tokenPreview,
          appVersion,
          osVersion,
          locale,
          active,
          lastSeenAt,
          createdAt,
          null);
    }
  }

  /** Admin view of transactional mobile push outbox delivery entries. */
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = "i18n:notifications.mobile.action.retry",
        key = "retry",
        icon = "ReloadOutlined",
        color = "orange",
        sort = 0,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "notifications.publish")
  })
  @Schema(title = "i18n:notifications.mobile.tab.outbox")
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
  public record MobilePushOutboxView(
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
      String id,
      @Order(4)
      @ReferenceLabelField
      @Schema(
          title = "i18n:notifications.mobile.outbox.userId",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String userId,
      @Order(5)
      @ReferenceLabelField
      @Schema(
          title = "i18n:label.tenant",
          accessMode = Schema.AccessMode.READ_ONLY)
      String tenantId,
      @Order(3)
      @DictionaryField(NotificationDictionaryCodes.MOBILE_OUTBOX_SOURCE)
      @Schema(
          title = "i18n:notifications.mobile.outbox.source",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String source,
      @Order(2)
      @DictionaryField(NotificationDictionaryCodes.PRIORITY)
      @Schema(
          title = "i18n:notifications.title.priority",
          accessMode = Schema.AccessMode.READ_ONLY,
          allowableValues = {"LOW", "NORMAL", "HIGH", "URGENT"},
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      NotificationPriority priority,
      @Order(0)
      @Schema(
          title = "i18n:notifications.mobile.outbox.title",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String sanitizedTitle,
      @Order(6)
      @Schema(
          title = "i18n:notifications.title.linkUrl",
          accessMode = Schema.AccessMode.READ_ONLY)
      String routePath,
      @Order(1)
      @DictionaryField(NotificationDictionaryCodes.MOBILE_OUTBOX_STATUS)
      @Schema(
          title = "i18n:notifications.mobile.outbox.status",
          accessMode = Schema.AccessMode.READ_ONLY,
          allowableValues = {"PENDING", "RETRY", "SENT", "DEAD"},
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      MobilePushOutboxStatus status,
      @Order(7)
      @Schema(
          title = "i18n:notifications.mobile.outbox.attempts",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      int attempts,
      @Order(8)
      @Schema(
          title = "i18n:notifications.mobile.outbox.nextAttemptAt",
          format = "date-time",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      Instant nextAttemptAt,
      @Order(9)
      @Schema(
          title = "i18n:notifications.mobile.outbox.sentAt",
          format = "date-time",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      Instant sentAt,
      @Order(10)
      @Schema(
          title = "i18n:notifications.mobile.outbox.lastError",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      String lastError,
      @Order(11)
      @Schema(
          title = "i18n:notifications.mobile.outbox.createdAt",
          format = "date-time",
          accessMode = Schema.AccessMode.READ_ONLY,
          extensions = @Extension(
              name = "x-ui",
              properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
      Instant createdAt,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
      @JsonProperty("$displayLabels")
      @JsonInclude(JsonInclude.Include.NON_EMPTY)
      Map<String, ReferenceLabel> displayLabels
  ) {
    /** Backward-compatible constructor omitting {@code displayLabels}. */
    public MobilePushOutboxView(
        final String id,
        final String userId,
        final String tenantId,
        final String source,
        final NotificationPriority priority,
        final String sanitizedTitle,
        final String routePath,
        final MobilePushOutboxStatus status,
        final int attempts,
        final Instant nextAttemptAt,
        final Instant sentAt,
        final String lastError,
        final Instant createdAt) {
      this(
          id,
          userId,
          tenantId,
          source,
          priority,
          sanitizedTitle,
          routePath,
          status,
          attempts,
          nextAttemptAt,
          sentAt,
          lastError,
          createdAt,
          null);
    }
  }

  /** Stable paginated envelope for mobile push ops listings. */
  public record MobilePushPage<T>(
      List<T> content,
      long totalElements,
      int page,
      int size
  ) {}
}
