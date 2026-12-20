package org.simplepoint.plugin.infra.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderAdapterDescriptor;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.service.InfraMonitoringSnapshotService;
import org.simplepoint.plugin.infra.api.service.InfraProviderConfigService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes server-derived {@code SYSTEM} infrastructure capabilities, extensible adapter metadata,
 * and the unified real-time monitoring snapshot powering portal widgets and the monitoring cockpit.
 */
@RestController
@RequestMapping("/infra")
@Tag(name = "系统基础设施运维总览", description = "查询系统运维能力、中间件适配器清单与实时聚合监控快照")
public class InfraCapabilitiesAndSnapshotController {

  private final InfraProviderConfigService providerConfigService;
  private final InfraMonitoringSnapshotService snapshotService;

  /** Creates the capabilities and snapshot controller. */
  public InfraCapabilitiesAndSnapshotController(
      final InfraProviderConfigService providerConfigService,
      final InfraMonitoringSnapshotService snapshotService) {
    this.providerConfigService = providerConfigService;
    this.snapshotService = snapshotService;
  }

  /** Returns server-derived SYSTEM infrastructure operations capabilities for the active actor. */
  @GetMapping("/capabilities")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询系统基础设施运维权限能力")
  public Response<InfraCapabilitiesView> capabilities() {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(providerConfigService.capabilities()));
  }

  /** Lists all known implemented and extensible middleware provider adapters. */
  @GetMapping("/adapters")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('infra.providers.view') or"
          + " hasAuthority('infra.cockpit.view') or hasAuthority('infra.services.view') or"
          + " hasAuthority('infra.mq.view') or hasAuthority('infra.config.view')")
  @Operation(summary = "查询已注册及可拓展中间件适配器列表")
  public Response<List<ProviderAdapterDescriptor>> adapters(
      @RequestParam(value = "category", required = false) final ProviderCategory category) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(providerConfigService.listAdapters(category)));
  }

  /** Collects an aggregated real-time snapshot for SYSTEM portal widgets and the monitoring cockpit. */
  @GetMapping("/snapshot")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('infra.cockpit.view') or"
          + " hasAuthority('infra.services.view') or hasAuthority('infra.routes.view') or"
          + " hasAuthority('infra.mq.view') or hasAuthority('infra.config.view')")
  @Operation(summary = "采集系统监控驾驶舱与门户控件实时聚合快照")
  public Response<InfraMonitoringSnapshot> snapshot() {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(snapshotService.collectSnapshot()));
  }
}
