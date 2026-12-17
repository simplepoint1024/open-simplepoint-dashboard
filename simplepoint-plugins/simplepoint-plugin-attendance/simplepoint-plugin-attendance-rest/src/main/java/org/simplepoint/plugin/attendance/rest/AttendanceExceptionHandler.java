package org.simplepoint.plugin.attendance.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Stable, namespaced error envelopes for attendance REST endpoints. */
@RestControllerAdvice(assignableTypes = AttendanceController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AttendanceExceptionHandler {

  /** Maps typed attendance domain failures to stable {@code code} and {@code messageKey}. */
  @ExceptionHandler(AttendanceException.class)
  public ResponseEntity<Map<String, Object>> domainError(final AttendanceException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", error.code());
    body.put("messageKey", error.messageKey());
    body.put("message", error.getMessage());
    return ResponseEntity.status(error.httpStatus()).body(body);
  }

  /** Maps invalid platform table queries to HTTP 400 without exposing persistence internals. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, Object>> invalidQuery(final InvalidQueryException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "INVALID_QUERY");
    body.put("messageKey", "error.badRequest");
    body.put("message", error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps illegal arguments to HTTP 400 with a namespaced validation messageKey. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> invalid(final IllegalArgumentException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "ATTENDANCE_INVALID_REQUEST");
    body.put("messageKey", "attendance.error.invalidRequest");
    body.put("message", error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps persistence conflicts without leaking database internals. */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    jakarta.persistence.OptimisticLockException.class,
    DataIntegrityViolationException.class
  })
  public ResponseEntity<Map<String, Object>> conflict(final Exception error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "ATTENDANCE_CONFLICT");
    body.put("messageKey", "attendance.error.conflict");
    body.put("message", "考勤记录或配置已变更，请刷新后重试");
    return ResponseEntity.status(409).body(body);
  }
}
