package org.simplepoint.plugin.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.repository.MobilePushOutboxRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class MobilePushOpsServiceTest {

  @Test
  void listsMaskedDevicesDeactivatesDeviceAndRetriesDeadOutboxEntries() {
    MobilePushDeviceRepository deviceRepo = mock(MobilePushDeviceRepository.class);
    MobilePushOutboxRepository outboxRepo = mock(MobilePushOutboxRepository.class);
    final MobilePushOpsServiceImpl ops = new MobilePushOpsServiceImpl(deviceRepo, outboxRepo);

    MobilePushDevice device = new MobilePushDevice();
    device.setId("dev-row-1");
    device.setUserId("u-1");
    device.setDeviceId("iphone-16");
    device.setPlatform(MobilePlatform.IOS);
    device.setPushChannel(MobilePushChannel.APNS);
    device.setPushToken("secret-apns-token-abcdef9876");
    device.setActive(true);
    device.setLastSeenAt(Instant.parse("2026-12-14T08:00:00Z"));
    device.setCreatedAt(Instant.parse("2026-12-13T08:00:00Z"));

    when(deviceRepo.findPage(any(), any(), any())).thenReturn(new PageImpl<>(List.of(device)));
    when(deviceRepo.findById("dev-row-1")).thenReturn(Optional.of(device));
    when(deviceRepo.save(any())).thenAnswer(i -> i.getArgument(0));

    var page = ops.listDevices(null, true, 0, 50);
    assertEquals(1, page.totalElements());
    assertEquals("secr...9876", page.content().get(0).tokenPreview());
    assertEquals(Instant.parse("2026-12-13T08:00:00Z"), page.content().get(0).createdAt());

    var deactivated = ops.deactivateDevice("dev-row-1");
    assertFalse(deactivated.active());

    MobilePushOutbox dead = new MobilePushOutbox();
    dead.setId("outbox-1");
    dead.setUserId("u-1");
    dead.setSource("workflow");
    dead.setPriority(NotificationPriority.HIGH);
    dead.setSanitizedTitle("待办提醒");
    dead.setStatus(MobilePushOutboxStatus.DEAD);
    dead.setAttempts(5);
    dead.setLastError("HTTP 503");

    when(outboxRepo.findById("outbox-1")).thenReturn(Optional.of(dead));
    when(outboxRepo.save(any())).thenAnswer(i -> i.getArgument(0));

    var retried = ops.retryOutboxItem("outbox-1");
    assertEquals(MobilePushOutboxStatus.PENDING, retried.status());
    assertEquals(0, retried.attempts());
    assertNull(retried.lastError());

    dead.setStatus(MobilePushOutboxStatus.SENT);
    assertThrows(IllegalStateException.class, () -> ops.retryOutboxItem("outbox-1"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void queryOutboxPageValidatesContractAndDelegatesScopedQuery() {
    MobilePushDeviceRepository deviceRepo = mock(MobilePushDeviceRepository.class);
    MobilePushOutboxRepository outboxRepo = mock(MobilePushOutboxRepository.class);
    final MobilePushOpsServiceImpl ops = new MobilePushOpsServiceImpl(deviceRepo, outboxRepo);

    MobilePushOutbox entry = new MobilePushOutbox();
    entry.setId("outbox-99");
    entry.setUserId("user-9");
    entry.setTenantId("tenant-1");
    entry.setSource("system");
    entry.setPriority(NotificationPriority.URGENT);
    entry.setSanitizedTitle("告警提醒");
    entry.setRoutePath("/notifications");
    entry.setStatus(MobilePushOutboxStatus.RETRY);
    entry.setAttempts(2);
    entry.setNextAttemptAt(Instant.parse("2026-12-15T09:00:00Z"));
    entry.setCreatedAt(Instant.parse("2026-12-15T08:00:00Z"));

    PageRequest pageable = PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "createdAt"));
    when(outboxRepo.limitScoped(any(), any(), eq(pageable)))
        .thenReturn((Page) new PageImpl<>(List.of(entry), pageable, 1));

    var result =
        ops.queryOutboxPage(
            Map.of("status", "equals:RETRY", "page", "0", "size", "50", "sort", "createdAt,desc"),
            pageable);

    assertEquals(1, result.getTotalElements());
    assertEquals("outbox-99", result.getContent().getFirst().id());
    assertEquals(MobilePushOutboxStatus.RETRY, result.getContent().getFirst().status());

    ArgumentCaptor<Map<String, String>> filtersCaptor = ArgumentCaptor.forClass(Map.class);
    ArgumentCaptor<Map<String, String>> scopeCaptor = ArgumentCaptor.forClass(Map.class);
    verify(outboxRepo).limitScoped(filtersCaptor.capture(), scopeCaptor.capture(), eq(pageable));
    assertEquals(Map.of("status", "equals:RETRY"), filtersCaptor.getValue());
    assertEquals(Map.of("deletedAt", "is:null"), scopeCaptor.getValue());

    assertThrows(
        InvalidQueryException.class,
        () -> ops.queryOutboxPage(Map.of("dedupeKey", "equals:abc"), pageable));
    assertThrows(
        InvalidQueryException.class,
        () -> ops.queryOutboxPage(Map.of("deletedAt", "is:not:null"), pageable));
    assertThrows(
        InvalidQueryException.class,
        () -> ops.queryOutboxPage(Map.of(), PageRequest.of(0, 501)));
    assertThrows(
        InvalidQueryException.class, () -> ops.queryOutboxPage(Map.of(), Pageable.unpaged()));
  }

  @Test
  @SuppressWarnings("unchecked")
  void queryDevicesPageMasksTokensAndRejectsPushTokenInferenceQueries() {
    MobilePushDeviceRepository deviceRepo = mock(MobilePushDeviceRepository.class);
    MobilePushOutboxRepository outboxRepo = mock(MobilePushOutboxRepository.class);
    final MobilePushOpsServiceImpl ops = new MobilePushOpsServiceImpl(deviceRepo, outboxRepo);

    PageRequest pageable = PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "lastSeenAt"));

    assertThrows(
        InvalidQueryException.class,
        () -> ops.queryDevicesPage(Map.of("pushToken", "like:secret"), pageable));
    assertThrows(
        InvalidQueryException.class,
        () ->
            ops.queryDevicesPage(
                Map.of(
                    "$query",
                    "{\"version\":1,\"where\":{\"op\":\"like\",\"field\":\"pushToken\",\"value\":\"sec\"}}"),
                pageable));
    assertThrows(
        InvalidQueryException.class,
        () ->
            ops.queryDevicesPage(
                Map.of(), PageRequest.of(0, 50, Sort.by(Sort.Direction.ASC, "pushToken"))));
    assertThrows(
        InvalidQueryException.class,
        () -> ops.queryDevicesPage(Map.of("tokenPreview", "like:secr"), pageable));
    verifyNoInteractions(deviceRepo);

    MobilePushDevice device = new MobilePushDevice();
    device.setId("dev-42");
    device.setUserId("user-42");
    device.setDeviceId("pixel-9");
    device.setPlatform(MobilePlatform.ANDROID);
    device.setPushChannel(MobilePushChannel.FCM);
    device.setPushToken("top-secret-fcm-token-123456");
    device.setAppVersion("2.0.0");
    device.setOsVersion("Android 15");
    device.setLocale("zh-CN");
    device.setActive(true);
    device.setLastSeenAt(Instant.parse("2026-12-16T01:00:00Z"));
    device.setCreatedAt(Instant.parse("2026-12-15T12:00:00Z"));

    when(deviceRepo.limitScoped(any(), any(), eq(pageable)))
        .thenReturn((Page) new PageImpl<>(List.of(device), pageable, 1));

    var page =
        ops.queryDevicesPage(
            Map.of("platform", "equals:ANDROID", "active", "equals:true"), pageable);
    assertEquals(1, page.getTotalElements());
    assertEquals("top-...3456", page.getContent().getFirst().tokenPreview());
    assertEquals(Instant.parse("2026-12-15T12:00:00Z"), page.getContent().getFirst().createdAt());
    verify(deviceRepo)
        .limitScoped(
            Map.of("platform", "equals:ANDROID", "active", "equals:true"),
            Map.of("deletedAt", "is:null"),
            pageable);
  }
}
