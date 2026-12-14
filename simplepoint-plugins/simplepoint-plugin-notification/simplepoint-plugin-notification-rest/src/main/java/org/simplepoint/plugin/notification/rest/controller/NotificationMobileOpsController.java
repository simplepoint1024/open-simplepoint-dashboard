package org.simplepoint.plugin.notification.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.NoSuchElementException;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.notification.api.constants.NotificationPaths;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.service.MobilePushOpsService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.AdminMobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushOutboxView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushPage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Administrator endpoints for inspecting mobile push devices and retrying outbox failures. */
@RestController
@RequestMapping(NotificationPaths.MANAGEMENT + "/mobile")
@Tag(name = "移动端推送运维", description = "查看已注册移动设备（脱敏令牌）与推送出箱投递状态并支持死信重试")
public class NotificationMobileOpsController {

  private static final MediaType PLAIN_UTF8 =
      new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);

  private final MobilePushOpsService opsService;

  /** Creates the mobile push operations controller. */
  public NotificationMobileOpsController(final MobilePushOpsService opsService) {
    this.opsService = opsService;
  }

  /** Pages registered mobile push devices with masked tokens. */
  @GetMapping("/devices")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('notifications.view')")
  @Operation(summary = "分页查询已注册移动推送设备")
  public Response<MobilePushPage<AdminMobileDeviceView>> devices(
      @RequestParam(name = "userId", required = false) final String userId,
      @RequestParam(name = "activeOnly", required = false) final Boolean activeOnly,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(opsService.listDevices(userId, activeOnly, page, size));
  }

  /** Deactivates a specific mobile push device binding. */
  @PostMapping("/devices/{id}/deactivate")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('notifications.publish')")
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
  @PreAuthorize("hasRole('Administrator') or hasAuthority('notifications.view')")
  @Operation(summary = "分页查询移动推送出箱投递记录")
  public Response<MobilePushPage<MobilePushOutboxView>> outbox(
      @RequestParam(name = "status", required = false) final MobilePushOutboxStatus status,
      @RequestParam(name = "userId", required = false) final String userId,
      @RequestParam(name = "source", required = false) final String source,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(opsService.listOutbox(status, userId, source, page, size));
  }

  /** Requeues a FAILED/RETRY/DEAD outbox entry for immediate delivery. */
  @PostMapping("/outbox/{id}/retry")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('notifications.publish')")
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
}
