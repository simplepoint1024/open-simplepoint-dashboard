package org.simplepoint.plugin.infra.api.service;

import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Versioned remote contract supplying aggregated real-time infrastructure monitoring snapshots to
 * {@code SYSTEM} portal widgets and the built-in System Operations Monitoring Cockpit.
 */
@RemoteContract(name = "infra.monitoring", version = "1")
public interface InfraMonitoringSnapshotPort {

  /** Collects an aggregated real-time snapshot across services, routes, MQ, events, and config. */
  @RemoteOperation(idempotent = true)
  InfraMonitoringSnapshot collectSnapshot();
}
