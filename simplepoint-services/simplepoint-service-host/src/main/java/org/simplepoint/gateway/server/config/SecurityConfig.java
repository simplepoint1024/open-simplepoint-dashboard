/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.gateway.server.config;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.simplepoint.gateway.server.controller.MobileDiscoveryController;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.oidc.web.server.logout.OidcClientInitiatedServerLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoderFactory;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.WebSessionServerCsrfTokenRepository;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

/**
 * SecurityConfig class configures the Spring Security web filter chains to support both stateless
 * Bearer JWT mobile/API clients and browser OAuth2 login/logout sessions.
 */
@Configuration
@EnableConfigurationProperties({GatewaySessionProperties.class, MobileGatewayProperties.class})
public class SecurityConfig {

  private static final String END_SESSION_ENDPOINT = "end_session_endpoint";

  private static final String DEFAULT_OIDC_LOGOUT_PATH = "/connect/logout";

  private static final byte[] UNAUTHORIZED_JSON =
      ("{\"code\":\"SECURITY_AUTHENTICATION_REQUIRED\","
          + "\"messageKey\":\"common.error.authenticationRequired\"}")
          .getBytes(StandardCharsets.UTF_8);

  /**
   * Stateless PS256 Bearer JWT security chain for native mobile apps and direct API callers.
   *
   * <p>Runs before the browser OAuth2 login chain and matches only platform API paths carrying an
   * {@code Authorization: Bearer} header. Valid requests authenticate as a JWT principal (not an
   * {@code OAuth2AuthenticationToken}), so {@code TokenRelay} preserves the caller's Bearer header
   * verbatim to downstream microservices while avoiding Redis browser sessions and CSRF checks.
   */
  @Bean
  @Order(1)
  public SecurityWebFilterChain bearerApiSecurityWebFilterChain(
      final ServerHttpSecurity http,
      final ReactiveJwtDecoder bearerApiJwtDecoder
  ) {
    return http
        .securityMatcher(new BearerApiRequestMatcher())
        .csrf(ServerHttpSecurity.CsrfSpec::disable)
        .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
        .authorizeExchange(exchanges -> exchanges.anyExchange().authenticated())
        .oauth2ResourceServer(oauth2 -> oauth2
            .jwt(jwt -> jwt.jwtDecoder(bearerApiJwtDecoder))
            .authenticationEntryPoint(bearerAuthenticationEntryPoint()))
        .build();
  }

  /**
   * Configures a lazy PS256 {@link ReactiveJwtDecoder} for gateway Bearer JWT verification.
   */
  @Bean
  @ConditionalOnMissingBean(ReactiveJwtDecoder.class)
  public ReactiveJwtDecoder bearerApiJwtDecoder(
      final Environment environment,
      final ObjectProvider<ReactiveClientRegistrationRepository> clientRegistrationProvider
  ) {
    String expectedAudience =
        environment.getProperty("simplepoint.security.oauth2.token.audience", "simplepoint-api");
    String configuredJwkSetUri =
        environment.getProperty("spring.security.oauth2.resourceserver.jwt.jwk-set-uri");
    if (!StringUtils.hasText(configuredJwkSetUri)) {
      String issuerUri =
          environment.getProperty("spring.security.oauth2.resourceserver.jwt.issuer-uri");
      if (StringUtils.hasText(issuerUri)) {
        configuredJwkSetUri = stripTrailingSlash(issuerUri) + "/oauth2/jwks";
      }
    }
    if (StringUtils.hasText(configuredJwkSetUri)) {
      return buildPs256JwtDecoder(configuredJwkSetUri, expectedAudience);
    }
    AtomicReference<ReactiveJwtDecoder> cached = new AtomicReference<>();
    return token -> {
      ReactiveJwtDecoder existing = cached.get();
      if (existing != null) {
        return existing.decode(token);
      }
      ReactiveClientRegistrationRepository repository = clientRegistrationProvider.getIfAvailable();
      if (repository == null) {
        return Mono.error(new JwtException("No JWK Set URI configured for Bearer JWT validation"));
      }
      return repository.findByRegistrationId("simplepoint-client")
          .mapNotNull(reg -> reg.getProviderDetails().getJwkSetUri())
          .filter(StringUtils::hasText)
          .switchIfEmpty(Mono.error(
              new JwtException("No JWK Set URI available on simplepoint-client registration")))
          .flatMap(uri -> {
            ReactiveJwtDecoder created = buildPs256JwtDecoder(uri, expectedAudience);
            cached.compareAndSet(null, created);
            return cached.get().decode(token);
          });
    };
  }

