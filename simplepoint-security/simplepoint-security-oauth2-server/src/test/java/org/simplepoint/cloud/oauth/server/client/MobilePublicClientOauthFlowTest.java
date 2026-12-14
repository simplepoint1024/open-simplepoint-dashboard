/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.cloud.oauth.server.configuration.MobileDiscoveryProperties;
import org.simplepoint.cloud.oauth.server.controller.MobileDiscoveryController;
import org.simplepoint.cloud.oauth.server.handler.RevokingTokenRevocationSuccessHandler;
import org.simplepoint.cloud.oauth.server.token.PublicClientRefreshTokenGenerator;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModulePlan;
import org.simplepoint.security.token.TokenRevocationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenRevocationAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.oauth2.server.authorization.token.DefaultOAuth2TokenContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Verifies OAuth 2.1 native mobile PKCE rotating refresh-token issuance, public-client refresh and
 * revocation authentication, Redis JWT revocation propagation, and mobile discovery metadata.
 */
class MobilePublicClientOauthFlowTest {

  @Test
  void refreshTokenGeneratorIssuesOnlyForRotatingPkcePublicClients() {
    PublicClientRefreshTokenGenerator generator = new PublicClientRefreshTokenGenerator();
    RegisteredClient eligible = mobilePublicClient(true, false);
    RegisteredClient reusable = mobilePublicClient(true, true);
    RegisteredClient withoutPkce = mobilePublicClient(false, false);

    OAuth2RefreshToken issued = generator.generate(authCodeRefreshContext(eligible));
    assertThat(issued).isNotNull();
    assertThat(issued.getTokenValue()).isNotBlank();
    assertThat(issued.getExpiresAt()).isAfter(issued.getIssuedAt());

    assertThat(generator.generate(authCodeRefreshContext(reusable))).isNull();
    assertThat(generator.generate(authCodeRefreshContext(withoutPkce))).isNull();
  }

  @Test
  void deviceAndMobilePublicClientProviderAllowsRotatingPkceRefreshOnly() {
    RegisteredClientRepository repo = mock(RegisteredClientRepository.class);
    RegisteredClient eligible = mobilePublicClient(true, false);
    RegisteredClient reusable = mobilePublicClient(true, true);
    when(repo.findByClientId("simplepoint-mobile")).thenReturn(eligible);
    when(repo.findByClientId("reusable-mobile")).thenReturn(reusable);

    DevicePublicClientAuthenticationProvider provider =
        new DevicePublicClientAuthenticationProvider(repo);

    OAuth2ClientAuthenticationToken refreshRequest = new OAuth2ClientAuthenticationToken(
        "simplepoint-mobile",
        ClientAuthenticationMethod.NONE,
        null,
        Map.of(
            DevicePublicClientAuthenticationConverter.DEVICE_PUBLIC_CLIENT, Boolean.TRUE,
            DevicePublicClientAuthenticationConverter.REQUEST_GRANT_TYPE,
            AuthorizationGrantType.REFRESH_TOKEN.getValue()));
    OAuth2ClientAuthenticationToken authenticated =
        (OAuth2ClientAuthenticationToken) provider.authenticate(refreshRequest);
    assertThat(authenticated.isAuthenticated()).isTrue();
    assertThat(authenticated.getRegisteredClient()).isSameAs(eligible);

    OAuth2ClientAuthenticationToken rejectedRefresh = new OAuth2ClientAuthenticationToken(
        "reusable-mobile",
        ClientAuthenticationMethod.NONE,
        null,
        Map.of(
            DevicePublicClientAuthenticationConverter.DEVICE_PUBLIC_CLIENT, Boolean.TRUE,
            DevicePublicClientAuthenticationConverter.REQUEST_GRANT_TYPE,
            AuthorizationGrantType.REFRESH_TOKEN.getValue()));
    assertThatThrownBy(() -> provider.authenticate(rejectedRefresh))
        .isInstanceOf(OAuth2AuthenticationException.class);
  }

