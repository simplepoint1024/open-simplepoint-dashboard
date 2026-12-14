/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.token;

import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.crypto.keygen.StringKeyGenerator;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.util.Assert;

/**
 * Generates OAuth 2.1 refresh tokens, extending Spring Authorization Server's default behavior to
 * allow native mobile public clients using PKCE with mandatory single-use refresh-token rotation.
 *
 * <p>Public clients ({@link ClientAuthenticationMethod#NONE}) executing {@code authorization_code}
 * receive a refresh token if and only if:
 * <ul>
 *   <li>the client is explicitly authorized for {@code refresh_token},</li>
 *   <li>PKCE is enforced ({@code requireProofKey = true}), and</li>
 *   <li>single-use refresh-token rotation is enforced ({@code reuseRefreshTokens = false}).</li>
 * </ul>
 * All other public authorization-code clients continue to fail closed without a refresh token.
 */
public final class PublicClientRefreshTokenGenerator
    implements OAuth2TokenGenerator<OAuth2RefreshToken> {

  private final StringKeyGenerator refreshTokenGenerator =
      new Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), 96);

  private Clock clock = Clock.systemUTC();

  @Override
  public OAuth2RefreshToken generate(final OAuth2TokenContext context) {
    if (!OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())) {
      return null;
    }
    RegisteredClient registeredClient = context.getRegisteredClient();
    if (registeredClient == null) {
      return null;
    }
    if (isPublicClientForAuthorizationCodeGrant(context)
        && !isEligibleRotatingPkcePublicClient(registeredClient)) {
      return null;
    }
    Instant issuedAt = this.clock.instant();
    Instant expiresAt =
        issuedAt.plus(registeredClient.getTokenSettings().getRefreshTokenTimeToLive());
    return new OAuth2RefreshToken(this.refreshTokenGenerator.generateKey(), issuedAt, expiresAt);
  }

  /** Sets the clock used to timestamp generated refresh tokens. */
  public void setClock(final Clock clock) {
    Assert.notNull(clock, "clock cannot be null");
    this.clock = clock;
  }

  /**
   * Returns true when a public client satisfies strict OAuth 2.1 requirements for rotating refresh
   * tokens: {@code ClientAuthenticationMethod.NONE}, {@code authorization_code},
   * {@code refresh_token}, mandatory PKCE, and single-use refresh-token rotation.
   */
  public static boolean isEligibleRotatingPkcePublicClient(final RegisteredClient client) {
    return client != null
        && client.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)
        && client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.AUTHORIZATION_CODE)
        && client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN)
        && client.getClientSettings().isRequireProofKey()
        && !client.getTokenSettings().isReuseRefreshTokens();
  }

  private static boolean isPublicClientForAuthorizationCodeGrant(
      final OAuth2TokenContext context
  ) {
    if (AuthorizationGrantType.AUTHORIZATION_CODE.equals(context.getAuthorizationGrantType())
        && context.getAuthorizationGrant() != null
        && context.getAuthorizationGrant().getPrincipal()
            instanceof OAuth2ClientAuthenticationToken clientPrincipal) {
      return ClientAuthenticationMethod.NONE.equals(
          clientPrincipal.getClientAuthenticationMethod());
    }
    return false;
  }
}
