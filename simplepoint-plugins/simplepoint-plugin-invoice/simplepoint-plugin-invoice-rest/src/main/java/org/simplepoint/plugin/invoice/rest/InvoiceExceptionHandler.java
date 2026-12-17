package org.simplepoint.plugin.invoice.rest;

import jakarta.persistence.OptimisticLockException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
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

/** Stable, namespaced, sanitized error envelopes for Invoice Management REST endpoints. */
@RestControllerAdvice(
    assignableTypes = {
      InvoiceWalletController.class,
      InvoiceAllocationController.class,
      InvoiceVerificationController.class,
      InvoiceSettingsController.class
    })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InvoiceExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(InvoiceExceptionHandler.class);

  /** Maps typed invoice domain failures to stable {@code code}, {@code messageKey}, and details. */
  @ExceptionHandler(InvoiceException.class)
  public ResponseEntity<Map<String, Object>> domainError(final InvoiceException error) {
    if (error.httpStatus() >= 500) {
      log.error("Invoice domain error {}: {}", error.code(), error.getMessage(), error);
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

  /** Maps platform table query validation errors to HTTP 400 with a namespaced messageKey. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, Object>> invalidQuery(final InvalidQueryException error) {
    log.debug("Invalid table query on invoice endpoint: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", InvoiceErrorCode.INVOICE_INVALID_REQUEST.code());
    body.put("messageKey", InvoiceErrorCode.INVOICE_INVALID_REQUEST.messageKey());
    body.put("message", InvoiceErrorCode.INVOICE_INVALID_REQUEST.defaultMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps illegal argument errors to HTTP 400 without exposing raw internal exception prose. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> invalid(final IllegalArgumentException error) {
    log.warn("Invalid argument in invoice REST endpoint: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", InvoiceErrorCode.INVOICE_INVALID_REQUEST.code());
    body.put("messageKey", InvoiceErrorCode.INVOICE_INVALID_REQUEST.messageKey());
    body.put("message", InvoiceErrorCode.INVOICE_INVALID_REQUEST.defaultMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps malformed request payloads and type mismatches without leaking Jackson internals. */
  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    BindException.class
  })
  public ResponseEntity<Map<String, Object>> malformedRequest(final Exception error) {
    log.warn("Malformed request payload on invoice endpoint: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", InvoiceErrorCode.INVOICE_INVALID_REQUEST.code());
    body.put("messageKey", InvoiceErrorCode.INVOICE_INVALID_REQUEST.messageKey());
    body.put("message", InvoiceErrorCode.INVOICE_INVALID_REQUEST.defaultMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps access denied errors to HTTP 403 with a stable namespaced messageKey. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> accessDenied(final AccessDeniedException error) {
    log.debug("Access denied on invoice endpoint: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", InvoiceErrorCode.INVOICE_ACCESS_DENIED.code());
    body.put("messageKey", InvoiceErrorCode.INVOICE_ACCESS_DENIED.messageKey());
    body.put("message", InvoiceErrorCode.INVOICE_ACCESS_DENIED.defaultMessage());
    return ResponseEntity.status(403).body(body);
  }

  /** Maps optimistic lock and uniqueness conflicts without leaking database internals. */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    OptimisticLockException.class,
    DataIntegrityViolationException.class
  })
  public ResponseEntity<Map<String, Object>> conflict(final Exception error) {
    log.warn("Data conflict in invoice REST endpoint: {}", error.getMessage());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", InvoiceErrorCode.INVOICE_CONFLICT.code());
    body.put("messageKey", InvoiceErrorCode.INVOICE_CONFLICT.messageKey());
    body.put("message", InvoiceErrorCode.INVOICE_CONFLICT.defaultMessage());
    return ResponseEntity.status(409).body(body);
  }

  /** Catches unexpected failures without exposing internal stack traces or hostnames. */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<Map<String, Object>> unexpected(final Exception error) {
    log.error("Unexpected failure in invoice REST endpoint", error);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", InvoiceErrorCode.INVOICE_INTERNAL_ERROR.code());
    body.put("messageKey", InvoiceErrorCode.INVOICE_INTERNAL_ERROR.messageKey());
    body.put("message", InvoiceErrorCode.INVOICE_INTERNAL_ERROR.defaultMessage());
    return ResponseEntity.status(500).body(body);
  }
}
