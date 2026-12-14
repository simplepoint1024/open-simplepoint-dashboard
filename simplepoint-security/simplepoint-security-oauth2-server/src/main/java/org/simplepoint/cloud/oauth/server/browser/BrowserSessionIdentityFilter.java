package org.simplepoint.cloud.oauth.server.browser;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.cloud.oauth.server.provider.PendingMfaAuthentication;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.BrowserSessionRegistry;
import org.simplepoint.security.token.CurrentDeviceMetadataContext;
import org.simplepoint.security.token.DeviceMetadataParser;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Revalidates the completed local identity before a browser request reaches any business module.
 */
public final class BrowserSessionIdentityFilter extends OncePerRequestFilter {
  private final UserManagementService users;
  private final Clock clock;
  private final AuthenticationEntryPoint rejected;
  private final BrowserSessionProperties sessionProperties;
  private final LoginSession.CookieWriter cookieWriter;
  private final BrowserSessionRegistry browserSessionRegistry;

  /** Uses identity-owned management; never reads identity persistence from this HTTP adapter. */
  public BrowserSessionIdentityFilter(final UserManagementService users, final Clock clock) {
    this(users, clock, defaultEntryPoint(), BrowserSessionProperties.defaults(), null, null);
  }

  /** Allows the document boundary to redirect to login while APIs retain their JSON 401. */
  public BrowserSessionIdentityFilter(
      final UserManagementService users,
      final Clock clock,
      final AuthenticationEntryPoint rejected) {
    this(users, clock, rejected, BrowserSessionProperties.defaults(), null, null);
  }

  /** Configures bounded session lifetimes and optional sliding persistent-cookie refresh. */
  public BrowserSessionIdentityFilter(
      final UserManagementService users,
      final Clock clock,
      final AuthenticationEntryPoint rejected,
      final BrowserSessionProperties sessionProperties,
      final LoginSession.CookieWriter cookieWriter) {
    this(users, clock, rejected, sessionProperties, cookieWriter, null);
  }

  /** Configures session lifetimes, cookie writer, and immediate revocation registry checks. */
  public BrowserSessionIdentityFilter(
      final UserManagementService users,
      final Clock clock,
      final AuthenticationEntryPoint rejected,
      final BrowserSessionProperties sessionProperties,
      final LoginSession.CookieWriter cookieWriter,
      final BrowserSessionRegistry browserSessionRegistry) {
    this.users = users;
    this.clock = clock;
    this.rejected = Objects.requireNonNull(rejected);
    this.sessionProperties =
        sessionProperties == null ? BrowserSessionProperties.defaults() : sessionProperties;
    this.cookieWriter = cookieWriter;
    this.browserSessionRegistry = browserSessionRegistry;
  }

  private static AuthenticationEntryPoint defaultEntryPoint() {
    return (request, response, failure) -> {
      response.setStatus(401);
      response.setContentType("application/json");
      response
          .getWriter()
          .write(
              "{\"code\":\"SECURITY_AUTHENTICATION_REQUIRED\","
                  + "\"messageKey\":\"common.error.authenticationRequired\"}");
    };
  }

  @Override
  protected boolean shouldNotFilter(final HttpServletRequest request) {
    var dispatcherType = request.getDispatcherType();
    if (dispatcherType == jakarta.servlet.DispatcherType.ERROR
        || dispatcherType == jakarta.servlet.DispatcherType.ASYNC) {
      return true;
    }
    return BrowserSessionController.AUTHORIZE.equals(
        request.getRequestURI().substring(request.getContextPath().length()));
  }

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final FilterChain chain)
      throws ServletException, IOException {
    var previous = SecurityContextHolder.getContext();
    var auth = previous.getAuthentication();
    var session = request.getSession(false);
    Object completed = session == null ? null : session.getAttribute(LoginSession.COMPLETED_AT);
    User original =
        auth instanceof UsernamePasswordAuthenticationToken
                && auth.isAuthenticated()
                && auth.getPrincipal() instanceof User user
            ? user
            : null;
    Instant now = clock.instant();
    if (original == null
        || !LoginSession.isWithinAbsoluteLifetime(session, now, sessionProperties)
        || (session != null
            && browserSessionRegistry != null
            && browserSessionRegistry.isSessionRevoked(session.getId()))) {
      // Anonymous pre-login requests and active MFA challenges share the same origin cookie jar;
      // invalidating their session here destroys the CSRF token or pending challenge mid-login.
      reject(request, response, shouldClearSession(auth, completed));
      return;
    }
    var current = users.findByIdForAuthorization(original.getId()).orElse(null);
    if (current == null
        || current.getDeletedAt() != null
        || !current.isEnabled()
        || !current.isAccountNonLocked()
        || !current.isAccountNonExpired()
        || !current.isCredentialsNonExpired()
        || !Objects.equals(original.getAuthorizationVersion(), current.getAuthorizationVersion())) {
      reject(request, response, true);
      return;
    }
    LoginSession.maybeRefreshPersistentCookie(
        request, response, session, now, sessionProperties, cookieWriter);
    if (session != null && browserSessionRegistry != null) {
      String ip =
          DeviceMetadataParser.resolveClientIp(
              request.getHeader("X-Forwarded-For"),
              request.getHeader("X-Real-IP"),
              request.getRemoteAddr());
      Instant createdAt = Instant.ofEpochMilli(session.getCreationTime());
      Instant expiresAt = LoginSession.absoluteExpiresAt(session, sessionProperties);
      browserSessionRegistry.touchOrRegister(
          session.getId(),
          current.getId(),
          request.getHeader("User-Agent"),
          ip,
          createdAt,
          expiresAt,
          LoginSession.isPersistent(session),
          now);
    }
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(LoginSession.authenticated(current));
    SecurityContextHolder.setContext(context);
    String previousBrowserSessionId = CurrentDeviceMetadataContext.getBrowserSessionId();
    if (session != null) {
      CurrentDeviceMetadataContext.setBrowserSessionId(session.getId());
    }
    try {
      chain.doFilter(request, response);
    } finally {
      CurrentDeviceMetadataContext.setBrowserSessionId(previousBrowserSessionId);
      SecurityContextHolder.setContext(previous);
    }
  }

  /** Only the preceding revalidation filter may establish this completed session principal. */
  public static String subject(final Authentication authentication) {
    if (authentication instanceof UsernamePasswordAuthenticationToken
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof User user) {
      return user.getId();
    }
    throw new org.springframework.security.authentication.BadCredentialsException(
        "Completed login required");
  }

  private static boolean shouldClearSession(final Authentication auth, final Object completed) {
    if (completed != null) {
      return true;
    }
    if (auth == null || auth instanceof AnonymousAuthenticationToken) {
      return false;
    }
    if (auth instanceof PendingMfaAuthentication pending) {
      return pending.expired();
    }
    return true;
  }

  private void reject(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final boolean clearSession)
      throws IOException, ServletException {
    if (clearSession) {
      LoginSession.clear(request, response);
    }
    rejected.commence(
        request,
        response,
        new org.springframework.security.authentication.InsufficientAuthenticationException(
            "Completed login required"));
  }
}
