/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.client;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.web.authentication.AuthenticationConverter;
import org.springframework.util.StringUtils;

/**
 * Authenticates public mobile and device clients ({@link ClientAuthenticationMethod#NONE}) at the
 * OAuth 2.0 Token Revocation endpoint ({@code /oauth2/revoke}) when no confidential credentials
 * are presented.
 */
public final class PublicClientRevocationAuthenticationConverter
    implements AuthenticationConverter {

  static final String PUBLIC_CLIENT_REVOCATION =
      PublicClientRevocationAuthenticationConverter.class.getName() + ".PUBLIC_CLIENT_REVOCATION";

  private final String tokenRevocationEndpoint;

  /** Creates the revocation converter from configured authorization-server endpoints. */
  public PublicClientRevocationAuthenticationConverter(
      final AuthorizationServerSettings settings
  ) {
    this.tokenRevocationEndpoint = settings.getTokenRevocationEndpoint();
  }

  @Override
  public Authentication convert(final HttpServletRequest request) {
    if (!HttpMethod.POST.matches(request.getMethod())) {
      return null;
    }
    if (!matchesRevocationEndpoint(request)) {
      return null;
    }
    if (hasConfidentialClientCredentials(request)) {
      return null;
    }
    String[] clientIds = request.getParameterValues(OAuth2ParameterNames.CLIENT_ID);
    if (clientIds == null || clientIds.length == 0 || !StringUtils.hasText(clientIds[0])) {
      return null;
    }
    if (clientIds.length != 1) {
      throw new OAuth2AuthenticationException("invalid_request");
    }
    return new OAuth2ClientAuthenticationToken(
        clientIds[0].trim(),
        ClientAuthenticationMethod.NONE,
        null,
        Map.of(PUBLIC_CLIENT_REVOCATION, Boolean.TRUE));
  }

  private boolean matchesRevocationEndpoint(final HttpServletRequest request) {
    String path = request.getRequestURI();
    String contextPath = request.getContextPath();
    if (StringUtils.hasText(contextPath) && path.startsWith(contextPath)) {
      path = path.substring(contextPath.length());
    }
    return tokenRevocationEndpoint.equals(path);
  }

  private static boolean hasConfidentialClientCredentials(final HttpServletRequest request) {
    return StringUtils.hasText(request.getHeader(HttpHeaders.AUTHORIZATION))
        || StringUtils.hasText(request.getParameter(OAuth2ParameterNames.CLIENT_SECRET))
        || StringUtils.hasText(request.getParameter(OAuth2ParameterNames.CLIENT_ASSERTION_TYPE))
        || StringUtils.hasText(request.getParameter(OAuth2ParameterNames.CLIENT_ASSERTION));
  }
}
