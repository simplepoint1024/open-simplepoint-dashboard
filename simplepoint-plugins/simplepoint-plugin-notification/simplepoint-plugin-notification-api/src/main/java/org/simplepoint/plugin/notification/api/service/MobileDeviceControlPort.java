package org.simplepoint.plugin.notification.api.service;

import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Trusted cross-module push device control contract allowing HR offboarding workflows to
 * deactivate a user's mobile push token bindings immediately.
 */
@RemoteContract(name = "notification.mobile-device-control", version = "1")
public interface MobileDeviceControlPort {

  /** Deactivates every active mobile push device registered to {@code userId}. */
  @RemoteOperation(idempotent = true)
  int deactivateUserDevices(String userId);
}
