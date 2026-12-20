/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.boot.starter.observability;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.util.StringUtils;

/**
 * Applies production-safe observability defaults for Prometheus scraping, common application tags,
 * and opt-in OpenTelemetry OTLP trace export.
 *
 * <p>OTLP export stays disabled unless {@code OTEL_EXPORTER_OTLP_ENDPOINT} or
 * {@code SIMPLEPOINT_OTEL_ENABLED=true} is configured so local development, automated tests, and
 * deployments without an OpenTelemetry Collector never emit connection-refused noise.
 */
public class SimplepointObservabilityEnvironmentPostProcessor
    implements EnvironmentPostProcessor, Ordered {

  static final String DEFAULTS_SOURCE_NAME = "simplepointObservabilityDefaults";
  static final String OVERRIDES_SOURCE_NAME = "simplepointObservabilityOverrides";
  static final String DEFAULT_WEB_EXPOSURE = "health,info,prometheus,metrics";
  static final String DEFAULT_APPLICATION_NAME = "simplepoint";
  static final String DEFAULT_SAMPLING_PROBABILITY = "0.1";

  private static final String PROP_OBSERVABILITY_ENABLED = "simplepoint.observability.enabled";
  private static final String PROP_AUTO_EXPOSE_PROMETHEUS =
      "simplepoint.observability.auto-expose-prometheus";
  private static final String PROP_APPLICATION_TAG = "simplepoint.observability.application-tag";
  private static final String PROP_ENVIRONMENT_TAG = "simplepoint.observability.environment";
  private static final String PROP_OTEL_ENABLED = "simplepoint.observability.otel.enabled";
  private static final String PROP_OTEL_ENDPOINT = "simplepoint.observability.otel.endpoint";
  private static final String ENV_SIMPLEPOINT_OTEL_ENABLED = "SIMPLEPOINT_OTEL_ENABLED";
  private static final String ENV_OTEL_EXPORTER_ENDPOINT = "OTEL_EXPORTER_OTLP_ENDPOINT";
  private static final String PROP_OTEL_EXPORTER_ENDPOINT = "otel.exporter.otlp.endpoint";
  private static final String PROP_WEB_EXPOSURE_INCLUDE =
      "management.endpoints.web.exposure.include";
  private static final String PROP_WEB_EXPOSURE_EXCLUDE =
      "management.endpoints.web.exposure.exclude";
  private static final String PROP_OTLP_TRACING_ENABLED = "management.otlp.tracing.export.enabled";
  private static final String PROP_OTEL_TRACING_ENABLED =
      "management.opentelemetry.tracing.export.enabled";
  private static final String PROP_OTLP_TRACING_ENDPOINT = "management.otlp.tracing.endpoint";
  private static final String PROP_OTEL_TRACING_ENDPOINT =
      "management.opentelemetry.tracing.export.otlp.endpoint";
  private static final String PROP_OTLP_METRICS_ENABLED = "management.otlp.metrics.export.enabled";

  @Override
  public void postProcessEnvironment(
      final ConfigurableEnvironment environment, final SpringApplication application) {
    if ("false".equalsIgnoreCase(trimToNull(environment.getProperty(PROP_OBSERVABILITY_ENABLED)))) {
      return;
    }

    final MutablePropertySources sources = environment.getPropertySources();
    final Map<String, Object> defaults = new LinkedHashMap<>();
    final Map<String, Object> overrides = new LinkedHashMap<>();

    defaults.put(PROP_WEB_EXPOSURE_INCLUDE, DEFAULT_WEB_EXPOSURE);
    defaults.put("management.endpoint.health.probes.enabled", "true");
    defaults.put("management.prometheus.metrics.export.enabled", "true");
    defaults.put("management.tracing.propagation.type", "w3c");
    defaults.put("management.tracing.sampling.probability", DEFAULT_SAMPLING_PROBABILITY);

    final String appName = resolveApplicationName(environment);
    defaults.put("management.metrics.tags.application", appName);

    final String deploymentEnv = trimToNull(environment.getProperty(PROP_ENVIRONMENT_TAG));
    if (deploymentEnv != null) {
      defaults.put("management.metrics.tags.environment", deploymentEnv);
    }

    configurePrometheusExposure(environment, overrides);
    configureOtlpExport(environment, defaults);

    if (!overrides.isEmpty()) {
      sources.addFirst(new MapPropertySource(OVERRIDES_SOURCE_NAME, overrides));
    }
    sources.addLast(new MapPropertySource(DEFAULTS_SOURCE_NAME, defaults));
  }

  private void configurePrometheusExposure(
      final ConfigurableEnvironment environment, final Map<String, Object> overrides) {
    if ("false".equalsIgnoreCase(trimToNull(environment.getProperty(PROP_AUTO_EXPOSE_PROMETHEUS)))) {
      return;
    }
    final String existingInclude = trimToNull(environment.getProperty(PROP_WEB_EXPOSURE_INCLUDE));
    if (existingInclude == null) {
      return;
    }
    final Set<String> included = parseEndpointList(existingInclude);
    if (included.contains("*") || included.contains("prometheus") || !included.contains("metrics")) {
      return;
    }
    final Set<String> excluded = parseEndpointList(environment.getProperty(PROP_WEB_EXPOSURE_EXCLUDE));
    if (excluded.contains("*") || excluded.contains("prometheus")) {
      return;
    }
    overrides.put(PROP_WEB_EXPOSURE_INCLUDE, existingInclude + ",prometheus");
  }

  private void configureOtlpExport(
      final ConfigurableEnvironment environment, final Map<String, Object> defaults) {
    final String explicitFlag = firstNonBlank(
        environment.getProperty(PROP_OTEL_ENABLED),
        environment.getProperty(ENV_SIMPLEPOINT_OTEL_ENABLED));
    final String endpoint = firstNonBlank(
        environment.getProperty(PROP_OTEL_ENDPOINT),
        environment.getProperty(PROP_OTLP_TRACING_ENDPOINT),
        environment.getProperty(PROP_OTEL_TRACING_ENDPOINT),
        environment.getProperty(ENV_OTEL_EXPORTER_ENDPOINT),
        environment.getProperty(PROP_OTEL_EXPORTER_ENDPOINT));

    final boolean otelTracingEnabled;
    if ("false".equalsIgnoreCase(explicitFlag)) {
      otelTracingEnabled = false;
    } else if ("true".equalsIgnoreCase(explicitFlag)) {
      otelTracingEnabled = true;
    } else {
      otelTracingEnabled = endpoint != null;
    }

    defaults.put(PROP_OTLP_TRACING_ENABLED, String.valueOf(otelTracingEnabled));
    defaults.put(PROP_OTEL_TRACING_ENABLED, String.valueOf(otelTracingEnabled));
    // Prometheus is the primary metrics scrape pipeline; avoid unsolicited OTLP metric push errors.
    defaults.put(PROP_OTLP_METRICS_ENABLED, "false");

    if (otelTracingEnabled && endpoint != null) {
      final String tracesEndpoint = normalizeTracesEndpoint(endpoint);
      defaults.put(PROP_OTLP_TRACING_ENDPOINT, tracesEndpoint);
      defaults.put(PROP_OTEL_TRACING_ENDPOINT, tracesEndpoint);
    }
  }

  private static String resolveApplicationName(final ConfigurableEnvironment environment) {
    final String configured = firstNonBlank(
        environment.getProperty(PROP_APPLICATION_TAG),
        environment.getProperty("spring.application.name"));
    return configured != null ? configured : DEFAULT_APPLICATION_NAME;
  }

  private static Set<String> parseEndpointList(final String raw) {
    if (!StringUtils.hasText(raw)) {
      return Set.of();
    }
    return Arrays.stream(raw.split(","))
        .map(String::trim)
        .filter(StringUtils::hasText)
        .map(token -> token.toLowerCase(Locale.ROOT))
        .collect(Collectors.toSet());
  }

  private static String normalizeTracesEndpoint(final String endpoint) {
    final String trimmed = endpoint.trim();
    if (trimmed.endsWith("/v1/traces")) {
      return trimmed;
    }
    if (trimmed.endsWith("/")) {
      return trimmed + "v1/traces";
    }
    return trimmed + "/v1/traces";
  }

  private static String firstNonBlank(final String... values) {
    for (String value : values) {
      final String normalized = trimToNull(value);
      if (normalized != null) {
        return normalized;
      }
    }
    return null;
  }

  private static String trimToNull(final String value) {
    if (!StringUtils.hasText(value)) {
      return null;
    }
    return value.trim();
  }

  @Override
  public int getOrder() {
    // Run after Spring Boot loads application/profile config data so defaults never shadow explicit config.
    return ConfigDataEnvironmentPostProcessor.ORDER + 10;
  }
}
