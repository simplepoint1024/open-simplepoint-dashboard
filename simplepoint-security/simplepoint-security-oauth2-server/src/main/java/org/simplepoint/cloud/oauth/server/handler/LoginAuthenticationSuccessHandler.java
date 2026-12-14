package org.simplepoint.cloud.oauth.server.handler;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.cloud.oauth.server.client.ExternalIdentityLinkFlow;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.cloud.oauth.server.event.LoginAuditEventPublisher;
import org.simplepoint.cloud.oauth.server.provider.PendingMfaAuthentication;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.simplepoint.plugin.rbac.authentication.LoginProtection;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.BrowserSessionRegistry;
import org.simplepoint.security.token.DeviceMetadataParser;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;

/** Handler for successful login authentication events. 登录认证成功处理器 */
@Slf4j
@Component
public final class LoginAuthenticationSuccessHandler implements AuthenticationSuccessHandler {
  private final AuthenticationSuccessHandler delegate =
      new SavedRequestAwareAuthenticationSuccessHandler();
  private final LoginAuditEventPublisher loginAuditEventPublisher;
  private final UserManagementService usersService;
  private final ExternalIdentityLinkFlow externalIdentityLinkFlow;
  private final LoginProtection protection;
  private final BrowserSessionProperties sessionProperties;
  private final LoginSession.CookieWriter cookieWriter;
  private final BrowserSessionRegistry browserSessionRegistry;

  /** Login Authentication Success Handler using default session lifetime policy. */
  public LoginAuthenticationSuccessHandler(
      final LoginAuditEventPublisher loginAuditEventPublisher,
      final UserManagementService usersService,
      final ExternalIdentityLinkFlow externalIdentityLinkFlow,
      final LoginProtection protection) {
    this(
        loginAuditEventPublisher,
        usersService,
        externalIdentityLinkFlow,
        protection,
        BrowserSessionProperties.defaults(),
        null,
        null);
  }

  /** Login Authentication Success Handler with configured session lifetime and cookie strategy. */
  public LoginAuthenticationSuccessHandler(
      final LoginAuditEventPublisher loginAuditEventPublisher,
      final UserManagementService usersService,
      final ExternalIdentityLinkFlow externalIdentityLinkFlow,
      final LoginProtection protection,
      final ObjectProvider<BrowserSessionProperties> sessionPropertiesProvider,
      final ObjectProvider<LoginSession.CookieWriter> cookieWriterProvider) {
    this(
        loginAuditEventPublisher,
        usersService,
        externalIdentityLinkFlow,
        protection,
        sessionPropertiesProvider,
        cookieWriterProvider,
        null);
  }

  /** Login Authentication Success Handler with session lifetime, cookie writer, and session index. */
  @Autowired
  public LoginAuthenticationSuccessHandler(
      final LoginAuditEventPublisher loginAuditEventPublisher,
      final UserManagementService usersService,
      final ExternalIdentityLinkFlow externalIdentityLinkFlow,
      final LoginProtection protection,
      final ObjectProvider<BrowserSessionProperties> sessionPropertiesProvider,
      final ObjectProvider<LoginSession.CookieWriter> cookieWriterProvider,
      final ObjectProvider<BrowserSessionRegistry> browserSessionRegistryProvider) {
    this(
        loginAuditEventPublisher,
        usersService,
        externalIdentityLinkFlow,
        protection,
        sessionPropertiesProvider == null
            ? BrowserSessionProperties.defaults()
            : sessionPropertiesProvider.getIfAvailable(BrowserSessionProperties::defaults),
        cookieWriterProvider == null ? null : cookieWriterProvider.getIfAvailable(),
        browserSessionRegistryProvider == null
            ? null
            : browserSessionRegistryProvider.getIfAvailable());
  }

  private LoginAuthenticationSuccessHandler(
      final LoginAuditEventPublisher loginAuditEventPublisher,
      final UserManagementService usersService,
      final ExternalIdentityLinkFlow externalIdentityLinkFlow,
      final LoginProtection protection,
      final BrowserSessionProperties sessionProperties,
      final LoginSession.CookieWriter cookieWriter,
      final BrowserSessionRegistry browserSessionRegistry) {
    this.loginAuditEventPublisher = loginAuditEventPublisher;
    this.usersService = usersService;
    this.externalIdentityLinkFlow = externalIdentityLinkFlow;
    this.protection = protection;
    this.sessionProperties =
        sessionProperties == null ? BrowserSessionProperties.defaults() : sessionProperties;
    this.cookieWriter = cookieWriter;
    this.browserSessionRegistry = browserSessionRegistry;
  }

