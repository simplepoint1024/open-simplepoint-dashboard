package org.simplepoint.plugin.scheduler.config;

import javax.sql.DataSource;
import org.simplepoint.plugin.scheduler.engine.DbSchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.engine.SchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.service.SchedulerExecutionService;
import org.springframework.beans.factory.ObjectProvider;

/** Shared factory constructing the db-scheduler backend with explicit storage and options. */
public final class SchedulerEngineFactory {

  private SchedulerEngineFactory() {}

  /** Creates the db-scheduler dispatch backend bound to the supplied DataSource and executor. */
  public static SchedulerDispatchBackend create(
      final DataSource dataSource,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerExecutionService> executionServiceProvider) {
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
