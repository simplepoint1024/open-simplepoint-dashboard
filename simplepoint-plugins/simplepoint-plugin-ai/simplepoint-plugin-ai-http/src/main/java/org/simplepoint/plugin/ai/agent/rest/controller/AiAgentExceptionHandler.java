package org.simplepoint.plugin.ai.agent.rest.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps AI orchestration domain exceptions into structured, non-leaking HTTP error envelopes. */
@RestControllerAdvice(basePackages = "org.simplepoint.plugin.ai.agent.rest.controller")
@Slf4j
public class AiAgentExceptionHandler {

  /** Translates typed {@link AiAgentException} failures into structured HTTP error envelopes. */
  @ExceptionHandler(AiAgentException.class)
  public ResponseEntity<Map<String, Object>> handleDomain(final AiAgentException ex) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("errorCode", ex.code());
    body.put("messageKey", ex.messageKey());
    body.put("message", ex.getMessage());
    return ResponseEntity.status(ex.httpStatus()).body(body);
  }

  /** Translates invalid argument exceptions into standardized 400 error envelopes. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> handleBadRequest(final IllegalArgumentException ex) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("errorCode", AiAgentErrorCode.AI_AGENT_INVALID_REQUEST.code());
    body.put("messageKey", AiAgentErrorCode.AI_AGENT_INVALID_REQUEST.messageKey());
    body.put("message", AiAgentErrorCode.AI_AGENT_INVALID_REQUEST.defaultMessage());
    return ResponseEntity.status(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST.httpStatus()).body(body);
  }

  /** Translates Spring Security access denied exceptions into standardized 403 error envelopes. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> handleDenied(final AccessDeniedException ex) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("errorCode", AiAgentErrorCode.AI_AGENT_ACCESS_DENIED.code());
    body.put("messageKey", AiAgentErrorCode.AI_AGENT_ACCESS_DENIED.messageKey());
    body.put("message", AiAgentErrorCode.AI_AGENT_ACCESS_DENIED.defaultMessage());
    return ResponseEntity.status(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED.httpStatus()).body(body);
  }
}
