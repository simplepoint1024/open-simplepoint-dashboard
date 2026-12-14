/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.handler;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.simplepoint.security.token.TokenRevocationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenRevocationAuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.util.StringUtils;

/**
 * Propagates RFC 7009 token revocations into {@link TokenRevocationService} so stateless resource
 * servers immediately reject revoked JWT access tokens before their natural expiry.
 */
public final class RevokingTokenRevocationSuccessHandler implements AuthenticationSuccessHandler {

  private final ObjectProvider<OAuth2AuthorizationService> authorizationServiceProvider;

  private final ObjectProvider<TokenRevocationService> tokenRevocationServiceProvider;

  /** Creates a revocation response handler backed by optional authorization and cache services. */
  public RevokingTokenRevocationSuccessHandler(
      final ObjectProvider<OAuth2AuthorizationService> authorizationServiceProvider,
      final ObjectProvider<TokenRevocationService> tokenRevocationServiceProvider
  ) {
    this.authorizationServiceProvider = authorizationServiceProvider;
    this.tokenRevocationServiceProvider = tokenRevocationServiceProvider;
  }

  @Override
  public void onAuthenticationSuccess(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final Authentication authentication
  ) {
    propagateAccessTokenRevocation(authentication);
    response.setStatus(HttpStatus.OK.value());
  }

  void propagateAccessTokenRevocation(final Authentication authentication) {
    if (!(authentication instanceof OAuth2TokenRevocationAuthenticationToken revocation)
        || !StringUtils.hasText(revocation.getToken())) {
      return;
    }
    OAuth2AuthorizationService authorizationService =
        authorizationServiceProvider == null ? null : authorizationServiceProvider.getIfAvailable();
    TokenRevocationService tokenRevocationService =
        tokenRevocationServiceProvider == null
            ? null
            : tokenRevocationServiceProvider.getIfAvailable();
    if (authorizationService == null || tokenRevocationService == null) {
      return;
    }
    OAuth2Authorization authorization =
        authorizationService.findByToken(revocation.getToken(), null);
    if (authorization == null) {
      return;
    }
    OAuth2Authorization.Token<OAuth2AccessToken> accessToken = authorization.getAccessToken();
    if (accessToken == null) {
      return;
    }
    Map<String, Object> claims = accessToken.getClaims();
    if (claims == null) {
      return;
    }
    Object tokenId = claims.get(JwtClaimNames.JTI);
    if (tokenId instanceof String jti && StringUtils.hasText(jti)) {
      tokenRevocationService.revoke(jti, accessToken.getToken().getExpiresAt());
    }
  }
}
