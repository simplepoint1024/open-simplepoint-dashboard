package org.simplepoint.plugin.infra.api.service;

import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;

/**
 * Local in-process infrastructure monitoring snapshot service injected by co-located HTTP
 * controllers while preserving user {@code AuthorizationContext} without an internal RPC hop.
 */
public interface InfraMonitoringSnapshotService {

  /** Collects the aggregated real-time infrastructure monitoring snapshot. */
  InfraMonitoringSnapshot collectSnapshot();
}
