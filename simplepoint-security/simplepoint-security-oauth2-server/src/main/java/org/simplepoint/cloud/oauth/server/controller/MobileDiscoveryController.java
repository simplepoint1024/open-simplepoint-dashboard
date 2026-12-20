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
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseContract;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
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

  private final ObjectProvider<MobileReleaseContract> mobileReleaseContractProvider;

  /** Creates the servlet mobile discovery controller. */
  public MobileDiscoveryController(
      final ObjectProvider<MobileDiscoveryProperties> propertiesProvider,
      final ObjectProvider<AuthorizationServerSettings> authorizationServerSettingsProvider,
      final ObjectProvider<ModulePlan> modulePlanProvider
  ) {
    this(propertiesProvider, authorizationServerSettingsProvider, modulePlanProvider, null);
  }

  /** Creates the servlet mobile discovery controller with optional dynamic mobile release lookup. */
  @Autowired
  public MobileDiscoveryController(
      final ObjectProvider<MobileDiscoveryProperties> propertiesProvider,
      final ObjectProvider<AuthorizationServerSettings> authorizationServerSettingsProvider,
      final ObjectProvider<ModulePlan> modulePlanProvider,
      final ObjectProvider<MobileReleaseContract> mobileReleaseContractProvider
  ) {
    this.propertiesProvider = propertiesProvider;
    this.authorizationServerSettingsProvider = authorizationServerSettingsProvider;
    this.modulePlanProvider = modulePlanProvider;
    this.mobileReleaseContractProvider = mobileReleaseContractProvider;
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

    boolean hasWorkflow = plan == null || hasModule(plan, "workflow-http");
    boolean hasApp = plan == null || hasModule(plan, "app-http");
    boolean hasNotifications = plan == null || hasModule(plan, "notification-http");
    boolean hasAttendance = plan == null || hasModule(plan, "attendance-http");
    boolean hasContacts = plan == null || hasModule(plan, "contacts-http");
    boolean hasPortal = plan == null || hasModule(plan, "portal-http");
    boolean hasContent = plan == null || hasModule(plan, "content-http");
    boolean hasAi = plan == null || hasModule(plan, "ai-http");
    boolean hasGlobalSearch = plan == null || hasModule(plan, "common-ui");
    boolean hasInfra = plan == null || hasModule(plan, "infra-http");
    boolean hasPlugins = plan == null || hasModule(plan, "plugin-registry-http");
    boolean hasInvoice = plan == null || hasModule(plan, "invoice-http");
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
    capabilities.put("portal", hasPortal && capProps.isPortal());
    capabilities.put("content", hasContent && capProps.isContent());
    capabilities.put("aiAssistant", hasAi && capProps.isAiAssistant());
    capabilities.put("globalSearch", hasGlobalSearch && capProps.isGlobalSearch());
    capabilities.put("infra", hasInfra && capProps.isInfra());
    capabilities.put("plugins", hasPlugins);
    capabilities.put("invoice", hasInvoice && capProps.isInvoice());
    capabilities.put("accountSecurity", true);
    capabilities.put("qrLogin", true);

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
    Map<String, Object> dynamicRelease = resolveDynamicAppRelease();
    if (dynamicRelease != null) {
      payload.put("appRelease", dynamicRelease);
    } else {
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
    }
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(payload);
  }

  private Map<String, Object> resolveDynamicAppRelease() {
    MobileReleaseContract contract =
        mobileReleaseContractProvider == null ? null : mobileReleaseContractProvider.getIfAvailable();
    if (contract == null) {
      return null;
    }
    MobileLatestReleasesView latest;
    try {
      latest = contract.getLatestPublishedReleases();
    } catch (RuntimeException ex) {
      return null;
    }
    if (latest == null || (latest.android() == null && latest.ios() == null)) {
      return null;
    }
    MobileReleaseView primary = latest.android() != null ? latest.android() : latest.ios();
    Map<String, Object> appRelease = new LinkedHashMap<>();
    appRelease.put("latestVersion", primary.versionName());
    if (primary.buildNumber() != null) {
      appRelease.put("latestBuildNumber", primary.buildNumber());
    }
    appRelease.put("forceUpdate", primary.forceUpdate());
    if (StringUtils.hasText(primary.releaseNotes())) {
      appRelease.put("releaseNotes", primary.releaseNotes());
    }
    if (latest.android() != null) {
      MobileReleaseView android = latest.android();
      appRelease.put("androidVersionName", android.versionName());
      if (android.buildNumber() != null) {
        appRelease.put("androidBuildNumber", android.buildNumber());
      }
      if (StringUtils.hasText(android.downloadUrl())) {
        appRelease.put("androidDownloadUrl", android.downloadUrl());
      }
      appRelease.put("androidForceUpdate", android.forceUpdate());
    }
    if (latest.ios() != null) {
      MobileReleaseView ios = latest.ios();
      appRelease.put("iosVersionName", ios.versionName());
      if (ios.buildNumber() != null) {
        appRelease.put("iosBuildNumber", ios.buildNumber());
      }
      if (StringUtils.hasText(ios.downloadUrl())) {
        appRelease.put("iosDownloadUrl", ios.downloadUrl());
      }
      appRelease.put("iosForceUpdate", ios.forceUpdate());
    }
    return appRelease;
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
