package org.simplepoint.plugin.infra.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.api.service.InfraProviderConfigService;
import org.simplepoint.plugin.infra.api.service.InfraServiceMonitorService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** System-level service discovery monitor, Actuator metrics probe, and 3-layer route inspector. */
@RestController
@RequestMapping("/infra")
@Tag(name = "服务监控与服务路由", description = "监控注册中心服务实例健康、Actuator 指标及三层服务持有路由")
public class InfraServiceMonitorController {

  private final InfraServiceMonitorService serviceMonitorService;
  private final InfraProviderConfigService providerConfigService;
  private final AnnotatedTableSchemaProvider schemas;

  /** Test helper constructor without a schema provider. */
  public InfraServiceMonitorController(
      final InfraServiceMonitorService serviceMonitorService,
      final InfraProviderConfigService providerConfigService) {
    this(serviceMonitorService, providerConfigService, null);
  }

  /** Creates the service and route monitoring controller. */
  @Autowired
  public InfraServiceMonitorController(
      final InfraServiceMonitorService serviceMonitorService,
      final InfraProviderConfigService providerConfigService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.serviceMonitorService = serviceMonitorService;
    this.providerConfigService = providerConfigService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Server-paginated service inventory query. */
  @GetMapping("/services")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.services.view')")
  @Operation(summary = "分页查询注册服务列表")
  public Response<Page<ServiceSummaryView>> queryServices(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam final Map<String, String> params,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    Map<String, String> filters = new LinkedHashMap<>(params);
    filters.remove("providerCode");
    return Response.limit(
        serviceMonitorService.queryServices(providerCode, filters, pageable),
        ServiceSummaryView.class);
  }

  /** Platform table schema and actions for service monitoring. */
  @GetMapping("/services/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.services.view')")
  @Operation(summary = "查询服务监控表格 Schema 与操作权限")
  public Response<Map<String, Object>> servicesSchema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewServices()) {
      throw new AccessDeniedException("缺少服务监控查看权限");
    }
    List<Map<String, Object>> buttons =
        List.of(
            InfraTableSchemaSupport.button(
                "inspect", "i18n:infra.service.action.inspect", "EyeOutlined", "default", "infra.services.view", 1));
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, ServiceSummaryView.class, buttons)));
  }

  /** Lists concrete instances for a given logical service. */
  @GetMapping("/services/{serviceId}/instances")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.services.view')")
  @Operation(summary = "查询指定服务的实例列表")
  public Response<List<ServiceInstanceView>> instances(
      @PathVariable("serviceId") final String serviceId,
      @RequestParam(value = "providerCode", required = false) final String providerCode) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(serviceMonitorService.listInstances(providerCode, serviceId)));
  }

  /** Probes live Actuator health and JVM metrics for a specific service instance. */
  @GetMapping("/services/{serviceId}/instances/{instanceId}/metrics")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.services.view')")
  @Operation(summary = "实时探测指定服务实例的 Actuator 健康与 JVM 指标")
  public Response<ServiceInstanceMetricsView> instanceMetrics(
      @PathVariable("serviceId") final String serviceId,
      @PathVariable("instanceId") final String instanceId,
      @RequestParam(value = "providerCode", required = false) final String providerCode) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(serviceMonitorService.probeInstanceMetrics(providerCode, serviceId, instanceId)));
  }

  /** Server-paginated 3-layer service-held routes inspection (RPC, HTTP, Gateway). */
  @GetMapping("/routes")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.routes.view')")
  @Operation(summary = "分页查询三层服务持有路由（RPC / HTTP / Gateway）")
  public Response<Page<ServiceRouteEntryView>> queryRoutes(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam(value = "layer", required = false) final RouteLayer layer,
      @RequestParam(value = "serviceId", required = false) final String serviceId,
      @RequestParam final Map<String, String> params,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    Map<String, String> filters = new LinkedHashMap<>(params);
    filters.keySet().removeAll(Set.of("providerCode", "layer", "serviceId"));
    return Response.limit(
        serviceMonitorService.queryRoutes(providerCode, layer, serviceId, filters, pageable),
        ServiceRouteEntryView.class);
  }

  /** Platform table schema and actions for 3-layer service routes. */
  @GetMapping("/routes/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.routes.view')")
  @Operation(summary = "查询服务路由表格 Schema 与操作权限")
  public Response<Map<String, Object>> routesSchema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewRoutes()) {
      throw new AccessDeniedException("缺少服务路由查看权限");
    }
    List<Map<String, Object>> buttons = new ArrayList<>();
    if (caps.canRefreshRoutes()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "refreshCache",
              "i18n:infra.route.action.refreshCache",
              "SyncOutlined",
              "primary",
              "infra.routes.refresh",
              1));
    }
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, ServiceRouteEntryView.class, buttons)));
  }

  /** Evicts local Service Router discovery caches and records an audit entry. */
  @PostMapping("/routes/refresh-cache")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.routes.refresh')")
  @Operation(summary = "受审计刷新服务路由发现缓存")
  public Response<Map<String, Object>> refreshRouteCache(
      @RequestBody(required = false) final Map<String, String> payload) {
    String reason = payload == null ? null : payload.get("reason");
    int evicted = serviceMonitorService.refreshRouteCache(reason == null ? "" : reason);
    return Response.okay(Map.of("refreshed", true, "evictedEntries", evicted));
  }
}
