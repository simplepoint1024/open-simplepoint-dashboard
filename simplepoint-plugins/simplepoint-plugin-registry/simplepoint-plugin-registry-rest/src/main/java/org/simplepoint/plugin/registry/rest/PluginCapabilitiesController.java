package org.simplepoint.plugin.registry.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Capability discovery endpoint exposing server-derived plugin governance permissions for the
 * active authenticated actor and workspace scope.
 */
@RestController
@RequestMapping("/plugins/capabilities")
@PreAuthorize("isAuthenticated()")
@Tag(name = "插件治理能力", description = "查询当前工作空间与角色的插件治理服务端派生权限能力")
public class PluginCapabilitiesController {

  private final PluginManagementService managementService;

  /**
   * Creates the plugin capabilities controller backed by the plugin management service.
   *
   * @param managementService owning plugin management service
   */
  public PluginCapabilitiesController(final PluginManagementService managementService) {
    this.managementService = managementService;
  }

  /** Returns server-derived platform and tenant plugin capabilities for the current actor. */
  @GetMapping
  @Operation(summary = "查询当前用户插件治理权限能力")
  public Response<PluginCapabilitiesView> capabilities() {
    return Response.okay(managementService.capabilities());
  }
}
