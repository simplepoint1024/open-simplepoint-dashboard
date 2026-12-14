package org.simplepoint.plugin.notification.api.service;

import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.AdminMobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushOutboxView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushPage;

/** Administrator operations contract for inspecting mobile push devices and retrying outbox rows. */
public interface MobilePushOpsService {

  /** Pages registered mobile push devices with masked token previews. */
  MobilePushPage<AdminMobileDeviceView> listDevices(
      String userId, Boolean activeOnly, int page, int size);

  /** Force-deactivates a registered mobile push device binding. */
  AdminMobileDeviceView deactivateDevice(String id);

  /** Pages mobile push outbox delivery entries with optional status/user/source filters. */
  MobilePushPage<MobilePushOutboxView> listOutbox(
      MobilePushOutboxStatus status, String userId, String source, int page, int size);

  /** Requeues a FAILED/RETRY/DEAD outbox item for immediate redelivery. */
  MobilePushOutboxView retryOutboxItem(String id);
}
