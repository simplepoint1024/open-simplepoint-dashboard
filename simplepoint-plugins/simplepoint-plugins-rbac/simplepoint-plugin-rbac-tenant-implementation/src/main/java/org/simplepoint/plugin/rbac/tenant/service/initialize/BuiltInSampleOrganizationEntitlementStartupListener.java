package org.simplepoint.plugin.rbac.tenant.service.initialize;

import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.rbac.tenant.service.impl.BuiltInSampleOrganizationEntitlementSynchronizer;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Synchronizes built-in sample organization entitlements after startup resource registrations
 * finish.
 */
@Slf4j
@Component
public class BuiltInSampleOrganizationEntitlementStartupListener {

  private final BuiltInSampleOrganizationEntitlementSynchronizer synchronizer;

  /** Creates the startup listener backed by the transactional entitlement synchronizer. */
  public BuiltInSampleOrganizationEntitlementStartupListener(
      final BuiltInSampleOrganizationEntitlementSynchronizer synchronizer) {
    this.synchronizer = synchronizer;
  }

  /** Runs after {@code ModuleInitializationRunner} finishes registering module resources. */
  @EventListener(ApplicationReadyEvent.class)
  @Order(Ordered.LOWEST_PRECEDENCE)
  public void onApplicationReady() {
    try {
      var result = synchronizer.synchronize();
      if (result.totalAdded() > 0) {
        log.info(
            "Synchronized built-in sample organization entitlements: baselineAdded={},"
                + " packageAdded={}",
            result.baselineAdded(),
            result.packageAdded());
      }
    } catch (RuntimeException warning) {
      log.warn(
          "Skipped built-in sample organization entitlement synchronization: {}",
          warning.getMessage());
    }
  }
}
