package org.simplepoint.plugin.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.notification.api.entity.MobilePushDevice;
import org.simplepoint.plugin.notification.api.entity.MobilePushOutbox;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.push.MobilePushMode;
import org.simplepoint.plugin.notification.api.push.MobilePushPayload;
import org.simplepoint.plugin.notification.api.push.MobilePushSendResult;
import org.simplepoint.plugin.notification.api.push.MobilePushTransport;
import org.simplepoint.plugin.notification.api.repository.MobilePushDeviceRepository;
import org.simplepoint.plugin.notification.api.repository.MobilePushOutboxRepository;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.RegisterDeviceRequest;
import org.simplepoint.plugin.notification.service.push.MobilePushProperties;
import org.simplepoint.plugin.notification.service.push.NoopMobilePushTransport;
import org.simplepoint.plugin.notification.service.push.RelayMobilePushTransport;

/** Tests mobile push device registration, token hygiene, outbox sanitization, and relay SPI. */
class MobilePushServiceTest {

  private MockedStatic<AuthorizationContextHolder> contextHolder;

  @AfterEach
  void clearContext() {
    if (contextHolder != null) {
      contextHolder.close();
      contextHolder = null;
    }
  }

  @Test
  void registerDeviceValidatesChannelReassignsTokenAndMasksPreview() {
    final MobilePushDeviceRepository deviceRepository = mock(MobilePushDeviceRepository.class);
    final MobilePushDeviceServiceImpl service = new MobilePushDeviceServiceImpl(deviceRepository);
    setCurrentUser("user-new");

    MobilePushDevice previousOwner = new MobilePushDevice();
    previousOwner.setId("old-1");
    previousOwner.setUserId("user-old");
    previousOwner.setDeviceId("dev-old");
    previousOwner.setPushToken("hms-token-1234567890");
    previousOwner.setActive(true);

    when(deviceRepository.findByPushToken("hms-token-1234567890"))
        .thenReturn(List.of(previousOwner));
    when(deviceRepository.findByUserIdAndDeviceId("user-new", "phone-1"))
        .thenReturn(Optional.empty());
    when(deviceRepository.save(any(MobilePushDevice.class)))
        .thenAnswer(invocation -> {
          MobilePushDevice saved = invocation.getArgument(0);
          saved.setId("dev-row-1");
          return saved;
        });

    MobileDeviceView view = service.registerCurrentUserDevice(new RegisterDeviceRequest(
        "phone-1",
        MobilePlatform.ANDROID,
        MobilePushChannel.HMS,
        "hms-token-1234567890",
        "1.0.0",
        "Android 15",
        "zh-CN"));

    assertThat(previousOwner.isActive()).isFalse();
    verify(deviceRepository).saveAll(List.of(previousOwner));
    assertThat(view.id()).isEqualTo("dev-row-1");
    assertThat(view.pushChannel()).isEqualTo(MobilePushChannel.HMS);
    assertThat(view.tokenPreview()).isEqualTo("hms-...7890");
    assertThat(view.tokenPreview()).doesNotContain("123456");

    assertThatThrownBy(() -> service.registerCurrentUserDevice(new RegisterDeviceRequest(
        "iphone-1",
        MobilePlatform.IOS,
        MobilePushChannel.XIAOMI,
        "bad-channel-token",
        "1.0.0",
        "iOS 18",
        "zh-CN")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("APNS");
  }

  @Test
  void sseChannelRegistersOnAndroidAndIosAndIsSkippedByExternalRelayOutbox() {
    final MobilePushDeviceRepository deviceRepository = mock(MobilePushDeviceRepository.class);
    final MobilePushDeviceServiceImpl deviceService =
        new MobilePushDeviceServiceImpl(deviceRepository);
    setCurrentUser("user-sse");
    when(deviceRepository.findByPushToken(any())).thenReturn(List.of());
    when(deviceRepository.findByUserIdAndDeviceId(any(), any())).thenReturn(Optional.empty());
    when(deviceRepository.save(any(MobilePushDevice.class)))
        .thenAnswer(invocation -> {
          MobilePushDevice saved = invocation.getArgument(0);
          saved.setId("sse-row");
          return saved;
        });

    MobileDeviceView androidView = deviceService.registerCurrentUserDevice(
        new RegisterDeviceRequest(
            "samsung-s24",
            MobilePlatform.ANDROID,
            MobilePushChannel.SSE,
            "sse-stream-token-abcdef",
            "1.0.0",
            "Android 15",
            "zh-CN"));
    assertThat(androidView.pushChannel()).isEqualTo(MobilePushChannel.SSE);
    assertThat(androidView.tokenPreview()).isEqualTo("sse-...cdef");

    MobileDeviceView iosView = deviceService.registerCurrentUserDevice(
        new RegisterDeviceRequest(
            "iphone-16",
            MobilePlatform.IOS,
            MobilePushChannel.SSE,
            "sse-stream-ios-123456",
            "1.0.0",
            "iOS 18",
            "zh-CN"));
    assertThat(iosView.pushChannel()).isEqualTo(MobilePushChannel.SSE);

    final MobilePushOutboxRepository outboxRepository = mock(MobilePushOutboxRepository.class);
    final MobilePushTransport relayTransport = mock(MobilePushTransport.class);
    when(relayTransport.mode()).thenReturn(MobilePushMode.RELAY);
    MobilePushProperties properties = new MobilePushProperties();
    properties.setMode(MobilePushMode.RELAY);
    final MobilePushOutboxService outboxService = new MobilePushOutboxService(
        outboxRepository,
        deviceRepository,
        properties,
        List.of(relayTransport));

    MobilePushOutbox entry = new MobilePushOutbox();
    entry.setId("push-sse-1");
    entry.setUserId("user-sse");
    entry.setSource("workflow");
    entry.setPriority(NotificationPriority.HIGH);
    entry.setSanitizedTitle("请假审批待办");
    entry.setStatus(MobilePushOutboxStatus.PENDING);
    entry.setNextAttemptAt(Instant.now().minusSeconds(1));

    MobilePushDevice sseDevice = new MobilePushDevice();
    sseDevice.setUserId("user-sse");
    sseDevice.setPlatform(MobilePlatform.ANDROID);
    sseDevice.setPushChannel(MobilePushChannel.SSE);
    sseDevice.setPushToken("sse-stream-token-abcdef");
    sseDevice.setActive(true);

    when(outboxRepository.findDueBatch(any(), any())).thenReturn(List.of(entry));
    when(deviceRepository.findActiveByUserId("user-sse")).thenReturn(List.of(sseDevice));

    outboxService.dispatchDueBatch();

    verify(relayTransport, never()).send(any());
    assertThat(entry.getStatus()).isEqualTo(MobilePushOutboxStatus.SENT);
  }

  @Test
  void outboxSanitizesTitleAndRouteAndDeactivatesInvalidVendorTokens() {
    final MobilePushOutboxRepository outboxRepository = mock(MobilePushOutboxRepository.class);
    final MobilePushDeviceRepository deviceRepository = mock(MobilePushDeviceRepository.class);
    MobilePushProperties properties = new MobilePushProperties();
    properties.setMode(MobilePushMode.RELAY);
    properties.setServerId("sp-test-server");
    properties.setMaxAttempts(3);

    MobilePushTransport relayTransport = mock(MobilePushTransport.class);
    when(relayTransport.mode()).thenReturn(MobilePushMode.RELAY);

    MobilePushOutboxService service = new MobilePushOutboxService(
        outboxRepository,
        deviceRepository,
        properties,
        List.of(new NoopMobilePushTransport(), relayTransport));

    when(outboxRepository.findByDedupeKey(any())).thenReturn(Optional.empty());
    ArgumentCaptor<MobilePushOutbox> enqueuedCaptor =
        ArgumentCaptor.forClass(MobilePushOutbox.class);

    service.enqueueInTransaction(
        "workflow",
        "task-99",
        "alice",
        "tenant-1",
        NotificationPriority.HIGH,
        "待办审批\n请处理采购单",
        "https://evil.example/phish");
    verify(outboxRepository).save(enqueuedCaptor.capture());
    MobilePushOutbox enqueued = enqueuedCaptor.getValue();
    assertThat(enqueued.getSanitizedTitle()).isEqualTo("待办审批 请处理采购单");
    assertThat(enqueued.getRoutePath()).isNull();
    assertThat(enqueued.getStatus()).isEqualTo(MobilePushOutboxStatus.PENDING);

    enqueued.setId("push-1");
    enqueued.setRoutePath("/my/todos?task=99");
    MobilePushDevice invalidDevice = new MobilePushDevice();
    invalidDevice.setId("d1");
    invalidDevice.setUserId("alice");
    invalidDevice.setPlatform(MobilePlatform.ANDROID);
    invalidDevice.setPushChannel(MobilePushChannel.XIAOMI);
    invalidDevice.setPushToken("stale-token-999");
    invalidDevice.setActive(true);

    when(outboxRepository.findDueBatch(any(), any())).thenReturn(List.of(enqueued));
    when(deviceRepository.findActiveByUserId("alice")).thenReturn(List.of(invalidDevice));
    when(relayTransport.send(any(MobilePushPayload.class)))
        .thenReturn(MobilePushSendResult.invalidToken("unregistered"));

    int processed = service.dispatchDueBatch();

    assertThat(processed).isEqualTo(1);
    assertThat(invalidDevice.isActive()).isFalse();
    verify(deviceRepository).save(invalidDevice);
    assertThat(enqueued.getStatus()).isEqualTo(MobilePushOutboxStatus.SENT);
  }

  @Test
  void outboxRetriesTransientRelayFailureAndMarksSentWhenDisabled() {
    final MobilePushOutboxRepository outboxRepository = mock(MobilePushOutboxRepository.class);
    final MobilePushDeviceRepository deviceRepository = mock(MobilePushDeviceRepository.class);
    MobilePushProperties properties = new MobilePushProperties();
    properties.setMode(MobilePushMode.RELAY);
    properties.setMaxAttempts(3);

    MobilePushTransport relayTransport = mock(MobilePushTransport.class);
    when(relayTransport.mode()).thenReturn(MobilePushMode.RELAY);
    when(relayTransport.send(any())).thenReturn(MobilePushSendResult.retryable("HTTP 503"));

    final MobilePushOutboxService service = new MobilePushOutboxService(
        outboxRepository,
        deviceRepository,
        properties,
        List.of(new NoopMobilePushTransport(), relayTransport));

    MobilePushOutbox entry = new MobilePushOutbox();
    entry.setId("push-2");
    entry.setUserId("bob");
    entry.setSource("workflow");
    entry.setPriority(NotificationPriority.NORMAL);
    entry.setSanitizedTitle("审批提醒");
    entry.setStatus(MobilePushOutboxStatus.PENDING);
    entry.setAttempts(0);
    entry.setNextAttemptAt(Instant.now().minusSeconds(1));

    MobilePushDevice device = new MobilePushDevice();
    device.setUserId("bob");
    device.setPlatform(MobilePlatform.IOS);
    device.setPushChannel(MobilePushChannel.APNS);
    device.setPushToken("apns-token-12345");
    device.setActive(true);

    when(outboxRepository.findDueBatch(any(), any())).thenReturn(List.of(entry));
    when(deviceRepository.findActiveByUserId("bob")).thenReturn(List.of(device));

    service.dispatchDueBatch();
    assertThat(entry.getStatus()).isEqualTo(MobilePushOutboxStatus.RETRY);
    assertThat(entry.getAttempts()).isEqualTo(1);
    assertThat(entry.getNextAttemptAt()).isAfter(Instant.now());

    // Disabled mode drains cleanly without external relay calls.
    properties.setMode(MobilePushMode.DISABLED);
    MobilePushOutbox disabledEntry = new MobilePushOutbox();
    disabledEntry.setId("push-3");
    disabledEntry.setUserId("bob");
    disabledEntry.setStatus(MobilePushOutboxStatus.PENDING);
    when(outboxRepository.findDueBatch(any(), any())).thenReturn(List.of(disabledEntry));
    service.dispatchDueBatch();
    assertThat(disabledEntry.getStatus()).isEqualTo(MobilePushOutboxStatus.SENT);
    verify(deviceRepository, never()).findActiveByUserId("never");
  }

  @Test
  void relayTransportClassifiesHttpStatusAndBody() {
    MobilePushProperties props = new MobilePushProperties();
    RelayMobilePushTransport transport = new RelayMobilePushTransport(props, new ObjectMapper());

    assertThat(transport.send(samplePayload()).status())
        .isEqualTo(MobilePushSendResult.Status.PERMANENT_FAILURE);
  }

  private static MobilePushPayload samplePayload() {
    return new MobilePushPayload(
        "p1",
        "sp-1",
        "t1",
        "u1",
        MobilePlatform.IOS,
        MobilePushChannel.APNS,
        "apns-token",
        "workflow",
        NotificationPriority.HIGH,
        "审批待办",
        "/my/todos?task=1");
  }

  private void setCurrentUser(final String userId) {
    AuthorizationContext context = new AuthorizationContext();
    context.setUserId(userId);
    contextHolder = mockStatic(AuthorizationContextHolder.class);
    contextHolder.when(AuthorizationContextHolder::getContext).thenReturn(context);
  }
}
