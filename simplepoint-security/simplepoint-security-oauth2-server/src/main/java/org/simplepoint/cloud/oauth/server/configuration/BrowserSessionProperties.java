package org.simplepoint.cloud.oauth.server.configuration;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Bounded browser session lifetime policy shared by local login, browser session revalidation, and
 * optional persistent ("keep me signed in") sessions.
 */
@ConfigurationProperties(prefix = "simplepoint.security.session")
public class BrowserSessionProperties {
  private static final Duration MIN_IDLE = Duration.ofMinutes(5);
  private static final Duration MAX_IDLE = Duration.ofDays(30);
  private static final Duration MIN_ABSOLUTE = Duration.ofMinutes(15);
  private static final Duration MAX_ABSOLUTE = Duration.ofDays(90);
  private static final Duration MIN_PERSISTENT_IDLE = Duration.ofHours(1);
  private static final Duration MIN_PERSISTENT_ABSOLUTE = Duration.ofDays(1);
  private static final Duration MIN_COOKIE_REFRESH = Duration.ofMinutes(5);
  private static final Duration MAX_COOKIE_REFRESH = Duration.ofHours(12);

  private Duration idleTimeout = Duration.ofHours(2);
  private Duration absoluteTimeout = Duration.ofHours(24);
  private boolean persistentEnabled = true;
  private Duration persistentIdleTimeout = Duration.ofDays(7);
  private Duration persistentAbsoluteTimeout = Duration.ofDays(30);
  private boolean secureCookie = true;
  private Duration cookieRefreshInterval = Duration.ofHours(1);

  /** Returns a fresh instance carrying the default bounded platform policy. */
  public static BrowserSessionProperties defaults() {
    return new BrowserSessionProperties();
  }

  /** Standard idle timeout for non-persistent browser sessions. */
  public Duration getIdleTimeout() {
    return clamp(idleTimeout, MIN_IDLE, MAX_IDLE, Duration.ofHours(2));
  }

  /** Sets the standard idle timeout for non-persistent browser sessions. */
  public void setIdleTimeout(final Duration idleTimeout) {
    this.idleTimeout = idleTimeout;
  }

  /** Standard absolute session lifetime ceiling. */
  public Duration getAbsoluteTimeout() {
    Duration idle = getIdleTimeout();
    Duration bounded = clamp(absoluteTimeout, MIN_ABSOLUTE, MAX_ABSOLUTE, Duration.ofHours(24));
    return bounded.compareTo(idle) < 0 ? idle : bounded;
  }

  /** Sets the standard absolute session lifetime ceiling. */
  public void setAbsoluteTimeout(final Duration absoluteTimeout) {
    this.absoluteTimeout = absoluteTimeout;
  }

  /** Whether users may opt in to persistent ("keep me signed in") browser sessions. */
  public boolean isPersistentEnabled() {
    return persistentEnabled;
  }

  /** Enables or disables persistent ("keep me signed in") browser sessions. */
  public void setPersistentEnabled(final boolean persistentEnabled) {
    this.persistentEnabled = persistentEnabled;
  }

  /** Sliding idle timeout applied when a user opts in to persistent sign-in. */
  public Duration getPersistentIdleTimeout() {
    Duration standardIdle = getIdleTimeout();
    Duration bounded =
        clamp(persistentIdleTimeout, MIN_PERSISTENT_IDLE, MAX_IDLE, Duration.ofDays(7));
    return bounded.compareTo(standardIdle) < 0 ? standardIdle : bounded;
  }

  /** Sets the sliding idle timeout for persistent sign-in sessions. */
  public void setPersistentIdleTimeout(final Duration persistentIdleTimeout) {
    this.persistentIdleTimeout = persistentIdleTimeout;
  }

  /** Absolute lifetime ceiling applied when a user opts in to persistent sign-in. */
  public Duration getPersistentAbsoluteTimeout() {
    Duration floor = getAbsoluteTimeout();
    Duration persistentIdle = getPersistentIdleTimeout();
    if (persistentIdle.compareTo(floor) > 0) {
      floor = persistentIdle;
    }
    Duration bounded =
        clamp(persistentAbsoluteTimeout, MIN_PERSISTENT_ABSOLUTE, MAX_ABSOLUTE, Duration.ofDays(30));
    return bounded.compareTo(floor) < 0 ? floor : bounded;
  }

  /** Sets the absolute lifetime ceiling for persistent sign-in sessions. */
  public void setPersistentAbsoluteTimeout(final Duration persistentAbsoluteTimeout) {
    this.persistentAbsoluteTimeout = persistentAbsoluteTimeout;
  }

  /** Whether session cookies always carry the Secure attribute. */
  public boolean isSecureCookie() {
    return secureCookie;
  }

  /** Configures whether session cookies always carry the Secure attribute. */
  public void setSecureCookie(final boolean secureCookie) {
    this.secureCookie = secureCookie;
  }

  /** Minimum interval between sliding Set-Cookie refreshes for persistent sessions. */
  public Duration getCookieRefreshInterval() {
    return clamp(cookieRefreshInterval, MIN_COOKIE_REFRESH, MAX_COOKIE_REFRESH, Duration.ofHours(1));
  }

  /** Sets the minimum interval between sliding Set-Cookie refreshes. */
  public void setCookieRefreshInterval(final Duration cookieRefreshInterval) {
    this.cookieRefreshInterval = cookieRefreshInterval;
  }

  /** Returns the effective idle timeout for the given persistence mode. */
  public Duration effectiveIdleTimeout(final boolean persistent) {
    return persistent && persistentEnabled ? getPersistentIdleTimeout() : getIdleTimeout();
  }

  /** Returns the effective absolute timeout for the given persistence mode. */
  public Duration effectiveAbsoluteTimeout(final boolean persistent) {
    return persistent && persistentEnabled ? getPersistentAbsoluteTimeout() : getAbsoluteTimeout();
  }

  /** Returns the effective idle timeout in seconds, clamped to int range. */
  public int effectiveIdleTimeoutSeconds(final boolean persistent) {
    return Math.toIntExact(effectiveIdleTimeout(persistent).getSeconds());
  }

  /** Returns whole days for displaying persistent sign-in duration on the login form. */
  public long persistentDisplayDays() {
    return Math.max(1L, getPersistentIdleTimeout().toDays());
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
