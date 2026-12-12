package org.simplepoint.scheduler.server.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.scheduler.config.SchedulerProperties;
import org.simplepoint.plugin.scheduler.engine.DbSchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.service.SchedulerExecutionService;
import org.springframework.beans.factory.ObjectProvider;

class LegacySchedulerEngineConfigurationTest {

  @Test
  @SuppressWarnings("unchecked")
  void createsSharedDbSchedulerDispatchBackendWithExplicitOptions() {
    JdbcDataSource dataSource = new JdbcDataSource();
    dataSource.setURL("jdbc:h2:mem:legacy_sched_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
    dataSource.setUser("sa");
    dataSource.setPassword("");
    SchedulerProperties properties = new SchedulerProperties();
    properties.setEngineEnabled(false);
    properties.setThreads(4);
    properties.setPollingIntervalSeconds(10);
    ObjectProvider<SchedulerExecutionService> provider = mock(ObjectProvider.class);

    var config = new LegacySchedulerEngineConfiguration();
    var backend = config.legacySchedulerDispatchBackend(dataSource, properties, provider);

    assertThat(backend).isInstanceOf(DbSchedulerDispatchBackend.class);
    assertThat(backend.nodeName()).isNotBlank();
  }
}
