/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.service.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.oidc.api.entity.Authorization;
import org.simplepoint.plugin.oidc.api.model.OnlineDeviceSessionView;
import org.simplepoint.plugin.oidc.service.repository.JpaAuthorizationRepository;
import org.simplepoint.security.token.BrowserSessionEvictor;
import org.simplepoint.security.token.BrowserSessionRegistry;
import org.simplepoint.security.token.TokenRevocationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

class AccountSessionServiceImplTest {

  @SuppressWarnings("unchecked")
  private static <T> ObjectProvider<T> providerOf(T instance) {
    ObjectProvider<T> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(instance);
    return provider;
  }

  private static String fakeJwt(String jti) {
    String header = Base64.getUrlEncoder().withoutPadding()
        .encodeToString("{\"alg\":\"PS256\"}".getBytes(StandardCharsets.UTF_8));
    String payload = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(("{\"sub\":\"u-1\",\"jti\":\"" + jti + "\"}").getBytes(StandardCharsets.UTF_8));
    return header + "." + payload + ".sig";
  }

  @Test
  void listsUnifiedOauthAndBrowserSessionsAndRevokesImmediately() {
    final TokenRevocationService tokenRevocation = mock(TokenRevocationService.class);
    final BrowserSessionRegistry browserRegistry = mock(BrowserSessionRegistry.class);
    List<String> evictedBrowserIds = new ArrayList<>();
    final BrowserSessionEvictor evictor = evictedBrowserIds::add;

    JpaAuthorizationRepository authRepo = mock(JpaAuthorizationRepository.class);
    RegisteredClientRepository clientRepo = mock(RegisteredClientRepository.class);
    final OidcAuthorizationServiceImpl oidcAuthService =
        new OidcAuthorizationServiceImpl(authRepo, clientRepo);

    RegisteredClient mobileClient =
        RegisteredClient.withId("rc-mobile")
            .clientId("simplepoint-mobile")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("simplepoint://oauth/callback")
            .build();
    when(clientRepo.findById("rc-mobile")).thenReturn(mobileClient);

    Instant now = Instant.now();
    Authorization mobileAuth = new Authorization();
    mobileAuth.setId("auth-mob-1");
    mobileAuth.setRegisteredClientId("rc-mobile");
    mobileAuth.setPrincipalName("u-1");
    mobileAuth.setAuthorizationGrantType("authorization_code");
    mobileAuth.setAccessTokenValue(fakeJwt("jti-mob-1"));
    mobileAuth.setAccessTokenIssuedAt(now.minusSeconds(60));
    mobileAuth.setAccessTokenExpiresAt(now.plusSeconds(1800));
    mobileAuth.setRefreshTokenValue("rt-mob-1");
    mobileAuth.setRefreshTokenExpiresAt(now.plusSeconds(86400));

    Authorization otherUserAuth = new Authorization();
    otherUserAuth.setId("auth-other");
    otherUserAuth.setPrincipalName("u-2");

    when(authRepo.findAllByPrincipalName("u-1")).thenReturn(List.of(mobileAuth));
    when(authRepo.findById("auth-mob-1")).thenReturn(Optional.of(mobileAuth));
    when(authRepo.findById("auth-other")).thenReturn(Optional.of(otherUserAuth));

    var browserEntry =
        new BrowserSessionRegistry.BrowserSessionEntry(
            "bs-1",
            "u-1",
            "WEB",
            "Chrome · Windows",
            "Windows",
            "10.0.0.10",
            now.minusSeconds(300),
            now.minusSeconds(10),
            now.plusSeconds(7200),
            true);
    when(browserRegistry.listActiveSessions("u-1")).thenReturn(List.of(browserEntry));
    when(browserRegistry.revokeSession("u-1", "bs-1")).thenReturn(true);

    var service =
        new AccountSessionServiceImpl(
            authRepo,
            clientRepo,
            oidcAuthService,
            providerOf(tokenRevocation),
            providerOf(browserRegistry),
            providerOf(evictor));

    List<OnlineDeviceSessionView> sessions =
        service.listActiveSessions("u-1", mobileAuth.getAccessTokenValue(), "jti-mob-1", null);
    assertThat(sessions).hasSize(2);
    assertThat(sessions.getFirst().id()).isEqualTo("oauth:auth-mob-1");
    assertThat(sessions.getFirst().current()).isTrue();
    assertThat(sessions.get(1).id()).isEqualTo("browser:bs-1");
    assertThat(sessions.get(1).current()).isFalse();

    // Non-owner revocation must be rejected
    assertThatThrownBy(() -> service.revokeSession("u-1", "oauth:auth-other"))
        .isInstanceOf(NoSuchElementException.class);

    // Revoke other sessions from mobile -> kicks PC browser session immediately, keeps mobile
    int revokedCount =
        service.revokeOtherSessions("u-1", mobileAuth.getAccessTokenValue(), "jti-mob-1", null);
    assertThat(revokedCount).isEqualTo(1);
    verify(browserRegistry).revokeSession("u-1", "bs-1");
    assertThat(evictedBrowserIds).containsExactly("bs-1");

    // Revoke mobile authorization -> adds jti to TokenRevocationService AND deletes DB row
    service.revokeSession("u-1", "oauth:auth-mob-1");
    verify(tokenRevocation).revoke("jti-mob-1", mobileAuth.getAccessTokenExpiresAt());
    verify(authRepo).deleteById("auth-mob-1");
  }
}
