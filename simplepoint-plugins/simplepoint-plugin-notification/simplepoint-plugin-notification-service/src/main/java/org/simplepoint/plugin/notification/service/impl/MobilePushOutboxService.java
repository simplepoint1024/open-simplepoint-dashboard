package org.simplepoint.plugin.notification.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.push.MobilePushMode;
import org.simplepoint.plugin.notification.api.push.MobilePushPayload;
import org.simplepoint.plugin.notification.api.push.MobilePushSendResult;
import org.simplepoint.plugin.notification.api.push.MobilePushTransport;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.repository.MobilePushOutboxRepository;
import org.simplepoint.plugin.notification.api.service.MobilePushDispatcher;
import org.simplepoint.plugin.notification.service.push.MobilePushProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Transactional outbox writer and bounded retry dispatcher for native mobile push notifications.
 *
 * <p>Guarantees that push records commit atomically with the owning notification/message fact,
 * strips potentially sensitive body content down to a bounded sanitized title plus validated
 * internal route path, and automatically deactivates invalid device push tokens.
 */
@Slf4j
@Service
public class MobilePushOutboxService implements MobilePushDispatcher {

  private static final int MAX_TITLE_CODE_POINTS = 120;

  private static final int MAX_ROUTE_LENGTH = 512;

  private static final long BASE_RETRY_DELAY_SECONDS = 30L;

  private static final long MAX_RETRY_DELAY_SECONDS = 300L;

  private final MobilePushOutboxRepository outboxRepository;

  private final MobilePushDeviceRepository deviceRepository;

  private final MobilePushProperties properties;

  private final Map<MobilePushMode, MobilePushTransport> transports;

  /** Creates the transactional mobile push outbox service. */
  public MobilePushOutboxService(
      final MobilePushOutboxRepository outboxRepository,
      final MobilePushDeviceRepository deviceRepository,
      final MobilePushProperties properties,
      final List<MobilePushTransport> transportList
  ) {
    this.outboxRepository = outboxRepository;
    this.deviceRepository = deviceRepository;
    this.properties = properties;
    this.transports = new EnumMap<>(MobilePushMode.class);
    if (transportList != null) {
      for (MobilePushTransport transport : transportList) {
        if (transport != null && transport.mode() != null) {
          this.transports.put(transport.mode(), transport);
        }
      }
    }
  }

