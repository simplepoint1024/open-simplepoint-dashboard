package org.simplepoint.plugin.infra.service;

import com.simplepoint.service.router.config.ServiceRouterProperties;
import com.simplepoint.service.router.metadata.RoutedServiceMetadata;
import com.simplepoint.service.router.metrics.ServiceRouterMetricsRegistry;
import com.simplepoint.service.router.metrics.ServiceRouterMetricsRegistry.RouteCallMetrics;
import com.simplepoint.service.router.registry.CapabilityRegistry;
import com.simplepoint.service.router.registry.LocalRoutedService;
import com.simplepoint.service.router.registry.LocalServiceRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.spi.ServiceRouteInspector;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Layer 1 route inspector exposing Service Router RPC capabilities, explicit route overrides,
 * remote instance advertisements, and live invocation statistics.
 */
@Component
class RpcRouteInspector implements ServiceRouteInspector {

  private final @Nullable CapabilityRegistry capabilityRegistry;
  private final @Nullable LocalServiceRegistry localServiceRegistry;
  private final @Nullable ServiceRouterProperties routerProperties;
  private final @Nullable ServiceRouterMetricsRegistry metricsRegistry;
  private final @Nullable Environment environment;

  RpcRouteInspector(
      final @Nullable ObjectProvider<CapabilityRegistry> capabilityRegistryProvider,
      final @Nullable ObjectProvider<LocalServiceRegistry> localServiceRegistryProvider,
      final @Nullable ObjectProvider<ServiceRouterProperties> routerPropertiesProvider,
      final @Nullable ObjectProvider<ServiceRouterMetricsRegistry> metricsRegistryProvider,
      final @Nullable Environment environment) {
    this.capabilityRegistry =
        capabilityRegistryProvider == null ? null : capabilityRegistryProvider.getIfAvailable();
    this.localServiceRegistry =
        localServiceRegistryProvider == null ? null : localServiceRegistryProvider.getIfAvailable();
    this.routerProperties =
        routerPropertiesProvider == null ? null : routerPropertiesProvider.getIfAvailable();
    this.metricsRegistry =
        metricsRegistryProvider == null ? null : metricsRegistryProvider.getIfAvailable();
    this.environment = environment;
  }

  @Override
  public RouteLayer layer() {
    return RouteLayer.RPC;
  }

  @Override
  public List<ServiceRouteEntryView> inspect(
      final List<ServiceInstanceView> instances,
      final @Nullable String serviceId,
      final @Nullable String keyword) {
    Map<String, List<RouteCallMetrics>> metricsByCap = new LinkedHashMap<>();
    if (metricsRegistry != null) {
      for (RouteCallMetrics metric : metricsRegistry.snapshot()) {
        metricsByCap.computeIfAbsent(metric.capability(), ignored -> new ArrayList<>()).add(metric);
      }
    }
    Map<String, String> overrides =
        routerProperties == null || routerProperties.getRoutes() == null
            ? Map.of()
            : routerProperties.getRoutes();
    String localApp =
        environment == null
            ? "simplepoint-standalone"
            : environment.getProperty("spring.application.name", "simplepoint-standalone");

    Map<String, ServiceRouteEntryView> routes = new LinkedHashMap<>();
    Set<String> localCaps = new LinkedHashSet<>();
    if (localServiceRegistry != null) {
      for (LocalRoutedService svc : localServiceRegistry.all()) {
        addCapability(localCaps, svc.metadata());
      }
    }
    if (capabilityRegistry != null) {
      for (RoutedServiceMetadata meta : capabilityRegistry.capabilities()) {
        addCapability(localCaps, meta);
      }
    }
    for (String cap : localCaps) {
      String target = overrides.getOrDefault(cap, localApp);
      boolean overrideActive = overrides.containsKey(cap);
      routes.put(
          localApp + "|" + cap,
          buildEntry(localApp, cap, target, "LOCAL_PROVIDER", overrideActive, metricsByCap.get(cap)));
    }
    for (ServiceInstanceView instance : instances) {
      for (String cap : instance.capabilities()) {
        String target = overrides.getOrDefault(cap, instance.serviceId());
        boolean overrideActive = overrides.containsKey(cap);
        routes.putIfAbsent(
            instance.serviceId() + "|" + cap,
            buildEntry(
                instance.serviceId(),
                cap,
                target,
                "REGISTRY_METADATA",
                overrideActive,
                metricsByCap.get(cap)));
      }
    }
    for (Map.Entry<String, String> override : overrides.entrySet()) {
      String key = override.getValue() + "|" + override.getKey();
      routes.putIfAbsent(
          key,
          buildEntry(
              override.getValue(),
              override.getKey(),
              override.getValue(),
              "EXPLICIT_OVERRIDE",
              true,
              metricsByCap.get(override.getKey())));
    }

    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    return routes.values().stream()
        .filter(
            r ->
                serviceId == null
                    || serviceId.isBlank()
                    || serviceId.equalsIgnoreCase(r.serviceId())
                    || serviceId.equalsIgnoreCase(r.target()))
        .filter(
            r ->
                kw.isEmpty()
                    || r.routeKey().toLowerCase(Locale.ROOT).contains(kw)
                    || r.serviceId().toLowerCase(Locale.ROOT).contains(kw)
                    || r.target().toLowerCase(Locale.ROOT).contains(kw))
        .toList();
  }

  private static ServiceRouteEntryView buildEntry(
      final String serviceId,
      final String capability,
      final String target,
      final String source,
      final boolean overrideActive,
      final @Nullable List<RouteCallMetrics> metrics) {
    long totalCalls = 0L;
    long failedCalls = 0L;
    double weightedLatency = 0.0;
    String lastError = null;
    if (metrics != null) {
      for (RouteCallMetrics metric : metrics) {
        totalCalls += metric.totalCalls();
        failedCalls += metric.failedCalls();
        weightedLatency += metric.avgLatencyMs() * metric.totalCalls();
        if (metric.lastErrorCode() != null) {
          lastError = metric.lastErrorCode();
        }
      }
    }
    double avgLatency = totalCalls == 0 ? 0.0 : Math.round((weightedLatency / totalCalls) * 100.0) / 100.0;
    return new ServiceRouteEntryView(
        RouteLayer.RPC,
        serviceId,
        capability,
        target,
        "RPC",
        source,
        overrideActive,
        totalCalls,
        failedCalls,
        avgLatency,
        lastError);
  }

  private static void addCapability(
      final Set<String> target, final @Nullable RoutedServiceMetadata meta) {
    if (meta == null || meta.name() == null || meta.name().isBlank()) {
      return;
    }
    String ver = meta.version() == null ? "" : meta.version().trim();
    target.add(ver.isEmpty() ? meta.name().trim() : meta.name().trim() + ":" + ver);
  }
}
