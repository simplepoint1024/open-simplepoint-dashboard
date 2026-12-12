package org.simplepoint.dna.http;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.http.Response;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Shared structured JSON error envelope factory for DNA HTTP controllers. */
public final class DnaHttpErrors {

  private static final String DEFAULT_BAD_REQUEST_MESSAGE = "请求参数无效";

  private DnaHttpErrors() {}

  /** Builds a standard HTTP 400 JSON error response with code, messageKey, and message. */
  public static Response<Map<String, String>> badRequest(final String message) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("code", "DNA_INVALID_REQUEST");
    body.put("messageKey", "dna.error.invalidRequest");
    body.put(
        "message",
        message == null || message.isBlank() ? DEFAULT_BAD_REQUEST_MESSAGE : message);
    return Response.of(
        ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body));
  }
}
