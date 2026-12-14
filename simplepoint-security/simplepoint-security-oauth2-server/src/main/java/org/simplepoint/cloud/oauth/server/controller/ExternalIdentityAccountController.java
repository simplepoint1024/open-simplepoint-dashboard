package org.simplepoint.cloud.oauth.server.controller;

import jakarta.servlet.http.HttpSession;
import java.util.Map;
import org.simplepoint.cloud.oauth.server.client.ExternalIdentityLinkFlow;
import org.simplepoint.plugin.oidc.api.error.ExternalIdentityBindingException;
import org.simplepoint.plugin.oidc.api.model.ResolvedExternalIdentityProvider;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityAccountService;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityProviderService;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.ExternalIdentityLinkTicketStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Personal security page for connecting and disconnecting external accounts. */
@Controller
@RequestMapping("/account/external-identities")
public class ExternalIdentityAccountController {

  private final ExternalIdentityAccountService accountManager;

  private final ExternalIdentityLinkFlow linkFlow;
  private final ExternalIdentityProviderService providers;
  private final ExternalIdentityLinkTicketStore linkTicketStore;

  /**
   * Creates the external identity account controller.
   *
   * @param accountManager external account query and unlink operations
   * @param linkFlow session-bound external account link flow
   * @param providers external identity provider resolver
   */
  public ExternalIdentityAccountController(
      final ExternalIdentityAccountService accountManager,
      final ExternalIdentityLinkFlow linkFlow,
      final ExternalIdentityProviderService providers) {
    this(accountManager, linkFlow, providers, (ExternalIdentityLinkTicketStore) null);
  }

  /** Creates the controller with optional single-use mobile handoff ticket support. */
  @Autowired
  public ExternalIdentityAccountController(
      final ExternalIdentityAccountService accountManager,
      final ExternalIdentityLinkFlow linkFlow,
      final ExternalIdentityProviderService providers,
      final ObjectProvider<ExternalIdentityLinkTicketStore> linkTicketStoreProvider) {
    this(
        accountManager,
        linkFlow,
        providers,
        linkTicketStoreProvider == null ? null : linkTicketStoreProvider.getIfAvailable());
  }

  private ExternalIdentityAccountController(
      final ExternalIdentityAccountService accountManager,
      final ExternalIdentityLinkFlow linkFlow,
      final ExternalIdentityProviderService providers,
      final ExternalIdentityLinkTicketStore linkTicketStore) {
    this.accountManager = accountManager;
    this.linkFlow = linkFlow;
    this.providers = providers;
    this.linkTicketStore = linkTicketStore;
  }

  /**
   * Displays the current user's external identity connections.
   *
   * @param authentication current authenticated principal
   * @param model view model populated with connection details
   * @param gateway whether the request is routed through the authorization gateway
   * @return external identity account view name
   */
  @GetMapping
  public String connections(
      final Authentication authentication,
      final Model model,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway) {
    String userId = currentUserId(authentication);
    String prefix = gateway ? "/authorization" : "";
    String suffix = gateway ? "?gateway=true" : "";
    model.addAttribute("connections", accountManager.connections(userId));
    model.addAttribute("actionPrefix", prefix + "/account/external-identities/");
    model.addAttribute("actionSuffix", suffix);
    model.addAttribute("closeUrl", gateway ? "/profile" : "/");
    return "external-identities";
  }

  /**
   * Starts an explicit link flow for an external identity provider.
   *
   * @param registrationId external identity provider registration identifier
   * @param authentication current authenticated principal
   * @param session current HTTP session
   * @param gateway whether the request is routed through the authorization gateway
   * @return redirect to the provider authorization endpoint or account settings
   */
  @PostMapping("/{registrationId}/link")
  public String link(
      @PathVariable("registrationId") final String registrationId,
      final Authentication authentication,
      final HttpSession session,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway) {
    String userId = currentUserId(authentication);
    if (accountManager.isLinked(userId, registrationId)) {
      return redirectToSettings(gateway, "alreadyLinked=" + registrationId);
    }
    ResolvedExternalIdentityProvider provider = providers.resolve(registrationId);
    linkFlow.begin(session, userId, provider, gateway);
    String prefix = gateway ? "/authorization" : "";
    return "redirect:" + prefix + "/oauth2/authorization/" + registrationId;
  }

  /**
   * Removes the current user's link to an external identity provider.
   *
   * @param registrationId external identity provider registration identifier
   * @param authentication current authenticated principal
   * @param gateway whether the request is routed through the authorization gateway
   * @return redirect to external identity account settings
   */
  @PostMapping("/{registrationId}/unlink")
  public String unlink(
      @PathVariable("registrationId") final String registrationId,
      final Authentication authentication,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway) {
    accountManager.unlink(currentUserId(authentication), registrationId);
    return redirectToSettings(gateway, "unlinked=" + registrationId);
  }

  /**
   * Consumes a single-use, short-lived handoff ticket issued by the Bearer account API and
   * immediately initiates the interactive external provider OAuth2 linking flow.
   *
   * @param ticket opaque single-use handoff ticket
   * @param session browser HTTP session for CSRF/state binding
   * @param gateway whether routed through the authorization gateway
   * @return redirect to the external provider authorization endpoint or login fallback
   */
  @GetMapping("/handoff")
  public String handoff(
      @RequestParam("ticket") final String ticket,
      final HttpSession session,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway) {
    String prefix = gateway ? "/authorization" : "";
    if (linkTicketStore == null) {
      return "redirect:" + prefix + "/login?error=invalid_link_ticket";
    }
    var payloadOpt = linkTicketStore.consume(ticket);
    if (payloadOpt.isEmpty()) {
      return "redirect:" + prefix + "/login?error=invalid_link_ticket";
    }
    var payload = payloadOpt.get();
    if (accountManager.isLinked(payload.userId(), payload.registrationId())) {
      return redirectToSettings(gateway, "alreadyLinked=" + payload.registrationId());
    }
    ResolvedExternalIdentityProvider provider = providers.resolve(payload.registrationId());
    linkFlow.begin(session, payload.userId(), provider, gateway);
    return "redirect:" + prefix + "/oauth2/authorization/" + provider.registrationId();
  }

  /** Returns a stable, translated domain key without submitted identity values. */
  @ExceptionHandler(ExternalIdentityBindingException.class)
  public ResponseEntity<Map<String, String>> bindingFailure(
      ExternalIdentityBindingException error) {
    int status =
        switch (error.getReason()) {
          case INVALID_INPUT -> 400;
          case NOT_LINKED -> 404;
          default -> 409;
        };
    return ResponseEntity.status(status)
        .body(
            Map.of(
                "code",
                "OIDC_BINDING_" + error.getReason().name(),
                "messageKey",
                error.getMessageKey()));
  }

  private String redirectToSettings(final boolean gateway, final String state) {
    String prefix = gateway ? "/authorization" : "";
    String query = gateway ? "?gateway=true&" + state : "?" + state;
    return "redirect:" + prefix + "/account/external-identities" + query;
  }

  private String currentUserId(final Authentication authentication) {
    if (authentication == null || !authentication.isAuthenticated()) {
      throw new IllegalStateException("当前用户尚未登录");
    }
    if (authentication.getPrincipal() instanceof User user && user.getId() != null) {
      return user.getId();
    }
    return authentication.getName();
  }
}
