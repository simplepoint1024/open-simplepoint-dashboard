package org.simplepoint.plugin.registry.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties governing remote plugin SSRF protection, development allowlists, and
 * remote health probe timeouts.
 */
@Component
@ConfigurationProperties(prefix = "simplepoint.plugin.registry")
public class PluginRegistryProperties {

  /** Default remote health probe timeout in milliseconds (3 seconds). */
  public static final int DEFAULT_HEALTH_TIMEOUT_MS = 3000;

  private List<String> devAllowedHosts = new ArrayList<>();

  private boolean allowInsecureHttpForDev;

  private int remoteHealthTimeoutMs = DEFAULT_HEALTH_TIMEOUT_MS;

  private boolean autoSyncBuiltInOnStartup = true;

  /** Returns normalized hostnames explicitly permitted in local development environments. */
  public List<String> getDevAllowedHosts() {
    return List.copyOf(devAllowedHosts);
  }

  /** Sets explicit development host allowlist entries for remote plugin endpoints. */
  public void setDevAllowedHosts(final List<String> devAllowedHosts) {
    this.devAllowedHosts = new ArrayList<>();
    if (devAllowedHosts != null) {
      for (String host : devAllowedHosts) {
        if (host != null && !host.isBlank()) {
          String normalized = host.trim().toLowerCase(Locale.ROOT);
          while (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
          }
          if (!normalized.isEmpty()) {
            this.devAllowedHosts.add(normalized);
          }
        }
      }
    }
  }

  /** Returns whether plain HTTP is permitted for explicitly allowlisted dev hosts. */
  public boolean isAllowInsecureHttpForDev() {
    return allowInsecureHttpForDev;
  }

  /** Enables or disables plain HTTP for explicitly allowlisted development hosts. */
  public void setAllowInsecureHttpForDev(final boolean allowInsecureHttpForDev) {
    this.allowInsecureHttpForDev = allowInsecureHttpForDev;
  }

  /** Returns the timeout in milliseconds applied to Tier 2 remote plugin health probes. */
  public int getRemoteHealthTimeoutMs() {
    return remoteHealthTimeoutMs;
  }

  /** Configures the remote plugin health probe timeout in milliseconds. */
  public void setRemoteHealthTimeoutMs(final int remoteHealthTimeoutMs) {
    this.remoteHealthTimeoutMs =
        remoteHealthTimeoutMs > 0 ? remoteHealthTimeoutMs : DEFAULT_HEALTH_TIMEOUT_MS;
  }

  /** Returns whether built-in Tier 1 catalog contributors synchronize automatically on startup. */
  public boolean isAutoSyncBuiltInOnStartup() {
    return autoSyncBuiltInOnStartup;
  }

  /** Enables or disables automatic startup synchronization of built-in Tier 1 plugin catalogs. */
  public void setAutoSyncBuiltInOnStartup(final boolean autoSyncBuiltInOnStartup) {
    this.autoSyncBuiltInOnStartup = autoSyncBuiltInOnStartup;
  }
}
