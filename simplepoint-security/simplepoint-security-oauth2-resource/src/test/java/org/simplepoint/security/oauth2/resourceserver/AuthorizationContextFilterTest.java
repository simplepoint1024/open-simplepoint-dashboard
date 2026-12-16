package org.simplepoint.security.oauth2.resourceserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.security.context.AuthorizationContextResolver;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class AuthorizationContextFilterTest {
  private final AuthorizationContextResolver resolver = mock(AuthorizationContextResolver.class);
  private final AuthorizationContextFilter filter = new AuthorizationContextFilter(resolver);

  @AfterEach
  void cleanup() {
    SecurityContextHolder.clearContext();
    org.simplepoint.core.RequestContextHolder.clearContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  private MockHttpServletRequest request(String path) {
    var request = new MockHttpServletRequest("GET", path);
    request.addHeader("Authorization", "Bearer validated-token");
    return request;
  }

  private void authenticate() {
    Jwt jwt = Jwt.withTokenValue("validated-token").header("alg", "RS256").subject("u1").build();
    SecurityContextHolder.getContext()
        .setAuthentication(
            new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("SCOPE_read"))));
  }

  @Test
  void requiresValidatedJwtBeforeResolvingAuthorization() throws Exception {
    var response = new MockHttpServletResponse();
    filter.doFilter(
        request("/api/data"),
        response,
        (req, res) -> {
          throw new AssertionError("must not run");
        });
    assertThat(response.getStatus()).isEqualTo(401);
    verifyNoInteractions(resolver);
  }

  @Test
  void usesVerifiedSubjectAndInstallsContextAndAuthoritiesThenCleansUp() throws Exception {
    authenticate();
    AuthorizationContext context = new AuthorizationContext();
    context.setUserId("u1");
    context.setResources(List.of("data.view"));
    when(resolver.resolveAuthenticated(eq("u1"), anyMap())).thenReturn(context);
    var request = request("/api/data");
    request.addHeader("X-User-Id", "forged-user");
    request.addHeader("X-Context-Id", "another-users-context");
    var called = new AtomicBoolean();
    filter.doFilter(
        request,
        new MockHttpServletResponse(),
        (req, res) -> {
          called.set(true);
          assertThat(AuthorizationContextHolder.getContext()).isSameAs(context);
          assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
              .extracting("authority")
              .contains("SCOPE_read", "data.view");
        });
    assertThat(called).isTrue();
    assertThat(AuthorizationContextHolder.getContext()).isNull();
  }

  @Test
  void resolutionFailuresNeverReachApplication() throws Exception {
    authenticate();
    for (RuntimeException error :
        List.of(new AccessDeniedException("forbidden"), new BadCredentialsException("invalid"))) {
      when(resolver.resolveAuthenticated(eq("u1"), anyMap())).thenThrow(error);
      var response = new MockHttpServletResponse();
      filter.doFilter(
          request("/api/data"),
          response,
          (req, res) -> {
            throw new AssertionError("must not run");
          });
      assertThat(response.getStatus())
          .isEqualTo(error instanceof AccessDeniedException ? 403 : 401);
      assertThat(response.getContentType()).startsWith("application/json");
      assertThat(response.getContentAsString())
          .contains("\"messageKey\":\"common.error.")
          .doesNotContain(error.getMessage());
      assertThat(AuthorizationContextHolder.getContext()).isNull();
      reset(resolver);
    }
  }

  @Test
  void committedResponseIsNotOverwrittenAndContextStillClears() throws Exception {
    authenticate();
    var response = new MockHttpServletResponse();
    response.setCommitted(true);
    when(resolver.resolveAuthenticated(anyString(), anyMap()))
        .thenThrow(new AccessDeniedException("private details"));
    filter.doFilter(
        request("/api/data"),
        response,
        (req, res) -> {
          throw new AssertionError("must not run");
        });
    assertThat(response.getContentAsString()).isEmpty();
    assertThat(AuthorizationContextHolder.getContext()).isNull();
  }

  @Test
  void nullPolicyDoesNotAllowRequest() throws Exception {
    authenticate();
    var response = new MockHttpServletResponse();
    filter.doFilter(
        request("/api/data"),
        response,
        (req, res) -> {
          throw new AssertionError("must not run");
        });
    assertThat(response.getStatus()).isEqualTo(403);
  }

  @Test
  void noBearerHeaderDoesNotResolveContext() throws Exception {
    filter.doFilter(
        new MockHttpServletRequest("GET", "/public"),
        new MockHttpServletResponse(),
        (req, res) -> {});
    verifyNoInteractions(resolver);
  }

  @Test
  void internalAndStaticRoutesDoNotResolveUserPolicies() throws Exception {
    for (String path :
        List.of(
            "/_simplepoint/service-router/invoke",
            "/static/a.js",
            "/mf/manifest.json",
            "/actuator/health",
            "/error")) {
      var called = new AtomicBoolean();
      filter.doFilter(request(path), new MockHttpServletResponse(), (req, res) -> called.set(true));
      assertThat(called).isTrue();
    }
    verifyNoInteractions(resolver);
  }

  @Test
  @SuppressWarnings("unchecked")
  void forwardsContextTenantAndRoleHeadersSkipsBlanksAndExposesRouteRequirements()
      throws Exception {
    assertThat(filter.shouldNotFilterErrorDispatch()).isTrue();
    assertThat(filter.requiresAuthorization(new MockHttpServletRequest("GET", "/api/data")))
        .isTrue();
    assertThat(filter.requiresAuthorization(new MockHttpServletRequest("GET", "/actuator/health")))
        .isFalse();

    // Context path stripping & module prefix stripping (matching and non-matching prefixes)
    var prefixedFilter = new AuthorizationContextFilter(() -> resolver, "/rpc", "/mod");
    var matchingContextPath = new MockHttpServletRequest("GET", "/ctx/mod/actuator/health");
    matchingContextPath.setContextPath("/ctx");
    assertThat(prefixedFilter.requiresAuthorization(matchingContextPath)).isFalse();
    var mismatchedContextPath = new MockHttpServletRequest("GET", "/other/mod/data");
    mismatchedContextPath.setContextPath("/ctx");
    assertThat(prefixedFilter.requiresAuthorization(mismatchedContextPath)).isTrue();
    var unprefixedRoute = new MockHttpServletRequest("GET", "/different/data");
    assertThat(prefixedFilter.requiresAuthorization(unprefixedRoute)).isTrue();

    // Non-blank X-Context-Id, X-Tenant-Id, X-Role-Id are captured cleanly
    authenticate();
    AuthorizationContext context = new AuthorizationContext();
    context.setUserId("u1");
    context.setResources(List.of("data.view"));
    when(resolver.resolveAuthenticated(eq("u1"), anyMap())).thenReturn(context);
    var request = request("/api/data");
    request.addHeader("X-Context-Id", "ctx-1");
    request.addHeader("X-Tenant-Id", "tenant-1");
    request.addHeader("X-Role-Id", "role-1");
    filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {});
    var captor = ArgumentCaptor.forClass(Map.class);
    verify(resolver).resolveAuthenticated(eq("u1"), captor.capture());
    assertThat(captor.getValue())
        .containsEntry("X-Context-Id", "ctx-1")
        .containsEntry("X-Tenant-Id", "tenant-1")
        .containsEntry("X-Role-Id", "role-1");

    // Blank header values remain untouched without throwing
    reset(resolver);
    when(resolver.resolveAuthenticated(eq("u1"), anyMap())).thenReturn(context);
    var blankHeadersReq = request("/api/data");
    blankHeadersReq.addHeader("X-Context-Id", " ");
    blankHeadersReq.addHeader("X-Tenant-Id", "");
    blankHeadersReq.addHeader("X-Role-Id", "   ");
    filter.doFilter(blankHeadersReq, new MockHttpServletResponse(), (req, res) -> {});
    verify(resolver).resolveAuthenticated(eq("u1"), anyMap());
  }

  @Test
  void rejectsUnauthenticatedJwtAndSupportsSessionModeReplacingJwtWithScopedToken()
      throws Exception {
    Jwt jwt = Jwt.withTokenValue("unverified").header("alg", "RS256").subject("u1").build();
    // Single-arg JwtAuthenticationToken has authenticated = false
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    var response = new MockHttpServletResponse();
    filter.doFilter(
        request("/api/data"),
        response,
        (req, res) -> {
          throw new AssertionError("must not run");
        });
    assertThat(response.getStatus()).isEqualTo(401);
    verifyNoInteractions(resolver);

    // Session mode with an authenticated JwtAuthenticationToken still builds a clean scoped token
    SecurityContextHolder.getContext()
        .setAuthentication(
            new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("STALE_GRANT"))));
    AuthorizationContext context = new AuthorizationContext();
    context.setUserId("u1");
    context.setResources(List.of("session.perm"));
    when(resolver.resolveAuthenticated(eq("u1"), anyMap())).thenReturn(context);
    var sessionFilter =
        new AuthorizationContextFilter(() -> resolver, "/rpc", "", auth -> "u1");
    var ran = new AtomicBoolean();
    sessionFilter.doFilter(
        new MockHttpServletRequest("GET", "/api/session"),
        new MockHttpServletResponse(),
        (req, res) -> {
          ran.set(true);
          var scoped = SecurityContextHolder.getContext().getAuthentication();
          assertThat(scoped).isInstanceOf(UsernamePasswordAuthenticationToken.class);
          assertThat(scoped.getAuthorities())
              .extracting("authority")
              .containsExactly("session.perm");
        });
    assertThat(ran).isTrue();
  }
}
