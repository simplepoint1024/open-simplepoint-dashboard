package org.simplepoint.plugin.settings.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Stable, namespaced error envelopes for System Settings REST endpoints. */
@RestControllerAdvice(assignableTypes = SystemSettingController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SystemSettingExceptionHandler {

  /** Maps typed system setting domain failures to stable {@code code} and {@code messageKey}. */
  @ExceptionHandler(SystemSettingException.class)
  public ResponseEntity<Map<String, Object>> domainError(final SystemSettingException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", error.code());
    body.put("messageKey", error.messageKey());
    body.put("message", error.getMessage());
    return ResponseEntity.status(error.httpStatus()).body(body);
  }

  /** Maps illegal arguments to HTTP 400 with a namespaced validation messageKey. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> invalid(final IllegalArgumentException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "SETTINGS_INVALID_REQUEST");
    body.put("messageKey", "settings.error.invalidRequest");
    body.put("message", error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps access-denied errors to HTTP 403 with a namespaced authorization messageKey. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> forbidden(final AccessDeniedException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "SETTINGS_FORBIDDEN");
    body.put("messageKey", "settings.error.forbidden");
    body.put("message", error.getMessage());
    return ResponseEntity.status(403).body(body);
  }

  /** Maps persistence conflicts without leaking database internals. */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    jakarta.persistence.OptimisticLockException.class,
    DataIntegrityViolationException.class
  })
  public ResponseEntity<Map<String, Object>> conflict(final Exception error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "SETTINGS_CONFLICT");
    body.put("messageKey", "settings.error.conflict");
    body.put("message", "系统参数已变更，请刷新后重试");
    return ResponseEntity.status(409).body(body);
  }
}
