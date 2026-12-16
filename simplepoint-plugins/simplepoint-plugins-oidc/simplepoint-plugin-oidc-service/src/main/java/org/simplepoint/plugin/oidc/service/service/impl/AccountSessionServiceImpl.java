/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.service.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import org.simplepoint.plugin.oidc.api.entity.Authorization;
import org.simplepoint.plugin.oidc.api.model.OnlineDeviceSessionView;
import org.simplepoint.plugin.oidc.api.service.AccountSessionService;
import org.simplepoint.plugin.oidc.service.repository.JpaAuthorizationRepository;
import org.simplepoint.security.token.BrowserSessionEvictor;
import org.simplepoint.security.token.BrowserSessionRegistry;
import org.simplepoint.security.token.DeviceMetadataParser;
import org.simplepoint.security.token.TokenRevocationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Unified account session service aggregating OAuth2 client authorizations (Mobile / Gateway / API
 * clients) and browser sessions for the authenticated user, with immediate revocation support.
 */
@Service
@Transactional
public class AccountSessionServiceImpl implements AccountSessionService {

  static final String PREFIX_OAUTH = "oauth:";
  static final String PREFIX_BROWSER = "browser:";

  private final JpaAuthorizationRepository authorizationRepository;
  private final RegisteredClientRepository registeredClientRepository;
  private final OidcAuthorizationServiceImpl authorizationService;
  private final ObjectProvider<TokenRevocationService> tokenRevocationServiceProvider;
  private final ObjectProvider<BrowserSessionRegistry> browserSessionRegistryProvider;
  private final ObjectProvider<BrowserSessionEvictor> browserSessionEvictorProvider;
  private final ObjectMapper jsonMapper = new ObjectMapper();

  /** Creates the OIDC-owned account session service. */
  public AccountSessionServiceImpl(
      final JpaAuthorizationRepository authorizationRepository,
      final RegisteredClientRepository registeredClientRepository,
      final OidcAuthorizationServiceImpl authorizationService,
      final ObjectProvider<TokenRevocationService> tokenRevocationServiceProvider,
      final ObjectProvider<BrowserSessionRegistry> browserSessionRegistryProvider,
      final ObjectProvider<BrowserSessionEvictor> browserSessionEvictorProvider) {
    this.authorizationRepository = authorizationRepository;
    this.registeredClientRepository = registeredClientRepository;
    this.authorizationService = authorizationService;
    this.tokenRevocationServiceProvider = tokenRevocationServiceProvider;
    this.browserSessionRegistryProvider = browserSessionRegistryProvider;
    this.browserSessionEvictorProvider = browserSessionEvictorProvider;
  }

  @Override
  @Transactional(readOnly = true)
  public List<OnlineDeviceSessionView> listActiveSessions(
      final String userId,
      final String currentAccessTokenValue,
      final String currentJwtId,
      final String currentBrowserSessionId) {
    if (!StringUtils.hasText(userId)) {
      return List.of();
    }
    Instant now = Instant.now();
    List<OnlineDeviceSessionView> sessions = new ArrayList<>();

    // 1. OAuth2 Authorizations (Mobile PKCE, Gateway BFF, OAuth2 Apps)
    TokenRevocationService revocationService =
        tokenRevocationServiceProvider == null
            ? null
            : tokenRevocationServiceProvider.getIfAvailable();
    for (Authorization entity : authorizationRepository.findAllByPrincipalName(userId)) {
      if (!isActiveUserAuthorization(entity, now, revocationService)) {
        continue;
      }
      sessions.add(toOauthSessionView(entity, currentAccessTokenValue, currentJwtId));
    }

    // 2. Browser Cookie Sessions (Standalone PC Web & Issuer Sessions)
    BrowserSessionRegistry browserRegistry =
        browserSessionRegistryProvider == null
            ? null
            : browserSessionRegistryProvider.getIfAvailable();
    if (browserRegistry != null) {
      for (BrowserSessionRegistry.BrowserSessionEntry entry :
          browserRegistry.listActiveSessions(userId)) {
        sessions.add(
            new OnlineDeviceSessionView(
                PREFIX_BROWSER + entry.sessionId(),
                "BROWSER",
                StringUtils.hasText(entry.clientType()) ? entry.clientType() : "WEB",
                "browser",
                StringUtils.hasText(entry.deviceName()) ? entry.deviceName() : "Web Browser",
                entry.osName(),
                null,
                entry.ipAddress(),
                entry.createdAt(),
                entry.lastActiveAt(),
                entry.expiresAt(),
                StringUtils.hasText(currentBrowserSessionId)
                    && currentBrowserSessionId.equals(entry.sessionId())));
      }
    }

    sessions.sort(
        Comparator.comparing(OnlineDeviceSessionView::current)
            .reversed()
            .thenComparing(
                s -> s.lastActiveAt() != null ? s.lastActiveAt() : Instant.EPOCH,
                Comparator.reverseOrder()));
    return List.copyOf(sessions);
  }

