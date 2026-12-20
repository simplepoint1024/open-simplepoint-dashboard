package org.simplepoint.plugin.infra.service;

import com.simplepoint.service.router.routing.DiscoveryClientServiceDiscovery;
import com.simplepoint.service.router.routing.ServiceDiscovery;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.api.service.InfraServiceMonitorService;
import org.simplepoint.plugin.infra.api.spi.ServiceRegistryProvider;
import org.simplepoint.plugin.infra.api.spi.ServiceRouteInspector;
import org.simplepoint.plugin.infra.service.InfraActorAccess.ActorScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Coordinates pluggable {@link ServiceRegistryProvider} backends and 3-layer {@link
 * ServiceRouteInspector} contributors for system service & route monitoring.
 */
@Service
public class InfraServiceMonitorServiceImpl implements InfraServiceMonitorService {

  private final InfraProviderConfigServiceImpl providerService;
  private final List<ServiceRouteInspector> routeInspectors;
  private final @Nullable ServiceDiscovery serviceDiscovery;
  private final InfraActorAccess actorAccess;
  private final @Nullable TransactionTemplate writeTx;
  private final Clock clock;

  /** Creates the system service and 3-layer route monitoring service. */
  @Autowired
  public InfraServiceMonitorServiceImpl(
      final InfraProviderConfigServiceImpl providerService,
      final List<ServiceRouteInspector> routeInspectors,
      final ObjectProvider<ServiceDiscovery> serviceDiscoveryProvider,
      final InfraActorAccess actorAccess,
      @Autowired(required = false) @Nullable final PlatformTransactionManager txManager) {
    this(
        providerService,
        routeInspectors,
        serviceDiscoveryProvider == null ? null : serviceDiscoveryProvider.getIfAvailable(),
        actorAccess,
        txManager,
        Clock.systemUTC());
  }

  InfraServiceMonitorServiceImpl(
      final InfraProviderConfigServiceImpl providerService,
      final List<ServiceRouteInspector> routeInspectors,
      final @Nullable ServiceDiscovery serviceDiscovery,
      final InfraActorAccess actorAccess,
      final @Nullable PlatformTransactionManager txManager,
      final Clock clock) {
    this.providerService = providerService;
    this.routeInspectors = routeInspectors == null ? List.of() : List.copyOf(routeInspectors);
    this.serviceDiscovery = serviceDiscovery;
    this.actorAccess = actorAccess;
    this.writeTx = txManager == null ? null : new TransactionTemplate(txManager);
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public Page<ServiceSummaryView> queryServices(
      final @Nullable String providerCode,
      final Map<String, String> filters,
      final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.services.view");
    String keyword = filters == null ? null : filters.get("keyword");
    List<ServiceSummaryView> services = listServicesInternal(providerCode, keyword);
    Comparator<ServiceSummaryView> defaultOrder =
        Comparator.comparing(ServiceSummaryView::serviceId, String.CASE_INSENSITIVE_ORDER);
    return InfraTableQuerySupport.pageList(services, filters, pageable, defaultOrder);
  }

  List<ServiceSummaryView> listServicesInternal(
      final @Nullable String providerCode, final @Nullable String keyword) {
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.SERVICE_REGISTRY, providerCode);
    ServiceRegistryProvider adapter = providerService.resolveRegistryProvider(runtime.providerType());
    return adapter.listServices(runtime, keyword);
  }

  @Override
  public List<ServiceInstanceView> listInstances(
      final @Nullable String providerCode, final String serviceId) {
    actorAccess.requireSystemAuthority("infra.services.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.SERVICE_REGISTRY, providerCode);
    return providerService
        .resolveRegistryProvider(runtime.providerType())
        .listInstances(runtime, serviceId);
  }

  @Override
  public ServiceInstanceMetricsView probeInstanceMetrics(
      final @Nullable String providerCode, final String serviceId, final String instanceId) {
    actorAccess.requireSystemAuthority("infra.services.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.SERVICE_REGISTRY, providerCode);
    ServiceRegistryProvider adapter = providerService.resolveRegistryProvider(runtime.providerType());
    ServiceInstanceView instance =
        adapter.listInstances(runtime, serviceId).stream()
            .filter(i -> instanceId == null || instanceId.isBlank() || instanceId.equals(i.instanceId()))
            .findFirst()
            .orElseThrow(
                () ->
                    new InfraException(
                        404,
                        "INFRA_INSTANCE_NOT_FOUND",
                        "infra.error.instanceNotFound",
                        "目标服务实例不存在或已下线"));
    return adapter.probeInstanceMetrics(runtime, instance);
  }

  @Override
  public Page<ServiceRouteEntryView> queryRoutes(
      final @Nullable String providerCode,
      final @Nullable RouteLayer layer,
      final @Nullable String serviceId,
      final Map<String, String> filters,
      final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.routes.view");
    String keyword = filters == null ? null : filters.get("keyword");
    List<ServiceRouteEntryView> routes = inspectRoutesInternal(providerCode, layer, serviceId, keyword);
    Comparator<ServiceRouteEntryView> defaultOrder =
        Comparator.comparing(ServiceRouteEntryView::layer)
            .thenComparing(ServiceRouteEntryView::serviceId)
            .thenComparing(ServiceRouteEntryView::routeKey);
    return InfraTableQuerySupport.pageList(routes, filters, pageable, defaultOrder);
  }

  List<ServiceRouteEntryView> inspectRoutesInternal(
      final @Nullable String providerCode,
      final @Nullable RouteLayer layer,
      final @Nullable String serviceId,
      final @Nullable String keyword) {
    List<ServiceInstanceView> allInstances =
        listServicesInternal(providerCode, null).stream()
            .flatMap(s -> s.instances().stream())
            .toList();
    List<ServiceRouteEntryView> result = new ArrayList<>();
    for (ServiceRouteInspector inspector : routeInspectors) {
      if (layer != null && inspector.layer() != layer) {
        continue;
      }
      result.addAll(inspector.inspect(allInstances, serviceId, keyword));
    }
    return result;
  }

  @Override
  public int refreshRouteCache(final String reason) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.routes.refresh");
    String normalizedReason =
        InfraActorAccess.trimToNull(reason) == null ? "手动刷新服务路由发现缓存" : reason.trim();
    int evicted = 0;
    if (serviceDiscovery instanceof DiscoveryClientServiceDiscovery cachedDiscovery) {
      evicted = cachedDiscovery.cachedRouteCount();
      cachedDiscovery.invalidateCache();
    }
    final int evictedCount = evicted;
    Runnable audit =
        () ->
            providerService.recordAudit(
                "ROUTES",
                "REFRESH_CACHE",
                "evicted=" + evictedCount,
                normalizedReason,
                actor,
                clock.instant());
    if (writeTx != null) {
      writeTx.executeWithoutResult(status -> audit.run());
    } else {
      audit.run();
    }
    return evictedCount;
  }
}