  static NimbusReactiveJwtDecoder buildPs256JwtDecoder(
      final String jwkSetUri,
      final String expectedAudience
  ) {
    NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
        .withJwkSetUri(jwkSetUri)
        .jwsAlgorithms(algorithms -> algorithms.add(SignatureAlgorithm.PS256))
        .build();
    decoder.setJwtValidator(ps256TokenValidator(expectedAudience));
    return decoder;
  }

  static OAuth2TokenValidator<Jwt> ps256TokenValidator(final String expectedAudience) {
    OAuth2TokenValidator<Jwt> defaults = JwtValidators.createDefault();
    if (!StringUtils.hasText(expectedAudience)) {
      return defaults;
    }
    OAuth2TokenValidator<Jwt> audienceValidator = new JwtClaimValidator<List<String>>(
        "aud",
        audiences -> audiences != null && audiences.contains(expectedAudience.trim()));
    return new DelegatingOAuth2TokenValidator<>(defaults, audienceValidator);
  }

  private static ServerAuthenticationEntryPoint bearerAuthenticationEntryPoint() {
    return (exchange, ex) -> {
      var response = exchange.getResponse();
      response.setStatusCode(HttpStatus.UNAUTHORIZED);
      response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
      response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
      var buffer = response.bufferFactory().wrap(UNAUTHORIZED_JSON);
      return response.writeWith(Mono.just(buffer));
    };
  }

