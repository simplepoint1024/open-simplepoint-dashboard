package org.simplepoint.security.oauth2.resourceserver.scope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.base.BaseService;
import org.simplepoint.core.ResourcePolicyContext;
import org.simplepoint.core.base.controller.BaseController;
import org.simplepoint.core.base.entity.impl.TenantBaseEntityImpl;
import org.simplepoint.core.permission.PermissionModelDescriptor;
import org.simplepoint.core.permission.PermissionPage;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.security.entity.ResourceScopeType;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class StandardResourcePermissionCatalogTest {
  @TableQuery({@QueryField("name")})
  static class Order extends TenantBaseEntityImpl<String> {
    String name;
  }

  static class Orders extends BaseController<BaseService<Order, String>, Order, String> {
    Orders() {
      super(mock(BaseService.class));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('example.orders.view')")
    public void list() {}
  }

  @Test
  void discoversAnUnlistedStandardPageAndUsesItForInheritedSchema() throws Exception {
    var scopes =
        new ClasspathResourceScopeRegistry(
            Map.of("example.orders.view", Set.of(ResourceScopeType.TENANT)),
            Map.of("example.orders.view", "example.orders.view"));
    var controller = new Orders();
    var mapping = mock(RequestMappingHandlerMapping.class);
    when(mapping.getHandlerMethods())
        .thenReturn(
            Map.of(
                RequestMappingInfo.paths("/orders").build(),
                new HandlerMethod(controller, "list")));
    var beans = new StaticListableBeanFactory(Map.of("mapping", mapping));
    var catalog =
        new StandardResourcePermissionCatalog(
            beans.getBeanProvider(RequestMappingHandlerMapping.class), scopes);
    var model = catalog.entries().get("example.orders.view");
    assertThat(model.data()).isTrue();
    assertThat(model.fieldModels()).containsExactly(Order.class.getName());
    assertThat(model.commonProperties()).containsKeys("name", "id", "createdBy", "createOrgDeptId");
    var interceptor = new ResourceScopeHandlerInterceptor(scopes);
    var request = new org.springframework.mock.web.MockHttpServletRequest();
    var response = new org.springframework.mock.web.MockHttpServletResponse();
    var handler = new HandlerMethod(controller, "schema");
    var context = new org.simplepoint.core.AuthorizationContext();
    context.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    context.setResources(Set.of("example.orders.view"));
    org.simplepoint.core.RequestContextHolder.setContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, context);
    try {
      assertThat(interceptor.preHandle(request, response, handler)).isTrue();
      assertThat(ResourcePolicyContext.get()).isEqualTo("example.orders.view");
    } finally {
      interceptor.afterCompletion(request, response, handler, null);
      org.simplepoint.core.RequestContextHolder.clearContext(
          org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    }
    assertThat(ResourcePolicyContext.get()).isNull();
  }

  @PermissionPage(value = "explicit.orders.page", model = Order.class)
  static class ExplicitPageController {
    @GetMapping
    public void list() {}
  }

  static class PlainNonBaseController {
    @GetMapping
    public void ping() {}
  }

  static class NullModelOrders extends BaseController<BaseService<Order, String>, Order, String> {
    NullModelOrders() {
      super(mock(BaseService.class));
    }

    @Override
    public PermissionModelDescriptor permissionModel() {
      return null;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('example.orders.view')")
    public void list() {}
  }

  static class ConflictingModelOrders
      extends BaseController<BaseService<Order, String>, Order, String> {
    ConflictingModelOrders() {
      super(mock(BaseService.class));
    }

    @Override
    public PermissionModelDescriptor permissionModel() {
      return new PermissionModelDescriptor(
          Order.class.getName(), false, false, "createdBy", "createOrgDeptId", Map.of());
    }

    @GetMapping
    @PreAuthorize("hasAuthority('example.orders.view')")
    public void list() {}
  }

  @Test
  void cachesEntriesSupportsExplicitPermissionPageSkipsPlainAndNullModelAndRejectsConflicts()
      throws Exception {
    final var scopes =
        new ClasspathResourceScopeRegistry(
            Map.of("example.orders.view", Set.of(ResourceScopeType.TENANT)),
            Map.of("example.orders.view", "example.orders.view"));

    var handlers = new LinkedHashMap<RequestMappingInfo, HandlerMethod>();
    var orders = new Orders();
    handlers.put(
        RequestMappingInfo.paths("/explicit").build(),
        new HandlerMethod(new ExplicitPageController(), "list"));
    handlers.put(
        RequestMappingInfo.paths("/plain").build(),
        new HandlerMethod(new PlainNonBaseController(), "ping"));
    handlers.put(
        RequestMappingInfo.paths("/null-model").build(),
        new HandlerMethod(new NullModelOrders(), "list"));
    // Two handlers with identical descriptors on the same page deduplicate cleanly
    handlers.put(
        RequestMappingInfo.paths("/orders").build(), new HandlerMethod(orders, "list"));
    handlers.put(
        RequestMappingInfo.paths("/orders-dup").build(), new HandlerMethod(new Orders(), "list"));

    var mapping = mock(RequestMappingHandlerMapping.class);
    when(mapping.getHandlerMethods()).thenReturn(handlers);
    var beans = new StaticListableBeanFactory(Map.of("mapping", mapping));
    var catalog =
        new StandardResourcePermissionCatalog(
            beans.getBeanProvider(RequestMappingHandlerMapping.class), scopes);

    var first = catalog.entries();
    var second = catalog.entries();
    assertThat(second).isSameAs(first);
    assertThat(first).containsKeys("explicit.orders.page", "example.orders.view");
    assertThat(first.get("explicit.orders.page").fieldModels())
        .containsExactly(Order.class.getName());
    verify(mapping, times(1)).getHandlerMethods();

    // Conflicting descriptors for the same page and model name fail closed
    var conflictingHandlers = new LinkedHashMap<RequestMappingInfo, HandlerMethod>();
    conflictingHandlers.put(
        RequestMappingInfo.paths("/orders-a").build(), new HandlerMethod(new Orders(), "list"));
    conflictingHandlers.put(
        RequestMappingInfo.paths("/orders-b").build(),
        new HandlerMethod(new ConflictingModelOrders(), "list"));
    var conflictMapping = mock(RequestMappingHandlerMapping.class);
    when(conflictMapping.getHandlerMethods()).thenReturn(conflictingHandlers);
    var conflictBeans = new StaticListableBeanFactory(Map.of("mapping", conflictMapping));
    var conflictCatalog =
        new StandardResourcePermissionCatalog(
            conflictBeans.getBeanProvider(RequestMappingHandlerMapping.class), scopes);
    assertThatThrownBy(conflictCatalog::entries)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Conflicting standard permission models");
  }
}
