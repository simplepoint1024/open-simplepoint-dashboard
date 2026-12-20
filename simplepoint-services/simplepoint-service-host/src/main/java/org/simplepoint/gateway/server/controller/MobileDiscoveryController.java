/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.gateway.server.controller;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.gateway.server.config.MobileGatewayProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

/**
 * Exposes public mobile client discovery metadata so native apps can connect to any self-hosted
 * SimplePoint gateway deployment from a single server URL.
 */
@RestController
public class MobileDiscoveryController {

  /** Public well-known discovery path shared across gateway and standalone deployments. */
  public static final String DISCOVERY_PATH = "/.well-known/simplepoint-mobile";

  private final MobileGatewayProperties properties;

  private final ObjectProvider<ReactiveClientRegistrationRepository> clientRegistrations;

  /** Creates the gateway mobile discovery controller. */
  public MobileDiscoveryController(
      final MobileGatewayProperties properties,
      final ObjectProvider<ReactiveClientRegistrationRepository> clientRegistrations) {
    this.properties = properties;
    this.clientRegistrations = clientRegistrations;
  }

  /** Returns the mobile bootstrap metadata for this gateway instance. */
  @GetMapping(DISCOVERY_PATH)
  public Mono<ResponseEntity<Map<String, Object>>> discover(final ServerHttpRequest request) {
    String apiBaseUrl = resolvePublicBaseUrl(request);
    return resolvePublicIssuer(apiBaseUrl)
        .map(issuer -> ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(buildPayload(apiBaseUrl, issuer)));
  }

  private Mono<String> resolvePublicIssuer(final String apiBaseUrl) {
    String configured = properties.getOauth().getIssuerUri();
    if (StringUtils.hasText(configured)) {
      return Mono.just(trimTrailingSlash(configured));
    }
    ReactiveClientRegistrationRepository repository = clientRegistrations.getIfAvailable();
    if (repository == null) {
      return Mono.just(apiBaseUrl + "/authorization");
    }
    return repository.findByRegistrationId("simplepoint-client")
        .mapNotNull(MobileDiscoveryController::originFromRegistration)
        .defaultIfEmpty(apiBaseUrl + "/authorization");
  }

  private static String originFromRegistration(final ClientRegistration registration) {
    String authorizationUri = registration.getProviderDetails().getAuthorizationUri();
    if (!StringUtils.hasText(authorizationUri)) {
      return null;
    }
    URI uri = URI.create(authorizationUri.trim());
    if (!StringUtils.hasText(uri.getScheme()) || !StringUtils.hasText(uri.getAuthority())) {
      return null;
    }
    return uri.getScheme() + "://" + uri.getAuthority();
  }

