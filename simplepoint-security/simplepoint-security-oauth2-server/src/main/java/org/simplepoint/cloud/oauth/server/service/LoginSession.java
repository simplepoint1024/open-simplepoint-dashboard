package org.simplepoint.cloud.oauth.server.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.time.Instant;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.security.entity.User;
import org.springframework.beans.BeanUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

/** Explicit persistence is required by Spring Security 6+ when a controller changes identity. */
public final class LoginSession {
  // Completed browser sessions include the post-authentication CSRF token before redirect.
  public static final String COMPLETED_AT = LoginSession.class.getName() + ".completedAt.v2";
  // Marks sessions where the user explicitly opted in to persistent sign-in.
  public static final String PERSISTENT = LoginSession.class.getName() + ".persistent.v1";
  // Retains the opt-in choice across an interactive MFA challenge before login completes.
  public static final String PENDING_PERSISTENT =
      LoginSession.class.getName() + ".pendingPersistent.v1";
  // Tracks the last sliding Set-Cookie refresh timestamp for persistent sessions.
  public static final String COOKIE_REFRESHED_AT =
      LoginSession.class.getName() + ".cookieRefreshedAt.v1";
  // Request attribute used by custom cookie serializers (e.g. Spring Session) to apply Max-Age.
  public static final String PERSISTENT_COOKIE_MAX_AGE_ATTR =
      LoginSession.class.getName() + ".persistentCookieMaxAge";
  // Form parameter submitted by the login page checkbox.
  public static final String REMEMBER_ME_PARAMETER = "rememberMe";
  // Spring Session request marker attribute indicating SessionRepositoryFilter owns the cookie.
  private static final String SPRING_SESSION_FILTERED_ATTR =
      "org.springframework.session.web.http.SessionRepositoryFilter.FILTERED";

  private LoginSession() {}

  /** Strategy for re-emitting the active session cookie with a sliding Max-Age. */
  @FunctionalInterface
  public interface CookieWriter {
    /** Writes the active session cookie using the exact serializer configured by the host. */
    void writeSessionCookie(
        HttpServletRequest request,
        HttpServletResponse response,
        HttpSession session,
        int maxAgeSeconds);
  }

  /** Persists the replacement security context using default non-persistent session policy. */
  public static void save(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final Authentication auth) {
    save(request, response, auth, false, BrowserSessionProperties.defaults(), null);
  }

  /** Persists the replacement security context and applies bounded idle/persistent session policy. */
  public static void save(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final Authentication auth,
      final boolean persistent,
      final BrowserSessionProperties properties,
      final CookieWriter cookieWriter) {
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(auth);
    SecurityContextHolder.setContext(context);
    new HttpSessionSecurityContextRepository().saveContext(context, request, response);
    if (auth != null && auth.isAuthenticated()) {
      BrowserSessionProperties policy =
          properties == null ? BrowserSessionProperties.defaults() : properties;
      boolean effectivePersistent = persistent && policy.isPersistentEnabled();
      Instant now = Instant.now();
      HttpSession session = request.getSession();
      session.setAttribute(COMPLETED_AT, now);
      session.setAttribute(PERSISTENT, effectivePersistent);
      session.removeAttribute(PENDING_PERSISTENT);
      int idleSeconds = policy.effectiveIdleTimeoutSeconds(effectivePersistent);
      session.setMaxInactiveInterval(idleSeconds);
      if (effectivePersistent) {
        session.setAttribute(COOKIE_REFRESHED_AT, now);
        request.setAttribute(PERSISTENT_COOKIE_MAX_AGE_ATTR, idleSeconds);
        emitPersistentCookie(request, response, session, idleSeconds, policy, cookieWriter);
      } else {
        session.removeAttribute(COOKIE_REFRESHED_AT);
        request.removeAttribute(PERSISTENT_COOKIE_MAX_AGE_ATTR);
      }
    } else if (request.getSession(false) != null) {
      HttpSession session = request.getSession(false);
      session.removeAttribute(COMPLETED_AT);
      session.removeAttribute(PERSISTENT);
      session.removeAttribute(COOKIE_REFRESHED_AT);
      request.removeAttribute(PERSISTENT_COOKIE_MAX_AGE_ATTR);
    }
  }

  /** Removes the identity and invalidates the current session. */
  public static void clear(final HttpServletRequest request, final HttpServletResponse response) {
    save(request, response, null);
    if (request.getSession(false) != null) {
      request.getSession(false).invalidate();
    }
  }

  /** Returns whether the session was created with persistent ("keep me signed in") opt-in. */
  public static boolean isPersistent(final HttpSession session) {
    return session != null && Boolean.TRUE.equals(session.getAttribute(PERSISTENT));
  }

