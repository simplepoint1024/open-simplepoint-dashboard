/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.client;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

/**
 * Authenticates registered public clients ({@link ClientAuthenticationMethod#NONE}) calling the
 * OAuth 2.0 revocation endpoint so native mobile apps can explicitly revoke tokens on logout.
 */
public final class PublicClientRevocationAuthenticationProvider
    implements AuthenticationProvider {

  private final RegisteredClientRepository registeredClientRepository;

  /** Creates the revocation authentication provider for registered public clients. */
  public PublicClientRevocationAuthenticationProvider(
      final RegisteredClientRepository registeredClientRepository
  ) {
    this.registeredClientRepository = registeredClientRepository;
  }

  @Override
  public Authentication authenticate(final Authentication authentication)
      throws AuthenticationException {
    OAuth2ClientAuthenticationToken clientAuthentication =
        (OAuth2ClientAuthenticationToken) authentication;
    if (!ClientAuthenticationMethod.NONE.equals(clientAuthentication.getClientAuthenticationMethod())
        || !Boolean.TRUE.equals(clientAuthentication.getAdditionalParameters()
            .get(PublicClientRevocationAuthenticationConverter.PUBLIC_CLIENT_REVOCATION))) {
      return null;
    }
    String clientId = String.valueOf(clientAuthentication.getPrincipal());
    RegisteredClient registeredClient = registeredClientRepository.findByClientId(clientId);
    if (registeredClient == null
        || !registeredClient.getClientAuthenticationMethods()
            .contains(ClientAuthenticationMethod.NONE)
        || !isAllowedPublicClient(registeredClient)) {
      throw new OAuth2AuthenticationException(
          new OAuth2Error(
              "invalid_client",
              "Public client is not permitted to invoke token revocation",
              null));
    }
    return new OAuth2ClientAuthenticationToken(
        registeredClient,
        ClientAuthenticationMethod.NONE,
        null);
  }

  @Override
  public boolean supports(final Class<?> authentication) {
    return OAuth2ClientAuthenticationToken.class.isAssignableFrom(authentication);
  }

  private static boolean isAllowedPublicClient(final RegisteredClient client) {
    boolean deviceClient =
        client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.DEVICE_CODE);
    boolean pkceClient =
        client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.AUTHORIZATION_CODE)
            && client.getClientSettings().isRequireProofKey();
    return deviceClient || pkceClient;
  }
}
