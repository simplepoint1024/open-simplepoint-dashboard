/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.cloud.oauth.server.configuration.MobileDiscoveryProperties;
import org.simplepoint.platform.composition.ModulePlan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Exposes public mobile discovery metadata on standalone and direct authorization hosts using the
 * exact same JSON contract served by the microservice gateway.
 */
@RestController
public class MobileDiscoveryController {

  /** Public well-known discovery path shared across standalone and gateway topologies. */
  public static final String DISCOVERY_PATH = "/.well-known/simplepoint-mobile";

  private final ObjectProvider<MobileDiscoveryProperties> propertiesProvider;

  private final ObjectProvider<AuthorizationServerSettings> authorizationServerSettingsProvider;

  private final ObjectProvider<ModulePlan> modulePlanProvider;

  /** Creates the servlet mobile discovery controller. */
  public MobileDiscoveryController(
      final ObjectProvider<MobileDiscoveryProperties> propertiesProvider,
      final ObjectProvider<AuthorizationServerSettings> authorizationServerSettingsProvider,
      final ObjectProvider<ModulePlan> modulePlanProvider
  ) {
    this.propertiesProvider = propertiesProvider;
    this.authorizationServerSettingsProvider = authorizationServerSettingsProvider;
    this.modulePlanProvider = modulePlanProvider;
  }

  /** Returns the public mobile bootstrap contract for this host. */
  @GetMapping(DISCOVERY_PATH)
  public ResponseEntity<Map<String, Object>> discover(final HttpServletRequest request) {
    MobileDiscoveryProperties properties =
        propertiesProvider.getIfAvailable(MobileDiscoveryProperties::new);
    String requestBaseUrl = resolveRequestBaseUrl(request);
    String apiBaseUrl = StringUtils.hasText(properties.getApiBaseUrl())
        ? trimTrailingSlash(properties.getApiBaseUrl())
        : requestBaseUrl;
    String issuer = resolveIssuer(properties, requestBaseUrl);
    ModulePlan plan = modulePlanProvider.getIfAvailable();
    // In standalone deployments, OAuth2 endpoints are served directly by this host even when
    // the logical JWT issuer URI uses a separate canonical origin.
    String oauthBaseUrl =
        (plan != null && !StringUtils.hasText(properties.getOauth().getIssuerUri()))
            ? apiBaseUrl
            : issuer;

    MobileDiscoveryProperties.Oauth oauthProps = properties.getOauth();
    Map<String, Object> oauth = new LinkedHashMap<>();
    oauth.put("issuer", issuer);
    oauth.put("authorizationEndpoint", oauthBaseUrl + "/oauth2/authorize");
    oauth.put("tokenEndpoint", oauthBaseUrl + "/oauth2/token");
    oauth.put("revocationEndpoint", oauthBaseUrl + "/oauth2/revoke");
    oauth.put("userInfoEndpoint", oauthBaseUrl + "/userinfo");
    oauth.put("jwksUri", oauthBaseUrl + "/oauth2/jwks");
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
    endpoints.put("accountSessions", "/common/oidc/account/sessions");
    endpoints.put("externalIdentities", "/common/oidc/account/external-identities");
    endpoints.put("workflowPending", "/workflow/tasks/pending");
    endpoints.put("workflowCompleted", "/workflow/tasks/completed");
    endpoints.put("analytics", "/app/analytics");

    boolean hasWorkflow = plan == null || hasModule(plan, "workflow-http");
    boolean hasApp = plan == null || hasModule(plan, "app-http");
    boolean hasNotifications = plan == null || hasModule(plan, "notification-http");
    boolean hasAttendance = plan == null || hasModule(plan, "attendance-http");
    boolean hasContacts = plan == null || hasModule(plan, "contacts-http");
    MobileDiscoveryProperties.Capabilities capProps = properties.getCapabilities();
    Map<String, Object> capabilities = new LinkedHashMap<>();
    capabilities.put("bearerApi", true);
    capabilities.put("workflow", hasWorkflow);
    capabilities.put("lowcodeForms", hasApp);
    capabilities.put("analytics", hasApp);
    capabilities.put("notifications", hasNotifications);
    capabilities.put("mobilePush", hasNotifications && capProps.isMobilePush());
    capabilities.put("attendance", hasAttendance && capProps.isAttendance());
    capabilities.put("contacts", hasContacts && capProps.isContacts());
    capabilities.put("accountSecurity", true);

    String serverId = StringUtils.hasText(properties.getServerId())
        ? properties.getServerId()
        : deriveServerId(apiBaseUrl);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("schemaVersion", "1");
    payload.put("serverId", serverId);
    payload.put("serverName", properties.getServerName());
    payload.put("deploymentMode", plan != null ? "standalone" : "authorization");
    payload.put("apiBaseUrl", apiBaseUrl);
    payload.put("oauth", oauth);
    payload.put("endpoints", endpoints);
    payload.put("capabilities", capabilities);
    payload.put("minSupportedAppVersion", properties.getMinSupportedAppVersion());
    MobileDiscoveryProperties.Release releaseProps = properties.getRelease();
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
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(payload);
  }

  private String resolveIssuer(
      final MobileDiscoveryProperties properties,
      final String requestBaseUrl
  ) {
    if (StringUtils.hasText(properties.getOauth().getIssuerUri())) {
      return trimTrailingSlash(properties.getOauth().getIssuerUri());
    }
    AuthorizationServerSettings settings = authorizationServerSettingsProvider.getIfAvailable();
    if (settings != null && StringUtils.hasText(settings.getIssuer())) {
      return trimTrailingSlash(settings.getIssuer());
    }
    return requestBaseUrl;
  }

  private static String resolveRequestBaseUrl(final HttpServletRequest request) {
    String url = request.getRequestURL().toString();
    String contextPath = request.getContextPath();
    return trimTrailingSlash(
        UriComponentsBuilder.fromUriString(url)
            .replacePath(StringUtils.hasText(contextPath) ? contextPath : "")
            .replaceQuery(null)
            .fragment(null)
            .build()
            .toUriString());
  }

  private static boolean hasModule(final ModulePlan plan, final String moduleId) {
    return plan.modules().stream().anyMatch(module -> moduleId.equals(module.id()));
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