  @Override
  public void onAuthenticationSuccess(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws IOException, ServletException {
    // The framework already persisted the password result. Remove it before any
    // callback/audit can fail, and persist only a restricted challenge or final identity.
    boolean rememberMe =
        sessionProperties.isPersistentEnabled() && LoginSession.isRememberMeRequested(request);
    LoginSession.save(request, response, null);
    User currentUser = resolveLocalUser(authentication);
    if (currentUser != null && Boolean.TRUE.equals(currentUser.getTwoFactorEnabled())) {
      LoginSession.save(
          request,
          response,
          new PendingMfaAuthentication(
              currentUser.getId(),
              currentUser.getAuthorizationVersion(),
              java.time.Instant.now().plusSeconds(300)));
      if (rememberMe) {
        request.getSession().setAttribute(LoginSession.PENDING_PERSISTENT, Boolean.TRUE);
      } else if (request.getSession(false) != null) {
        request.getSession(false).removeAttribute(LoginSession.PENDING_PERSISTENT);
      }
      resetInputBudget(request);
      response.sendRedirect(request.getContextPath() + "/two-factor/verify");
      return;
    }
    if (rememberMe) {
      request.getSession().setAttribute(LoginSession.PENDING_PERSISTENT, Boolean.TRUE);
    }
    complete(
        request,
        response,
        currentUser == null ? authentication : LoginSession.authenticated(currentUser));
  }

  /** Called only after all configured factors have been verified. */
  public void complete(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws IOException, ServletException {
    User currentUser = resolveLocalUser(authentication);
    try {
      if (currentUser != null) {
        externalIdentityLinkFlow.completeAfterLocalLogin(request.getSession(), currentUser);
      }
    } catch (OAuth2AuthenticationException ex) {
      ExternalIdentityLinkFlow.PendingLink pending =
          externalIdentityLinkFlow.pending(request.getSession());
      boolean gateway = pending != null && pending.gateway();
      String prefix = gateway ? "/authorization" : request.getContextPath();
      String query = gateway ? "?gateway=true&error=link_conflict" : "?error=link_conflict";
      response.sendRedirect(prefix + "/external-account/link" + query);
      return;
    }
    ExternalIdentityLinkFlow.RecentlyLinked recentlyLinked =
        externalIdentityLinkFlow.consumeRecentlyLinked(request.getSession());
    if (recentlyLinked != null && recentlyLinked.returnToSettings()) {
      persistSuccess(request, response, authentication);
      String prefix = recentlyLinked.gateway() ? "/authorization" : "";
      String query =
          recentlyLinked.gateway()
              ? "?gateway=true&linked=" + recentlyLinked.registrationId()
              : "?linked=" + recentlyLinked.registrationId();
      response.sendRedirect(prefix + "/account/external-identities" + query);
      return;
    }
    this.onAuthenticationSuccessDelegate(request, response, authentication);
  }

  private void resetInputBudget(HttpServletRequest request) {
    String username = request.getParameter("username");
    if (username != null) {
      protection.passwordInputSucceeded(username);
    }
  }

  private void persistSuccess(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
    try {
      loginAuditEventPublisher.publishSuccess(request, authentication);
      resetInputBudget(request);
      boolean persistent = resolvePersistentOptIn(request);
      if (persistent) {
        request.setAttribute(
            LoginSession.PERSISTENT_COOKIE_MAX_AGE_ATTR,
            sessionProperties.effectiveIdleTimeoutSeconds(true));
      } else {
        request.removeAttribute(LoginSession.PERSISTENT_COOKIE_MAX_AGE_ATTR);
      }
      if (request.getSession(false) != null) {
        request.changeSessionId();
      }
      // Authentication clears the pre-login token. Resolve the active filter's deferred token
      // before redirecting: concurrent first /csrf requests must not create competing tokens.
      // Using the request attribute preserves the configured repository and BREACH masking.
      Object csrf = request.getAttribute(CsrfToken.class.getName());
      if (!(csrf instanceof CsrfToken token)
          || !org.springframework.util.StringUtils.hasText(token.getToken())) {
        throw new IllegalStateException("Browser session protection was not initialized");
      }
      LoginSession.save(
          request, response, authentication, persistent, sessionProperties, cookieWriter);
      recordActiveBrowserSession(request, authentication, persistent);
    } catch (RuntimeException ex) {
      LoginSession.clear(request, response);
      throw ex;
    }
  }

  private void recordActiveBrowserSession(
      final HttpServletRequest request,
      final Authentication authentication,
      final boolean persistent) {
    if (browserSessionRegistry == null || request == null || authentication == null) {
      return;
    }
    var session = request.getSession(false);
    if (session == null) {
      return;
    }
    String userId =
        authentication.getPrincipal() instanceof User user && user.getId() != null
            ? user.getId()
            : authentication.getName();
    String ip =
        DeviceMetadataParser.resolveClientIp(
            request.getHeader("X-Forwarded-For"),
            request.getHeader("X-Real-IP"),
            request.getRemoteAddr());
    java.time.Instant expiresAt = LoginSession.absoluteExpiresAt(session, sessionProperties);
    browserSessionRegistry.recordSession(
        session.getId(),
        userId,
        request.getHeader("User-Agent"),
        ip,
        java.time.Instant.now(),
        expiresAt,
        persistent);
  }

  private boolean resolvePersistentOptIn(final HttpServletRequest request) {
    if (!sessionProperties.isPersistentEnabled()) {
      return false;
    }
    if (LoginSession.isRememberMeRequested(request)) {
      return true;
    }
    var session = request.getSession(false);
    return session != null
        && Boolean.TRUE.equals(session.getAttribute(LoginSession.PENDING_PERSISTENT));
  }

  private User resolveLocalUser(final Authentication authentication) {
    if (authentication == null) {
      return null;
    }
    if (authentication.getPrincipal() instanceof User user) {
      return user;
    }
    return usersService.findByIdForAuthorization(authentication.getName()).orElse(null);
  }

  /**
   * Delegates the authentication success handling to the underlying handler.
   *
   * <p>将认证成功处理委托给底层处理器
   *
   * @param request the HTTP servlet request HTTP servlet 请求
   * @param response the HTTP servlet response HTTP servlet 响应
   * @param authentication the authentication object 认证对象
   * @throws ServletException if a servlet error occurs 如果发生 servlet 错误
   * @throws IOException if an I/O error occurs 如果发生 I/O 错误
   */
  public void onAuthenticationSuccessDelegate(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws ServletException, IOException {
    persistSuccess(request, response, authentication);
    this.delegate.onAuthenticationSuccess(request, response, authentication);
  }
}
