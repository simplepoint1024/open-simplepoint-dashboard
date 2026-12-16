package org.simplepoint.plugin.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.repository.MobilePushOutboxRepository;
import org.springframework.data.domain.PageImpl;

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

    when(deviceRepo.findPage(any(), any(), any())).thenReturn(new PageImpl<>(List.of(device)));
    when(deviceRepo.findById("dev-row-1")).thenReturn(Optional.of(device));
    when(deviceRepo.save(any())).thenAnswer(i -> i.getArgument(0));

    var page = ops.listDevices(null, true, 0, 50);
    assertEquals(1, page.totalElements());
    assertEquals("secr...9876", page.content().get(0).tokenPreview());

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
}
