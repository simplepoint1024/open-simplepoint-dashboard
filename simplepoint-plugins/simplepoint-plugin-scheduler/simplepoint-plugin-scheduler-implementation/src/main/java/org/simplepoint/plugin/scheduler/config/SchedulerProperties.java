package org.simplepoint.plugin.scheduler.config;

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Runtime tuning and caller allowlist settings for the unified scheduler center. */
@ConfigurationProperties(prefix = "simplepoint.scheduler")
public class SchedulerProperties {

  private boolean engineEnabled = true;
  private boolean seedBuiltInMaintenanceJobs = true;
  private int threads = 4;
  private int pollingIntervalSeconds = 2;
  private int tenantMaxActiveJobs = 200;
  private int defaultExecutionRetentionDays = 90;
  private Set<String> allowedCallers = new LinkedHashSet<>();

  /** Returns whether the embedded db-scheduler polling worker starts in this JVM. */
  public boolean isEngineEnabled() {
    return engineEnabled;
  }

  /** Enables or disables the polling worker loop (DDL is never run at startup). */
  public void setEngineEnabled(boolean engineEnabled) {
    this.engineEnabled = engineEnabled;
  }

  /** Returns whether built-in platform maintenance jobs are idempotently seeded on startup. */
  public boolean isSeedBuiltInMaintenanceJobs() {
    return seedBuiltInMaintenanceJobs;
  }

  /** Configures automatic seeding of built-in platform maintenance jobs. */
  public void setSeedBuiltInMaintenanceJobs(boolean seedBuiltInMaintenanceJobs) {
    this.seedBuiltInMaintenanceJobs = seedBuiltInMaintenanceJobs;
  }

  /** Returns the bounded worker thread count for scheduled job execution. */
  public int getThreads() {
    return Math.max(1, Math.min(32, threads));
  }

  /** Configures worker thread pool size. */
  public void setThreads(int threads) {
    this.threads = threads;
  }

  /** Returns polling interval in seconds for due task pickup. */
  public int getPollingIntervalSeconds() {
    return Math.max(1, Math.min(60, pollingIntervalSeconds));
  }

  /** Configures polling interval in seconds. */
  public void setPollingIntervalSeconds(int pollingIntervalSeconds) {
    this.pollingIntervalSeconds = pollingIntervalSeconds;
  }

  /** Returns maximum concurrent ACTIVE/PAUSED scheduled jobs allowed per tenant. */
  public int getTenantMaxActiveJobs() {
    return Math.max(1, Math.min(5000, tenantMaxActiveJobs));
  }

  /** Configures per-tenant job quota. */
  public void setTenantMaxActiveJobs(int tenantMaxActiveJobs) {
    this.tenantMaxActiveJobs = tenantMaxActiveJobs;
  }

  /** Returns default retention window in days for built-in execution log pruning. */
  public int getDefaultExecutionRetentionDays() {
    return Math.max(1, Math.min(3650, defaultExecutionRetentionDays));
  }

  /** Configures default execution log retention days. */
  public void setDefaultExecutionRetentionDays(int defaultExecutionRetentionDays) {
    this.defaultExecutionRetentionDays = defaultExecutionRetentionDays;
  }

  /** Returns explicit OAuth2 client IDs permitted to invoke {@code SchedulerControlPort}. */
  public Set<String> getAllowedCallers() {
    return Set.copyOf(allowedCallers);
  }

  /** Replaces the explicit service client allowlist. */
  public void setAllowedCallers(Set<String> allowedCallers) {
    this.allowedCallers =
        allowedCallers == null ? new LinkedHashSet<>() : new LinkedHashSet<>(allowedCallers);
  }
}
