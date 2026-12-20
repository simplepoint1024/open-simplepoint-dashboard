/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.boot.starter.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SimplepointObservabilityAutoConfigurationTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(SimplepointObservabilityAutoConfiguration.class));

  @Test
  void registersApplicationCommonTagMeterFilter() {
    contextRunner
        .withPropertyValues(
            "spring.application.name=workflow",
            "simplepoint.observability.environment=prod")
        .run(
            context -> {
              assertThat(context).hasBean("simplepointApplicationTagMeterFilter");
              final MeterFilter filter =
                  context.getBean("simplepointApplicationTagMeterFilter", MeterFilter.class);
              final SimpleMeterRegistry registry = new SimpleMeterRegistry();
              registry.config().meterFilter(filter);
              final Counter counter = registry.counter("simplepoint.test.requests");
              counter.increment();

              assertThat(counter.getId().getTag("application")).isEqualTo("workflow");
              assertThat(counter.getId().getTag("environment")).isEqualTo("prod");
            });
  }

  @Test
  void disablesAutoConfigurationWhenPropertyIsFalse() {
    contextRunner
        .withPropertyValues("simplepoint.observability.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean("simplepointApplicationTagMeterFilter"));
  }
}
