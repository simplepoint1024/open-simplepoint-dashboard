package org.simplepoint.plugin.contacts.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Stable, namespaced error envelopes for contacts REST endpoints. */
@RestControllerAdvice(
    assignableTypes = {ContactsController.class, ContactsDirectoryConnectorController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ContactsExceptionHandler {

  /** Maps typed contacts domain failures to stable {@code code} and {@code messageKey}. */
  @ExceptionHandler(ContactsException.class)
  public ResponseEntity<Map<String, Object>> domainError(final ContactsException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", error.code());
    body.put("messageKey", error.messageKey());
    body.put("message", error.getMessage());
    return ResponseEntity.status(error.httpStatus()).body(body);
  }

  /** Maps invalid platform table query expressions to HTTP 400. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, Object>> invalidQuery(final InvalidQueryException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "CONTACTS_INVALID_QUERY");
    body.put("messageKey", "contacts.error.invalidRequest");
    body.put("message", error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps illegal arguments to HTTP 400 with a namespaced validation messageKey. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> invalid(final IllegalArgumentException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "CONTACTS_INVALID_REQUEST");
    body.put("messageKey", "contacts.error.invalidRequest");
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
    body.put("code", "CONTACTS_CONFLICT");
    body.put("messageKey", "contacts.error.conflict");
    body.put("message", "联系人记录已变更，请刷新后重试");
    return ResponseEntity.status(409).body(body);
  }
}
