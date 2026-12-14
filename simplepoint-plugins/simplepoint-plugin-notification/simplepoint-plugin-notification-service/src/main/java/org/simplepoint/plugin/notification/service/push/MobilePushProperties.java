package org.simplepoint.plugin.notification.service.push;

import java.time.Duration;
import org.simplepoint.plugin.notification.api.push.MobilePushMode;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Configuration properties for outbound native mobile push delivery. */
@Component
@ConfigurationProperties(prefix = "simplepoint.notification.mobile-push")
public class MobilePushProperties {

  private MobilePushMode mode = MobilePushMode.DISABLED;

  private String serverId = "simplepoint-default";

  private String relayEndpoint = "";

  private String relayApiKey = "";

  private Duration connectTimeout = Duration.ofSeconds(5);

  private Duration readTimeout = Duration.ofSeconds(10);

  private int batchSize = 50;

  private int maxAttempts = 5;

  public MobilePushMode getMode() {
    return mode;
  }

  public void setMode(final MobilePushMode mode) {
    this.mode = mode == null ? MobilePushMode.DISABLED : mode;
  }

  public String getServerId() {
    return serverId;
  }

  public void setServerId(final String serverId) {
    this.serverId = serverId == null ? "" : serverId.trim();
  }

  public String getRelayEndpoint() {
    return relayEndpoint;
  }

  public void setRelayEndpoint(final String relayEndpoint) {
    this.relayEndpoint = relayEndpoint == null ? "" : relayEndpoint.trim();
  }

  public String getRelayApiKey() {
    return relayApiKey;
  }

  public void setRelayApiKey(final String relayApiKey) {
    this.relayApiKey = relayApiKey == null ? "" : relayApiKey.trim();
  }

  public Duration getConnectTimeout() {
    return connectTimeout;
  }

  public void setConnectTimeout(final Duration connectTimeout) {
    this.connectTimeout = connectTimeout == null ? Duration.ofSeconds(5) : connectTimeout;
  }

  public Duration getReadTimeout() {
    return readTimeout;
  }

  public void setReadTimeout(final Duration readTimeout) {
    this.readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
  }

  public int getBatchSize() {
    return batchSize;
  }

  public void setBatchSize(final int batchSize) {
    this.batchSize = Math.max(1, Math.min(200, batchSize));
  }

  public int getMaxAttempts() {
    return maxAttempts;
  }

  public void setMaxAttempts(final int maxAttempts) {
    this.maxAttempts = Math.max(1, Math.min(20, maxAttempts));
  }
}
