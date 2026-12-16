package org.simplepoint.cloud.oauth.server.browser;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.simplepoint.platform.composition.ModulePlan;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.security.entity.User;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Browser projections coexist with the issuer's bearer-only OIDC UserInfo filter. */
@RestController
@ConditionalOnProperty(name = "simplepoint.security.browser.enabled", havingValue = "true")
public final class BrowserSessionController {
  public static final String USERINFO = "/userinfo";
  public static final String CSRF = "/csrf";
  public static final String LINKS = "/account/security-links";
  public static final String AUTHORIZE = "/simplepoint/authorize";

  private final BrowserSessionProperties sessionProperties;
  private final ObjectProvider<SystemSettingContract> systemSettingContractProvider;

  /** Requires a modular host; enabling this feature in a legacy host is a configuration error. */
  public BrowserSessionController(final ModulePlan modules) {
    this(modules, BrowserSessionProperties.defaults(), null);
  }

  /** Creates the browser session controller with configured session lifetime metadata. */
  public BrowserSessionController(
      final ModulePlan modules,
      final ObjectProvider<BrowserSessionProperties> sessionPropertiesProvider) {
    this(modules, sessionPropertiesProvider, null);
  }

  /** Creates the browser session controller with session lifetime metadata and auth policy access. */
  @Autowired
  public BrowserSessionController(
      final ModulePlan modules,
      final ObjectProvider<BrowserSessionProperties> sessionPropertiesProvider,
      final ObjectProvider<SystemSettingContract> systemSettingContractProvider) {
    this(
        modules,
        sessionPropertiesProvider == null
            ? BrowserSessionProperties.defaults()
            : sessionPropertiesProvider.getIfAvailable(BrowserSessionProperties::defaults),
        systemSettingContractProvider);
  }

  private BrowserSessionController(
      final ModulePlan modules,
      final BrowserSessionProperties sessionProperties,
      final ObjectProvider<SystemSettingContract> systemSettingContractProvider) {
    java.util.Objects.requireNonNull(modules);
    this.sessionProperties =
        sessionProperties == null ? BrowserSessionProperties.defaults() : sessionProperties;
    this.systemSettingContractProvider = systemSettingContractProvider;
  }

  /** Returns only the browser profile contract, never an entity or credentials. */
  @GetMapping(USERINFO)
  public ResponseEntity<Map<String, Object>> userinfo(
      @AuthenticationPrincipal final User user, final HttpServletRequest request) {
    var claims = new LinkedHashMap<String, Object>();
    claims.put("sub", user.getId());
    claims.put("name", org.simplepoint.security.identity.UserDisplayName.fullName(user));
    claims.put("nickname", user.getNickname());
    claims.put("given_name", user.getGivenName());
    claims.put("family_name", user.getFamilyName());
    claims.put("preferred_username", user.getUsername());
    claims.put("picture", user.getPicture());
    claims.put("email", user.getEmail());
    claims.put("email_verified", user.getEmailVerified());
    claims.put("phone_number", user.getPhoneNumber());
    claims.put("phone_number_verified", user.getPhoneNumberVerified());
    boolean twoFactorEnabled = Boolean.TRUE.equals(user.getTwoFactorEnabled());
    boolean twoFactorEnforced = isTwoFactorEnforced();
    claims.put("twoFactorEnabled", twoFactorEnabled);
    claims.put("twoFactorEnforced", twoFactorEnforced);
    claims.put("twoFactorSetupRequired", twoFactorEnforced && !twoFactorEnabled);
    var session = request == null ? null : request.getSession(false);
    if (session != null) {
      boolean persistent = LoginSession.isPersistent(session);
      int idleSeconds = session.getMaxInactiveInterval();
      if (idleSeconds <= 0) {
        idleSeconds = sessionProperties.effectiveIdleTimeoutSeconds(persistent);
      }
      claims.put("sessionPersistent", persistent);
      claims.put("sessionIdleTimeoutSeconds", idleSeconds);
      Instant absoluteExpiry = LoginSession.absoluteExpiresAt(session, sessionProperties);
      if (absoluteExpiry != null) {
        claims.put("sessionAbsoluteExpiresAt", absoluteExpiry.toString());
      }
    }
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(claims);
  }

  /** Same masked token contract as the WebFlux browser host. */
  @GetMapping(CSRF)
  public ResponseEntity<Map<String, String>> csrf(CsrfToken token) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            Map.of(
                "token",
                token.getToken(),
                "headerName",
                token.getHeaderName(),
                "parameterName",
                token.getParameterName()));
  }

  /** Account pages share the same origin and login session in a modular servlet host. */
  @GetMapping(LINKS)
  public ResponseEntity<Map<String, String>> links(HttpServletRequest request) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            Map.of(
                "twoFactor", request.getContextPath() + "/account/2fa",
                "externalIdentities", request.getContextPath() + "/account/external-identities"));
  }

  /** Preserves the host's public sign-in entry without a loopback OAuth client. */
  @GetMapping(AUTHORIZE)
  public ResponseEntity<Void> authorize(HttpServletRequest request) {
    return ResponseEntity.status(302)
        .location(java.net.URI.create(request.getContextPath() + "/login"))
        .cacheControl(CacheControl.noStore())
        .build();
  }

  private boolean isTwoFactorEnforced() {
    SystemSettingContract contract =
        systemSettingContractProvider == null ? null : systemSettingContractProvider.getIfAvailable();
    if (contract == null) {
      return false;
    }
    try {
      AuthSecurityPolicyView policy = contract.getAuthSecurityPolicy();
      return policy != null && policy.enforceTwoFactor();
    } catch (RuntimeException ex) {
      return false;
    }
  }
}
