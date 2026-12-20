package org.simplepoint.plugin.notification.rest.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.notification.api.WebhookException;
import org.simplepoint.plugin.notification.api.constants.NotificationPaths;
import org.simplepoint.plugin.notification.api.service.WebhookSubscriptionService;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookCapabilitiesView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDeliveryView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionInput;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionView;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the outbound webhook subscription center mounted under
 * {@code /common/notification/webhooks}.
 */
@RestController
@RequestMapping(NotificationPaths.WEBHOOKS)
@Tag(
    name = "出站 Webhook 订阅中心",
    description = "管理平台与组织级出站 Webhook 订阅、HMAC-SHA256 签名投递、连通性测试及死信重放")
public class NotificationWebhookController {

  private static final String VIEW_AUTHORITY =
      "hasRole('Administrator') or hasAnyAuthority('notifications.view',"
          + " 'notifications.webhooks.view', 'notifications.webhooks.manage')";

  private static final String MANAGE_AUTHORITY =
      "hasRole('Administrator') or hasAnyAuthority('notifications.publish',"
          + " 'notifications.webhooks.manage')";

  private static final ObjectMapper SCHEMA_MAPPER = new ObjectMapper();
  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private final WebhookSubscriptionService service;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the webhook controller without table schema generator support. */
  public NotificationWebhookController(final WebhookSubscriptionService service) {
    this(service, null);
  }

  /** Creates the webhook controller with platform table schema support. */
  @Autowired
  public NotificationWebhookController(
      final WebhookSubscriptionService service,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.service = service;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns server-derived webhook management capabilities and supported event catalog. */
  @GetMapping("/capabilities")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "获取出站 Webhook 订阅中心能力与支持事件列表")
  public Response<WebhookCapabilitiesView> capabilities() {
    return Response.okay(service.capabilities());
  }

