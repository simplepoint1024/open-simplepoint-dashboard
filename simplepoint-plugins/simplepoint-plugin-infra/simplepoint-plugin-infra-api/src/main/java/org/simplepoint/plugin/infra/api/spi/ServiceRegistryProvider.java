package org.simplepoint.plugin.infra.api.spi;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRegistryType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;

/**
 * Extensible SPI for service registry discovery and instance health/metrics probing.
 *
 * <p>First-party adapters cover Consul and Local Standalone; Nacos, Eureka, and Kubernetes plug in
 * by implementing this interface.
 */
public interface ServiceRegistryProvider {

  /** Service registry backend type handled by this adapter. */
  ServiceRegistryType registryType();

  /** Human-readable adapter label. */
  String displayName();

  /** Tests connectivity against the registry backend. */
  ProviderConnectionTestResult testConnection(ProviderRuntimeConfig config);

  /** Lists discovered logical services and their instances. */
  List<ServiceSummaryView> listServices(ProviderRuntimeConfig config, @Nullable String keyword);

  /** Lists instances for a single logical service. */
  List<ServiceInstanceView> listInstances(ProviderRuntimeConfig config, String serviceId);

  /** Probes live Actuator health & JVM metrics for a specific service instance. */
  ServiceInstanceMetricsView probeInstanceMetrics(
      ProviderRuntimeConfig config, ServiceInstanceView instance);
}
