package org.simplepoint.security.oauth2.resourceserver.composition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.DispatcherType;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.cache.CacheService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleDescriptor;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleHttpRoutes;
import org.simplepoint.platform.composition.ModuleInitializationContext;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.security.context.AuthorizationContextResolver;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class ModuleAuthorizationContextsTest {
  private final ModuleCatalog catalog =
      new ModuleCatalog(
          List.of(
              Alpha.class,
              Beta.class,
              Protocol.class,
              Missing.class,
              PlainNoHttp.class,
              RootMounted.class));

  @AfterEach
  void cleanup() {
    SecurityContextHolder.clearContext();
    org.simplepoint.core.RequestContextHolder.clearContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void modularAutoConfigurationDoesNotResolveAnUnownedPolicyClient() {
    new org.springframework.boot.test.context.runner.WebApplicationContextRunner()
        .withConfiguration(
            org.springframework.boot.autoconfigure.AutoConfigurations.of(
                org.simplepoint.security.oauth2.resourceserver.config
                    .ResourceServerAutoConfiguration.class))
        .withUserConfiguration(WebSecurity.class)
        .withBean(
            org.simplepoint.platform.composition.ModulePlan.class,
            () -> catalog.plan(List.of("alpha")))
        .withBean(CacheService.class, () -> mock(CacheService.class))
        .withBean(
            com.fasterxml.jackson.databind.ObjectMapper.class,
            com.fasterxml.jackson.databind.ObjectMapper::new)
        .withBean(
            org.springframework.security.oauth2.jwt.JwtDecoder.class,
            () -> mock(org.springframework.security.oauth2.jwt.JwtDecoder.class))
        .run(
            context -> {
              assertThat(context)
                  .hasNotFailed()
                  .hasSingleBean(ModuleAuthorizationContexts.class)
                  .doesNotHaveBean(AuthorizationContextResolver.class)
                  .doesNotHaveBean(AuthorizationContextService.class);
            });
  }

  @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
  @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
  static class WebSecurity {}

  @Test
  void moduleContributionIsMandatoryAndItsContractIsPartOfPlanning() {
    var alpha = catalog.plan(List.of("alpha"));
    assertThat(alpha.modules().getFirst().consumes().values())
        .contains(AuthorizationContextService.class);
    assertThatThrownBy(
            () ->
                new ModuleAuthorizationContexts(
                    catalog.plan(List.of("missing")), mock(CacheService.class), "/rpc"))
        .hasMessageContaining("MISSING_HTTP_AUTHORIZATION_CONTRIBUTION");
    new ModuleAuthorizationContexts(
        catalog.plan(List.of("protocol")), mock(CacheService.class), "/rpc");
  }

  @Test
  void eachStaticBoundaryUsesItsBoundClientIgnoringCallerAndSubjectHeaders() throws Exception {
    var filter =
        new ModuleAuthorizationContexts(
            catalog.plan(List.of("alpha", "beta")), mock(CacheService.class), "/rpc");
    var alpha = client("alpha.read");
    var beta = client("beta.read");
    prepare(filter, "alpha", alpha);
    prepare(filter, "beta", beta);
    invoke(filter, "/platform/alpha/records", "/platform", "alpha.read");
    verifyNoInteractions(beta);
    invoke(filter, "/beta/records", "", "beta.read");
    verify(alpha)
        .checkedCalculate(eq(null), eq("user-1"), eq(null), eq(Map.of("X-User-Id", "user-1")));
    verify(beta)
        .checkedCalculate(eq(null), eq("user-1"), eq(null), eq(Map.of("X-User-Id", "user-1")));
  }

  @Test
  void unboundOrDuplicateContributionsFailWithoutBorrowingAnotherClient() throws Exception {
    var filter =
        new ModuleAuthorizationContexts(
            catalog.plan(List.of("alpha", "beta")), mock(CacheService.class), "/rpc");
    var client = client("alpha.read");
    prepare(filter, "alpha", client);
    assertThatThrownBy(() -> prepare(filter, "alpha", client))
        .hasMessageContaining("DUPLICATE_HTTP_AUTHORIZATION");
    assertThatThrownBy(() -> prepare(filter, "missing", client))
        .hasMessageContaining("UNOWNED_HTTP_AUTHORIZATION");
    assertThatThrownBy(() -> invoke(filter, "/beta/records", "", "beta.read"))
        .hasMessageContaining("HTTP_AUTHORIZATION_NOT_PREPARED");
    verifyNoInteractions(client);
  }

  @Test
  void mountedInternalAndStaticPathsDoNotUseAnEndUserPolicyClient() throws Exception {
    var filter =
        new ModuleAuthorizationContexts(
            catalog.plan(List.of("alpha")), mock(CacheService.class), "/rpc");
    var client = client("alpha.read");
    prepare(filter, "alpha", client);
    for (String path :
        List.of(
            "/platform/alpha/internal/source",
            "/platform/alpha/mf/entry.js",
            "/platform/other/records")) {
      var request = request(path, "/platform");
      filter
          .filter()
          .doFilter(
              request,
              new MockHttpServletResponse(),
              (req, res) -> assertThat(AuthorizationContextHolder.getContext()).isNull());
    }
    verifyNoInteractions(client);
  }

  @Test
  void requestWithoutValidatedJwtCannotReachThePolicyService() throws Exception {
    var filter =
        new ModuleAuthorizationContexts(
            catalog.plan(List.of("alpha")), mock(CacheService.class), "/rpc");
    var client = client("alpha.read");
    prepare(filter, "alpha", client);
    var response = new MockHttpServletResponse();
    filter
        .filter()
        .doFilter(
            request("/alpha/records", ""),
            response,
            (req, res) -> {
              throw new AssertionError("unauthenticated");
            });
    assertThat(response.getStatus()).isEqualTo(401);
    verifyNoInteractions(client);
  }

  @Test
  void authenticatedSubjectResolverCannotResolveRawBearerHeaders() {
    var client = mock(AuthorizationContextService.class);
    var resolver =
        AuthorizationContextResolver.forAuthenticatedSubjects(mock(CacheService.class), client);
    assertThatThrownBy(() -> resolver.resolve(Map.of("Authorization", "Bearer unverified")))
        .isInstanceOf(
            org.springframework.security.authentication.AuthenticationServiceException.class);
    verifyNoInteractions(client);
  }

  @Test
  void browserFilterEnforcesPreparedBoundariesSkipsErrorAndAsyncAndMatchesOnlyBusinessRoutes()
      throws Exception {
    var contexts =
        new ModuleAuthorizationContexts(
            catalog.plan(List.of("alpha", "beta", "plain-no-http", "root-mounted")),
            mock(CacheService.class),
            "/rpc");
    assertThatThrownBy(() -> contexts.browserFilter(null))
        .isInstanceOf(NullPointerException.class);

    var alphaClient = client("alpha.browser");
    var rootClient = client("root.browser");
    prepare(contexts, "alpha", alphaClient);
    prepare(contexts, "root-mounted", rootClient);

    // matchesBrowserRequest respects static/internal exclusions and unmatched routes
    var alphaBusiness = new MockHttpServletRequest("GET", "/ctx/alpha/records");
    alphaBusiness.setContextPath("/ctx");
    assertThat(contexts.matchesBrowserRequest(alphaBusiness)).isTrue();
    var alphaInternal = new MockHttpServletRequest("GET", "/ctx/alpha/internal/data");
    alphaInternal.setContextPath("/ctx");
    assertThat(contexts.matchesBrowserRequest(alphaInternal)).isFalse();
    var rootBusiness = new MockHttpServletRequest("GET", "/ctx/custom-root/items");
    rootBusiness.setContextPath("/ctx");
    assertThat(contexts.matchesBrowserRequest(rootBusiness)).isTrue();
    var unmatched = new MockHttpServletRequest("GET", "/ctx/unowned/items");
    unmatched.setContextPath("/ctx");
    assertThat(contexts.matchesBrowserRequest(unmatched)).isFalse();

    // browserFilter authenticates matched route via session subject and strips stale session grants
    var browserFilter = contexts.browserFilter(auth -> "user-1");
    var sessionAuth =
        UsernamePasswordAuthenticationToken.authenticated(
            "user-1", null, List.of(new SimpleGrantedAuthority("STALE_SESSION_GRANT")));
    SecurityContextHolder.getContext().setAuthentication(sessionAuth);
    var ran = new AtomicBoolean();
    browserFilter.doFilter(
        alphaBusiness,
        new MockHttpServletResponse(),
        (req, res) -> {
          ran.set(true);
          assertThat(AuthorizationContextHolder.getContext().getUserId()).isEqualTo("user-1");
          assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
              .extracting("authority")
              .containsExactly("alpha.browser");
        });
    assertThat(ran).isTrue();
    assertThat(AuthorizationContextHolder.getContext()).isNull();

    // Unprepared module fails closed even through browserFilter
    var betaRequest = new MockHttpServletRequest("GET", "/beta/records");
    assertThatThrownBy(
            () ->
                browserFilter.doFilter(
                    betaRequest, new MockHttpServletResponse(), (req, res) -> {}))
        .hasMessageContaining("HTTP_AUTHORIZATION_NOT_PREPARED");

    // Non-matching path passes through untouched
    var passThrough = new AtomicBoolean();
    browserFilter.doFilter(
        unmatched,
        new MockHttpServletResponse(),
        (req, res) -> {
          passThrough.set(true);
          assertThat(AuthorizationContextHolder.getContext()).isNull();
        });
    assertThat(passThrough).isTrue();

    // ERROR and ASYNC dispatches are bypassed by OncePerRequestFilter.shouldNotFilter
    for (DispatcherType type : List.of(DispatcherType.ERROR, DispatcherType.ASYNC)) {
      var skippedReq = new MockHttpServletRequest("GET", "/beta/records");
      skippedReq.setDispatcherType(type);
      var skippedChain = new AtomicBoolean();
      browserFilter.doFilter(
          skippedReq,
          new MockHttpServletResponse(),
          (req, res) -> skippedChain.set(true));
      assertThat(skippedChain).isTrue();
    }
  }

  private void invoke(
      ModuleAuthorizationContexts filter, String path, String contextPath, String permission)
      throws Exception {
    var token =
        new JwtAuthenticationToken(
            Jwt.withTokenValue("verified-token").header("alg", "PS256").subject("user-1").build(),
            List.of());
    SecurityContextHolder.getContext().setAuthentication(token);
    var response = new MockHttpServletResponse();
    filter
        .filter()
        .doFilter(
            request(path, contextPath),
            response,
            (req, res) -> {
              assertThat(AuthorizationContextHolder.getContext().getUserId()).isEqualTo("user-1");
              assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                  .extracting("authority")
                  .contains(permission);
            });
    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(AuthorizationContextHolder.getContext()).isNull();
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(token);
  }

  private MockHttpServletRequest request(String path, String contextPath) {
    var request = new MockHttpServletRequest("GET", path);
    request.setContextPath(contextPath);
    request.addHeader("Authorization", "Bearer verified-token");
    request.addHeader("X-Module-Id", "another-module");
    request.addHeader("X-Service-Client", "administrator");
    request.addHeader("X-User-Id", "forged-user");
    return request;
  }

  private AuthorizationContextService client(String permission) {
    var client = mock(AuthorizationContextService.class);
    var context = new AuthorizationContext();
    context.setUserId("user-1");
    context.setResources(List.of(permission));
    when(client.checkedCalculate(any(), eq("user-1"), any(), anyMap())).thenReturn(context);
    return client;
  }

  private void prepare(
      ModuleAuthorizationContexts registry, String module, AuthorizationContextService client) {
    new ModuleAuthorizationInitializer(registry)
        .prepare(
            new ModuleInitializationContext() {
              public String moduleId() {
                return module;
              }

              public <T> T client(Class<T> contract) {
                assertThat(contract).isEqualTo(AuthorizationContextService.class);
                return contract.cast(client);
              }

              public byte[] resource(String path) {
                throw new AssertionError("No assets needed");
              }
            })
        .run();
  }

  @PlatformModule(
      id = "alpha",
      packages = "fixture.alpha",
      initializers = ModuleAuthorizationInitializer.class)
  @ModuleHttp(namespace = "/alpha")
  static class Alpha {}

  @PlatformModule(
      id = "beta",
      packages = "fixture.beta",
      initializers = ModuleAuthorizationInitializer.class)
  @ModuleHttp(namespace = "/beta")
  static class Beta {}

  @PlatformModule(id = "missing", packages = "fixture.missing")
  @ModuleHttp(namespace = "/missing")
  static class Missing {}

  @PlatformModule(id = "protocol", packages = "fixture.protocol")
  @ModuleHttp(namespace = "/protocol", scopedAuthorization = false)
  static class Protocol {}

  @PlatformModule(id = "plain-no-http", packages = "fixture.plainnohttp")
  static class PlainNoHttp {}

  public static class CustomRootRoutes implements ModuleHttpRoutes {
    @Override
    public Set<String> roots(ModuleDescriptor module) {
      return Set.of("/custom-root");
    }
  }

  @PlatformModule(
      id = "root-mounted",
      packages = "fixture.rootmounted",
      initializers = ModuleAuthorizationInitializer.class)
  @ModuleHttp(namespace = "/", routes = CustomRootRoutes.class)
  static class RootMounted {}
}
