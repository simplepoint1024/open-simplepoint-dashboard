package com.simplepoint.service.router.routing;

import com.simplepoint.service.router.config.ServiceRouterProperties;
import com.simplepoint.service.router.exception.AmbiguousServiceProviderException;
import com.simplepoint.service.router.metadata.RoutedServiceMetadata;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.util.StringUtils;

/**
 * Service discovery backed by Spring Cloud {@link DiscoveryClient}.
 */
public class DiscoveryClientServiceDiscovery implements ServiceDiscovery {

  private static final String CAPABILITIES_METADATA = "sp-router-capabilities";

  private static final String MAPPINGS_METADATA = "sp-router-mappings";

  private static final String VERSION_SEPARATOR = ":";

  private static final int MAX_CACHE_ENTRIES = 1024;

  private final DiscoveryClient discoveryClient;

  private final ServiceRouterProperties properties;

  private final LongSupplier nanoTimeSource;

  private final ConcurrentHashMap<String, CachedRoutes> routeCache = new ConcurrentHashMap<>();

  /**
   * Creates discovery backed by Spring Cloud DiscoveryClient.
   *
   * @param discoveryClient Spring Cloud discovery client
   * @param properties router properties
   */
  public DiscoveryClientServiceDiscovery(
      final DiscoveryClient discoveryClient,
      final ServiceRouterProperties properties
  ) {
    this(discoveryClient, properties, System::nanoTime);
  }

  /**
   * Creates discovery with a deterministic monotonic clock source for testing TTL expiry.
   *
   * @param discoveryClient Spring Cloud discovery client
   * @param properties router properties
   * @param nanoTimeSource monotonic nanosecond clock
   */
  public DiscoveryClientServiceDiscovery(
      final DiscoveryClient discoveryClient,
      final ServiceRouterProperties properties,
      final LongSupplier nanoTimeSource
  ) {
    this.discoveryClient = discoveryClient;
    this.properties = properties;
    this.nanoTimeSource = nanoTimeSource == null ? System::nanoTime : nanoTimeSource;
  }

  @Override
  public List<ServiceRoute> discover(final RoutedServiceMetadata service) {
    Duration ttl = properties.getDiscovery() == null ? null : properties.getDiscovery().getCacheTtl();
    long ttlNanos = ttl == null ? 0L : ttl.toNanos();
    if (ttlNanos <= 0L) {
      return discoverFresh(service);
    }
    String key = routeKey(service);
    long now = nanoTimeSource.getAsLong();
    CachedRoutes cached = routeCache.get(key);
    if (cached != null && now < cached.expiresAtNanos()) {
      return cached.routes();
    }
    List<ServiceRoute> fresh = discoverFresh(service);
    if (routeCache.size() >= MAX_CACHE_ENTRIES) {
      routeCache.clear();
    }
    routeCache.put(key, new CachedRoutes(fresh, now + ttlNanos));
    return fresh;
  }

  /** Evicts all cached service discovery entries immediately. */
  public void invalidateCache() {
    routeCache.clear();
  }

  /** Returns the current number of cached capability route entries. */
  public int cachedRouteCount() {
    return routeCache.size();
  }

  private List<ServiceRoute> discoverFresh(final RoutedServiceMetadata service) {
    return resolveInstances(service).stream()
        .filter(instance -> supports(instance, service))
        .map(instance -> new ServiceRoute(
            instance.getServiceId(),
            instance.getInstanceId(),
            instance.getUri(),
            instance.getMetadata()
        ))
        .toList();
  }

  private record CachedRoutes(List<ServiceRoute> routes, long expiresAtNanos) {}

  private List<ServiceInstance> resolveInstances(final RoutedServiceMetadata service) {
    String serviceRouteKey = routeKey(service);
    String routeByVersion = properties.getRoutes().get(serviceRouteKey);
    if (routeByVersion != null && !routeByVersion.isBlank()) {
      return discoveryClient.getInstances(routeByVersion);
    }

    String routeByService = properties.getRoutes().get(service.name());
    if (routeByService != null && !routeByService.isBlank()) {
      return discoveryClient.getInstances(routeByService);
    }

    Map<String, List<ServiceInstance>> candidates = new TreeMap<>();
    // Inspect both advertisement forms together. A mapping must not silently hide another owner.
    for (String serviceId : new TreeSet<>(discoveryClient.getServices())) {
      List<ServiceInstance> instances = discoveryClient.getInstances(serviceId);
      boolean advertised = instances.stream().anyMatch(instance -> supports(instance, service)
          && (isMappedInstance(instance.getMetadata(), serviceRouteKey, serviceId)
              || isCapableInstance(instance.getMetadata(), serviceRouteKey)));
      if (advertised) {
        candidates.put(serviceId, instances);
      }
    }
    if (candidates.size() > 1) {
      throw new AmbiguousServiceProviderException(
          service.name(), service.version(), candidates.keySet());
    }
    return candidates.isEmpty()
        ? discoveryClient.getInstances(defaultServiceId(service.name()))
        : candidates.values().iterator().next();
  }

  private static boolean supports(final ServiceInstance instance, final RoutedServiceMetadata service) {
    Map<String, String> metadata = instance.getMetadata();
    if (metadata == null) {
      return true;
    }
    List<String> capabilities = collectChunkedEntries(metadata, CAPABILITIES_METADATA);
    if (capabilities.isEmpty()) {
      return true;
    }
    String expected = service.name() + VERSION_SEPARATOR + service.version();
    return capabilities.contains(expected);
  }

  private static boolean isMappedInstance(
      final Map<String, String> metadata, final String routeKey, final String serviceId) {
    if (metadata == null) {
      return false;
    }
    List<String> mappings = collectChunkedEntries(metadata, MAPPINGS_METADATA);
    if (mappings.isEmpty()) {
      return false;
    }
    for (String mapping : mappings) {
      String[] parts = mapping.split("=", 2);
      if (parts.length == 2 && routeKey.equals(parts[0].trim())
          && serviceId.equals(parts[1].trim())) {
        return true;
      }
    }
    return false;
  }

  private static boolean isCapableInstance(final Map<String, String> metadata, final String routeKey) {
    if (metadata == null) {
      return false;
    }
    return collectChunkedEntries(metadata, CAPABILITIES_METADATA).contains(routeKey);
  }

  private static List<String> collectChunkedEntries(
      final Map<String, String> metadata, final String baseKey) {
    String prefix = baseKey + "-";
    List<String> entries = new java.util.ArrayList<>();
    for (String key : new TreeSet<>(metadata.keySet())) {
      if (!baseKey.equals(key) && !key.startsWith(prefix)) {
        continue;
      }
      String raw = metadata.get(key);
      if (!StringUtils.hasText(raw)) {
        continue;
      }
      for (String token : raw.split(",")) {
        String trimmed = token.trim();
        if (!trimmed.isEmpty()) {
          entries.add(trimmed);
        }
      }
    }
    return entries;
  }

  private static String routeKey(final RoutedServiceMetadata service) {
    return service.name() + VERSION_SEPARATOR + service.version();
  }

  private static String defaultServiceId(final String serviceName) {
    int separator = serviceName.indexOf('.');
    if (separator <= 0) {
      return serviceName;
    }
    return serviceName.substring(0, separator);
  }
}
