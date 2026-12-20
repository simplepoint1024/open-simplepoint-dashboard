package org.simplepoint.plugin.notification.api.vo;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.enums.ButtonVariantTypes;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.notification.api.model.WebhookDeliveryStatus;
import org.simplepoint.plugin.notification.api.model.WebhookScopeType;
import org.springframework.core.annotation.Order;

/** Public transport DTOs for the outbound webhook subscription center. */
public final class WebhookModels {

  public static final List<String> DEFAULT_SUPPORTED_EVENT_TYPES =
      List.of(
          "CONTENT_PUBLISHED",
          "WORKFLOW_COMPLETED",
          "INFRA_ALERT",
          "NOTIFICATION_SENT",
          "WEBHOOK_TEST_PING");

  private WebhookModels() {}

  /** Server-derived webhook management capabilities for the active authorization scope. */
  public record WebhookCapabilitiesView(
      String scopeType,
      String tenantId,
      boolean canView,
      boolean canManage,
      List<String> supportedEventTypes) {}

  /** Administrative view of an outbound webhook subscription (signing secret always masked). */
  @Schema(
      title = "i18n:notifications.webhooks.title",
      description = "i18n:notifications.webhooks.description")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:notifications.webhooks.action.create",
        authority = "notifications.publish",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:notifications.webhooks.action.edit",
        authority = "notifications.publish",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "testPing",
        title = "i18n:notifications.webhooks.action.testPing",
        authority = "notifications.publish",
        icon = "SendOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "viewDeliveries",
        title = "i18n:notifications.webhooks.action.deliveries",
        authority = "notifications.view",
        icon = "HistoryOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:notifications.webhooks.action.delete",
        authority = "notifications.publish",
        icon = Icons.MINUS_CIRCLE,
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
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
  public record WebhookSubscriptionView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:notifications.webhooks.field.scopeType",
              allowableValues = {"PLATFORM", "TENANT"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          WebhookScopeType scopeType,
      @Order(12)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(2)
          @Schema(
              title = "i18n:notifications.webhooks.field.code",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(3)
          @Schema(
              title = "i18n:notifications.webhooks.field.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(4)
          @Schema(
              title = "i18n:notifications.webhooks.field.targetUrl",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String targetUrl,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean signingSecretConfigured,
      @Order(14)
          @Schema(
              title = "i18n:notifications.webhooks.field.signingSecretPreview",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String signingSecretPreview,
      @Order(5)
          @Schema(
              title = "i18n:notifications.webhooks.field.eventTypes",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          List<String> eventTypes,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Map<String, String> customHeaders,
      @Order(6)
          @Schema(
              title = "i18n:notifications.webhooks.field.timeoutMillis",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int timeoutMillis,
      @Order(7)
          @Schema(
              title = "i18n:notifications.webhooks.field.maxRetries",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int maxRetries,
      @Order(8)
          @Schema(
              title = "i18n:notifications.webhooks.field.enabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(9)
          @Schema(
              title = "i18n:notifications.webhooks.field.lastStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String lastStatus,
      @Order(10)
          @Schema(
              title = "i18n:notifications.webhooks.field.lastDeliveredAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant lastDeliveredAt,
      @Order(11)
          @Schema(
              title = "i18n:notifications.mobile.outbox.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Order(16)
          @Schema(
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt) {}

  /** Request payload for creating or updating an outbound webhook subscription. */
  public record WebhookSubscriptionInput(
      String code,
      String name,
      String targetUrl,
      String signingSecret,
      List<String> eventTypes,
      Map<String, String> customHeaders,
      Integer timeoutMillis,
      Integer maxRetries,
      Boolean enabled) {}

  /** Administrative view of an outbound webhook delivery execution / dead-letter record. */
  @Schema(
      title = "i18n:notifications.webhooks.deliveries.title",
      description = "i18n:notifications.webhooks.deliveries.description")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "replay",
        title = "i18n:notifications.webhooks.action.replay",
        authority = "notifications.publish",
        icon = "ReloadOutlined",
        color = "orange",
        sort = 0,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT)
  })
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
  public record WebhookDeliveryView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.webhookId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String webhookId,
      @Order(11)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(2)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.eventType",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String eventType,
      @Order(3)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.eventId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String eventId,
      @Order(4)
          @Schema(
              title = "i18n:notifications.webhooks.field.targetUrl",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String targetUrl,
      @Order(12)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String requestPayloadJson,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String signatureHeader,
      @Order(5)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.httpStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Integer httpStatus,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String responseExcerpt,
      @Order(6)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.attemptCount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int attemptCount,
      @Order(7)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.status",
              allowableValues = {"SUCCEEDED", "FAILED", "DEAD"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          WebhookDeliveryStatus status,
      @Order(8)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.errorMessage",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String errorMessage,
      @Order(9)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.durationMillis",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Long durationMillis,
      @Order(10)
          @Schema(
              title = "i18n:notifications.webhooks.deliveries.deliveredAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant deliveredAt,
      @Order(15)
          @Schema(
              title = "i18n:notifications.mobile.outbox.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant createdAt) {}

  /** Aggregated summary returned when dispatching a business event to matching webhooks. */
  public record WebhookDispatchSummary(
      String eventType,
      String eventId,
      int matchedSubscriptions,
      int succeededCount,
      int failedCount,
      int deadCount,
      List<WebhookDeliveryView> deliveries) {}
}
