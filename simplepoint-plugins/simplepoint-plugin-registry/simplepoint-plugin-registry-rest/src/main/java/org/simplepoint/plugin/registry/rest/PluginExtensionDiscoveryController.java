package org.simplepoint.plugin.registry.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Runtime extension discovery endpoints consumed by the Web host shell, form designer, portal
 * canvas, analytics cockpit, and mobile clients to resolve active extensions for the caller's
 * current tenant workspace.
 */
@RestController
@RequestMapping("/plugins/extensions")
@PreAuthorize("isAuthenticated()")
@Tag(name = "插件扩展发现", description = "按当前租户发现活跃插件与各扩展槽位描述符")
public class PluginExtensionDiscoveryController {

  private final PluginManagementService managementService;

  /**
   * Creates the extension discovery controller backed by the plugin management service.
   *
   * @param managementService owning plugin management service
   */
  public PluginExtensionDiscoveryController(final PluginManagementService managementService) {
    this.managementService = managementService;
  }

  /** Lists all enabled extension descriptors active in the caller's tenant workspace. */
  @GetMapping("/active")
  @Operation(summary = "查询当前租户生效的插件扩展点列表")
  public Response<List<PluginExtensionView>> listActiveExtensions(
      @RequestParam(value = "type", required = false) final ExtensionType type) {
    return Response.okay(managementService.listActiveExtensionsForCurrentTenant(type));
  }

  /** Lists logical identifiers of all plugins currently active in the caller's tenant workspace. */
  @GetMapping("/active-ids")
  @Operation(summary = "查询当前租户生效的插件 ID 清单")
  public Response<List<String>> listActivePluginIds() {
    return Response.okay(managementService.listActivePluginIdsForCurrentTenant());
  }

  /**
   * Lists validated Module Federation remote manifests contributed by plugins currently active in
   * the caller's tenant workspace.
   */
  @GetMapping("/remotes")
  @Operation(summary = "查询当前租户生效的动态远程前端模块清单")
  public Response<List<PluginRemoteManifestView>> listActiveFrontendRemotes() {
    return Response.okay(managementService.listActiveFrontendRemotesForCurrentTenant());
  }
}
