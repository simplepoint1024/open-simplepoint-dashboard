package org.simplepoint.plugin.notification.rest.push;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.notification.api.vo.NotificationModels.AudienceContext;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class NotificationSseBrokerTest {

  @Test
  void heartbeatSurvivesBrokenClientWithoutCallingCompleteAfterIoException() throws Exception {
    final NotificationSseBroker broker = new NotificationSseBroker();
    final AudienceContext audience =
        new AudienceContext("user-1", AuthorizationScopeType.PLATFORM, null);
    SseEmitter healthy = broker.connect(audience);
    assertDoesNotThrow(healthy::toString);

    final AtomicBoolean brokenCompleteCalled = new AtomicBoolean(false);
    final AtomicInteger healthySends = new AtomicInteger(0);
    final SseEmitter brokenEmitter =
        new SseEmitter(1000L) {
          @Override
          public void send(final SseEventBuilder builder) throws IOException {
            throw new IOException("Broken pipe");
          }

          @Override
          public void complete() {
            brokenCompleteCalled.set(true);
            throw new IllegalStateException("AsyncContext already errored");
          }
        };
    final SseEmitter recordingHealthy =
        new SseEmitter(1000L) {
          @Override
          public void send(final SseEventBuilder builder) {
            healthySends.incrementAndGet();
          }
        };

    Field clientsField = NotificationSseBroker.class.getDeclaredField("clients");
    clientsField.setAccessible(true);
    @SuppressWarnings("unchecked")
    Map<String, Object> clients = (Map<String, Object>) clientsField.get(broker);
    clients.clear();

    Class<?> clientClass =
        Class.forName(NotificationSseBroker.class.getName() + "$Client");
    var ctor = clientClass.getDeclaredConstructors()[0];
    ctor.setAccessible(true);
    clients.put("a-broken", ctor.newInstance(audience, brokenEmitter, java.time.Instant.now()));
    clients.put(
        "b-healthy", ctor.newInstance(audience, recordingHealthy, java.time.Instant.now()));

    assertDoesNotThrow(broker::heartbeat);
    assertEquals(1, healthySends.get());
    assertTrue(!brokenCompleteCalled.get());
    assertEquals(1, clients.size());
  }
}