  private static String stripTrailingSlash(final String value) {
    String trimmed = value.trim();
    while (trimmed.endsWith("/")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }

  /**
   * Configures Spring Security's web filter chain, defining authorization rules,
   * OAuth2 login settings, and OIDC logout handling.
   *
   * @param http                         Instance of ServerHttpSecurity to build security settings
   * @param clientRegistrationRepository Repository for OAuth2 client registration
   * @return SecurityWebFilterChain instance
   */
  @Bean
  @Order(2)
  public SecurityWebFilterChain securityWebFilterChain(
      final ServerHttpSecurity http,
      final ReactiveClientRegistrationRepository clientRegistrationRepository,
      final ObjectProvider<GatewaySessionProperties> sessionPropertiesProvider
  ) {
    var csrfTokens = new WebSessionServerCsrfTokenRepository();
    BrowserSessionLifetime lifetime =
        new BrowserSessionLifetime(
            csrfTokens, sessionPropertiesProvider.getIfAvailable(GatewaySessionProperties::defaults));
    http.addFilterBefore(lifetime, org.springframework.security.config.web.server.SecurityWebFiltersOrder.AUTHORIZATION);
    http.csrf(csrf -> csrf.csrfTokenRepository(csrfTokens)
        .requireCsrfProtectionMatcher(new BrowserCsrfMatcher()));
    http.authorizeExchange(exchanges -> exchanges
            // Allow access to login page and OAuth2-related paths
            .pathMatchers(
                "/{registrationId}/authorize",
                "/{registrationId}/login",
                "/login",
                "/authorization/**",
                "/actuator/**",
                "/static/**",
                "/{service}/mf/**",
                "/ai/v1/**",
                "/mcp/**",
                "/.well-known/oauth-protected-resource/**",
                "/.well-known/oauth-client/**",
                MobileDiscoveryController.DISCOVERY_PATH,
                "/manifest.webmanifest",
                "/svg.svg",
                "/.well-known/appspecific/**"
            ).permitAll()
            // Require authentication for all other requests
            .anyExchange().authenticated()
        )

        // Configure OAuth2 login with client registration repository and custom login page
        .oauth2Login(oauth2 -> oauth2
            .authenticationSuccessHandler(lifetime::authenticated)
            .clientRegistrationRepository(clientRegistrationRepository)
            //.authenticationSuccessHandler(new SessionServerAuthenticationSuccessHandler())

            .loginPage("/login"))

        // Configure logout handling using OIDC client-initiated logout success handler
        .logout(logout -> logout
            .logoutSuccessHandler(oidcLogoutSuccessHandler(clientRegistrationRepository))
            .logoutUrl("/logout")
        );

    return http.build();
  }

  /** Restricts the browser session cookie to secure, HTTP-only, same-site transport. */
  @Bean
  public org.springframework.web.server.session.WebSessionIdResolver browserSessionCookie(
      @org.springframework.beans.factory.annotation.Value("${simplepoint.security.session.secure-cookie:true}") boolean secure,
      final ObjectProvider<GatewaySessionProperties> sessionPropertiesProvider) {
    GatewaySessionProperties policy =
        sessionPropertiesProvider == null
            ? GatewaySessionProperties.defaults()
            : sessionPropertiesProvider.getIfAvailable(GatewaySessionProperties::defaults);
    var resolver = new org.springframework.web.server.session.CookieWebSessionIdResolver();
    resolver.addCookieInitializer(
        cookie -> {
          cookie.httpOnly(true).secure(secure).sameSite("Lax").path("/");
          if (policy.isPersistentCookie()) {
            cookie.maxAge(policy.effectiveIdleTimeout());
          }
        });
    return resolver;
  }

  /** Backward-compatible helper retained for unit tests exercising secure cookie flags directly. */
  org.springframework.web.server.session.WebSessionIdResolver browserSessionCookie(boolean secure) {
    return browserSessionCookie(secure, null);
  }

  private OidcClientInitiatedServerLogoutSuccessHandler oidcLogoutSuccessHandler(
      final ReactiveClientRegistrationRepository clientRegistrationRepository
  ) {
    OidcClientInitiatedServerLogoutSuccessHandler handler =
        new OidcClientInitiatedServerLogoutSuccessHandler(clientRegistrationRepository);
    handler.setPostLogoutRedirectUri("{baseUrl}");
    handler.setRedirectUriResolver(parameters -> {
      URI endSessionEndpoint = endSessionEndpoint(parameters.getClientRegistration());
      if (endSessionEndpoint == null) {
        return Mono.empty();
      }

      Authentication authentication = parameters.getAuthentication();
      OidcUser oidcUser = (OidcUser) authentication.getPrincipal();
      String postLogoutRedirectUri = postLogoutRedirectUri(
          parameters.getServerWebExchange().getRequest()
      );
      return Mono.just(endpointUri(
          endSessionEndpoint,
          parameters.getClientRegistration().getClientId(),
          oidcUser.getIdToken().getTokenValue(),
          postLogoutRedirectUri
      ));
    });
    return handler;
  }

  private URI endSessionEndpoint(final ClientRegistration clientRegistration) {
    Object configuredEndpoint = clientRegistration.getProviderDetails()
        .getConfigurationMetadata()
        .get(END_SESSION_ENDPOINT);
    if (configuredEndpoint != null) {
      return URI.create(configuredEndpoint.toString());
    }

    String authorizationUri = clientRegistration.getProviderDetails().getAuthorizationUri();
    if (!StringUtils.hasText(authorizationUri)) {
      return null;
    }
    return UriComponentsBuilder.fromUriString(authorizationUri)
        .replacePath(DEFAULT_OIDC_LOGOUT_PATH)
        .replaceQuery(null)
        .fragment(null)
        .build()
        .toUri();
  }

  private String postLogoutRedirectUri(final ServerHttpRequest request) {
    UriComponents uriComponents = UriComponentsBuilder.fromUri(request.getURI())
        .replacePath(request.getPath().contextPath().value())
        .replaceQuery(null)
        .fragment(null)
        .build();
    return uriComponents.toUriString();
  }

  private String endpointUri(
      final URI endSessionEndpoint,
      final String clientId,
      final String idToken,
      final String postLogoutRedirectUri
  ) {
    return UriComponentsBuilder.fromUri(endSessionEndpoint)
        .queryParam("client_id", clientId)
        .queryParam("id_token_hint", idToken)
        .queryParam("post_logout_redirect_uri", postLogoutRedirectUri)
        .encode(StandardCharsets.UTF_8)
        .build()
        .toUriString();
  }

  /**
   * Configures a ReactiveJwtDecoderFactory to create JWT decoders
   * that support the PS256 signature algorithm for OIDC clients.
   *
   * @return ReactiveJwtDecoderFactory instance
   */
  @Bean
  public ReactiveJwtDecoderFactory<ClientRegistration> oidcDecoderFactory() {

    return clientRegistration -> NimbusReactiveJwtDecoder
        .withJwkSetUri(clientRegistration.getProviderDetails().getJwkSetUri())
        .jwsAlgorithms(algorithms -> algorithms.add(SignatureAlgorithm.PS256))
        .build();
  }

}
