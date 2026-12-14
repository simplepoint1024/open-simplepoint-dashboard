package org.simplepoint.plugin.notification.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.notification.api.constants.NotificationPaths;
import org.simplepoint.plugin.notification.api.service.MobilePushDeviceService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.RegisterDeviceRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated native mobile push device registration endpoints owned by the current user. */
@RestController
@RequestMapping(NotificationPaths.INBOX)
@Tag(name = "移动端推送设备", description = "当前用户移动设备推送令牌注册、查询与登出解绑")
public class NotificationMobileDeviceController {

  private final MobilePushDeviceService deviceService;

  /** Creates the mobile device registration controller. */
  public NotificationMobileDeviceController(final MobilePushDeviceService deviceService) {
    this.deviceService = deviceService;
  }

  /** Lists the current user's active mobile devices with masked token previews. */
  @GetMapping("/devices")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询当前用户已注册移动设备")
  public Response<List<MobileDeviceView>> devices() {
    return Response.okay(deviceService.listCurrentUserDevices());
  }

  /** Idempotently registers or updates a mobile push device token for the current user. */
  @PutMapping("/devices")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "注册或刷新当前用户移动推送设备")
  public Response<MobileDeviceView> register(@RequestBody final RegisterDeviceRequest request) {
    return Response.okay(deviceService.registerCurrentUserDevice(request));
  }

  /** Idempotently deactivates a mobile device binding for the current user (e.g. on logout). */
  @DeleteMapping("/devices/{deviceId}")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "解绑当前用户移动推送设备")
  public Response<Map<String, Boolean>> unregister(
      @PathVariable("deviceId") final String deviceId
  ) {
    deviceService.unregisterCurrentUserDevice(deviceId);
    return Response.okay(Map.of("success", true));
  }
}
