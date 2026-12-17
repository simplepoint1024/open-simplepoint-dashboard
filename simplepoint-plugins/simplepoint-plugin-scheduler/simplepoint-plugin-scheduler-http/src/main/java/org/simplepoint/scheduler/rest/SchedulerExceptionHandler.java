package org.simplepoint.scheduler.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.scheduler.api.error.SchedulerErrorCode;
import org.simplepoint.plugin.scheduler.api.error.SchedulerException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Translates scheduler domain exceptions into standard localized error envelopes. */
@RestControllerAdvice(basePackageClasses = SchedulerJobController.class)
public class SchedulerExceptionHandler {

  /** Maps {@link SchedulerException} to HTTP status, stable error code, and messageKey. */
  @ExceptionHandler(SchedulerException.class)
  public ResponseEntity<Map<String, Object>> handleSchedulerException(
      final SchedulerException error) {
    var code = error.errorCode();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code.name());
    body.put("messageKey", code.messageKey());
    body.put("message", error.getMessage());
    return ResponseEntity.status(code.httpStatus()).body(body);
  }

  /** Maps invalid table query parameters to HTTP 400 with stable scheduler messageKey. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, Object>> handleInvalidQueryException(
      final InvalidQueryException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "INVALID_QUERY");
    body.put("messageKey", SchedulerErrorCode.JOB_INVALID.messageKey());
    body.put("message", error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }
}