  @Test
  void publicClientRevocationConverterAndProviderAuthenticatePkceClientAndIgnoreConfidential() {
    AuthorizationServerSettings settings = AuthorizationServerSettings.builder().build();
    PublicClientRevocationAuthenticationConverter converter =
        new PublicClientRevocationAuthenticationConverter(settings);

    MockHttpServletRequest publicReq = new MockHttpServletRequest("POST", "/oauth2/revoke");
    publicReq.addParameter("client_id", "simplepoint-mobile");
    publicReq.addParameter("token", "rt-123");
    OAuth2ClientAuthenticationToken converted =
        (OAuth2ClientAuthenticationToken) converter.convert(publicReq);
    assertThat(converted).isNotNull();
    assertThat(converted.getPrincipal()).isEqualTo("simplepoint-mobile");

    MockHttpServletRequest confidentialReq = new MockHttpServletRequest("POST", "/oauth2/revoke");
    confidentialReq.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz");
    confidentialReq.addParameter("token", "rt-123");
    assertThat(converter.convert(confidentialReq)).isNull();

    RegisteredClientRepository repo = mock(RegisteredClientRepository.class);
    RegisteredClient mobile = mobilePublicClient(true, false);
    RegisteredClient noPkce = mobilePublicClient(false, false);
    when(repo.findByClientId("simplepoint-mobile")).thenReturn(mobile);
    when(repo.findByClientId("no-pkce")).thenReturn(noPkce);

    PublicClientRevocationAuthenticationProvider provider =
        new PublicClientRevocationAuthenticationProvider(repo);
    OAuth2ClientAuthenticationToken authed =
        (OAuth2ClientAuthenticationToken) provider.authenticate(converted);
    assertThat(authed.isAuthenticated()).isTrue();

    OAuth2ClientAuthenticationToken invalid = new OAuth2ClientAuthenticationToken(
        "no-pkce",
        ClientAuthenticationMethod.NONE,
        null,
        Map.of(PublicClientRevocationAuthenticationConverter.PUBLIC_CLIENT_REVOCATION,
            Boolean.TRUE));
    assertThatThrownBy(() -> provider.authenticate(invalid))
        .isInstanceOf(OAuth2AuthenticationException.class);
  }

  @Test
  void revocationSuccessHandlerPropagatesAccessTokenJtiToTokenRevocationService() throws Exception {
    OAuth2AuthorizationService authorizationService = mock(OAuth2AuthorizationService.class);
    TokenRevocationService revocationService = mock(TokenRevocationService.class);
    Instant issuedAt = Instant.now().minusSeconds(30);
    Instant expiresAt = Instant.now().plusSeconds(600);
    OAuth2AccessToken accessToken = new OAuth2AccessToken(
        OAuth2AccessToken.TokenType.BEARER, "at-value", issuedAt, expiresAt, Set.of("openid"));
    OAuth2RefreshToken refreshToken =
        new OAuth2RefreshToken("rt-value", issuedAt, expiresAt.plusSeconds(3600));
    OAuth2Authorization authorization = OAuth2Authorization
        .withRegisteredClient(mobilePublicClient(true, false))
        .principalName("alice")
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .token(accessToken, metadata -> metadata.put(
            OAuth2Authorization.Token.CLAIMS_METADATA_NAME,
            Map.of(JwtClaimNames.JTI, "jti-mobile-001")))
        .refreshToken(refreshToken)
        .build();
    when(authorizationService.findByToken("rt-value", null)).thenReturn(authorization);

    RevokingTokenRevocationSuccessHandler handler = new RevokingTokenRevocationSuccessHandler(
        providerOf(authorizationService),
        providerOf(revocationService));

    OAuth2ClientAuthenticationToken clientPrincipal = new OAuth2ClientAuthenticationToken(
        mobilePublicClient(true, false), ClientAuthenticationMethod.NONE, null);
    OAuth2TokenRevocationAuthenticationToken revoked =
        new OAuth2TokenRevocationAuthenticationToken(refreshToken, clientPrincipal);

    MockHttpServletResponse response = new MockHttpServletResponse();
    handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, revoked);

