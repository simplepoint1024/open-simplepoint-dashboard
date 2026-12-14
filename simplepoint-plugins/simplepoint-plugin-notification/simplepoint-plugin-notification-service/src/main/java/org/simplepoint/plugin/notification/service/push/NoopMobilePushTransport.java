package org.simplepoint.plugin.notification.service.push;

import org.simplepoint.plugin.notification.api.push.MobilePushMode;
import org.simplepoint.plugin.notification.api.push.MobilePushPayload;
import org.simplepoint.plugin.notification.api.push.MobilePushSendResult;
import org.simplepoint.plugin.notification.api.push.MobilePushTransport;
import org.springframework.stereotype.Component;

/** Default no-op transport used when outbound mobile push is disabled (intranet/SSE-only mode). */
@Component
public class NoopMobilePushTransport implements MobilePushTransport {

  @Override
  public MobilePushMode mode() {
    return MobilePushMode.DISABLED;
  }

  @Override
  public MobilePushSendResult send(final MobilePushPayload payload) {
    return MobilePushSendResult.delivered();
  }
}
