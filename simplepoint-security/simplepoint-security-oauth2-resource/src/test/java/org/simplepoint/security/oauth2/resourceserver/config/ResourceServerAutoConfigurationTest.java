package org.simplepoint.security.oauth2.resourceserver.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.simplepoint.cache.CacheService;
import org.simplepoint.security.context.AuthorizationContextResolver;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;

class ResourceServerAutoConfigurationTest {

  @Test
  void serviceRouterInternalMatcherAcceptsConfiguredPostPathAndToken() {
    final ResourceServerAutoConfiguration.ServiceRouterInternalRequestMatcher matcher =
        new ResourceServerAutoConfiguration.ServiceRouterInternalRequestMatcher(
            "/_simplepoint/service-router/invoke",
            "X-SimplePoint-Service-Router-Token",
            "secret-token"
        );
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/_simplepoint/service-router/invoke");
    request.addHeader("X-SimplePoint-Service-Router-Token", "secret-token");

    assertThat(matcher.matches(request)).isTrue();
  }

  @Test
  void serviceRouterInternalMatcherRejectsWrongMethodOrToken() {
    ResourceServerAutoConfiguration.ServiceRouterInternalRequestMatcher matcher =
        new ResourceServerAutoConfiguration.ServiceRouterInternalRequestMatcher(
            "/_simplepoint/service-router/invoke",
            "X-SimplePoint-Service-Router-Token",
            "secret-token"
        );
    MockHttpServletRequest wrongMethod = new MockHttpServletRequest("GET", "/_simplepoint/service-router/invoke");
    wrongMethod.addHeader("X-SimplePoint-Service-Router-Token", "secret-token");
    MockHttpServletRequest wrongToken = new MockHttpServletRequest("POST", "/_simplepoint/service-router/invoke");
    wrongToken.addHeader("X-SimplePoint-Service-Router-Token", "other-token");

    assertThat(matcher.matches(wrongMethod)).isFalse();
    assertThat(matcher.matches(wrongToken)).isFalse();
  }

  @Test
  void serviceRouterInternalMatcherMatchesContextPathRequestUri() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/_simplepoint/service-router/invoke");
    request.setContextPath("/api");
    request.setServletPath("/_simplepoint/service-router/invoke");
    request.addHeader("X-SimplePoint-Service-Router-Token", "secret-token");
    ResourceServerAutoConfiguration.ServiceRouterInternalRequestMatcher matcher =
        new ResourceServerAutoConfiguration.ServiceRouterInternalRequestMatcher(
            "/_simplepoint/service-router/invoke",
            "X-SimplePoint-Service-Router-Token",
            "secret-token"
        );

