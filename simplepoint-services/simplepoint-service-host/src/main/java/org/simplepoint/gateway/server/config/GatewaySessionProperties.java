package org.simplepoint.gateway.server.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Bounded browser session lifetime policy for the WebFlux gateway host, mirroring the standalone
 * {@code simplepoint.security.session.*} contract.
 */
@ConfigurationProperties(prefix = "simplepoint.security.session")
public class GatewaySessionProperties {
  private static final Duration MIN_IDLE = Duration.ofMinutes(5);
  private static final Duration MAX_IDLE = Duration.ofDays(30);
  private static final Duration MIN_ABSOLUTE = Duration.ofMinutes(15);
  private static final Duration MAX_ABSOLUTE = Duration.ofDays(90);

  private Duration idleTimeout = Duration.ofHours(2);
  private Duration absoluteTimeout = Duration.ofHours(24);
  private boolean secureCookie = true;
  private boolean persistentCookie = false;
  private Duration persistentIdleTimeout = Duration.ofDays(7);
  private Duration persistentAbsoluteTimeout = Duration.ofDays(30);

  /** Returns default bounded gateway session settings. */
  public static GatewaySessionProperties defaults() {
    return new GatewaySessionProperties();
  }

  /** Standard idle timeout for gateway browser sessions. */
  public Duration getIdleTimeout() {
    return clamp(idleTimeout, MIN_IDLE, MAX_IDLE, Duration.ofHours(2));
  }

  /** Sets standard idle timeout for gateway browser sessions. */
  public void setIdleTimeout(final Duration idleTimeout) {
    this.idleTimeout = idleTimeout;
  }

  /** Standard absolute session ceiling for gateway browser sessions. */
  public Duration getAbsoluteTimeout() {
    Duration idle = getIdleTimeout();
    Duration bounded = clamp(absoluteTimeout, MIN_ABSOLUTE, MAX_ABSOLUTE, Duration.ofHours(24));
    return bounded.compareTo(idle) < 0 ? idle : bounded;
  }

  /** Sets standard absolute session ceiling for gateway browser sessions. */
  public void setAbsoluteTimeout(final Duration absoluteTimeout) {
    this.absoluteTimeout = absoluteTimeout;
  }

  /** Whether gateway session cookies require HTTPS. */
  public boolean isSecureCookie() {
    return secureCookie;
  }

  /** Sets whether gateway session cookies require HTTPS. */
  public void setSecureCookie(final boolean secureCookie) {
    this.secureCookie = secureCookie;
  }

  /** Whether gateway browser session cookies emit a persistent Max-Age by default. */
  public boolean isPersistentCookie() {
    return persistentCookie;
  }

  /** Configures persistent Max-Age cookies on the gateway host. */
  public void setPersistentCookie(final boolean persistentCookie) {
    this.persistentCookie = persistentCookie;
  }

  /** Sliding idle timeout when persistent cookies are enabled. */
  public Duration getPersistentIdleTimeout() {
    Duration standard = getIdleTimeout();
    Duration bounded = clamp(persistentIdleTimeout, Duration.ofHours(1), MAX_IDLE, Duration.ofDays(7));
    return bounded.compareTo(standard) < 0 ? standard : bounded;
  }

  /** Sets sliding idle timeout when persistent cookies are enabled. */
  public void setPersistentIdleTimeout(final Duration persistentIdleTimeout) {
    this.persistentIdleTimeout = persistentIdleTimeout;
  }

  /** Absolute ceiling when persistent cookies are enabled. */
  public Duration getPersistentAbsoluteTimeout() {
    Duration floor = getAbsoluteTimeout();
    Duration persistentIdle = getPersistentIdleTimeout();
    if (persistentIdle.compareTo(floor) > 0) {
      floor = persistentIdle;
    }
    Duration bounded =
        clamp(persistentAbsoluteTimeout, Duration.ofDays(1), MAX_ABSOLUTE, Duration.ofDays(30));
    return bounded.compareTo(floor) < 0 ? floor : bounded;
  }

  /** Sets absolute ceiling when persistent cookies are enabled. */
  public void setPersistentAbsoluteTimeout(final Duration persistentAbsoluteTimeout) {
    this.persistentAbsoluteTimeout = persistentAbsoluteTimeout;
  }

  /** Effective idle timeout for the active persistence mode. */
  public Duration effectiveIdleTimeout() {
    return persistentCookie ? getPersistentIdleTimeout() : getIdleTimeout();
  }

  /** Effective absolute timeout for the active persistence mode. */
  public Duration effectiveAbsoluteTimeout() {
    return persistentCookie ? getPersistentAbsoluteTimeout() : getAbsoluteTimeout();
  }

  private static Duration clamp(
      final Duration value, final Duration min, final Duration max, final Duration fallback) {
    Duration candidate = value == null ? fallback : value;
    if (candidate.compareTo(min) < 0) {
      return min;
    }
    if (candidate.compareTo(max) > 0) {
      return max;
    }
    return candidate;
  }
}
