/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.boot.starter.observability;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Production observability configuration properties for Prometheus metrics and OpenTelemetry tracing.
 */
@ConfigurationProperties(prefix = "simplepoint.observability")
public class SimplepointObservabilityProperties {

  private boolean enabled = true;

  private boolean autoExposePrometheus = true;

  private String applicationTag;

  private String environment;

  private Otel otel = new Otel();

  /**
   * Returns whether SimplePoint observability auto-configuration is enabled.
   *
   * @return {@code true} if enabled
   */
  public boolean isEnabled() {
    return enabled;
  }

  /**
   * Sets whether SimplePoint observability auto-configuration is enabled.
   *
   * @param enabled enable flag
   */
  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
  }

  /**
   * Returns whether {@code prometheus} is automatically appended when {@code metrics} is exposed.
   *
   * @return {@code true} if Prometheus scrape endpoint should be auto-exposed
   */
  public boolean isAutoExposePrometheus() {
    return autoExposePrometheus;
  }

  /**
   * Sets whether {@code prometheus} is automatically appended when {@code metrics} is exposed.
   *
   * @param autoExposePrometheus auto-expose flag
   */
  public void setAutoExposePrometheus(final boolean autoExposePrometheus) {
    this.autoExposePrometheus = autoExposePrometheus;
  }

  /**
   * Returns an explicit override for the {@code application} metric common tag.
   *
   * @return application tag override, or {@code null} to use {@code spring.application.name}
   */
  public String getApplicationTag() {
    return applicationTag;
  }

  /**
   * Sets an explicit override for the {@code application} metric common tag.
   *
   * @param applicationTag application tag override
   */
  public void setApplicationTag(final String applicationTag) {
    this.applicationTag = applicationTag;
  }

  /**
   * Returns an optional deployment environment metric tag (for example {@code prod} or {@code staging}).
   *
   * @return deployment environment tag
   */
  public String getEnvironment() {
    return environment;
  }

  /**
   * Sets an optional deployment environment metric tag.
   *
   * @param environment deployment environment tag
   */
  public void setEnvironment(final String environment) {
    this.environment = environment;
  }

  /**
   * Returns OpenTelemetry OTLP export settings.
   *
   * @return OTel settings
   */
  public Otel getOtel() {
    return otel;
  }

  /**
   * Sets OpenTelemetry OTLP export settings.
   *
   * @param otel OTel settings
   */
  public void setOtel(final Otel otel) {
    this.otel = otel == null ? new Otel() : otel;
  }

  /**
   * Opt-in OpenTelemetry OTLP exporter settings.
   */
  public static class Otel {

    private boolean enabled;

    private String endpoint;

    private double samplingProbability = 0.1d;

    /**
     * Returns whether OTLP tracing export is explicitly enabled.
     *
     * @return {@code true} if enabled
     */
    public boolean isEnabled() {
      return enabled;
    }

    /**
     * Sets whether OTLP tracing export is explicitly enabled.
     *
     * @param enabled enable flag
     */
    public void setEnabled(final boolean enabled) {
      this.enabled = enabled;
    }

    /**
     * Returns the configured OTLP collector endpoint.
     *
     * @return OTLP collector endpoint
     */
    public String getEndpoint() {
      return endpoint;
    }

    /**
     * Sets the configured OTLP collector endpoint.
     *
     * @param endpoint OTLP collector endpoint
     */
    public void setEndpoint(final String endpoint) {
      this.endpoint = endpoint;
    }

    /**
     * Returns the default trace sampling probability.
     *
     * @return sampling probability between {@code 0.0} and {@code 1.0}
     */
    public double getSamplingProbability() {
      return samplingProbability;
    }

    /**
     * Sets the default trace sampling probability.
     *
     * @param samplingProbability sampling probability between {@code 0.0} and {@code 1.0}
     */
    public void setSamplingProbability(final double samplingProbability) {
      this.samplingProbability = samplingProbability;
    }
  }
}
