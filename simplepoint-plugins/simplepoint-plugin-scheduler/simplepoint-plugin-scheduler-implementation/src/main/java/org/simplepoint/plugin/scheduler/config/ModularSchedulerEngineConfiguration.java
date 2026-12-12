package org.simplepoint.plugin.scheduler.config;

import javax.sql.DataSource;
import org.simplepoint.platform.composition.ModuleCompositionException;
import org.simplepoint.platform.composition.ModulePlan;
import org.simplepoint.platform.composition.ModuleStorageBindings;
import org.simplepoint.plugin.scheduler.engine.DbSchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.engine.SchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.service.SchedulerExecutionService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Starts db-scheduler exclusively on the scheduler module's owned storage binding (no DDL). */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBean(ModulePlan.class)
public class ModularSchedulerEngineConfiguration {

  /** Binds db-scheduler to the selected {@code scheduler} module DataSource and lifecycle. */
  @Bean
  public SchedulerDispatchBackend schedulerDispatchBackend(
      final ModulePlan modules,
      final ModuleStorageBindings bindings,
      final ConfigurableListableBeanFactory beans,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerExecutionService> executionServiceProvider) {
    if (modules.modules().stream().noneMatch(module -> module.id().equals("scheduler"))) {
      throw new ModuleCompositionException("UNSELECTED_SCHEDULER_ENGINE", "scheduler");
    }
    var binding = bindings.require("scheduler");
    DataSource dataSource = beans.getBean(binding.dataSource(), DataSource.class);
    return new DbSchedulerDispatchBackend(
        dataSource,
        properties.getThreads(),
        properties.getPollingIntervalSeconds(),
        properties.isEngineEnabled(),
        (payload, scheduledAt) -> {
          var executor = executionServiceProvider.getIfAvailable();
          if (executor != null) {
            executor.executeTask(payload, scheduledAt);
          }
        });
  }
}
