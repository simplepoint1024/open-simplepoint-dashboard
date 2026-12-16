package org.simplepoint.plugin.mobile.release.rest;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.plugin.mobile.release.api.MobileReleaseException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Stable, namespaced error envelopes for Mobile Release REST endpoints. */
@RestControllerAdvice(
    assignableTypes = {MobileReleaseAdminController.class, MobileReleaseClientController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MobileReleaseExceptionHandler {

  /** Maps typed mobile release domain failures to stable {@code code} and {@code messageKey}. */
  @ExceptionHandler(MobileReleaseException.class)
  public ResponseEntity<Map<String, Object>> domainError(final MobileReleaseException error) {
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
    body.put("code", "MOBILE_RELEASE_INVALID_REQUEST");
    body.put("messageKey", "mobileRelease.error.invalidRequest");
    body.put("message", error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Maps multipart upload limit breaches to HTTP 413 with a stable messageKey. */
  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<Map<String, Object>> fileTooLarge(
      final MaxUploadSizeExceededException error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "MOBILE_RELEASE_FILE_TOO_LARGE");
    body.put("messageKey", "mobileRelease.error.fileTooLarge");
    body.put("message", "安装包大小超过系统上传限制");
    return ResponseEntity.status(413).body(body);
  }

  /** Maps persistence conflicts without leaking database internals. */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    jakarta.persistence.OptimisticLockException.class,
    DataIntegrityViolationException.class
  })
  public ResponseEntity<Map<String, Object>> conflict(final Exception error) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", "MOBILE_RELEASE_CONFLICT");
    body.put("messageKey", "mobileRelease.error.conflict");
    body.put("message", "移动应用版本数据已变更，请刷新后重试");
    return ResponseEntity.status(409).body(body);
  }
}
