package org.simplepoint.plugin.rbac.http;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.simplepoint.core.permission.InvalidPermissionPolicyException;
import org.simplepoint.core.query.InvalidQueryException;
import org.springframework.http.HttpStatus;

class RbacHttpExceptionHandlerTest {

  private final RbacHttpExceptionHandler handler = new RbacHttpExceptionHandler();

  @Test
  void preservesPlatformErrorCodesForSpecializedSubclasses() {
    var policy = handler.invalidArgument(new InvalidPermissionPolicyException("数据范围类型不能为空"));
    assertEquals(HttpStatus.BAD_REQUEST, policy.getStatusCode());
    assertEquals("INVALID_PERMISSION_POLICY", policy.getBody().get("code"));

    var query = handler.invalidArgument(new InvalidQueryException("invalid page size"));
    assertEquals(HttpStatus.BAD_REQUEST, query.getStatusCode());
    assertEquals("INVALID_QUERY", query.getBody().get("code"));

    var generic = handler.invalidArgument(new IllegalArgumentException("角色不存在"));
    assertEquals(HttpStatus.BAD_REQUEST, generic.getStatusCode());
    assertEquals("RBAC_INVALID_REQUEST", generic.getBody().get("code"));
    assertEquals("rbac.error.invalidRequest", generic.getBody().get("messageKey"));
    assertEquals("角色不存在", generic.getBody().get("message"));
  }
}