  @Override
  public void revokeSession(final String userId, final String sessionKey) {
    if (!StringUtils.hasText(userId) || !StringUtils.hasText(sessionKey)) {
      throw new IllegalArgumentException("Invalid session identifier");
    }
    String cleanKey = sessionKey.trim();
    if (cleanKey.startsWith(PREFIX_OAUTH)) {
      String authId = cleanKey.substring(PREFIX_OAUTH.length()).trim();
      Authorization entity =
          authorizationRepository
              .findById(authId)
              .filter(a -> userId.equals(a.getPrincipalName()))
              .orElseThrow(() -> new NoSuchElementException("Session not found"));
      revokeOauthAuthorization(entity);
      return;
    }
    if (cleanKey.startsWith(PREFIX_BROWSER)) {
      String sessionId = cleanKey.substring(PREFIX_BROWSER.length()).trim();
      BrowserSessionRegistry registry =
          browserSessionRegistryProvider == null
              ? null
              : browserSessionRegistryProvider.getIfAvailable();
      if (registry == null || !registry.revokeSession(userId, sessionId)) {
        throw new NoSuchElementException("Session not found");
      }
      BrowserSessionEvictor evictor =
          browserSessionEvictorProvider == null
              ? null
              : browserSessionEvictorProvider.getIfAvailable();
      if (evictor != null) {
        evictor.evict(sessionId);
      }
      return;
    }
    throw new IllegalArgumentException("Unsupported session key prefix");
  }

  @Override
  public int revokeOtherSessions(
      final String userId,
      final String currentAccessTokenValue,
      final String currentJwtId,
      final String currentBrowserSessionId) {
    if (!StringUtils.hasText(userId)) {
      return 0;
    }
    int revoked = 0;
    Instant now = Instant.now();
    TokenRevocationService revocationService =
        tokenRevocationServiceProvider == null
            ? null
            : tokenRevocationServiceProvider.getIfAvailable();
    for (Authorization entity : authorizationRepository.findAllByPrincipalName(userId)) {
      if (!isActiveUserAuthorization(entity, now, revocationService)) {
        continue;
      }
      if (isCurrentOauthAuthorization(entity, currentAccessTokenValue, currentJwtId)) {
        continue;
      }
      revokeOauthAuthorization(entity);
      revoked++;
    }

    BrowserSessionRegistry browserRegistry =
        browserSessionRegistryProvider == null
            ? null
            : browserSessionRegistryProvider.getIfAvailable();
    BrowserSessionEvictor evictor =
        browserSessionEvictorProvider == null
            ? null
            : browserSessionEvictorProvider.getIfAvailable();
    if (browserRegistry != null) {
      for (BrowserSessionRegistry.BrowserSessionEntry entry :
          browserRegistry.listActiveSessions(userId)) {
        if (StringUtils.hasText(currentBrowserSessionId)
            && currentBrowserSessionId.equals(entry.sessionId())) {
          continue;
        }
        if (browserRegistry.revokeSession(userId, entry.sessionId())) {
          if (evictor != null) {
            evictor.evict(entry.sessionId());
          }
          revoked++;
        }
      }
    }
    return revoked;
  }

  private void revokeOauthAuthorization(final Authorization entity) {
    TokenRevocationService revocationService =
        tokenRevocationServiceProvider == null
            ? null
            : tokenRevocationServiceProvider.getIfAvailable();
    if (revocationService != null
        && StringUtils.hasText(entity.getAccessTokenValue())
        && entity.getAccessTokenExpiresAt() != null) {
      String jti = extractJwtId(entity);
      if (StringUtils.hasText(jti)) {
        revocationService.revoke(jti, entity.getAccessTokenExpiresAt());
      }
    }
    authorizationRepository.deleteById(entity.getId());
  }

  private boolean isActiveUserAuthorization(
      final Authorization entity,
      final Instant now,
      final TokenRevocationService revocationService) {
    if (entity == null
        || AuthorizationGrantType.CLIENT_CREDENTIALS
            .getValue()
            .equals(entity.getAuthorizationGrantType())) {
      return false;
    }
    boolean hasRefresh =
        StringUtils.hasText(entity.getRefreshTokenValue())
            && entity.getRefreshTokenExpiresAt() != null
            && entity.getRefreshTokenExpiresAt().isAfter(now);
    boolean hasAccess =
        StringUtils.hasText(entity.getAccessTokenValue())
            && entity.getAccessTokenExpiresAt() != null
            && entity.getAccessTokenExpiresAt().isAfter(now);
    if (!hasRefresh && !hasAccess) {
      return false;
    }
    if (!hasRefresh && revocationService != null) {
      String jti = extractJwtId(entity);
      if (StringUtils.hasText(jti) && revocationService.isRevoked(jti)) {
        return false;
      }
    }
    return true;
  }

