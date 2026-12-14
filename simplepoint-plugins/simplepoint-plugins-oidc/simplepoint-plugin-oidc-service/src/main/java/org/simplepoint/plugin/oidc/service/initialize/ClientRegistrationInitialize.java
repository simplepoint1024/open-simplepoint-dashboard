/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.service.initialize;

import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Initializes OAuth2 client registrations on application startup.
 *
 * <p>This component automatically registers OAuth2 clients defined in
 * {@link Oauth2ClientInitializeProperties}. If a client is not already registered,
 * it will be saved to the {@link RegisteredClientRepository}.
 * </p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "spring.security.oauth2.init-client.enabled", havingValue = "true", matchIfMissing = true)
public class ClientRegistrationInitialize implements ApplicationRunner {

  /**
     * List of pre-configured OAuth2 clients from application properties.
     */
  private final Oauth2ClientInitializeProperties clientProperties;

  /**
     * Repository for storing registered OAuth2 clients.
     */
  private final RegisteredClientRepository registeredClientRepository;

  /**
     * Constructs an instance of {@code ClientRegistrationInitialize}.
     *
     * @param clientProperties           the authorization server properties defining OAuth2 clients
     * @param registeredClientRepository the repository storing registered clients
     * @throws IllegalArgumentException if any parameter is {@code null}
     */
  public ClientRegistrationInitialize(
      Oauth2ClientInitializeProperties clientProperties,
      RegisteredClientRepository registeredClientRepository) {
    this.clientProperties = clientProperties;
    this.registeredClientRepository = registeredClientRepository;
  }

  /**
     * Runs the client registration process on application startup.
     *
     * <p>Iterates through configured clients, checks if they are already registered,
     * and registers missing clients while encoding their secrets.
     * </p>
     *
     * @param args the application startup arguments
     */
  @Override
  @Transactional
  @SuppressWarnings("null")
  public void run(ApplicationArguments args) {
    clientProperties.getRegistration().forEach((k, registration) -> {
      var provider = clientProperties.getProvider().get(registration.getProvider());
      var registeredClient = buildRegisteredClient(registration, provider);
      log.info("Upserting client registration for {}", registeredClient.getClientId());
      // Always save to ensure the latest config (including postLogoutRedirectUris) is applied.
      // RegisteredClientRepository.save() performs an upsert keyed on clientId.
      registeredClientRepository.save(registeredClient);
      log.info("Saved registered client {}", registeredClient.getClientId());
    });
    Oauth2ClientInitializeProperties.MobileClient mobile = clientProperties.getMobile();
    if (mobile != null && mobile.isEnabled() && StringUtils.hasText(mobile.getClientId())) {
      boolean overridden = clientProperties.getRegistration().values().stream()
          .anyMatch(reg -> mobile.getClientId().equals(reg.getClientId()));
      if (!overridden) {
        RegisteredClient mobileClient = buildMobileRegisteredClient(mobile);
        log.info("Upserting default mobile PKCE client registration for {}",
            mobileClient.getClientId());
        registeredClientRepository.save(mobileClient);
      }
    }
  }

