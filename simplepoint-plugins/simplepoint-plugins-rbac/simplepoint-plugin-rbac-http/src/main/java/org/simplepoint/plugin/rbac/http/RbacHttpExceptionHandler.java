package org.simplepoint.plugin.rbac.http;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.base.InvalidDecimalValueException;
import org.simplepoint.core.permission.InvalidPermissionPolicyException;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.rbac.core.rest.controller.CurrentUserAccessController;
import org.simplepoint.plugin.rbac.core.rest.controller.DataScopeController;
import org.simplepoint.plugin.rbac.core.rest.controller.FieldScopeController;
import org.simplepoint.plugin.rbac.core.rest.controller.PlatformAccountController;
import org.simplepoint.plugin.rbac.core.rest.controller.RoleController;
import org.simplepoint.plugin.rbac.core.rest.controller.RoleResourceConfigurationController;
import org.simplepoint.plugin.rbac.core.rest.controller.TenantDirectoryController;
import org.simplepoint.plugin.rbac.core.rest.controller.TenantMemberController;
import org.simplepoint.plugin.rbac.core.rest.controller.UserPreferenceController;
import org.simplepoint.plugin.rbac.core.rest.controller.UsersController;
import org.simplepoint.plugin.rbac.resource.rest.endpoint.MicroAppController;
import org.simplepoint.plugin.rbac.tenant.rest.controller.ApplicationController;
import org.simplepoint.plugin.rbac.tenant.rest.controller.PackageController;
import org.simplepoint.plugin.rbac.tenant.rest.controller.TenantController;
import org.simplepoint.plugin.rbac.tenant.rest.controller.TenantLegacyAdoptionController;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates domain input validation and state conflicts for identity/RBAC controllers that do not
 * have a specialized domain advice into bounded JSON error envelopes instead of HTTP 500.
 */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice(
    assignableTypes = {
      RoleController.class,
      UsersController.class,
      TenantController.class,
      TenantMemberController.class,
      FieldScopeController.class,
      DataScopeController.class,
      ApplicationController.class,
      PackageController.class,
      MicroAppController.class,
      PlatformAccountController.class,
      UserPreferenceController.class,
      RoleResourceConfigurationController.class,
      TenantDirectoryController.class,
      CurrentUserAccessController.class,
      TenantLegacyAdoptionController.class
    })
public class RbacHttpExceptionHandler {

  /** Handles invalid input arguments while preserving global platform exception contracts. */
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
    body.put("code", "RBAC_INVALID_REQUEST");
    body.put("messageKey", "rbac.error.invalidRequest");
    body.put(
        "message",
        error.getMessage() == null || error.getMessage().isBlank()
            ? "请求参数无效"
            : error.getMessage());
    return ResponseEntity.badRequest().body(body);
  }

  /** Handles domain state conflicts as HTTP 409 JSON envelopes. */
  @ExceptionHandler(IllegalStateException.class)
  public ResponseEntity<Map<String, String>> invalidState(final IllegalStateException error) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("code", "RBAC_OPERATION_CONFLICT");
    body.put("messageKey", "rbac.error.operationConflict");
    body.put(
        "message",
        error.getMessage() == null || error.getMessage().isBlank()
            ? "当前状态不允许该操作"
            : error.getMessage());
    return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
  }
}