  private OnlineDeviceSessionView toOauthSessionView(
      final Authorization entity,
      final String currentAccessTokenValue,
      final String currentJwtId) {
    RegisteredClient client =
        StringUtils.hasText(entity.getRegisteredClientId())
            ? registeredClientRepository.findById(entity.getRegisteredClientId())
            : null;
    String clientId = client != null ? client.getClientId() : entity.getRegisteredClientId();
    Map<String, Object> attrs = authorizationService.readRawAttributes(entity.getAttributes());

    String clientType = stringAttr(attrs, OidcAuthorizationServiceImpl.ATTR_CLIENT_TYPE);
    String deviceName = stringAttr(attrs, OidcAuthorizationServiceImpl.ATTR_DEVICE_NAME);
    String osName = stringAttr(attrs, OidcAuthorizationServiceImpl.ATTR_OS_NAME);
    final String appVersion = stringAttr(attrs, OidcAuthorizationServiceImpl.ATTR_APP_VERSION);
    String ipAddress = stringAttr(attrs, OidcAuthorizationServiceImpl.ATTR_IP_ADDRESS);

    if (!StringUtils.hasText(clientType) || !StringUtils.hasText(deviceName)) {
      DeviceMetadataParser.ParsedDeviceMetadata fallback =
          DeviceMetadataParser.parse(null, null, null, ipAddress, clientId);
      if (!StringUtils.hasText(clientType)) {
        clientType = fallback.clientType();
      }
      if (!StringUtils.hasText(deviceName)) {
        deviceName = fallback.deviceName();
      }
      if (!StringUtils.hasText(osName)) {
        osName = fallback.osName();
      }
    }

    Instant createdAt =
        parseInstant(stringAttr(attrs, OidcAuthorizationServiceImpl.ATTR_CREATED_AT));
    if (createdAt == null) {
      createdAt =
          entity.getAuthorizationCodeIssuedAt() != null
              ? entity.getAuthorizationCodeIssuedAt()
              : entity.getAccessTokenIssuedAt();
    }
    Instant lastActiveAt =
        parseInstant(stringAttr(attrs, OidcAuthorizationServiceImpl.ATTR_LAST_ACTIVE_AT));
    if (lastActiveAt == null) {
      lastActiveAt =
          entity.getAccessTokenIssuedAt() != null
              ? entity.getAccessTokenIssuedAt()
              : createdAt;
    }
    Instant expiresAt =
        entity.getRefreshTokenExpiresAt() != null
            ? entity.getRefreshTokenExpiresAt()
            : entity.getAccessTokenExpiresAt();

    boolean current =
        isCurrentOauthAuthorization(entity, currentAccessTokenValue, currentJwtId);

    return new OnlineDeviceSessionView(
        PREFIX_OAUTH + entity.getId(),
        "OAUTH2",
        clientType,
        clientId,
        deviceName,
        osName,
        appVersion,
        ipAddress,
        createdAt,
        lastActiveAt,
        expiresAt,
        current);
  }

  private boolean isCurrentOauthAuthorization(
      final Authorization entity,
      final String currentAccessTokenValue,
      final String currentJwtId) {
    if (StringUtils.hasText(currentAccessTokenValue)
        && Objects.equals(currentAccessTokenValue, entity.getAccessTokenValue())) {
      return true;
    }
    if (StringUtils.hasText(currentJwtId)) {
      String jti = extractJwtId(entity);
      return currentJwtId.equals(jti);
    }
    return false;
  }

  private String extractJwtId(final Authorization entity) {
    // 1. Try decoding standard JWT payload segment (`header.payload.signature`)
    String rawJwt = entity.getAccessTokenValue();
    if (StringUtils.hasText(rawJwt)) {
      String[] parts = rawJwt.split("\\.");
      if (parts.length == 3) {
        try {
          byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
          JsonNode node = jsonMapper.readTree(new String(payload, StandardCharsets.UTF_8));
          JsonNode jti = node.get("jti");
          if (jti != null && jti.isTextual() && StringUtils.hasText(jti.asText())) {
            return jti.asText();
          }
        } catch (Exception ignored) {
          // Fall through to metadata lookup
        }
      }
    }
    // 2. Fallback to serialized access token metadata claims
    Map<String, Object> metadata =
        authorizationService.readRawAttributes(entity.getAccessTokenMetadata());
    Object claimsObj = metadata.get("metadata.token.claims");
    if (claimsObj instanceof Map<?, ?> claims) {
      Object jti = claims.get("jti");
      if (jti instanceof String s && StringUtils.hasText(s)) {
        return s;
      }
    }
    return null;
  }

  private static String stringAttr(final Map<String, Object> attrs, final String key) {
    Object value = attrs.get(key);
    return value instanceof String text && StringUtils.hasText(text) ? text.trim() : null;
  }

  private static Instant parseInstant(final String raw) {
    if (!StringUtils.hasText(raw)) {
      return null;
    }
    try {
      return Instant.parse(raw.trim());
    } catch (Exception ignored) {
      return null;
    }
  }
}
