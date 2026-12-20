package org.simplepoint.plugin.notification.service.webhook;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Computes and verifies HMAC-SHA256 webhook payload signatures formatted as
 * {@code sha256=<lowercase-hex>} over {@code <timestamp>.<payloadJson>}.
 */
public final class WebhookSignatureSupport {

  public static final String SIGNATURE_HEADER = "X-SimplePoint-Signature";
  public static final String TIMESTAMP_HEADER = "X-SimplePoint-Timestamp";
  public static final String EVENT_HEADER = "X-SimplePoint-Event";
  public static final String DELIVERY_ID_HEADER = "X-SimplePoint-Delivery-Id";

  private static final String HMAC_ALGORITHM = "HmacSHA256";
  private static final String SIGNATURE_PREFIX = "sha256=";

  private WebhookSignatureSupport() {}

  /** Computes {@code sha256=<hex>} over {@code timestamp + "." + payloadJson}. */
  public static String sign(
      final String secret, final String timestamp, final String payloadJson) {
    if (secret == null || secret.isBlank()) {
      return null;
    }
    try {
      Mac mac = Mac.getInstance(HMAC_ALGORITHM);
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
      String canonical = (timestamp == null ? "" : timestamp) + "." + (payloadJson == null ? "" : payloadJson);
      byte[] digest = mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
      return SIGNATURE_PREFIX + HexFormat.of().formatHex(digest);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("HmacSHA256 unavailable", ex);
    }
  }

  /** Constant-time verification of a received {@code X-SimplePoint-Signature} header. */
  public static boolean verify(
      final String secret,
      final String timestamp,
      final String payloadJson,
      final String signatureHeader) {
    if (signatureHeader == null || !signatureHeader.startsWith(SIGNATURE_PREFIX)) {
      return false;
    }
    String expected = sign(secret, timestamp, payloadJson);
    if (expected == null) {
      return false;
    }
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8),
        signatureHeader.getBytes(StandardCharsets.UTF_8));
  }
}
