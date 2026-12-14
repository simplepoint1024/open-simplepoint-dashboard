package org.simplepoint.plugin.notification.api.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Persistence contract for registered mobile push devices. */
public interface MobilePushDeviceRepository extends BaseRepository<MobilePushDevice, String> {

  /** Finds a device binding by user and logical device id. */
  Optional<MobilePushDevice> findByUserIdAndDeviceId(String userId, String deviceId);

  /** Lists all active devices for a user ordered by most recent heartbeat first. */
  List<MobilePushDevice> findActiveByUserId(String userId);

  /** Finds all non-deleted bindings currently holding the same vendor push token. */
  List<MobilePushDevice> findByPushToken(String pushToken);

  /** Pages registered mobile devices for operations inspection. */
  Page<MobilePushDevice> findPage(String userId, Boolean active, Pageable pageable);
}