    assertThat(response.getStatus()).isEqualTo(200);
    verify(revocationService).revoke("jti-mobile-001", expiresAt);
  }

  @Test
  void mobileDiscoveryControllerAdvertisesStandaloneContract() throws Exception {
    MobileDiscoveryProperties props = new MobileDiscoveryProperties();
    props.setServerName("SimplePoint Dev");
    AuthorizationServerSettings settings =
        AuthorizationServerSettings.builder().issuer("https://sp.example.test").build();
    ModulePlan plan =
        ModuleCatalog.discover(getClass().getClassLoader()).plan(List.of("authorization-http"));
    MobileDiscoveryController controller = new MobileDiscoveryController(
        providerOf(props),
        providerOf(settings),
        providerOf(plan));
    MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

    mvc.perform(get(MobileDiscoveryController.DISCOVERY_PATH))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.schemaVersion").value("1"))
        .andExpect(jsonPath("$.serverName").value("SimplePoint Dev"))
        .andExpect(jsonPath("$.deploymentMode").value("standalone"))
        .andExpect(jsonPath("$.oauth.issuer").value("https://sp.example.test"))
        .andExpect(jsonPath("$.oauth.clientId").value("simplepoint-mobile"))
        .andExpect(jsonPath("$.oauth.pkceRequired").value(true))
        .andExpect(jsonPath("$.oauth.refreshTokenRotation").value(true))
        .andExpect(jsonPath("$.endpoints.mobileDevices").value("/common/notifications/devices"));
  }

  private static DefaultOAuth2TokenContext authCodeRefreshContext(final RegisteredClient client) {
    OAuth2ClientAuthenticationToken clientAuth =
        new OAuth2ClientAuthenticationToken(client, ClientAuthenticationMethod.NONE, null);
    OAuth2AuthorizationCodeAuthenticationToken grant =
        new OAuth2AuthorizationCodeAuthenticationToken("code-1", clientAuth,
            "simplepoint://oauth/callback", Map.of());
    return DefaultOAuth2TokenContext.builder()
        .registeredClient(client)
        .principal(new UsernamePasswordAuthenticationToken(
            "alice", "n/a", AuthorityUtils.NO_AUTHORITIES))
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .authorizationGrant(grant)
        .tokenType(OAuth2TokenType.REFRESH_TOKEN)
        .authorizedScopes(Set.of("openid", "profile"))
        .build();
  }

  private static RegisteredClient mobilePublicClient(
      final boolean requireProofKey,
      final boolean reuseRefreshTokens
  ) {
    return RegisteredClient.withId("mobile-id")
        .clientId("simplepoint-mobile")
        .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
        .redirectUri("simplepoint://oauth/callback")
        .scope("openid")
        .scope("profile")
        .clientSettings(ClientSettings.builder()
            .requireProofKey(requireProofKey)
            .requireAuthorizationConsent(false)
            .build())
        .tokenSettings(TokenSettings.builder()
            .reuseRefreshTokens(reuseRefreshTokens)
            .accessTokenTimeToLive(Duration.ofMinutes(30))
            .refreshTokenTimeToLive(Duration.ofDays(30))
            .build())
        .build();
  }

  private static <T> ObjectProvider<T> providerOf(final T value) {
    return new ObjectProvider<>() {
      @Override
      public T getObject() {
        return value;
      }

      @Override
      public T getObject(final Object... args) {
        return value;
      }

      @Override
      public T getIfAvailable() {
        return value;
      }

      @Override
      public T getIfUnique() {
        return value;
      }
    };
  }
}