  /**
   * Idempotently enqueues a sanitized mobile push wakeup inside the caller's writable transaction.
   *
   * <p>Only stores a sanitized bounded title and validated internal route path, never raw business
   * content that might contain field-scoped sensitive values.
   */
  @Transactional(rollbackFor = Exception.class)
  public void enqueueInTransaction(
      final String source,
      final String externalKey,
      final String userId,
      final String tenantId,
      final NotificationPriority priority,
      final String title,
      final String linkUrl
  ) {
    if (!StringUtils.hasText(source)
        || !StringUtils.hasText(externalKey)
        || !StringUtils.hasText(userId)) {
      return;
    }
    String normalizedTenant = StringUtils.hasText(tenantId) ? tenantId.trim() : null;
    String dedupeKey = dedupeKey(source.trim(), externalKey.trim(), userId.trim(), normalizedTenant);
    if (outboxRepository.findByDedupeKey(dedupeKey).isPresent()) {
      return;
    }
    Instant now = Instant.now();
    MobilePushOutbox record = new MobilePushOutbox();
    record.setDedupeKey(dedupeKey);
    record.setUserId(userId.trim());
    record.setTenantId(normalizedTenant);
    record.setSource(truncate(source.trim(), 64));
    record.setPriority(priority == null ? NotificationPriority.NORMAL : priority);
    record.setSanitizedTitle(sanitizeTitle(title));
    record.setRoutePath(sanitizeInternalRoute(linkUrl));
    record.setStatus(MobilePushOutboxStatus.PENDING);
    record.setAttempts(0);
    record.setNextAttemptAt(now);
    outboxRepository.save(record);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public int dispatchDueBatch() {
    Instant now = Instant.now();
    List<MobilePushOutbox> due = outboxRepository.findDueBatch(
        now, PageRequest.of(0, properties.getBatchSize()));
    if (due.isEmpty()) {
      return 0;
    }
    MobilePushMode activeMode =
        properties.getMode() == null ? MobilePushMode.DISABLED : properties.getMode();
    MobilePushTransport transport = transports.get(activeMode);
    for (MobilePushOutbox entry : due) {
      processEntry(entry, activeMode, transport, now);
    }
    return due.size();
  }

  private void processEntry(
      final MobilePushOutbox entry,
      final MobilePushMode activeMode,
      final MobilePushTransport transport,
      final Instant now
  ) {
    if (activeMode == MobilePushMode.DISABLED) {
      entry.setStatus(MobilePushOutboxStatus.SENT);
      entry.setSentAt(now);
      entry.setLastError(null);
      outboxRepository.save(entry);
      return;
    }
    if (transport == null) {
      recordFailure(entry, true, "No MobilePushTransport registered for mode " + activeMode, now);
      return;
    }
    List<MobilePushDevice> devices = deviceRepository.findActiveByUserId(entry.getUserId())
        .stream()
        .filter(device -> device.getPushChannel() != MobilePushChannel.SSE)
        .toList();
    if (devices.isEmpty()) {
      entry.setStatus(MobilePushOutboxStatus.SENT);
      entry.setSentAt(now);
      entry.setLastError(null);
      outboxRepository.save(entry);
      return;
    }

    boolean anyRetryableFailure = false;
    boolean anyDeliveredOrInvalid = false;
    String lastError = null;
    for (MobilePushDevice device : devices) {
      MobilePushPayload payload = new MobilePushPayload(
          entry.getId(),
          properties.getServerId(),
          entry.getTenantId(),
          entry.getUserId(),
          device.getPlatform(),
          device.getPushChannel(),
          device.getPushToken(),
          entry.getSource(),
          entry.getPriority(),
          entry.getSanitizedTitle(),
          entry.getRoutePath());
      MobilePushSendResult result = safeSend(transport, payload);
      switch (result.status()) {
        case DELIVERED -> anyDeliveredOrInvalid = true;
        case INVALID_TOKEN -> {
          anyDeliveredOrInvalid = true;
          device.setActive(false);
          device.setLastSeenAt(now);
          deviceRepository.save(device);
        }
        case RETRYABLE_FAILURE -> {
          anyRetryableFailure = true;
          lastError = result.detail();
        }
        case PERMANENT_FAILURE -> lastError = result.detail();
        default -> lastError = result.detail();
      }
    }

    if (anyRetryableFailure) {
      recordFailure(entry, true, lastError, now);
    } else if (anyDeliveredOrInvalid) {
      entry.setStatus(MobilePushOutboxStatus.SENT);
      entry.setSentAt(now);
      entry.setLastError(null);
      outboxRepository.save(entry);
    } else {
      recordFailure(entry, false, lastError, now);
    }
  }

  private MobilePushSendResult safeSend(
      final MobilePushTransport transport,
      final MobilePushPayload payload
  ) {
    try {
      MobilePushSendResult result = transport.send(payload);
      return result == null
          ? MobilePushSendResult.permanentFailure("Push transport returned null result")
          : result;
    } catch (RuntimeException ex) {
      log.warn("Mobile push transport threw unexpected exception for pushId={}",
          payload.pushId(), ex);
      return MobilePushSendResult.retryable(ex.getClass().getSimpleName() + ": " + ex.getMessage());
    }
  }

  private void recordFailure(
      final MobilePushOutbox entry,
      final boolean retryable,
      final String errorDetail,
      final Instant now
  ) {
    int attempts = entry.getAttempts() + 1;
    entry.setAttempts(attempts);
    entry.setLastError(truncate(errorDetail == null ? "Mobile push delivery failed" : errorDetail, 500));
    if (retryable && attempts < properties.getMaxAttempts()) {
      long delaySeconds = Math.min(
          MAX_RETRY_DELAY_SECONDS,
          BASE_RETRY_DELAY_SECONDS << Math.min(attempts - 1, 4));
      entry.setStatus(MobilePushOutboxStatus.RETRY);
      entry.setNextAttemptAt(now.plus(Duration.ofSeconds(delaySeconds)));
    } else {
      entry.setStatus(MobilePushOutboxStatus.DEAD);
    }
    outboxRepository.save(entry);
  }

  static String sanitizeTitle(final String rawTitle) {
    if (rawTitle == null || rawTitle.isBlank()) {
      return "您有一条新消息";
    }
    StringBuilder clean = new StringBuilder();
    int codePoints = 0;
    boolean previousSpace = false;
    for (int i = 0; i < rawTitle.length() && codePoints < MAX_TITLE_CODE_POINTS; ) {
      int cp = rawTitle.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isISOControl(cp) || Character.isWhitespace(cp)) {
        if (!previousSpace && clean.length() > 0) {
          clean.append(' ');
          codePoints++;
          previousSpace = true;
        }
      } else {
        clean.appendCodePoint(cp);
        codePoints++;
        previousSpace = false;
      }
    }
    String result = clean.toString().trim();
    return result.isEmpty() ? "您有一条新消息" : result;
  }

  static String sanitizeInternalRoute(final String linkUrl) {
    if (linkUrl == null || linkUrl.isBlank()) {
      return null;
    }
    String trimmed = linkUrl.trim();
    if (!trimmed.startsWith("/") || trimmed.startsWith("//") || trimmed.length() > MAX_ROUTE_LENGTH) {
      return null;
    }
    for (int i = 0; i < trimmed.length(); i++) {
      if (Character.isISOControl(trimmed.charAt(i))) {
        return null;
      }
    }
    return trimmed;
  }

  private static String dedupeKey(
      final String source,
      final String externalKey,
      final String userId,
      final String tenantId
  ) {
    String raw = source + "|" + externalKey + "|" + userId + "|" + (tenantId == null ? "" : tenantId);
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(raw.getBytes(StandardCharsets.UTF_8));
      return "mpush:" + HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }

  private static String truncate(final String value, final int maxLength) {
    if (value == null) {
      return null;
    }
    return value.length() <= maxLength ? value : value.substring(0, maxLength);
  }
}
