package org.simplepoint.plugin.notification.api.service;

import java.util.Map;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.AdminMobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushOutboxView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushPage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Administrator operations contract for inspecting mobile push devices and retrying outbox rows. */
public interface MobilePushOpsService {

  /** Pages registered mobile push devices with masked token previews. */
  MobilePushPage<AdminMobileDeviceView> listDevices(
      String userId, Boolean activeOnly, int page, int size);

  /** Queries registered mobile push devices using standard table filters, sorting and paging. */
  Page<AdminMobileDeviceView> queryDevicesPage(Map<String, String> filters, Pageable pageable);

  /** Force-deactivates a registered mobile push device binding. */
  AdminMobileDeviceView deactivateDevice(String id);

  /** Pages mobile push outbox delivery entries with optional status/user/source filters. */
  MobilePushPage<MobilePushOutboxView> listOutbox(
      MobilePushOutboxStatus status, String userId, String source, int page, int size);

  /** Queries mobile push outbox delivery entries using standard table filters, sorting and paging. */
  Page<MobilePushOutboxView> queryOutboxPage(Map<String, String> filters, Pageable pageable);

  /** Requeues a FAILED/RETRY/DEAD outbox item for immediate redelivery. */
  MobilePushOutboxView retryOutboxItem(String id);
}