  /** Returns the absolute expiry instant for a completed session, or null when uninitialized. */
  public static Instant absoluteExpiresAt(
      final HttpSession session, final BrowserSessionProperties properties) {
    if (session == null) {
      return null;
    }
    Object completed = session.getAttribute(COMPLETED_AT);
    if (!(completed instanceof Instant instant)) {
      return null;
    }
    BrowserSessionProperties policy =
        properties == null ? BrowserSessionProperties.defaults() : properties;
    return instant.plus(policy.effectiveAbsoluteTimeout(isPersistent(session)));
  }

  /** Returns true only when the session has a valid completion timestamp within absolute bounds. */
  public static boolean isWithinAbsoluteLifetime(
      final HttpSession session,
      final Instant now,
      final BrowserSessionProperties properties) {
    if (session == null || now == null) {
      return false;
    }
    Object completed = session.getAttribute(COMPLETED_AT);
    if (!(completed instanceof Instant instant) || instant.isAfter(now)) {
      return false;
    }
    BrowserSessionProperties policy =
        properties == null ? BrowserSessionProperties.defaults() : properties;
    return now.isBefore(instant.plus(policy.effectiveAbsoluteTimeout(isPersistent(session))));
  }

  /** Slides the browser cookie Max-Age forward periodically for active persistent sessions. */
  public static void maybeRefreshPersistentCookie(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final HttpSession session,
      final Instant now,
      final BrowserSessionProperties properties,
      final CookieWriter cookieWriter) {
    BrowserSessionProperties policy =
        properties == null ? BrowserSessionProperties.defaults() : properties;
    if (session == null || !policy.isPersistentEnabled() || !isPersistent(session)) {
      return;
    }
    Instant absoluteExpiry = absoluteExpiresAt(session, policy);
    if (absoluteExpiry == null || !now.isBefore(absoluteExpiry)) {
      return;
    }
    Object refreshed = session.getAttribute(COOKIE_REFRESHED_AT);
    if (refreshed instanceof Instant lastRefresh
        && now.isBefore(lastRefresh.plus(policy.getCookieRefreshInterval()))) {
      return;
    }
    long remainingAbsolute = Math.max(0L, Duration.between(now, absoluteExpiry).getSeconds());
    int maxAge =
        (int) Math.min(policy.effectiveIdleTimeoutSeconds(true), remainingAbsolute);
    if (maxAge <= 0) {
      return;
    }
    session.setAttribute(COOKIE_REFRESHED_AT, now);
    request.setAttribute(PERSISTENT_COOKIE_MAX_AGE_ATTR, maxAge);
    emitPersistentCookie(request, response, session, maxAge, policy, cookieWriter);
  }

  /** Evaluates whether the request opted in to persistent sign-in. */
  public static boolean isRememberMeRequested(final HttpServletRequest request) {
    if (request == null) {
      return false;
    }
    String raw = request.getParameter(REMEMBER_ME_PARAMETER);
    if (raw == null) {
      return false;
    }
    String value = raw.trim();
    return "true".equalsIgnoreCase(value)
        || "on".equalsIgnoreCase(value)
        || "1".equals(value)
        || "yes".equalsIgnoreCase(value);
  }

  /** Builds a session principal without password hashes or authentication seeds. */
  public static Authentication authenticated(final User user) {
    User principal = new User();
    BeanUtils.copyProperties(user, principal);
    principal.setPassword(null);
    principal.setTwoFactorSecret(null);
    return UsernamePasswordAuthenticationToken.authenticated(
        principal, null, user.getAuthorities());
  }

  private static void emitPersistentCookie(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final HttpSession session,
      final int maxAgeSeconds,
      final BrowserSessionProperties policy,
      final CookieWriter cookieWriter) {
    if (cookieWriter != null) {
      cookieWriter.writeSessionCookie(request, response, session, maxAgeSeconds);
      return;
    }
    // When Spring Session owns the cookie without a custom writer, avoid emitting a duplicate
    // raw-ID cookie that could mismatch Spring Session's cookie name or Base64 encoding.
    if (request.getAttribute(SPRING_SESSION_FILTERED_ATTR) != null) {
      return;
    }
    String cookieName = "JSESSIONID";
    if (request.getServletContext() != null
        && request.getServletContext().getSessionCookieConfig() != null
        && request.getServletContext().getSessionCookieConfig().getName() != null
        && !request.getServletContext().getSessionCookieConfig().getName().isBlank()) {
      cookieName = request.getServletContext().getSessionCookieConfig().getName();
    }
    String path =
        request.getContextPath() == null || request.getContextPath().isEmpty()
            ? "/"
            : request.getContextPath();
    ResponseCookie cookie =
        ResponseCookie.from(cookieName, session.getId())
            .httpOnly(true)
            .secure(policy.isSecureCookie() || request.isSecure())
            .sameSite("Lax")
            .path(path)
            .maxAge(Duration.ofSeconds(maxAgeSeconds))
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }
}