  /** Pages accessible outbound webhook subscriptions using DB-bounded query contracts. */
  @GetMapping("/page")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "分页查询出站 Webhook 订阅")
  public Response<Page<WebhookSubscriptionView>> page(
      @RequestParam(required = false) final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(
        service.querySubscriptionsPage(filters, pageable), WebhookSubscriptionView.class);
  }

  /** Returns platform table schema and capability-filtered actions for webhook subscriptions. */
  @GetMapping("/page/schema")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "获取出站 Webhook 订阅表格元数据")
  public Response<Map<String, Object>> pageSchema() {
    WebhookCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        buildSchema(
            WebhookSubscriptionView.class,
            button -> allowSubscriptionButton(button.key(), capabilities)));
  }

  /** Returns one accessible webhook subscription with masked signing secret metadata. */
  @GetMapping("/{id}")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "查看出站 Webhook 订阅详情")
  public Response<WebhookSubscriptionView> get(@PathVariable("id") final String id) {
    return Response.okay(service.getSubscription(id));
  }

  /** Creates a new outbound webhook subscription with SSRF validation and encrypted secret. */
  @PostMapping
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "新建出站 Webhook 订阅")
  public Response<WebhookSubscriptionView> create(
      @RequestBody final WebhookSubscriptionInput input) {
    return Response.okay(service.createSubscription(input));
  }

  /** Updates an existing outbound webhook subscription. */
  @PutMapping("/{id}")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "更新出站 Webhook 订阅")
  public Response<WebhookSubscriptionView> update(
      @PathVariable("id") final String id, @RequestBody final WebhookSubscriptionInput input) {
    return Response.okay(service.updateSubscription(id, input));
  }

  /** Soft-deletes an existing outbound webhook subscription. */
  @DeleteMapping("/{id}")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "删除出站 Webhook 订阅")
  public Response<Void> delete(@PathVariable("id") final String id) {
    service.deleteSubscription(id);
    return Response.okay(null);
  }

  /** Triggers an immediate signed synthetic test ping delivery. */
  @PostMapping("/{id}/test-ping")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "发送 Webhook 测试 Ping 事件")
  public Response<WebhookDeliveryView> testPing(@PathVariable("id") final String id) {
    return Response.okay(service.testPing(id));
  }

  /** Pages accessible webhook delivery and dead-letter logs with optional webhookId filter. */
  @GetMapping("/deliveries/page")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "分页查询 Webhook 投递与死信日志")
  public Response<Page<WebhookDeliveryView>> deliveriesPage(
      @RequestParam(name = "webhookId", required = false) final String webhookId,
      @RequestParam(required = false) final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = filters == null ? Map.of() : new LinkedHashMap<>(filters);
    if (sanitized instanceof LinkedHashMap<String, String> mutable) {
      mutable.remove("webhookId");
    }
    return Response.limit(
        service.queryDeliveriesPage(webhookId, sanitized, pageable), WebhookDeliveryView.class);
  }

  /** Returns platform table schema and capability-filtered actions for webhook deliveries. */
  @GetMapping("/deliveries/page/schema")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "获取 Webhook 投递日志表格元数据")
  public Response<Map<String, Object>> deliveriesPageSchema() {
    WebhookCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        buildSchema(
            WebhookDeliveryView.class,
            button -> "replay".equals(button.key()) && capabilities.canManage()));
  }

  /** Pages delivery logs scoped to one webhook subscription. */
  @GetMapping("/{id}/deliveries/page")
  @PreAuthorize(VIEW_AUTHORITY)
  @Operation(summary = "分页查询单个 Webhook 的投递日志")
  public Response<Page<WebhookDeliveryView>> subscriptionDeliveriesPage(
      @PathVariable("id") final String id,
      @RequestParam(required = false) final Map<String, String> filters,
      final Pageable pageable) {
    return Response.limit(
        service.queryDeliveriesPage(id, filters, pageable), WebhookDeliveryView.class);
  }

  /** Manually replays a failed or dead-letter webhook delivery record. */
  @PostMapping("/deliveries/{deliveryId}/replay")
  @PreAuthorize(MANAGE_AUTHORITY)
  @Operation(summary = "重放失败或死信 Webhook 投递记录")
  public Response<WebhookDeliveryView> replayDelivery(
      @PathVariable("deliveryId") final String deliveryId) {
    return Response.okay(service.replayDelivery(deliveryId));
  }

  /** Maps structured webhook domain errors to stable namespaced envelopes. */
  @ExceptionHandler(WebhookException.class)
  public ResponseEntity<Map<String, Object>> domainError(final WebhookException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", error.code());
    body.put("messageKey", error.messageKey());
    body.put("message", error.getMessage());
    return ResponseEntity.status(error.httpStatus()).body(body);
  }

  /** Maps invalid table query parameters to HTTP 400. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, Object>> invalidQuery(final InvalidQueryException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "WEBHOOK_INVALID_QUERY");
    body.put("messageKey", "notifications.webhooks.error.invalidRequest");
    body.put("message", error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  private Map<String, Object> buildSchema(
      final Class<?> modelClass, final Predicate<ButtonDeclaration> allowed) {
    Map<String, Object> schemaNode =
        SCHEMA_MAPPER.convertValue(schemas.jsonSchema(modelClass), MAP_TYPE);
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("schema", schemaNode);
    Set<Map<String, Object>> buttons = new LinkedHashSet<>();
    ButtonDeclarations declarations = modelClass.getAnnotation(ButtonDeclarations.class);
    if (declarations != null) {
      for (ButtonDeclaration declaration : declarations.value()) {
        if (allowed.test(declaration)) {
          buttons.add(schemas.annotationAttributes(declaration));
        }
      }
    }
    schema.put("buttons", buttons);
    return schema;
  }

  private static boolean allowSubscriptionButton(
      final String key, final WebhookCapabilitiesView capabilities) {
    return switch (key) {
      case "viewDeliveries" -> capabilities.canView();
      case "add", "edit", "testPing", "delete" -> capabilities.canManage();
      default -> false;
    };
  }
}
