package org.simplepoint.plugin.i18n.rest.controller;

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

/** Translates i18n REST validation and state failures into structured HTTP JSON envelopes. */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice(basePackageClasses = I18nMessagesController.class)
public class I18nHttpExceptionHandler {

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
    body.put("code", "I18N_INVALID_REQUEST");
    body.put("messageKey", "i18n.error.invalidRequest");
    body.put(
        "message",
        error.getMessage() == null || error.getMessage().isBlank()
            ? "国际化配置请求无效"
            : error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Handles i18n state conflicts as HTTP 409 JSON envelopes. */
  @ExceptionHandler(IllegalStateException.class)
  public ResponseEntity<Map<String, String>> invalidState(final IllegalStateException error) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("code", "I18N_OPERATION_CONFLICT");
    body.put("messageKey", "i18n.error.operationConflict");
    body.put(
        "message",
        error.getMessage() == null || error.getMessage().isBlank()
            ? "当前状态不允许该国际化操作"
            : error.getMessage());
    return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
  }
}
