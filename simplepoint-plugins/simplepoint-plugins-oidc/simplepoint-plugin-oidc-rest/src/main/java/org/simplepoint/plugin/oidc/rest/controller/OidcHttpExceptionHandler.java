package org.simplepoint.plugin.oidc.rest.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.base.InvalidDecimalValueException;
import org.simplepoint.core.permission.InvalidPermissionPolicyException;
import org.simplepoint.core.query.InvalidQueryException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Translates OIDC client validation and state failures into structured HTTP JSON envelopes. */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = OidcClientController.class)
public class OidcHttpExceptionHandler {

  /** Handles domain validation errors while preserving global platform exception contracts. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, String>> invalidArgument(final IllegalArgumentException error) {
    if (error instanceof InvalidQueryException) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_QUERY", "message", error.getMessage()));
    }
    if (error instanceof InvalidPermissionPolicyException) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_PERMISSION_POLICY", "message", error.getMessage()));
    }
    if (error instanceof InvalidDecimalValueException) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_DECIMAL_VALUE", "message", error.getMessage()));
    }
    Map<String, String> body = new LinkedHashMap<>();
    body.put("code", "OIDC_INVALID_REQUEST");
    body.put("messageKey", "oidc.error.invalidRequest");
    body.put(
        "message",
        error.getMessage() == null || error.getMessage().isBlank()
            ? "OIDC 客户端配置无效"
            : error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Handles OIDC client state conflicts as HTTP 409 JSON envelopes. */
  @ExceptionHandler(IllegalStateException.class)
  public ResponseEntity<Map<String, String>> invalidState(final IllegalStateException error) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("code", "OIDC_OPERATION_CONFLICT");
    body.put("messageKey", "oidc.error.operationConflict");
    body.put(
        "message",
        error.getMessage() == null || error.getMessage().isBlank()
            ? "当前状态不允许该 OIDC 操作"
            : error.getMessage());
    return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
  }
}
