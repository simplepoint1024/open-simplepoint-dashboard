/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.core.handler;

import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.core.query.InvalidQueryException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Global Http response Exception handler. */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
@RestControllerAdvice
public class GlobalExceptionHandler {
  /** Handles bean validation errors on request bodies and returns a structured bad request. */
  @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
  public ResponseEntity<Map<String, Object>> invalidRequestBody(
      org.springframework.web.bind.MethodArgumentNotValidException error) {
    var violations =
        error.getBindingResult().getAllErrors().stream()
            .limit(100)
            .map(
                item -> {
                  try {
                    return org.simplepoint.core.validation.DeclarativeFormValidation.fromConstraint(
                        item.unwrap(jakarta.validation.ConstraintViolation.class));
                  } catch (IllegalArgumentException unavailable) {
                    String field =
                        item instanceof org.springframework.validation.FieldError value
                            ? value.getField()
                            : "";
                    return new org.simplepoint.core.validation.FormViolation(
                        field, "invalid", Map.of());
                  }
                })
            .toList();
    return invalidForm(new org.simplepoint.core.validation.InvalidFormException(violations));
  }

  /** Handles declarative form validation failures with a bad request error envelope. */
  @ExceptionHandler(org.simplepoint.core.validation.InvalidFormException.class)
  public ResponseEntity<Map<String, Object>> invalidForm(
      org.simplepoint.core.validation.InvalidFormException error) {
    return ResponseEntity.badRequest()
        .body(
            Map.of(
                "code",
                "VALIDATION_FAILED",
                "messageKey",
                "form.validation.failed",
                "fieldErrors",
                error.getViolations()));
  }

  /** Handles Jakarta constraint violations and converts them to a form validation response. */
  @ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
  public ResponseEntity<Map<String, Object>> constraintViolation(
      jakarta.validation.ConstraintViolationException error) {
    return invalidForm(
        new org.simplepoint.core.validation.InvalidFormException(
            error.getConstraintViolations().stream()
                .map(org.simplepoint.core.validation.DeclarativeFormValidation::fromConstraint)
                .limit(100)
                .toList()));
  }

  /** Handles decimal precision and range violations with a bad request error response. */
  @ExceptionHandler(org.simplepoint.core.base.InvalidDecimalValueException.class)
  public ResponseEntity<Map<String, String>> invalidDecimalValue(
      org.simplepoint.core.base.InvalidDecimalValueException error) {
    return ResponseEntity.badRequest()
        .body(Map.of("code", "INVALID_DECIMAL_VALUE", "message", error.getMessage()));
  }

  /** Handles invalid permission policy errors with a bad request error response. */
  @ExceptionHandler(org.simplepoint.core.permission.InvalidPermissionPolicyException.class)
  public ResponseEntity<Map<String, String>> invalidPermissionPolicy(
      org.simplepoint.core.permission.InvalidPermissionPolicyException error) {
    return ResponseEntity.badRequest()
        .body(Map.of("code", "INVALID_PERMISSION_POLICY", "message", error.getMessage()));
  }

  /** Reject invalid query input without exposing entity names, values or SQL details. */
  @ExceptionHandler(InvalidQueryException.class)
  public ResponseEntity<Map<String, String>> invalidQuery(InvalidQueryException error) {
    return ResponseEntity.badRequest()
        .body(Map.of("code", "INVALID_QUERY", "message", error.getMessage()));
  }
}
