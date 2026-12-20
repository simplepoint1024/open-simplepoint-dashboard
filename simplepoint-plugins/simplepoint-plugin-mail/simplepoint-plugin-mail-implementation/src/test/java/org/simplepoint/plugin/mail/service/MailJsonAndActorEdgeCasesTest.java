package org.simplepoint.plugin.mail.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.service.MailActorAccess.ActorScope;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class MailJsonAndActorEdgeCasesTest {

  private MockedStatic<AuthorizationContextHolder> holderMock;

  @BeforeEach
  void setUp() {
    holderMock = mockStatic(AuthorizationContextHolder.class);
  }

  @AfterEach
  void tearDown() {
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  @Test
  void jsonSupportHandlesNullBlankMalformedAndSerializationErrors() throws Exception {
    MailJsonSupport support = new MailJsonSupport();
    assertNull(support.toJson(null));
    assertTrue(support.parseStringList(null).isEmpty());
    assertTrue(support.parseStringList("  ").isEmpty());
    assertTrue(support.parseStringList("{not-a-list").isEmpty());
    assertTrue(support.parseStringMap(null).isEmpty());
    assertTrue(support.parseStringMap("  ").isEmpty());
    assertTrue(support.parseStringMap("[not-a-map").isEmpty());
    assertTrue(support.parseVariableSpecs(null).isEmpty());
    assertTrue(support.parseVariableSpecs(" ").isEmpty());
    assertTrue(support.parseVariableSpecs("{bad").isEmpty());
    assertTrue(support.parseAttachments(null).isEmpty());
    assertTrue(support.parseAttachments(" ").isEmpty());
    assertTrue(support.parseAttachments("{bad").isEmpty());

    ObjectMapper failingMapper = mock(ObjectMapper.class);
    when(failingMapper.writeValueAsString(Map.of("k", "v")))
        .thenThrow(new JsonProcessingException("boom") {});
    MailJsonSupport failingSupport = new MailJsonSupport(failingMapper);
    MailException ex =
        assertThrows(MailException.class, () -> failingSupport.toJson(Map.of("k", "v")));
    assertEquals("MAIL_JSON_SERIALIZE_FAILED", ex.code());
  }

  @Test
  void actorAccessValidatesMissingContextTenantIdAndSpringAuthoritiesFallback() {
    MailActorAccess access = new MailActorAccess();

    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(null);
    assertThrows(AccessDeniedException.class, access::requireMessageViewAccess);

    AuthorizationContext missingTenant = new AuthorizationContext();
    missingTenant.setUserId("u-1");
    missingTenant.setScopeType(AuthorizationScopeType.TENANT);
    missingTenant.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    missingTenant.setAttributes(Map.of());
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(missingTenant);
    assertThrows(AccessDeniedException.class, access::requireMessageViewAccess);

    AuthorizationContext tenantMember = new AuthorizationContext();
    tenantMember.setUserId("u-2");
    tenantMember.setScopeType(AuthorizationScopeType.TENANT);
    tenantMember.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    tenantMember.setAttributes(Map.of("X-Tenant-Id", "t-1"));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(tenantMember);
    SecurityContextHolder.getContext()
        .setAuthentication(
            new TestingAuthenticationToken("alice.sec", "pw", List.of(() -> "mail.templates.view")));

    ActorScope actor = access.requireTemplateViewAccess();
    assertEquals("alice.sec", actor.operatorName());
    assertTrue(actor.authorities().contains("mail.templates.view"));
    assertThrows(AccessDeniedException.class, access::requireTemplateManageAccess);

    SecurityContextHolder.clearContext();
    tenantMember.setResources(List.of("mail.templates.manage"));
    ActorScope fallbackNameActor = access.requireTemplateManageAccess();
    assertEquals("u-2", fallbackNameActor.operatorName());
  }
}
