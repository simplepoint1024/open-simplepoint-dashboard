package org.simplepoint.plugin.notification.api.service;

import java.util.List;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.RegisterDeviceRequest;

/** Authenticated mobile push device registration contract scoped strictly to the current user. */
public interface MobilePushDeviceService {

  /** Registers or updates the current user's mobile device token idempotently. */
  MobileDeviceView registerCurrentUserDevice(RegisterDeviceRequest request);

  /** Deactivates the current user's registered device binding on logout or opt-out. */
  void unregisterCurrentUserDevice(String deviceId);

  /** Lists the current user's active registered devices with masked push token previews. */
  List<MobileDeviceView> listCurrentUserDevices();
}
