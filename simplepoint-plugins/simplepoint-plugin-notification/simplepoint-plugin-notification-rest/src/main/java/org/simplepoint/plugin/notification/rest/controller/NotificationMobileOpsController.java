package org.simplepoint.plugin.notification.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.NoSuchElementException;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.notification.api.constants.NotificationPaths;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.service.MobilePushOpsService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.AdminMobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushOutboxView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushPage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Administrator endpoints for inspecting mobile push devices and retrying outbox failures. */
@RestController
@RequestMapping(NotificationPaths.MANAGEMENT + "/mobile")
@DomainDataAuthorization
@Tag(name = "移动端推送运维", description = "查看已注册移动设备（脱敏令牌）与推送出箱投递状态并支持死信重试")
public class NotificationMobileOpsController {

  private static final MediaType PLAIN_UTF8 =
      new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);

  private final MobilePushOpsService opsService;
  private final ObjectProvider<DetailsProviderService> detailsProvider;

  /** Creates the mobile push operations controller without schema generation support. */
  public NotificationMobileOpsController(final MobilePushOpsService opsService) {
    this(opsService, null);
  }

  /** Creates the mobile push operations controller with optional schema generation support. */
  @Autowired
  public NotificationMobileOpsController(
      final MobilePushOpsService opsService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.opsService = opsService;
    this.detailsProvider = detailsProvider;
  }

  /** Pages registered mobile push devices with masked tokens. */
  @GetMapping("/devices")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.view',"
          + " 'notifications.push-devices.view')")
  @Operation(summary = "分页查询已注册移动推送设备")
  public Response<MobilePushPage<AdminMobileDeviceView>> devices(
      @RequestParam(name = "userId", required = false) final String userId,
      @RequestParam(name = "activeOnly", required = false) final Boolean activeOnly,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(opsService.listDevices(userId, activeOnly, page, size));
  }

  /** Standard table query endpoint for registered mobile push devices. */
  @GetMapping("/devices/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.view',"
          + " 'notifications.push-devices.view')")
  @Operation(summary = "标准表格分页查询已注册移动推送设备")
  public Response<Page<AdminMobileDeviceView>> devicesPage(
      @RequestParam(required = false) final Map<String, String> filters,
      final Pageable pageable) {
    return Response.limit(
        opsService.queryDevicesPage(filters, pageable), AdminMobileDeviceView.class);
  }

  /** Returns the standard table schema and authorized buttons for registered mobile devices. */
  @GetMapping("/devices/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.view',"
          + " 'notifications.push-devices.view')")
  @Operation(summary = "获取移动推送设备表格元数据")
  public Response<Map<String, Object>> devicesPageSchema() {
    return tableSchema(AdminMobileDeviceView.class, "notifications.push-devices.manage");
  }

  /** Deactivates a specific mobile push device binding. */
  @PostMapping("/devices/{id}/deactivate")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.publish',"
          + " 'notifications.push-devices.manage')")
  @Operation(summary = "强制停用指定移动推送设备")
  public Response<?> deactivateDevice(@PathVariable("id") final String id) {
    try {
      return Response.okay(opsService.deactivateDevice(id));
    } catch (NoSuchElementException ex) {
      return Response.of(
          ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(PLAIN_UTF8).body(ex.getMessage()));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return Response.of(
          ResponseEntity.badRequest().contentType(PLAIN_UTF8).body(ex.getMessage()));
    }
  }

  /** Pages mobile push outbox records with status/user/source filtering. */
  @GetMapping("/outbox")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.view',"
          + " 'notifications.push-outbox.view')")
  @Operation(summary = "分页查询移动推送出箱投递记录")
  public Response<MobilePushPage<MobilePushOutboxView>> outbox(
      @RequestParam(name = "status", required = false) final MobilePushOutboxStatus status,
      @RequestParam(name = "userId", required = false) final String userId,
      @RequestParam(name = "source", required = false) final String source,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(opsService.listOutbox(status, userId, source, page, size));
  }

  /** Standard table query endpoint for mobile push outbox entries. */
  @GetMapping("/outbox/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.view',"
          + " 'notifications.push-outbox.view')")
  @Operation(summary = "标准表格分页查询移动推送出箱记录")
  public Response<Page<MobilePushOutboxView>> outboxPage(
      @RequestParam(required = false) final Map<String, String> filters,
      final Pageable pageable) {
    return Response.limit(
        opsService.queryOutboxPage(filters, pageable), MobilePushOutboxView.class);
  }

  /** Returns the standard table schema and authorized buttons for mobile push outbox entries. */
  @GetMapping("/outbox/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.view',"
          + " 'notifications.push-outbox.view')")
  @Operation(summary = "获取移动推送出箱表格元数据")
  public Response<Map<String, Object>> outboxPageSchema() {
    return tableSchema(MobilePushOutboxView.class, "notifications.push-outbox.retry");
  }

  /** Requeues a FAILED/RETRY/DEAD outbox entry for immediate delivery. */
  @PostMapping("/outbox/{id}/retry")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('notifications.publish',"
          + " 'notifications.push-outbox.retry')")
  @Operation(summary = "重试失败或死信移动推送记录")
  public Response<?> retryOutbox(@PathVariable("id") final String id) {
    try {
      return Response.okay(opsService.retryOutboxItem(id));
    } catch (NoSuchElementException ex) {
      return Response.of(
          ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(PLAIN_UTF8).body(ex.getMessage()));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return Response.of(
          ResponseEntity.badRequest().contentType(PLAIN_UTF8).body(ex.getMessage()));
    }
  }

  /** Rejects invalid or undeclared table queries with a safe 400 error payload. */
  @ExceptionHandler(InvalidQueryException.class)
  public Response<Map<String, String>> invalidQuery(final InvalidQueryException error) {
    return Response.of(
        ResponseEntity.badRequest()
            .body(Map.of("code", "INVALID_QUERY", "message", error.getMessage())));
  }

  private Response<Map<String, Object>> tableSchema(
      final Class<?> viewClass, final String actionAuthority) {
    DetailsProviderService details =
        detailsProvider == null ? null : detailsProvider.getIfAvailable();
    AnnotatedTableSchemaProvider provider = new AnnotatedTableSchemaProvider(details);
    var context = AuthorizationContextHolder.getContext();
    var schema = new java.util.LinkedHashMap<>(provider.schema(viewClass, context));
    if (context != null
        && (org.simplepoint.core.AuthorizationScopeGuards.isGlobalAdministrator(context)
            || context.hasResource(actionAuthority)
            || context.hasResource("notifications.publish"))) {
      var adminView = new org.simplepoint.core.AuthorizationContext();
      adminView.setScopeType(org.simplepoint.core.AuthorizationScopeType.SYSTEM);
      adminView.setIsAdministrator(true);
      schema.put("buttons", provider.buttonSchemas(viewClass, adminView));
    } else {
      schema.put("buttons", java.util.Set.of());
    }
    return Response.okay(schema);
  }
}
