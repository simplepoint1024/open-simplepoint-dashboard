package org.simplepoint.plugin.registry.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginHealthResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Performs bounded, SSRF-guarded health probes for Tier 2 remote extension services ({@code GET
 * /_simplepoint/plugin/health}) and summarizes local health for Tier 1/Tier 3 plugins.
 */
@Component
class PluginRemoteHealthChecker {

  static final String HEALTH_PATH = "/_simplepoint/plugin/health";
  private static final Logger LOG = LoggerFactory.getLogger(PluginRemoteHealthChecker.class);

  private final PluginEndpointSafetyGuard safetyGuard;
  private final PluginRegistryProperties properties;
  private final HealthProbeClient probeClient;
  private final Clock clock;

  @Autowired
  PluginRemoteHealthChecker(
      final PluginEndpointSafetyGuard safetyGuard, final PluginRegistryProperties properties) {
    this(safetyGuard, properties, defaultHttpProbeClient(properties), Clock.systemUTC());
  }

  PluginRemoteHealthChecker(
      final PluginEndpointSafetyGuard safetyGuard,
      final PluginRegistryProperties properties,
      final HealthProbeClient probeClient,
      final Clock clock) {
    this.safetyGuard = safetyGuard;
    this.properties = properties;
    this.probeClient = probeClient;
    this.clock = clock;
  }

  PluginHealthResult check(final PluginCatalogEntity entity) {
    Instant now = clock.instant();
    PluginTier tier = PluginTier.valueOf(entity.getTier());
    PlatformPluginStatus status = PlatformPluginStatus.valueOf(entity.getPlatformStatus());
    if (tier != PluginTier.REMOTE_SERVICE) {
      boolean healthy = status == PlatformPluginStatus.ENABLED || status == PlatformPluginStatus.INSTALLED;
      return new PluginHealthResult(
          entity.getPluginId(),
          tier,
          status,
          healthy,
          entity.getHttpNamespace(),
          null,
          0L,
          healthy ? "内置/声明式插件状态正常" : "插件当前未处于启用状态: " + status,
          now);
    }

    String normalizedBase = safetyGuard.validateAndNormalize(entity.getRemoteEndpoint());
    String healthUrl = normalizedBase + HEALTH_PATH;
    long startNanos = System.nanoTime();
    try {
      ProbeResponse response = probeClient.probe(URI.create(healthUrl), properties.getRemoteHealthTimeoutMs());
      long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
      boolean healthy = response.statusCode() >= 200 && response.statusCode() < 300;
      String message =
          healthy
              ? "远程插件健康探针正常 (HTTP " + response.statusCode() + ")"
              : "远程插件健康探针返回异常状态码: HTTP " + response.statusCode();
      return new PluginHealthResult(
          entity.getPluginId(),
          tier,
          status,
          healthy,
          healthUrl,
          response.statusCode(),
          latencyMs,
          message,
          clock.instant());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
      return new PluginHealthResult(
          entity.getPluginId(),
          tier,
          status,
          false,
          healthUrl,
          null,
          latencyMs,
          "远程插件健康探测被中断",
          clock.instant());
    } catch (IOException ex) {
      LOG.warn("Remote plugin health probe failed for {}: {}", entity.getPluginId(), ex.getMessage());
      long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
      return new PluginHealthResult(
          entity.getPluginId(),
          tier,
          status,
          false,
          healthUrl,
          null,
          latencyMs,
          "远程插件不可达或连接超时",
          clock.instant());
    }
  }

  private static HealthProbeClient defaultHttpProbeClient(
      final PluginRegistryProperties properties) {
    HttpClient client =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(properties.getRemoteHealthTimeoutMs()))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    return (uri, timeoutMs) -> {
      HttpRequest request =
          HttpRequest.newBuilder(uri)
              .timeout(Duration.ofMillis(timeoutMs))
              .header("Accept", "application/json")
              .GET()
              .build();
      HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
      return new ProbeResponse(response.statusCode());
    };
  }

  @FunctionalInterface
  interface HealthProbeClient {
    ProbeResponse probe(URI uri, int timeoutMs) throws IOException, InterruptedException;
  }

  record ProbeResponse(int statusCode) {}
}
