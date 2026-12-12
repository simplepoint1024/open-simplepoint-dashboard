package org.simplepoint.plugin.scheduler.config;

import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.scheduler.service.SchedulerJobService;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/** Idempotently seeds built-in platform maintenance jobs once after startup readiness. */
@Slf4j
@Component
public class SchedulerBuiltInMaintenanceSeeder {

  private final SchedulerProperties properties;
  private final SchedulerJobService jobService;

  /** Creates the startup maintenance job seeder. */
  public SchedulerBuiltInMaintenanceSeeder(
      final SchedulerProperties properties, final SchedulerJobService jobService) {
    this.properties = properties;
    this.jobService = jobService;
  }

  /** Ensures default built-in maintenance jobs exist without reviving admin-deleted entries. */
  @EventListener(ApplicationReadyEvent.class)
  public void seedOnReady() {
    if (!properties.isSeedBuiltInMaintenanceJobs()) {
      return;
    }
    try {
      if (jobService.ensureBuiltInMaintenanceJobs()) {
        log.info(
            "Seeded built-in platform scheduler maintenance job '{}'",
            SchedulerJobService.BUILTIN_EXECUTION_PRUNE_CODE);
      }
    } catch (DataIntegrityViolationException concurrent) {
      log.debug(
          "Built-in platform scheduler maintenance job already seeded by another node: {}",
          concurrent.getMessage());
    } catch (RuntimeException warning) {
      log.warn(
          "Failed to seed built-in platform scheduler maintenance job: {}", warning.getMessage());
    }
  }
}
