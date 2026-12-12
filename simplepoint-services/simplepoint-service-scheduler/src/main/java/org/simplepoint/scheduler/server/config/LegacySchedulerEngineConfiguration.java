package org.simplepoint.scheduler.server.config;

import javax.sql.DataSource;
import org.simplepoint.platform.composition.ModulePlan;
import org.simplepoint.plugin.scheduler.config.SchedulerEngineFactory;
import org.simplepoint.plugin.scheduler.config.SchedulerProperties;
import org.simplepoint.plugin.scheduler.engine.SchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.service.SchedulerExecutionService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Adapts the standalone microservice single-store host to the shared scheduler engine factory. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnMissingBean(ModulePlan.class)
public class LegacySchedulerEngineConfiguration {

  /** Constructs the db-scheduler backend using the shared factory with explicit properties. */
  @Bean
  public SchedulerDispatchBackend legacySchedulerDispatchBackend(
      final DataSource dataSource,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerExecutionService> executionServiceProvider) {
    return SchedulerEngineFactory.create(dataSource, properties, executionServiceProvider);
  }
}
