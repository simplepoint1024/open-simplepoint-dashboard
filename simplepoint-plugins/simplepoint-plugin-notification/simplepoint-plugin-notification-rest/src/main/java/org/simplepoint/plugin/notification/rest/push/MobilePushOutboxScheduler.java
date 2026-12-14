package org.simplepoint.plugin.notification.rest.push;

import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.notification.api.service.MobilePushDispatcher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Periodically drains due transactional mobile push outbox items. */
@Slf4j
@Component
@ConditionalOnProperty(
    name = "simplepoint.notification.mobile-push.worker-enabled",
    havingValue = "true",
    matchIfMissing = true)
public class MobilePushOutboxScheduler {

  private final ObjectProvider<MobilePushDispatcher> dispatcherProvider;

  /** Creates the periodic mobile push outbox poller. */
  public MobilePushOutboxScheduler(final ObjectProvider<MobilePushDispatcher> dispatcherProvider) {
    this.dispatcherProvider = dispatcherProvider;
  }

  /** Drains one bounded batch of due mobile push outbox records. */
  @Scheduled(fixedDelayString = "${simplepoint.notification.mobile-push.poll-fixed-delay-ms:5000}")
  public void poll() {
    MobilePushDispatcher dispatcher = dispatcherProvider.getIfAvailable();
    if (dispatcher == null) {
      return;
    }
    try {
      dispatcher.dispatchDueBatch();
    } catch (RuntimeException ex) {
      log.warn("Mobile push outbox poll cycle failed; will retry on next schedule", ex);
    }
  }
}
