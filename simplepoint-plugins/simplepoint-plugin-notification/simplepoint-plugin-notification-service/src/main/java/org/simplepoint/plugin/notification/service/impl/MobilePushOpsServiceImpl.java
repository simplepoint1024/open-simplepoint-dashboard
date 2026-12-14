package org.simplepoint.plugin.notification.service.impl;

import java.time.Instant;
import java.util.NoSuchElementException;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.repository.MobilePushOutboxRepository;
import org.simplepoint.plugin.notification.api.service.MobilePushOpsService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.AdminMobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushOutboxView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushPage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Default administrator operations service for mobile push devices and outbox monitoring. */
@Service
public class MobilePushOpsServiceImpl implements MobilePushOpsService {

  private final MobilePushDeviceRepository deviceRepository;
  private final MobilePushOutboxRepository outboxRepository;

  /** Creates the mobile push operations service. */
  public MobilePushOpsServiceImpl(
      final MobilePushDeviceRepository deviceRepository,
      final MobilePushOutboxRepository outboxRepository) {
    this.deviceRepository = deviceRepository;
    this.outboxRepository = outboxRepository;
  }

  @Override
  @Transactional(readOnly = true)
  public MobilePushPage<AdminMobileDeviceView> listDevices(
      final String userId, final Boolean activeOnly, final int page, final int size) {
    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(500, size <= 0 ? 50 : size));
    Page<MobilePushDevice> result =
        deviceRepository.findPage(
            trimToNull(userId),
            Boolean.TRUE.equals(activeOnly) ? Boolean.TRUE : null,
            PageRequest.of(safePage, safeSize));
    return new MobilePushPage<>(
        result.getContent().stream().map(MobilePushOpsServiceImpl::toDeviceView).toList(),
        result.getTotalElements(),
        safePage,
        safeSize);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public AdminMobileDeviceView deactivateDevice(final String id) {
    String normalizedId = requireId(id, "设备记录 ID 不能为空");
    MobilePushDevice device =
        deviceRepository
            .findById(normalizedId)
            .filter(d -> d.getDeletedAt() == null)
            .orElseThrow(() -> new NoSuchElementException("移动推送设备不存在"));
    if (device.isActive()) {
      device.setActive(false);
      device.setLastSeenAt(Instant.now());
      device = deviceRepository.save(device);
    }
    return toDeviceView(device);
  }

  @Override
  @Transactional(readOnly = true)
  public MobilePushPage<MobilePushOutboxView> listOutbox(
      final MobilePushOutboxStatus status,
      final String userId,
      final String source,
      final int page,
      final int size) {
    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(500, size <= 0 ? 50 : size));
    Page<MobilePushOutbox> result =
        outboxRepository.findPage(
            status, trimToNull(userId), trimToNull(source), PageRequest.of(safePage, safeSize));
    return new MobilePushPage<>(
        result.getContent().stream().map(MobilePushOpsServiceImpl::toOutboxView).toList(),
        result.getTotalElements(),
        safePage,
        safeSize);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public MobilePushOutboxView retryOutboxItem(final String id) {
    String normalizedId = requireId(id, "推送队列 ID 不能为空");
    MobilePushOutbox entry =
        outboxRepository
            .findById(normalizedId)
            .filter(o -> o.getDeletedAt() == null)
            .orElseThrow(() -> new NoSuchElementException("移动推送记录不存在"));
    if (entry.getStatus() == MobilePushOutboxStatus.SENT) {
      throw new IllegalStateException("该移动推送记录已成功发送，无需重试");
    }
    entry.setStatus(MobilePushOutboxStatus.PENDING);
    entry.setAttempts(0);
    entry.setNextAttemptAt(Instant.now());
    entry.setLastError(null);
    return toOutboxView(outboxRepository.save(entry));
  }

  private static AdminMobileDeviceView toDeviceView(final MobilePushDevice device) {
    return new AdminMobileDeviceView(
        device.getId(),
        device.getUserId(),
        device.getDeviceId(),
        device.getPlatform(),
        device.getPushChannel(),
        MobilePushDeviceServiceImpl.maskToken(device.getPushToken()),
        device.getAppVersion(),
        device.getOsVersion(),
        device.getLocale(),
        device.isActive(),
        device.getLastSeenAt());
  }

  private static MobilePushOutboxView toOutboxView(final MobilePushOutbox entry) {
    return new MobilePushOutboxView(
        entry.getId(),
        entry.getUserId(),
        entry.getTenantId(),
        entry.getSource(),
        entry.getPriority(),
        entry.getSanitizedTitle(),
        entry.getRoutePath(),
        entry.getStatus(),
        entry.getAttempts(),
        entry.getNextAttemptAt(),
        entry.getSentAt(),
        entry.getLastError(),
        entry.getCreatedAt());
  }

  private static String trimToNull(final String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.trim();
  }

  private static String requireId(final String value, final String message) {
    String normalized = trimToNull(value);
    if (normalized == null) {
      throw new IllegalArgumentException(message);
    }
    return normalized;
  }
}
