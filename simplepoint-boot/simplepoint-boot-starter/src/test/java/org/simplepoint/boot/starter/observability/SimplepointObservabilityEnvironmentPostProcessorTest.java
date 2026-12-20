/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.boot.starter.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class SimplepointObservabilityEnvironmentPostProcessorTest {

  private final SimplepointObservabilityEnvironmentPostProcessor postProcessor =
      new SimplepointObservabilityEnvironmentPostProcessor();

  @Test
  void appliesSafeProductionDefaultsAndDisablesOtlpByDefault() {
    final StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(new MapPropertySource("test", Map.of("spring.application.name", "common")));

    postProcessor.postProcessEnvironment(environment, new SpringApplication());

    assertThat(environment.getProperty("management.endpoints.web.exposure.include"))
        .isEqualTo("health,info,prometheus,metrics");
    assertThat(environment.getProperty("management.otlp.tracing.export.enabled"))
        .isEqualTo("false");
    assertThat(environment.getProperty("management.opentelemetry.tracing.export.enabled"))
        .isEqualTo("false");
    assertThat(environment.getProperty("management.otlp.metrics.export.enabled"))
        .isEqualTo("false");
    assertThat(environment.getProperty("management.metrics.tags.application")).isEqualTo("common");
    assertThat(environment.getProperty("management.tracing.propagation.type")).isEqualTo("w3c");
  }

  @Test
  void augmentsServiceMetricsExposureWithPrometheusWithoutExposingSensitiveEndpoints() {
    final StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "service",
                Map.of(
                    "spring.application.name",
                    "host",
                    "management.endpoints.web.exposure.include",
                    "health,info,metrics,gateway")));

    postProcessor.postProcessEnvironment(environment, new SpringApplication());

    assertThat(environment.getProperty("management.endpoints.web.exposure.include"))
        .isEqualTo("health,info,metrics,gateway,prometheus");
  }

  @Test
  void respectsExplicitRestrictedHealthOnlyOrExcludedPrometheusConfig() {
    final StandardEnvironment healthOnly = new StandardEnvironment();
    healthOnly
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "restricted", Map.of("management.endpoints.web.exposure.include", "health")));
    postProcessor.postProcessEnvironment(healthOnly, new SpringApplication());
    assertThat(healthOnly.getProperty("management.endpoints.web.exposure.include"))
        .isEqualTo("health");

    final StandardEnvironment excluded = new StandardEnvironment();
    excluded
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "excluded",
                Map.of(
                    "management.endpoints.web.exposure.include",
                    "health,info,metrics",
                    "management.endpoints.web.exposure.exclude",
                    "prometheus")));
    postProcessor.postProcessEnvironment(excluded, new SpringApplication());
    assertThat(excluded.getProperty("management.endpoints.web.exposure.include"))
        .isEqualTo("health,info,metrics");
  }

  @Test
  void enablesOtlpTracingExportWhenEndpointOrOptInFlagIsProvided() {
    final StandardEnvironment withEndpoint = new StandardEnvironment();
    withEndpoint
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "otel-env", Map.of("OTEL_EXPORTER_OTLP_ENDPOINT", "http://otel-collector:4318")));
    postProcessor.postProcessEnvironment(withEndpoint, new SpringApplication());

    assertThat(withEndpoint.getProperty("management.otlp.tracing.export.enabled"))
        .isEqualTo("true");
    assertThat(withEndpoint.getProperty("management.opentelemetry.tracing.export.enabled"))
        .isEqualTo("true");
    assertThat(withEndpoint.getProperty("management.otlp.tracing.endpoint"))
        .isEqualTo("http://otel-collector:4318/v1/traces");

    final StandardEnvironment explicitlyDisabled = new StandardEnvironment();
    explicitlyDisabled
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "otel-disabled",
                Map.of(
                    "OTEL_EXPORTER_OTLP_ENDPOINT",
                    "http://otel-collector:4318",
                    "SIMPLEPOINT_OTEL_ENABLED",
                    "false")));
    postProcessor.postProcessEnvironment(explicitlyDisabled, new SpringApplication());

    assertThat(explicitlyDisabled.getProperty("management.otlp.tracing.export.enabled"))
        .isEqualTo("false");

    final StandardEnvironment explicitlyEnabled = new StandardEnvironment();
    explicitlyEnabled
        .getPropertySources()
        .addFirst(new MapPropertySource("otel-flag", Map.of("SIMPLEPOINT_OTEL_ENABLED", "true")));
    postProcessor.postProcessEnvironment(explicitlyEnabled, new SpringApplication());

    assertThat(explicitlyEnabled.getProperty("management.otlp.tracing.export.enabled"))
        .isEqualTo("true");
  }
}
