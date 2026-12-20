/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.gateway.server.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties advertised to native mobile clients via
 * {@code /.well-known/simplepoint-mobile}.
 */
@ConfigurationProperties(prefix = "simplepoint.mobile")
public class MobileGatewayProperties {

  private String serverId = "";

  private String serverName = "SimplePoint";

  private String minSupportedAppVersion = "1.0.0";

  private final Oauth oauth = new Oauth();

  private final Capabilities capabilities = new Capabilities();

  private final Release release = new Release();

  public String getServerId() {
    return serverId;
  }

  public void setServerId(final String serverId) {
    this.serverId = serverId == null ? "" : serverId.trim();
  }

  public String getServerName() {
    return serverName;
  }

  public void setServerName(final String serverName) {
    this.serverName = serverName == null ? "SimplePoint" : serverName.trim();
  }

  public String getMinSupportedAppVersion() {
    return minSupportedAppVersion;
  }

  public void setMinSupportedAppVersion(final String minSupportedAppVersion) {
    this.minSupportedAppVersion =
        minSupportedAppVersion == null ? "1.0.0" : minSupportedAppVersion.trim();
  }

  public Oauth getOauth() {
    return oauth;
  }

  public Capabilities getCapabilities() {
    return capabilities;
  }

  public Release getRelease() {
    return release;
  }

  /** Mobile OAuth 2.1 PKCE discovery settings. */
  public static class Oauth {

    private String issuerUri = "";

    private String clientId = "simplepoint-mobile";

    private String redirectUri = "simplepoint://oauth/callback";

    private String postLogoutRedirectUri = "simplepoint://oauth/logout";

    private List<String> scopes =
        new ArrayList<>(
            List.of("openid", "profile", "roles", "tenant", "organs", "email", "phone"));

    public String getIssuerUri() {
      return issuerUri;
    }

    public void setIssuerUri(final String issuerUri) {
      this.issuerUri = issuerUri == null ? "" : issuerUri.trim();
    }

    public String getClientId() {
      return clientId;
    }

    public void setClientId(final String clientId) {
      this.clientId = clientId == null ? "simplepoint-mobile" : clientId.trim();
    }

    public String getRedirectUri() {
      return redirectUri;
    }

    public void setRedirectUri(final String redirectUri) {
      this.redirectUri = redirectUri == null ? "simplepoint://oauth/callback" : redirectUri.trim();
    }

    public String getPostLogoutRedirectUri() {
      return postLogoutRedirectUri;
    }

    public void setPostLogoutRedirectUri(final String postLogoutRedirectUri) {
      this.postLogoutRedirectUri =
          postLogoutRedirectUri == null ? "simplepoint://oauth/logout" : postLogoutRedirectUri.trim();
    }

    public List<String> getScopes() {
      return scopes;
    }

    public void setScopes(final List<String> scopes) {
      this.scopes = scopes == null ? new ArrayList<>() : new ArrayList<>(scopes);
    }
  }

  /** Mobile capabilities advertised by this deployment. */
  public static class Capabilities {

    private boolean workflow = true;

    private boolean lowcodeForms = true;

    private boolean analytics = true;

    private boolean notifications = true;

    private boolean mobilePush = true;

    private boolean attendance = true;

    private boolean contacts = true;

    private boolean portal = true;

    private boolean plugins = true;

    private boolean invoice = true;

    private boolean content = true;

    private boolean aiAssistant = true;

    private boolean globalSearch = true;

    private boolean infra = true;

    public boolean isWorkflow() {
      return workflow;
    }

    public void setWorkflow(final boolean workflow) {
      this.workflow = workflow;
    }

    public boolean isLowcodeForms() {
      return lowcodeForms;
    }

    public void setLowcodeForms(final boolean lowcodeForms) {
      this.lowcodeForms = lowcodeForms;
    }

    public boolean isAnalytics() {
      return analytics;
    }

    public void setAnalytics(final boolean analytics) {
      this.analytics = analytics;
    }

    public boolean isNotifications() {
      return notifications;
    }

    public void setNotifications(final boolean notifications) {
      this.notifications = notifications;
    }

    public boolean isMobilePush() {
      return mobilePush;
    }

    public void setMobilePush(final boolean mobilePush) {
      this.mobilePush = mobilePush;
    }

    public boolean isAttendance() {
      return attendance;
    }

    public void setAttendance(final boolean attendance) {
      this.attendance = attendance;
    }

    public boolean isContacts() {
      return contacts;
    }

    public void setContacts(final boolean contacts) {
      this.contacts = contacts;
    }

    public boolean isPortal() {
      return portal;
    }

    public void setPortal(final boolean portal) {
      this.portal = portal;
    }

    public boolean isPlugins() {
      return plugins;
    }

    public void setPlugins(final boolean plugins) {
      this.plugins = plugins;
    }

    public boolean isInvoice() {
      return invoice;
    }

    public void setInvoice(final boolean invoice) {
      this.invoice = invoice;
    }

    public boolean isContent() {
      return content;
    }

    public void setContent(final boolean content) {
      this.content = content;
    }

    public boolean isAiAssistant() {
      return aiAssistant;
    }

    public void setAiAssistant(final boolean aiAssistant) {
      this.aiAssistant = aiAssistant;
    }

    public boolean isGlobalSearch() {
      return globalSearch;
    }

    public void setGlobalSearch(final boolean globalSearch) {
      this.globalSearch = globalSearch;
    }

    public boolean isInfra() {
      return infra;
    }

    public void setInfra(final boolean infra) {
      this.infra = infra;
    }
  }

  /** Optional self-hosted mobile app release metadata for in-app update prompts. */
  public static class Release {

    private String latestVersion = "";

    private boolean forceUpdate = false;

    private String releaseNotes = "";

    private String androidDownloadUrl = "";

    private String iosDownloadUrl = "";

    public String getLatestVersion() {
      return latestVersion;
    }

    public void setLatestVersion(final String latestVersion) {
      this.latestVersion = latestVersion == null ? "" : latestVersion.trim();
    }

    public boolean isForceUpdate() {
      return forceUpdate;
    }

    public void setForceUpdate(final boolean forceUpdate) {
      this.forceUpdate = forceUpdate;
    }

    public String getReleaseNotes() {
      return releaseNotes;
    }

    public void setReleaseNotes(final String releaseNotes) {
      this.releaseNotes = releaseNotes == null ? "" : releaseNotes.trim();
    }

    public String getAndroidDownloadUrl() {
      return androidDownloadUrl;
    }

    public void setAndroidDownloadUrl(final String androidDownloadUrl) {
      this.androidDownloadUrl = androidDownloadUrl == null ? "" : androidDownloadUrl.trim();
    }

    public String getIosDownloadUrl() {
      return iosDownloadUrl;
    }

    public void setIosDownloadUrl(final String iosDownloadUrl) {
      this.iosDownloadUrl = iosDownloadUrl == null ? "" : iosDownloadUrl.trim();
    }
  }
}
