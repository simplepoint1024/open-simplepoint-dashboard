package org.simplepoint.plugin.infra.service;

import com.simplepoint.service.router.metadata.RoutedServiceMetadata;
import com.simplepoint.service.router.registry.CapabilityRegistry;
import com.simplepoint.service.router.registry.LocalRoutedService;
import com.simplepoint.service.router.registry.LocalServiceRegistry;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.net.InetAddress;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRegistryType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.api.spi.ServiceRegistryProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * First-party {@link ServiceRegistryProvider} exposing the live local JVM service instance and
 * exported capabilities so standalone deployments work out of the box without Consul.
 */
@Component
class LocalStandaloneRegistryAdapter implements ServiceRegistryProvider {

  private final @Nullable Environment environment;
  private final @Nullable CapabilityRegistry capabilityRegistry;
  private final @Nullable LocalServiceRegistry localServiceRegistry;

  LocalStandaloneRegistryAdapter(
      final @Nullable Environment environment,
      final @Nullable ObjectProvider<CapabilityRegistry> capabilityRegistryProvider,
      final @Nullable ObjectProvider<LocalServiceRegistry> localServiceRegistryProvider) {
    this.environment = environment;
    this.capabilityRegistry =
        capabilityRegistryProvider == null ? null : capabilityRegistryProvider.getIfAvailable();
    this.localServiceRegistry =
        localServiceRegistryProvider == null ? null : localServiceRegistryProvider.getIfAvailable();
  }

  @Override
  public ServiceRegistryType registryType() {
    return ServiceRegistryType.LOCAL_STANDALONE;
  }

  @Override
  public String displayName() {
    return "本地单机运行时 (Local Standalone)";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    return new ProviderConnectionTestResult(
        config.code(),
        registryType().name(),
        HealthStatus.UP,
        1L,
        "本地单机服务实例自省正常",
        Instant.now());
  }

  @Override
  public List<ServiceSummaryView> listServices(
      final ProviderRuntimeConfig config, final @Nullable String keyword) {
    ServiceInstanceView local = buildLocalInstance();
    if (keyword != null
        && !keyword.isBlank()
        && !local.serviceId().toLowerCase(Locale.ROOT).contains(keyword.trim().toLowerCase(Locale.ROOT))) {
      return List.of();
    }
    return List.of(
        new ServiceSummaryView(
            local.serviceId(),
            HealthStatus.UP,
            1,
            1,
            local.capabilities().size(),
            registryType().name(),
            List.of("local", "jvm"),
            List.of(local)));
  }

  @Override
  public List<ServiceInstanceView> listInstances(
      final ProviderRuntimeConfig config, final String serviceId) {
    ServiceInstanceView local = buildLocalInstance();
    if (serviceId != null && !serviceId.isBlank() && !local.serviceId().equals(serviceId)) {
      return List.of();
    }
    return List.of(local);
  }

  @Override
  public ServiceInstanceMetricsView probeInstanceMetrics(
      final ProviderRuntimeConfig config, final ServiceInstanceView instance) {
    MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
    RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
    final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
    final double usedMb =
        Math.round((memory.getHeapMemoryUsage().getUsed() / (1024.0 * 1024.0)) * 10.0) / 10.0;
    long maxBytes = memory.getHeapMemoryUsage().getMax();
    final Double maxMb =
        maxBytes > 0 ? Math.round((maxBytes / (1024.0 * 1024.0)) * 10.0) / 10.0 : null;
    final Double cpuLoad =
        os.getSystemLoadAverage() >= 0
            ? Math.round(os.getSystemLoadAverage() * 100.0) / 100.0
            : null;
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("jvmName", runtime.getVmName());
    details.put("javaVersion", System.getProperty("java.version", "21"));
    details.put("availableProcessors", os.getAvailableProcessors());
    details.put("mode", "LOCAL_STANDALONE");
    return new ServiceInstanceMetricsView(
        instance.serviceId(),
        instance.instanceId(),
        HealthStatus.UP,
        usedMb,
        maxMb,
        cpuLoad,
        runtime.getUptime() / 1000L,
        threads.getThreadCount(),
        details,
        Instant.now());
  }

  private ServiceInstanceView buildLocalInstance() {
    final String serviceId =
        environment == null
            ? "simplepoint-standalone"
            : environment.getProperty("spring.application.name", "simplepoint-standalone");
    final int port =
        environment == null
            ? 8080
            : environment.getProperty("local.server.port", Integer.class,
                environment.getProperty("server.port", Integer.class, 8080));
    String host = "127.0.0.1";
    try {
      host = InetAddress.getLocalHost().getHostAddress();
    } catch (Exception ignored) {
      // Keep loopback fallback
    }
    Set<String> capSet = new LinkedHashSet<>();
    if (localServiceRegistry != null) {
      for (LocalRoutedService svc : localServiceRegistry.all()) {
        addCapability(capSet, svc.metadata());
      }
    }
    if (capabilityRegistry != null) {
      for (RoutedServiceMetadata meta : capabilityRegistry.capabilities()) {
        addCapability(capSet, meta);
      }
    }
    List<String> caps = capSet.stream().sorted().toList();
    Map<String, String> meta = new LinkedHashMap<>();
    if (!caps.isEmpty()) {
      meta.put("sp-router-capabilities", String.join(",", caps));
    }
    meta.put("runtime", "local-jvm");
    return new ServiceInstanceView(
        serviceId,
        serviceId + "-local",
        host,
        port,
        false,
        "http://" + host + ":" + port,
        HealthStatus.UP,
        caps,
        meta);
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
