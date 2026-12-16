package org.simplepoint.plugin.notification.service.impl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.service.MobilePushDeviceService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.RegisterDeviceRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Default user-scoped mobile push device registry service. */
@Service
public class MobilePushDeviceServiceImpl implements MobilePushDeviceService {

  private static final Set<MobilePushChannel> ANDROID_CHANNELS =
      Set.of(
          MobilePushChannel.FCM,
          MobilePushChannel.HMS,
          MobilePushChannel.XIAOMI,
          MobilePushChannel.OPPO,
          MobilePushChannel.VIVO,
          MobilePushChannel.HONOR,
          MobilePushChannel.SSE);

  private static final Set<MobilePushChannel> IOS_CHANNELS =
      Set.of(MobilePushChannel.APNS, MobilePushChannel.SSE);

  private final MobilePushDeviceRepository deviceRepository;

  /** Creates the mobile device registry service. */
  public MobilePushDeviceServiceImpl(final MobilePushDeviceRepository deviceRepository) {
    this.deviceRepository = deviceRepository;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public MobileDeviceView registerCurrentUserDevice(final RegisterDeviceRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("设备注册参数不能为空");
    }
    final String userId = currentUserId();
    final String deviceId = required(request.deviceId(), "设备标识不能为空", 128);
    MobilePlatform platform = request.platform();
    if (platform == null) {
      throw new IllegalArgumentException("设备平台不能为空");
    }
    MobilePushChannel channel = request.pushChannel();
    if (channel == null) {
      throw new IllegalArgumentException("推送通道不能为空");
    }
    validatePlatformChannel(platform, channel);
    String pushToken = required(request.pushToken(), "推送令牌不能为空", 512);
    final String appVersion = optional(request.appVersion(), 32);
    final String osVersion = optional(request.osVersion(), 32);
    final String locale = optional(request.locale(), 32);

    // A physical device reassigned to a different user must stop receiving the prior user's pushes.
    List<MobilePushDevice> sameTokenBindings = deviceRepository.findByPushToken(pushToken);
    List<MobilePushDevice> toDeactivate = new ArrayList<>();
    for (MobilePushDevice binding : sameTokenBindings) {
      boolean sameBinding =
          userId.equals(binding.getUserId()) && deviceId.equals(binding.getDeviceId());
      if (!sameBinding && binding.isActive()) {
        binding.setActive(false);
        toDeactivate.add(binding);
      }
    }
    if (!toDeactivate.isEmpty()) {
      deviceRepository.saveAll(toDeactivate);
    }

    Instant now = Instant.now();
    MobilePushDevice device = deviceRepository.findByUserIdAndDeviceId(userId, deviceId)
        .orElseGet(MobilePushDevice::new);
    device.setUserId(userId);
    device.setDeviceId(deviceId);
    device.setPlatform(platform);
    device.setPushChannel(channel);
    device.setPushToken(pushToken);
    device.setAppVersion(appVersion);
    device.setOsVersion(osVersion);
    device.setLocale(locale);
    device.setActive(true);
    device.setLastSeenAt(now);

    MobilePushDevice saved = deviceRepository.save(device);
    return toView(saved);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void unregisterCurrentUserDevice(final String deviceId) {
    String userId = currentUserId();
    String normalizedDeviceId = required(deviceId, "设备标识不能为空", 128);
    deviceRepository.findByUserIdAndDeviceId(userId, normalizedDeviceId)
        .ifPresent(device -> {
          if (device.isActive()) {
            device.setActive(false);
            device.setLastSeenAt(Instant.now());
            deviceRepository.save(device);
          }
        });
  }

  @Override
  @Transactional(readOnly = true)
  public List<MobileDeviceView> listCurrentUserDevices() {
    return deviceRepository.findActiveByUserId(currentUserId()).stream()
        .map(MobilePushDeviceServiceImpl::toView)
        .toList();
  }

  private static void validatePlatformChannel(
      final MobilePlatform platform,
      final MobilePushChannel channel
  ) {
    if (platform == MobilePlatform.IOS && !IOS_CHANNELS.contains(channel)) {
      throw new IllegalArgumentException("iOS 设备仅支持 APNS 或 SSE 推送通道");
    }
    if (platform == MobilePlatform.ANDROID && !ANDROID_CHANNELS.contains(channel)) {
      throw new IllegalArgumentException("Android 设备不支持所选推送通道");
    }
  }

  static String maskToken(final String token) {
    if (token == null || token.isBlank()) {
      return "";
    }
    String trimmed = token.trim();
    if (trimmed.length() <= 8) {
      return "****";
    }
    return trimmed.substring(0, 4) + "..." + trimmed.substring(trimmed.length() - 4);
  }

  private static MobileDeviceView toView(final MobilePushDevice device) {
    return new MobileDeviceView(
        device.getId(),
        device.getDeviceId(),
        device.getPlatform(),
        device.getPushChannel(),
        maskToken(device.getPushToken()),
        device.getAppVersion(),
        device.getOsVersion(),
        device.getLocale(),
        device.isActive(),
        device.getLastSeenAt());
  }

  private static String currentUserId() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getUserId().isBlank()) {
      throw new IllegalStateException("当前用户未登录");
    }
    return context.getUserId().trim();
  }

  private static String required(final String value, final String message, final int maxLength) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(message);
    }
    String normalized = value.trim();
    if (normalized.length() > maxLength) {
      throw new IllegalArgumentException(message + "，且不能超过 " + maxLength + " 个字符");
    }
    return normalized;
  }

  private static String optional(final String value, final int maxLength) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String normalized = value.trim();
    return normalized.length() > maxLength ? normalized.substring(0, maxLength) : normalized;
  }
}
