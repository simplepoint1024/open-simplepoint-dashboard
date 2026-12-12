package org.simplepoint.cloud.oauth.server.configuration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import org.simplepoint.cloud.oauth.server.provider.PendingMfaAuthentication;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Runs before authorization-server protocol filters as well as ordinary application filters. */
public final class PendingMfaFilter extends OncePerRequestFilter {
  private final BrowserSessionProperties sessionProperties;

  /** Creates the filter with the default bounded session policy. */
  public PendingMfaFilter() {
    this(BrowserSessionProperties.defaults());
  }

  /** Creates the filter using the configured bounded session policy. */
  public PendingMfaFilter(final BrowserSessionProperties sessionProperties) {
    this.sessionProperties =
        sessionProperties == null ? BrowserSessionProperties.defaults() : sessionProperties;
  }

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final FilterChain chain)
      throws ServletException, IOException {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null
        && auth.isAuthenticated()
        && (auth
                instanceof
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken
            || auth
                instanceof
                org.springframework.security.oauth2.client.authentication
                    .OAuth2AuthenticationToken)) {
      var session = request.getSession(false);
      // Old sessions predate the MFA boundary; active use cannot extend login beyond absolute cap.
      if (!LoginSession.isWithinAbsoluteLifetime(session, Instant.now(), sessionProperties)) {
        LoginSession.clear(request, response);
        response.sendRedirect(request.getContextPath() + "/login");
        return;
      }
    }
    if (!(auth instanceof PendingMfaAuthentication pending)) {
      chain.doFilter(request, response);
      return;
    }
    if (pending.expired()) {
      LoginSession.clear(request, response);
      response.sendRedirect(request.getContextPath() + "/login?error=invalid_credentials");
      return;
    }
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (("/two-factor/verify".equals(path)
            && ("GET".equals(request.getMethod()) || "POST".equals(request.getMethod())))
        || ("/logout".equals(path) && "POST".equals(request.getMethod()))
        || ("/two-factor.css".equals(path) && "GET".equals(request.getMethod()))) {
      chain.doFilter(request, response);
    } else if ("GET".equals(request.getMethod())) {
      response.sendRedirect(request.getContextPath() + "/two-factor/verify");
    } else {
      response.sendError(403);
    }
  }
}