  private Map<String, Object> buildPayload(final String apiBaseUrl, final String issuer) {
    MobileGatewayProperties.Oauth oauthProps = properties.getOauth();

    Map<String, Object> oauth = new LinkedHashMap<>();
    oauth.put("issuer", issuer);
    oauth.put("authorizationEndpoint", issuer + "/oauth2/authorize");
    oauth.put("tokenEndpoint", issuer + "/oauth2/token");
    oauth.put("revocationEndpoint", issuer + "/oauth2/revoke");
    oauth.put("userInfoEndpoint", apiBaseUrl + "/userinfo");
    oauth.put("jwksUri", issuer + "/oauth2/jwks");
    oauth.put("clientId", oauthProps.getClientId());
    oauth.put("redirectUri", oauthProps.getRedirectUri());
    oauth.put("postLogoutRedirectUri", oauthProps.getPostLogoutRedirectUri());
    oauth.put("scopes", List.copyOf(oauthProps.getScopes()));
    oauth.put("pkceRequired", true);
    oauth.put("pkceCodeChallengeMethod", "S256");
    oauth.put("refreshTokenRotation", true);

    Map<String, Object> endpoints = new LinkedHashMap<>();
    endpoints.put("serviceRoutes", "/common/resources/service-routes");
    endpoints.put("personalOverview", "/common/personal/overview");
    endpoints.put("notificationsInbox", "/common/notifications/inbox");
    endpoints.put("notificationsStream", "/common/notifications/stream");
    endpoints.put("mobileDevices", "/common/notifications/devices");
    endpoints.put("attendance", "/common/attendance");
    endpoints.put("contacts", "/common/contacts");
    endpoints.put("portal", "/common/portal");
    endpoints.put("content", "/common/content");
    endpoints.put("globalSearch", "/common/search");
    endpoints.put("plugins", "/common/plugins/extensions");
    endpoints.put("invoice", "/common/invoice");
    endpoints.put("accountSessions", "/common/oidc/account/sessions");
    endpoints.put("externalIdentities", "/common/oidc/account/external-identities");
    endpoints.put("qrLogin", "/common/oidc/account/qr-login");
    endpoints.put("mobileReleaseCheck", "/common/mobile-releases/check");
    endpoints.put("authPolicy", "/common/system/settings/auth-policy");
    endpoints.put("workflowPending", "/workflow/tasks/pending");
    endpoints.put("workflowCompleted", "/workflow/tasks/completed");
    endpoints.put("analytics", "/app/analytics");
    endpoints.put("aiAssistant", "/ai/assistant");
    endpoints.put("infra", "/auditing/infra");

    MobileGatewayProperties.Capabilities capProps = properties.getCapabilities();
    Map<String, Object> capabilities = new LinkedHashMap<>();
    capabilities.put("bearerApi", true);
    capabilities.put("workflow", capProps.isWorkflow());
    capabilities.put("lowcodeForms", capProps.isLowcodeForms());
    capabilities.put("analytics", capProps.isAnalytics());
    capabilities.put("notifications", capProps.isNotifications());
    capabilities.put("mobilePush", capProps.isMobilePush());
    capabilities.put("attendance", capProps.isAttendance());
    capabilities.put("contacts", capProps.isContacts());
    capabilities.put("portal", capProps.isPortal());
    capabilities.put("content", capProps.isContent());
    capabilities.put("aiAssistant", capProps.isAiAssistant());
    capabilities.put("globalSearch", capProps.isGlobalSearch());
    capabilities.put("infra", capProps.isInfra());
    capabilities.put("plugins", capProps.isPlugins());
    capabilities.put("invoice", capProps.isInvoice());
    capabilities.put("accountSecurity", true);
    capabilities.put("qrLogin", true);

    String serverId = StringUtils.hasText(properties.getServerId())
        ? properties.getServerId()
        : deriveServerId(apiBaseUrl);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("schemaVersion", "1");
    payload.put("serverId", serverId);
    payload.put("serverName", properties.getServerName());
    payload.put("deploymentMode", "gateway");
    payload.put("apiBaseUrl", apiBaseUrl);
    payload.put("oauth", oauth);
    payload.put("endpoints", endpoints);
    payload.put("capabilities", capabilities);
    payload.put("minSupportedAppVersion", properties.getMinSupportedAppVersion());
    MobileGatewayProperties.Release releaseProps = properties.getRelease();
    if (StringUtils.hasText(releaseProps.getLatestVersion())) {
      Map<String, Object> appRelease = new LinkedHashMap<>();
      appRelease.put("latestVersion", releaseProps.getLatestVersion());
      appRelease.put("forceUpdate", releaseProps.isForceUpdate());
      if (StringUtils.hasText(releaseProps.getReleaseNotes())) {
        appRelease.put("releaseNotes", releaseProps.getReleaseNotes());
      }
      if (StringUtils.hasText(releaseProps.getAndroidDownloadUrl())) {
        appRelease.put("androidDownloadUrl", releaseProps.getAndroidDownloadUrl());
      }
      if (StringUtils.hasText(releaseProps.getIosDownloadUrl())) {
        appRelease.put("iosDownloadUrl", releaseProps.getIosDownloadUrl());
      }
      payload.put("appRelease", appRelease);
    }
    return payload;
  }

  private static String resolvePublicBaseUrl(final ServerHttpRequest request) {
    URI uri = UriComponentsBuilder.fromUri(request.getURI())
        .replacePath(request.getPath().contextPath().value())
        .replaceQuery(null)
        .fragment(null)
        .build()
        .toUri();
    return trimTrailingSlash(uri.toString());
  }

  private static String trimTrailingSlash(final String value) {
    String trimmed = value.trim();
    while (trimmed.endsWith("/")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }

  private static String deriveServerId(final String canonicalOrigin) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(canonicalOrigin.getBytes(StandardCharsets.UTF_8));
      return "sp-" + HexFormat.of().formatHex(digest, 0, 12);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }
}