  /**
     * Builds a {@link RegisteredClient} from the given registration and provider properties.
     *
     * @param registration the client registration properties
     * @param provider     the client provider properties
     * @return a {@link RegisteredClient}
     */
  protected RegisteredClient buildRegisteredClient(
      Oauth2ClientInitializeProperties.Registration registration,
      Oauth2ClientInitializeProperties.Provider provider) {
    RegisteredClient.Builder builder = RegisteredClient
        .withId(registration.getClientId())
        .clientId(registration.getClientId())
        .clientSecret(registration.getClientSecret())
        .clientName(registration.getClientName());

    if (registration.getClientAuthenticationMethod() != null) {
      builder.clientAuthenticationMethod(
          new ClientAuthenticationMethod(registration.getClientAuthenticationMethod()));
    }

    if (registration.getAuthorizationGrantType() != null) {
      switch (registration.getAuthorizationGrantType()) {
        case "authorization_code" -> {
          builder.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE);
          builder.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN);
        }
        case "client_credentials" -> builder.authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS);
        case "urn:ietf:params:oauth:grant-type:device_code" -> {
          builder.authorizationGrantType(AuthorizationGrantType.DEVICE_CODE);
          builder.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN);
        }
        default ->
            builder.authorizationGrantType(new AuthorizationGrantType(registration.getAuthorizationGrantType()));
      }
    }

    if (registration.getRedirectUri() != null) {
      builder.redirectUri(registration.getRedirectUri());
    }

    if (registration.getRedirectUris() != null) {
      registration.getRedirectUris().stream()
          .filter(StringUtils::hasText)
          .forEach(builder::redirectUri);
    }

    if (registration.getPostLogoutRedirectUris() != null) {
      registration.getPostLogoutRedirectUris().forEach(builder::postLogoutRedirectUri);
    }

    if (registration.getScope() != null) {
      builder.scopes(scopes -> scopes.addAll(registration.getScope()));
    }

    ClientSettings.Builder clientSettingsBuilder = ClientSettings.builder()
        .requireProofKey(resolveBoolean(
            registration.getRequireProofKey(),
            clientProperties.getDefaults().getRequireProofKey()
        ))
        .tokenEndpointAuthenticationSigningAlgorithm(SignatureAlgorithm.PS256)
        .requireAuthorizationConsent(resolveBoolean(
            registration.getRequireAuthorizationConsent(),
            clientProperties.getDefaults().getRequireAuthorizationConsent()
        ));
    if (provider != null && provider.getJwkSetUri() != null) {
      clientSettingsBuilder.jwkSetUrl(provider.getJwkSetUri());
    }
    builder.clientSettings(clientSettingsBuilder.build());
    builder.tokenSettings(TokenSettings.builder()
        .reuseRefreshTokens(resolveBoolean(
            registration.getReuseRefreshTokens(),
            clientProperties.getDefaults().getReuseRefreshTokens()
        ))
        .x509CertificateBoundAccessTokens(false)
        .idTokenSignatureAlgorithm(SignatureAlgorithm.PS256)
        .accessTokenTimeToLive(resolveDuration(
            registration.getAccessTokenTimeToLive(),
            clientProperties.getDefaults().getAccessTokenTimeToLive()
        ))
        .accessTokenFormat(OAuth2TokenFormat.SELF_CONTAINED)
        .refreshTokenTimeToLive(resolveDuration(
            registration.getRefreshTokenTimeToLive(),
            clientProperties.getDefaults().getRefreshTokenTimeToLive()
        ))
        .authorizationCodeTimeToLive(resolveDuration(
            registration.getAuthorizationCodeTimeToLive(),
            clientProperties.getDefaults().getAuthorizationCodeTimeToLive()
        ))
        .deviceCodeTimeToLive(resolveDuration(
            registration.getDeviceCodeTimeToLive(),
            clientProperties.getDefaults().getDeviceCodeTimeToLive()
        ))
        .build());
    return builder.build();
  }

  /**
   * Builds the default native mobile OAuth 2.1 public client enforcing PKCE S256 and single-use
   * rotating refresh tokens.
   */
  protected RegisteredClient buildMobileRegisteredClient(
      final Oauth2ClientInitializeProperties.MobileClient mobile
  ) {
    Oauth2ClientInitializeProperties.Registration registration =
        new Oauth2ClientInitializeProperties.Registration();
    registration.setClientId(mobile.getClientId());
    registration.setClientName(mobile.getClientName());
    registration.setClientAuthenticationMethod(ClientAuthenticationMethod.NONE.getValue());
    registration.setAuthorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE.getValue());
    registration.setRedirectUris(mobile.getRedirectUris());
    registration.setPostLogoutRedirectUris(mobile.getPostLogoutRedirectUris());
    registration.setScope(mobile.getScope());
    registration.setRequireAuthorizationConsent(mobile.isRequireAuthorizationConsent());
    registration.setRequireProofKey(true);
    registration.setReuseRefreshTokens(false);
    registration.setAccessTokenTimeToLive(mobile.getAccessTokenTimeToLive());
    registration.setRefreshTokenTimeToLive(mobile.getRefreshTokenTimeToLive());
    return buildRegisteredClient(registration, null);
  }

  private boolean resolveBoolean(Boolean configured, Boolean fallback) {
    return configured != null ? configured : Boolean.TRUE.equals(fallback);
  }

  private Duration resolveDuration(Duration configured, Duration fallback) {
    return configured != null ? configured : fallback;
  }
}
