package org.simplepoint.plugin.content.rest;

import jakarta.persistence.OptimisticLockException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Namespaced, sanitized error envelopes for Enterprise Content REST endpoints. */
@RestControllerAdvice(
    assignableTypes = {
      ContentAnnouncementController.class,
      ContentPolicyController.class,
      ContentNewsController.class,
      ContentPortalFeedController.class
    })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ContentExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ContentExceptionHandler.class);

  /** Translates a typed {@link ContentException} into a structured error envelope response. */
  @ExceptionHandler(ContentException.class)
  public ResponseEntity<Map<String, Object>> domainError(final ContentException error) {
    if (error.httpStatus() >= 500) {
      log.error("Content domain error {}: {}", error.code(), error.getMessage(), error);
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", error.code());
    body.put("messageKey", error.messageKey());
    body.put("message", error.getMessage());
    if (!error.details().isEmpty()) {
      body.put("details", error.details());
    }
    return ResponseEntity.status(error.httpStatus()).body(body);
  }

  /** Translates malformed request and binding exceptions into a 400 error envelope. */
  @ExceptionHandler({
    InvalidQueryException.class,
    IllegalArgumentException.class,
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    BindException.class
  })
  public ResponseEntity<Map<String, Object>> invalidRequest(final Exception error) {
    log.warn("Invalid request on content endpoint: {}", error.getMessage());
    return ResponseEntity.badRequest()
        .body(
            Map.of(
                "code", ContentErrorCode.CONTENT_INVALID_REQUEST.code(),
                "messageKey", ContentErrorCode.CONTENT_INVALID_REQUEST.messageKey(),
                "message", ContentErrorCode.CONTENT_INVALID_REQUEST.defaultMessage()));
  }

  /** Translates Spring Security access denial into a 403 error envelope. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> accessDenied(final AccessDeniedException error) {
    return ResponseEntity.status(403)
        .body(
            Map.of(
                "code", ContentErrorCode.CONTENT_ACCESS_DENIED.code(),
                "messageKey", ContentErrorCode.CONTENT_ACCESS_DENIED.messageKey(),
                "message", ContentErrorCode.CONTENT_ACCESS_DENIED.defaultMessage()));
  }

  /** Translates optimistic locking and uniqueness violations into a 409 conflict envelope. */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    OptimisticLockException.class,
    DataIntegrityViolationException.class
  })
  public ResponseEntity<Map<String, Object>> conflict(final Exception error) {
    log.warn("Conflict on content endpoint: {}", error.getMessage());
    return ResponseEntity.status(409)
        .body(
            Map.of(
                "code", ContentErrorCode.CONTENT_CONFLICT.code(),
                "messageKey", ContentErrorCode.CONTENT_CONFLICT.messageKey(),
                "message", ContentErrorCode.CONTENT_CONFLICT.defaultMessage()));
  }

  /** Translates unhandled exceptions into a sanitized 500 internal error envelope. */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<Map<String, Object>> unexpected(final Exception error) {
    log.error("Unexpected error on content endpoint", error);
    return ResponseEntity.status(500)
        .body(
            Map.of(
                "code", ContentErrorCode.CONTENT_INTERNAL_ERROR.code(),
                "messageKey", ContentErrorCode.CONTENT_INTERNAL_ERROR.messageKey(),
                "message", ContentErrorCode.CONTENT_INTERNAL_ERROR.defaultMessage()));
  }
}
