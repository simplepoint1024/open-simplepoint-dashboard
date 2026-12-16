package org.simplepoint.cloud.oauth.server.controller;

import org.simplepoint.cloud.oauth.server.configuration.BrowserSessionProperties;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityProviderService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Controller handling login page requests.
 * 处理登录页面请求的控制器
 */
@Controller
public class LoginController {

  private final ExternalIdentityProviderService providerService;
  private final BrowserSessionProperties sessionProperties;
  private final ObjectProvider<MailDispatchContract> mailDispatchContractProvider;

  /**
   * Creates the login controller with default session properties.
   *
   * @param providerService external identity-provider service
   */
  public LoginController(final ExternalIdentityProviderService providerService) {
    this(providerService, BrowserSessionProperties.defaults(), null);
  }

  /**
   * Creates the login controller with configured browser session policy.
   *
   * @param providerService external identity-provider service
   * @param sessionPropertiesProvider optional session policy provider
   */
  public LoginController(
      final ExternalIdentityProviderService providerService,
      final ObjectProvider<BrowserSessionProperties> sessionPropertiesProvider) {
    this(providerService, sessionPropertiesProvider, null);
  }

  /**
   * Creates the login controller with configured browser session policy and mail readiness probe.
   *
   * @param providerService external identity-provider service
   * @param sessionPropertiesProvider optional session policy provider
   * @param mailDispatchContractProvider optional outbound mail contract provider
   */
  @Autowired
  public LoginController(
      final ExternalIdentityProviderService providerService,
      final ObjectProvider<BrowserSessionProperties> sessionPropertiesProvider,
      final ObjectProvider<MailDispatchContract> mailDispatchContractProvider) {
    this(
        providerService,
        sessionPropertiesProvider == null
            ? BrowserSessionProperties.defaults()
            : sessionPropertiesProvider.getIfAvailable(BrowserSessionProperties::defaults),
        mailDispatchContractProvider);
  }

  private LoginController(
      final ExternalIdentityProviderService providerService,
      final BrowserSessionProperties sessionProperties,
      final ObjectProvider<MailDispatchContract> mailDispatchContractProvider) {
    this.providerService = providerService;
    this.sessionProperties =
        sessionProperties == null ? BrowserSessionProperties.defaults() : sessionProperties;
    this.mailDispatchContractProvider = mailDispatchContractProvider;
  }

  /**
   * Serves the login page.
   *
   * @param model template model
   * @param gateway whether the login page is served behind the API gateway prefix
   * @param tab optional initial login tab ({@code password}, {@code email}, or {@code qr})
   * @return the name of the login view
   */
  @GetMapping("/login")
  public String login(
      final Model model,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway,
      @RequestParam(name = "tab", required = false) final String tab
  ) {
    String prefix = gateway ? "/authorization" : "";
    model.addAttribute("identityProviders", providerService.enabledProviders());
    model.addAttribute("loginAction", prefix + "/login");
    model.addAttribute("emailLoginAction", prefix + "/login/email" + (gateway ? "?gateway=true" : ""));
    model.addAttribute("emailCodeAction", prefix + "/login/email/code");
    model.addAttribute("qrBasePath", prefix + "/login/qr");
    model.addAttribute("gatewayMode", gateway);
    model.addAttribute("initialTab", normalizeTab(tab));
    model.addAttribute("mailConfigured", isMailConfigured());
    model.addAttribute("providerAuthorizationPrefix", prefix + "/oauth2/authorization/");
    model.addAttribute("registerUrl", prefix + "/register" + (gateway ? "?gateway=true" : ""));
    model.addAttribute("persistentEnabled", sessionProperties.isPersistentEnabled());
    model.addAttribute("persistentDays", sessionProperties.persistentDisplayDays());
    return "login";
  }

  private static String normalizeTab(final String tab) {
    if ("email".equalsIgnoreCase(tab)) {
      return "email";
    }
    if ("qr".equalsIgnoreCase(tab)) {
      return "qr";
    }
    return "password";
  }

  private boolean isMailConfigured() {
    MailDispatchContract contract =
        mailDispatchContractProvider == null ? null : mailDispatchContractProvider.getIfAvailable();
    if (contract == null) {
      return false;
    }
    try {
      return contract.isMailConfigured();
    } catch (RuntimeException ex) {
      return false;
    }
  }

  /**
   * Serves the user-code entry page defined by RFC 8628.
   *
   * @param userCode optional user code from verification_uri_complete
   * @param error optional verification error
   * @param model template model
   * @return device activation view
   */
  @GetMapping("/activate")
  public String activate(
      @RequestParam(name = "user_code", required = false) final String userCode,
      @RequestParam(name = "error", required = false) final String error,
      final Model model
  ) {
    model.addAttribute("userCode", userCode);
    model.addAttribute("deviceError", error != null);
    return "device-activate";
  }

  /**
   * Serves the terminal device authorization success page.
   */
  @GetMapping("/device-activated")
  public String deviceActivated() {
    return "device-activated";
  }

  /**
   * Ignore Chrome DevTools / other browser probes under .well-known/appspecific.
   * Return 204 so browser认为探测成功，不再干扰业务路由 / 日志。
   */
  @RequestMapping("/.well-known/appspecific/**")
  public ResponseEntity<Void> ignoreChromeProbe() {
    return ResponseEntity.noContent().build(); // 204 No Content
  }
}
