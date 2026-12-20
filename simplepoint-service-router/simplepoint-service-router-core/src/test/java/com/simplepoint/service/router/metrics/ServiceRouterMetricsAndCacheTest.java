package com.simplepoint.service.router.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.simplepoint.service.router.config.ServiceRouterProperties;
import com.simplepoint.service.router.metadata.RoutedServiceMetadata;
import com.simplepoint.service.router.routing.DiscoveryClientServiceDiscovery;
import com.simplepoint.service.router.routing.ServiceRoute;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

/** Verifies lightweight RPC call metrics and discovery cache TTL / invalidation semantics. */
class ServiceRouterMetricsAndCacheTest {

  @Test
  void metricsRegistryAggregatesCallCountsLatencyAndLastError() {
    ServiceRouterMetricsRegistry registry = new ServiceRouterMetricsRegistry();
    registry.record("audit.query:1", "list()", "auditing", false, true, 2_000_000L, null);
    registry.record(
        "audit.query:1", "list()", "auditing", false, false, 4_000_000L, "HttpServerErrorException");
    registry.record("identity.contacts:1", "find()", "local", true, true, 1_000_000L, null);

    List<ServiceRouterMetricsRegistry.RouteCallMetrics> snapshot = registry.snapshot();
    assertThat(snapshot).hasSize(2);
    ServiceRouterMetricsRegistry.RouteCallMetrics top = snapshot.getFirst();
    assertThat(top.capability()).isEqualTo("audit.query:1");
    assertThat(top.totalCalls()).isEqualTo(2L);
    assertThat(top.successCalls()).isEqualTo(1L);
    assertThat(top.failedCalls()).isEqualTo(1L);
    assertThat(top.avgLatencyMs()).isEqualTo(3.0);
    assertThat(top.lastErrorCode()).isEqualTo("HttpServerErrorException");
    assertThat(top.lastInvokedAt()).isNotNull();

    registry.clear();
    assertThat(registry.snapshot()).isEmpty();
  }

  @Test
  void discoveryCacheHonorsCacheTtlAndExplicitInvalidation() {
    AtomicInteger calls = new AtomicInteger();
    AtomicLong clockNanos = new AtomicLong(1_000_000_000L);
    DiscoveryClient client =
        new DiscoveryClient() {
          @Override
          public String description() {
            return "counting";
          }

          @Override
          public List<ServiceInstance> getInstances(final String serviceId) {
            calls.incrementAndGet();
            return List.of(
                new ServiceInstance() {
                  @Override
                  public String getServiceId() {
                    return serviceId;
                  }

                  @Override
                  public String getInstanceId() {
                    return serviceId + "-" + calls.get();
                  }

                  @Override
                  public String getHost() {
                    return "127.0.0.1";
                  }

                  @Override
                  public int getPort() {
                    return 8080;
                  }

                  @Override
                  public boolean isSecure() {
                    return false;
                  }

                  @Override
                  public URI getUri() {
                    return URI.create("http://127.0.0.1:8080");
                  }

                  @Override
                  public Map<String, String> getMetadata() {
                    return Map.of("sp-router-capabilities", "sample.Ping:1");
                  }
                });
          }

          @Override
          public List<String> getServices() {
            return List.of("sample");
          }
        };

    ServiceRouterProperties properties = new ServiceRouterProperties();
    properties.getDiscovery().setCacheTtl(Duration.ofSeconds(5));
    DiscoveryClientServiceDiscovery discovery =
        new DiscoveryClientServiceDiscovery(client, properties, clockNanos::get);
    RoutedServiceMetadata service =
        new RoutedServiceMetadata(
            "org.sample.Ping", "sample.Ping", "1", 3000L, 0, "", List.of());

    List<ServiceRoute> first = discovery.discover(service);
    List<ServiceRoute> second = discovery.discover(service);
    assertThat(calls.get()).isEqualTo(1);
    assertThat(discovery.cachedRouteCount()).isEqualTo(1);
    assertThat(second.getFirst().instanceId()).isEqualTo(first.getFirst().instanceId());

    // Advance clock past TTL -> refreshes from DiscoveryClient
    clockNanos.addAndGet(Duration.ofSeconds(6).toNanos());
    List<ServiceRoute> afterExpiry = discovery.discover(service);
    assertThat(calls.get()).isEqualTo(2);
    assertThat(afterExpiry.getFirst().instanceId()).isNotEqualTo(first.getFirst().instanceId());

    // Manual invalidation immediately forces fresh lookup
    discovery.invalidateCache();
    assertThat(discovery.cachedRouteCount()).isZero();
    discovery.discover(service);
    assertThat(calls.get()).isEqualTo(3);
  }
}
