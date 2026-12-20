/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.boot.starter.observability;

import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.config.MeterFilter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Spring Boot auto-configuration that enforces consistent Prometheus metric tagging across all
 * SimplePoint services and standalone deployments.
 */
@AutoConfiguration
@ConditionalOnProperty(
    prefix = "simplepoint.observability",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@EnableConfigurationProperties(SimplepointObservabilityProperties.class)
public class SimplepointObservabilityAutoConfiguration {

  /**
   * Registers a {@link MeterFilter} that attaches {@code application} (and optional
   * {@code environment}) tags to every meter for Prometheus and Grafana filtering.
   *
   * @param environment active Spring environment
   * @param properties SimplePoint observability settings
   * @return common-tag meter filter
   */
  @Bean
  @ConditionalOnClass(MeterFilter.class)
  @ConditionalOnMissingBean(name = "simplepointApplicationTagMeterFilter")
  public MeterFilter simplepointApplicationTagMeterFilter(
      final Environment environment, final SimplepointObservabilityProperties properties) {
    final List<Tag> tags = new ArrayList<>();
    final String appName = resolveApplicationName(environment, properties);
    tags.add(Tag.of("application", appName));
    if (StringUtils.hasText(properties.getEnvironment())) {
      tags.add(Tag.of("environment", properties.getEnvironment().trim()));
    }
    return MeterFilter.commonTags(tags);
  }

  private static String resolveApplicationName(
      final Environment environment, final SimplepointObservabilityProperties properties) {
    if (StringUtils.hasText(properties.getApplicationTag())) {
      return properties.getApplicationTag().trim();
    }
    final String springName = environment.getProperty("spring.application.name");
    if (StringUtils.hasText(springName)) {
      return springName.trim();
    }
    return SimplepointObservabilityEnvironmentPostProcessor.DEFAULT_APPLICATION_NAME;
  }
}
