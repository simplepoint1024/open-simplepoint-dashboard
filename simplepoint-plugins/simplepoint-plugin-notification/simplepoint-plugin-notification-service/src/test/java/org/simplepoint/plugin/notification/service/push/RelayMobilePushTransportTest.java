package org.simplepoint.plugin.notification.service.push;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.notification.api.push.MobilePushSendResult;

/** Tests HTTP response classification for {@link RelayMobilePushTransport}. */
class RelayMobilePushTransportTest {

  private final RelayMobilePushTransport transport =
      new RelayMobilePushTransport(new MobilePushProperties(), new ObjectMapper());

  @Test
  void classifiesRelayResponsesIntoDeliveredInvalidTokenRetryableAndPermanent() {
    assertThat(transport.classifyResponse(200, "{\"status\":\"DELIVERED\"}").status())
        .isEqualTo(MobilePushSendResult.Status.DELIVERED);
    assertThat(transport.classifyResponse(200, "{\"status\":\"INVALID_TOKEN\"}").status())
        .isEqualTo(MobilePushSendResult.Status.INVALID_TOKEN);
    assertThat(transport.classifyResponse(410, "").status())
        .isEqualTo(MobilePushSendResult.Status.INVALID_TOKEN);
    assertThat(transport.classifyResponse(429, "rate limited").status())
        .isEqualTo(MobilePushSendResult.Status.RETRYABLE_FAILURE);
    assertThat(transport.classifyResponse(503, "upstream down").status())
        .isEqualTo(MobilePushSendResult.Status.RETRYABLE_FAILURE);
    assertThat(transport.classifyResponse(400, "bad payload").status())
        .isEqualTo(MobilePushSendResult.Status.PERMANENT_FAILURE);
  }
}
