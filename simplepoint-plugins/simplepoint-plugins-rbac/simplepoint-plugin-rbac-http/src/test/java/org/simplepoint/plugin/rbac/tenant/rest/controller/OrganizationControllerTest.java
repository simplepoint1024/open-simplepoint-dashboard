package org.simplepoint.plugin.rbac.tenant.rest.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.rbac.tenant.api.service.OrganizationService;
import org.simplepoint.plugin.rbac.tenant.api.vo.OrganizationOptionPage;
import org.simplepoint.plugin.rbac.tenant.api.vo.OrganizationOptionVo;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

class OrganizationControllerTest {

  @AfterEach
  void clearContext() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void publishedAppPageMemberCanQueryOrganizationOptionsWhileUnprivilegedOrAnonymousIsDenied() {
    AtomicInteger calls = new AtomicInteger();
    OrganizationService service =
        (OrganizationService)
            Proxy.newProxyInstance(
                OrganizationService.class.getClassLoader(),
                new Class<?>[] {OrganizationService.class},
                (proxy, method, args) -> {
                  if ("options".equals(method.getName())) {
                    calls.incrementAndGet();
                    return new OrganizationOptionPage(
                        List.of(
                            new OrganizationOptionVo(
                                "dept-1", "研发部", "RD", null, "DEPARTMENT", null, 1, true, false)),
                        0,
                        20,
                        false);
                  }
                  throw new UnsupportedOperationException(method.getName());
                });

    OrganizationController controller = new OrganizationController(service);
    var pageable = PageRequest.of(0, 20);

    // Anonymous / missing context is denied.
    assertThrows(
        AccessDeniedException.class,
        () -> controller.options("研发", null, null, null, true, pageable));

    // User without org/workflow/app runtime grant is denied.
    AuthorizationContext unprivileged = new AuthorizationContext();
    unprivileged.setScopeType(AuthorizationScopeType.TENANT);
    unprivileged.setUserId("u-2");
    unprivileged.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    unprivileged.setResources(Set.of("personal.todo.view"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, unprivileged);
    assertThrows(
        AccessDeniedException.class,
        () -> controller.options("研发", null, null, null, true, pageable));
    assertEquals(0, calls.get());

    // Ordinary tenant member with a published app page grant can load organization options.
    AuthorizationContext appMember = new AuthorizationContext();
    appMember.setScopeType(AuthorizationScopeType.TENANT);
    appMember.setUserId("u-1");
    appMember.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    appMember.setResources(Set.of("app.runtime.page.leave1234"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, appMember);

    var response = controller.options("研发", null, null, null, true, pageable);
    assertNotNull(response.getBody());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> content =
        (List<Map<String, Object>>) response.getBody().get("content");
    assertEquals(1, content.size());
    assertEquals("dept-1", content.getFirst().get("id"));
    assertEquals("研发部", content.getFirst().get("name"));
    assertEquals(1, calls.get());
  }
}
