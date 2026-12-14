/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.gateway.server.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.gateway.server.controller.MobileDiscoveryController;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.config.EnableWebFlux;
import reactor.core.publisher.Mono;

/**
 * Verifies stateless PS256 Bearer JWT passthrough at the microservice gateway without weakening
 * browser CSRF/session protection or breaking API-key endpoints.
 */
class BearerApiSecurityHttpTest {

  private static KeyPair signingKeyPair;

  private AnnotationConfigApplicationContext context;

  private WebTestClient webClient;

  @BeforeAll
  static void initKeyPair() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    signingKeyPair = generator.generateKeyPair();
  }

  @BeforeEach
  void start() {
    context = new AnnotationConfigApplicationContext(TestApp.class);
    webClient = WebTestClient.bindToApplicationContext(context).build();
  }

  @AfterEach
  void close() {
    if (context != null) {
      context.close();
    }
  }

  @Test
  void validPs256BearerTokenAccessesPlatformReadsAndWritesStatelessly() throws Exception {
    String token = signToken(
        JWSAlgorithm.PS256,
        "user-42",
        List.of("simplepoint-api", "simplepoint-mobile"),
        Instant.now().plusSeconds(300));

    webClient.get()
        .uri("/common/personal/overview")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isOk()
        .expectCookie().doesNotExist("SESSION")
        .expectBody()
        .jsonPath("$.subject").isEqualTo("user-42");

    webClient.post()
        .uri("/workflow/tasks/123/complete")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isOk()
        .expectCookie().doesNotExist("SESSION")
        .expectBody()
        .jsonPath("$.subject").isEqualTo("user-42");

    webClient.get()
        .uri("/userinfo")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.subject").isEqualTo("user-42");
  }

  @Test
  void invalidOrWrongAudienceOrNonPs256BearerReturns401JsonNotLoginRedirect() throws Exception {
    String wrongAudience = signToken(
        JWSAlgorithm.PS256,
        "user-42",
        List.of("other-service"),
        Instant.now().plusSeconds(300));
    String rs256Token = signToken(
        JWSAlgorithm.RS256,
        "user-42",
        List.of("simplepoint-api"),
        Instant.now().plusSeconds(300));
    String expiredToken = signToken(
        JWSAlgorithm.PS256,
        "user-42",
        List.of("simplepoint-api"),
        Instant.now().minusSeconds(120));

    for (String badToken : List.of(wrongAudience, rs256Token, expiredToken, "not-a-jwt")) {
      webClient.get()
          .uri("/common/personal/overview")
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + badToken)
          .exchange()
          .expectStatus().isUnauthorized()
          .expectHeader().valueEquals(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
          .expectBody()
          .jsonPath("$.code").isEqualTo("SECURITY_AUTHENTICATION_REQUIRED")
          .jsonPath("$.messageKey").isEqualTo("common.error.authenticationRequired");
    }
  }

  @Test
  void aiCompatApiKeyEndpointIsNotInterceptedByPlatformJwtChain() {
    webClient.post()
        .uri("/ai/v1/chat/completions")
        .header(HttpHeaders.AUTHORIZATION, "Bearer sk-simplepoint-test-key")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.apiKeyPassThrough").isEqualTo(true);
  }

  @Test
  void browserRequestsWithoutBearerRemainProtectedAndMobileDiscoveryIsPublic() {
    webClient.get()
        .uri("/common/personal/overview")
        .exchange()
        .expectStatus().is3xxRedirection()
        .expectHeader().valueMatches(HttpHeaders.LOCATION, ".*/login");

    webClient.get()
        .uri(MobileDiscoveryController.DISCOVERY_PATH)
        .exchange()
        .expectStatus().isOk()
        .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
        .expectBody()
        .jsonPath("$.schemaVersion").isEqualTo("1")
        .jsonPath("$.deploymentMode").isEqualTo("gateway")
        .jsonPath("$.oauth.issuer").isEqualTo("https://auth.example.test")
        .jsonPath("$.oauth.clientId").isEqualTo("simplepoint-mobile")
        .jsonPath("$.oauth.pkceRequired").isEqualTo(true)
        .jsonPath("$.oauth.refreshTokenRotation").isEqualTo(true)
        .jsonPath("$.capabilities.bearerApi").isEqualTo(true);
  }

  @Test
  void matcherRejectsPrefixLookalikesAndNonApiPaths() {
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/common/users")).isTrue();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/app/runtime/p1/records")).isTrue();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/ai/models")).isTrue();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/ai/v1/chat/completions")).isFalse();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/ai/v1")).isFalse();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/common-evil/x")).isFalse();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/authorization/oauth2/token"))
        .isFalse();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/mcp/demo")).isFalse();
    assertThat(BearerApiRequestMatcher.matchesPlatformApiPath("/.well-known/simplepoint-mobile"))
        .isFalse();
  }

  private static String signToken(
      final JWSAlgorithm algorithm,
      final String subject,
      final List<String> audience,
      final Instant expiresAt
  ) throws JOSEException {
    SignedJWT jwt = new SignedJWT(
        new JWSHeader.Builder(algorithm)
            .type(JOSEObjectType.JWT)
            .keyID("test-kid")
            .build(),
        new JWTClaimsSet.Builder()
            .subject(subject)
            .audience(audience)
            .issueTime(Date.from(Instant.now().minusSeconds(10)))
            .expirationTime(Date.from(expiresAt))
            .build());
    jwt.sign(new RSASSASigner((RSAPrivateKey) signingKeyPair.getPrivate()));
    return jwt.serialize();
  }

  @Configuration
  @EnableWebFlux
  @EnableWebFluxSecurity
  @Import({SecurityConfig.class, MobileDiscoveryController.class})
  static class TestApp {

    @Bean
    ReactiveClientRegistrationRepository clientRegistrationRepository() {
      ClientRegistration registration = ClientRegistration.withRegistrationId("simplepoint-client")
          .clientId("simplepoint-client")
          .clientSecret("secret")
          .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
          .redirectUri("https://erp.example.test/login/oauth2/code/oidc")
          .authorizationUri("https://auth.example.test/oauth2/authorize")
          .tokenUri("https://auth.example.test/oauth2/token")
          .jwkSetUri("https://auth.example.test/oauth2/jwks")
          .userInfoUri("https://auth.example.test/userinfo")
          .userNameAttributeName("sub")
          .build();
      return new InMemoryReactiveClientRegistrationRepository(registration);
    }

    @Bean
    ReactiveJwtDecoder bearerApiJwtDecoder() {
      NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
          .withPublicKey((RSAPublicKey) signingKeyPair.getPublic())
          .signatureAlgorithm(SignatureAlgorithm.PS256)
          .build();
      decoder.setJwtValidator(SecurityConfig.ps256TokenValidator("simplepoint-api"));
      return decoder;
    }

    @Bean
    TestApiController testApiController() {
      return new TestApiController();
    }
  }

  @RestController
  static class TestApiController {

    @GetMapping({"/common/personal/overview", "/userinfo"})
    Mono<Map<String, Object>> read(final Mono<Principal> principal) {
      return principal.map(p -> Map.of("subject", p.getName()));
    }

    @PostMapping("/workflow/tasks/123/complete")
    Mono<Map<String, Object>> write(final Mono<Principal> principal) {
      return principal.map(p -> Map.of("subject", p.getName(), "completed", true));
    }

    @PostMapping("/ai/v1/chat/completions")
    Mono<Map<String, Object>> aiCompat() {
      return Mono.just(Map.of("apiKeyPassThrough", true));
    }
  }
}
