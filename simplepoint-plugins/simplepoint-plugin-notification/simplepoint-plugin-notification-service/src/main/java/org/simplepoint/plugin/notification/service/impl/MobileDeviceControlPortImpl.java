package org.simplepoint.plugin.notification.service.impl;

import java.time.Instant;
import java.util.List;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.service.MobileDeviceControlPort;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Trusted RPC provider deactivating registered mobile push devices on offboarding. */
@Service
@RemoteProvider
public class MobileDeviceControlPortImpl implements MobileDeviceControlPort {

  private final MobilePushDeviceRepository deviceRepository;

  /** Creates the mobile push device control provider backed by the notification repository. */
  public MobileDeviceControlPortImpl(final MobilePushDeviceRepository deviceRepository) {
    this.deviceRepository = deviceRepository;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public int deactivateUserDevices(final String userId) {
    if (userId == null || userId.isBlank()) {
      return 0;
    }
    List<MobilePushDevice> active = deviceRepository.findActiveByUserId(userId.trim());
    if (active.isEmpty()) {
      return 0;
    }
    Instant now = Instant.now();
    for (MobilePushDevice device : active) {
      device.setActive(false);
      device.setLastSeenAt(now);
    }
    deviceRepository.saveAll(active);
    return active.size();
  }
}