    assertThat(matcher.matches(request)).isTrue();
  }

  @Test
  void serviceRouterPathMatcherMatchesOnlyConfiguredPostPath() {
    ResourceServerAutoConfiguration.ServiceRouterPathRequestMatcher matcher =
        new ResourceServerAutoConfiguration.ServiceRouterPathRequestMatcher(
            "/_simplepoint/service-router/invoke"
        );
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/_simplepoint/service-router/invoke");
    MockHttpServletRequest wrongMethod = new MockHttpServletRequest("GET", "/_simplepoint/service-router/invoke");
    MockHttpServletRequest wrongPath = new MockHttpServletRequest("POST", "/_simplepoint/other");

    assertThat(matcher.matches(request)).isTrue();
    assertThat(matcher.matches(wrongMethod)).isFalse();
    assertThat(matcher.matches(wrongPath)).isFalse();
  }

  @Test
  void serviceRouterInternalMatcherHandlesWrongPathMissingTokenAndContextPathWithoutServletPath() {
    var matcher =
        new ResourceServerAutoConfiguration.ServiceRouterInternalRequestMatcher(
            "/_simplepoint/service-router/invoke",
            "X-SimplePoint-Service-Router-Token",
            "secret-token");

    var wrongPath = new MockHttpServletRequest("POST", "/_simplepoint/other");
    wrongPath.addHeader("X-SimplePoint-Service-Router-Token", "secret-token");
    assertThat(matcher.matches(wrongPath)).isFalse();

    var blankToken = new MockHttpServletRequest("POST", "/_simplepoint/service-router/invoke");
    blankToken.addHeader("X-SimplePoint-Service-Router-Token", "   ");
    assertThat(matcher.matches(blankToken)).isFalse();

    // Context path stripping via requestURI when servletPath is empty
    var ctxMatch = new MockHttpServletRequest("POST", "/api/_simplepoint/service-router/invoke");
    ctxMatch.setContextPath("/api");
    ctxMatch.setServletPath("");
    ctxMatch.addHeader("X-SimplePoint-Service-Router-Token", "secret-token");
    assertThat(matcher.matches(ctxMatch)).isTrue();

    var ctxMismatchPrefix =
        new MockHttpServletRequest("POST", "/other/_simplepoint/service-router/invoke");
    ctxMismatchPrefix.setContextPath("/api");
    ctxMismatchPrefix.setServletPath("");
    ctxMismatchPrefix.addHeader("X-SimplePoint-Service-Router-Token", "secret-token");
    assertThat(matcher.matches(ctxMismatchPrefix)).isFalse();

    var ctxMismatchSuffix = new MockHttpServletRequest("POST", "/api/_simplepoint/other");
    ctxMismatchSuffix.setContextPath("/api");
    ctxMismatchSuffix.setServletPath("");
    ctxMismatchSuffix.addHeader("X-SimplePoint-Service-Router-Token", "secret-token");
    assertThat(matcher.matches(ctxMismatchSuffix)).isFalse();
  }

  @Test
  void protectedResourceMetadataAndCustomWwwAuthenticateEntryPointExposeConfiguredClaims() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(ResourceServerAutoConfiguration.class))
        .withUserConfiguration(WebSecurityConfig.class)
        .withPropertyValues(
            "simplepoint.security.oauth2.protected-resource-metadata-uri="
                + "https://api.example/.well-known/\"quoted\"/oauth-protected-resource",
            "simplepoint.security.oauth2.protected-resource-uri= https://api.example/mcp ",
            "simplepoint.security.oauth2.authorization-server-uri= https://auth.example ",
            "simplepoint.security.oauth2.protected-resource-scopes=mcp:read, mcp:write ",
            "simplepoint.security.oauth2.protected-resource-name= SimplePoint MCP ",
            "simplepoint.security.oauth2.protected-resource-documentation= https://docs.example/mcp ",
            "simplepoint.security.oauth2.user-info-uri=https://auth.example/userinfo")
        .withBean(CacheService.class, () -> mock(CacheService.class))
        .withBean(AuthorizationContextService.class, () -> mock(AuthorizationContextService.class))
        .withBean(OAuth2ResourceServerProperties.class, OAuth2ResourceServerProperties::new)
        .withBean(ObjectMapper.class, ObjectMapper::new)
        .withBean(JwtDecoder.class, () -> mock(JwtDecoder.class))
        .run(
            context -> {
              assertThat(context)
                  .hasNotFailed()
                  .hasSingleBean(AuthorizationContextResolver.class)
                  .hasSingleBean(FilterChainProxy.class);
              var chain = context.getBean(FilterChainProxy.class);

              // Unauthenticated API call returns 401 with quote-sanitized resource_metadata header
              var unauthReq = new MockHttpServletRequest("GET", "/api/protected");
              unauthReq.setServletPath("/api/protected");
              var unauthResp = new MockHttpServletResponse();
              chain.doFilter(unauthReq, unauthResp, (req, res) -> unauthResp.setStatus(200));
              assertThat(unauthResp.getStatus()).isEqualTo(401);
              assertThat(unauthResp.getHeader("WWW-Authenticate"))
                  .isEqualTo(
                      "Bearer resource_metadata="
                          + "\"https://api.example/.well-known/quoted/oauth-protected-resource\"");

              // Well-known protected resource metadata endpoint serves all configured properties
              var metadataReq =
                  new MockHttpServletRequest("GET", "/.well-known/oauth-protected-resource");
              metadataReq.setServletPath("/.well-known/oauth-protected-resource");
              var metadataResp = new MockHttpServletResponse();
              chain.doFilter(metadataReq, metadataResp, (req, res) -> {});
              assertThat(metadataResp.getStatus()).isEqualTo(200);
              String body = metadataResp.getContentAsString();
              assertThat(body)
                  .contains("\"resource\":\"https://api.example/mcp\"")
                  .contains("\"authorization_servers\":[\"https://auth.example\"]")
                  .contains("\"scopes_supported\":[\"mcp:read\",\"mcp:write\"]")
                  .contains("\"resource_name\":\"SimplePoint MCP\"")
                  .contains("\"resource_documentation\":\"https://docs.example/mcp\"")
                  .contains("\"tls_client_certificate_bound_access_tokens\":false");
            });
  }

  @Test
  void protectedResourceMetadataHandlesMinimalConfigurationWithoutOptionalClaims() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(ResourceServerAutoConfiguration.class))
        .withUserConfiguration(WebSecurityConfig.class)
        .withPropertyValues(
            "simplepoint.security.oauth2.protected-resource-uri=https://api.example/minimal",
            "simplepoint.security.oauth2.user-info-uri=https://auth.example/userinfo")
        .withBean(CacheService.class, () -> mock(CacheService.class))
        .withBean(AuthorizationContextService.class, () -> mock(AuthorizationContextService.class))
        .withBean(OAuth2ResourceServerProperties.class, OAuth2ResourceServerProperties::new)
        .withBean(ObjectMapper.class, ObjectMapper::new)
        .withBean(JwtDecoder.class, () -> mock(JwtDecoder.class))
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              var chain = context.getBean(FilterChainProxy.class);
              var metadataReq =
                  new MockHttpServletRequest("GET", "/.well-known/oauth-protected-resource");
              metadataReq.setServletPath("/.well-known/oauth-protected-resource");
              var metadataResp = new MockHttpServletResponse();
              chain.doFilter(metadataReq, metadataResp, (req, res) -> {});
              assertThat(metadataResp.getStatus()).isEqualTo(200);
              assertThat(metadataResp.getContentAsString())
                  .contains("\"resource\":\"https://api.example/minimal\"")
                  .contains("\"tls_client_certificate_bound_access_tokens\":false")
                  .doesNotContain("resource_documentation");
            });
  }

  @Test
  void authorizationContextResolverFallsBackToOidcDiscoveryWhenUserInfoUriIsUnset()
      throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();
    String issuer = "http://127.0.0.1:" + port;
    String metadata =
        "{"
            + "\"issuer\":\""
            + issuer
            + "\","
            + "\"jwks_uri\":\""
            + issuer
            + "/jwks\","
            + "\"subject_types_supported\":[\"public\"],"
            + "\"userinfo_endpoint\":\""
            + issuer
            + "/userinfo\""
            + "}";
    server.createContext(
        "/.well-known/openid-configuration",
        exchange -> {
          byte[] bytes = metadata.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (var out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    server.start();
    try {
      var props = new OAuth2ResourceServerProperties();
      props.getJwt().setIssuerUri(issuer);
      var resolver =
          new ResourceServerAutoConfiguration()
              .authorizationContextResolver(
                  mock(CacheService.class),
                  mock(AuthorizationContextService.class),
                  props,
                  new MockEnvironment());
      assertThat(resolver).isNotNull();
    } finally {
      server.stop(0);
    }
  }

  @Test
  void sharedQrLoginAndVerificationStoresAreCreatedFromCacheService() {
    var config = new ResourceServerAutoConfiguration();
    var cache = mock(CacheService.class);
    assertThat(config.qrLoginTicketStore(cache)).isNotNull();
    assertThat(config.verificationCodeStore(cache)).isNotNull();
  }

  @Configuration(proxyBeanMethods = false)
  @EnableWebSecurity
  static class WebSecurityConfig {}
}
