package org.simplepoint.plugin.infra.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** System-level service discovery monitor, Actuator metrics proxy, and 3-layer route inspector. */
public interface InfraServiceMonitorService {

  /** Server-paginated service inventory from the active or specified registry provider. */
  Page<ServiceSummaryView> queryServices(
      @Nullable String providerCode, Map<String, String> filters, Pageable pageable);

  /** Lists concrete instances for a given logical service. */
  List<ServiceInstanceView> listInstances(@Nullable String providerCode, String serviceId);

  /** Probes live Actuator health and JVM metrics for a concrete service instance. */
  ServiceInstanceMetricsView probeInstanceMetrics(
      @Nullable String providerCode, String serviceId, String instanceId);

  /** Server-paginated 3-layer service-held routes view (RPC, HTTP, Gateway). */
  Page<ServiceRouteEntryView> queryRoutes(
      @Nullable String providerCode,
      @Nullable RouteLayer layer,
      @Nullable String serviceId,
      Map<String, String> filters,
      Pageable pageable);

  /** Evicts local Service Router discovery caches and records an operational audit entry. */
  int refreshRouteCache(String reason);
}
