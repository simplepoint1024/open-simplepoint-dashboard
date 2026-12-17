package org.simplepoint.plugin.invoice.service.provider;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Bounded streaming HTTP response reader and raw-payload truncation utility preventing memory
 * exhaustion and oversized audit records from untrusted webhook endpoints.
 */
final class WebhookHttpSupport {

  /** Hard ceiling for external OCR and verification webhook response bodies (2 MiB). */
  static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

  /** Hard ceiling for persisted {@code rawPayloadJson} verification evidence (32 KiB chars). */
  static final int MAX_STORED_RAW_PAYLOAD_CHARS = 32 * 1024;

  private static final int BUFFER_SIZE = 8192;

  private WebhookHttpSupport() {}

  /**
   * Reads a UTF-8 response body from {@code input} enforcing {@code maxBytes} strictly during
   * streaming so oversized responses are aborted before buffering.
   */
  static String readBoundedUtf8(final InputStream input, final int maxBytes) throws IOException {
    if (input == null) {
      return "";
    }
    int limit = Math.max(1, maxBytes);
    ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(BUFFER_SIZE, limit));
    byte[] buffer = new byte[BUFFER_SIZE];
    int total = 0;
    int read;
    while ((read = input.read(buffer)) != -1) {
      total += read;
      if (total > limit) {
        throw new IOException("Webhook response exceeded maximum allowed size of " + limit + " bytes");
      }
      out.write(buffer, 0, read);
    }
    return out.toString(StandardCharsets.UTF_8);
  }

  /** Truncates stored raw webhook JSON payloads to {@link #MAX_STORED_RAW_PAYLOAD_CHARS}. */
  static String truncateRawPayload(final String raw) {
    if (raw == null || raw.length() <= MAX_STORED_RAW_PAYLOAD_CHARS) {
      return raw;
    }
    return raw.substring(0, MAX_STORED_RAW_PAYLOAD_CHARS);
  }
}
