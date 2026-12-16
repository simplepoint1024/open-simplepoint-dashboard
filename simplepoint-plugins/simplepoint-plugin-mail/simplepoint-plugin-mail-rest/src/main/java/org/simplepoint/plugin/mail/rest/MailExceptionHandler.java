package org.simplepoint.plugin.mail.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.plugin.mail.api.MailException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Stable, namespaced error envelopes for Mail REST endpoints. */
@RestControllerAdvice(
    assignableTypes = {
      MailAccountController.class,
      MailTemplateController.class,
      MailMessageController.class
    })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MailExceptionHandler {

  /** Maps typed mail domain failures to stable {@code code} and {@code messageKey}. */
  @ExceptionHandler(MailException.class)
  public ResponseEntity<Map<String, Object>> domainError(final MailException error) {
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
    body.put("code", "MAIL_INVALID_REQUEST");
    body.put("messageKey", "mail.error.invalidRequest");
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
    body.put("code", "MAIL_CONFLICT");
    body.put("messageKey", "mail.error.conflict");
    body.put("message", "邮件数据已变更，请刷新后重试");
    return ResponseEntity.status(409).body(body);
  }
}
