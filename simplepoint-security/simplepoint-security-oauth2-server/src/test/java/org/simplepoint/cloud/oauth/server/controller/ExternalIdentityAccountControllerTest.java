package org.simplepoint.cloud.oauth.server.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.simplepoint.cloud.oauth.server.client.ExternalIdentityLinkFlow;
import org.simplepoint.plugin.oidc.api.error.ExternalIdentityBindingException;
import org.simplepoint.plugin.oidc.api.error.ExternalIdentityBindingException.Reason;
import org.simplepoint.plugin.oidc.api.model.ResolvedExternalIdentityProvider;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityAccountService;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityProviderService;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.ExternalIdentityLinkTicketStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ExternalIdentityAccountControllerTest {
  @ParameterizedTest
  @EnumSource(Reason.class)
  void bindingFailuresHaveStableCodesAndTranslationKeys(Reason reason) throws Exception {
    var accounts = mock(ExternalIdentityAccountService.class);
    doThrow(new ExternalIdentityBindingException(reason)).when(accounts).unlink("user", "example");
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new ExternalIdentityAccountController(
                    accounts,
                    mock(ExternalIdentityLinkFlow.class),
                    mock(ExternalIdentityProviderService.class)))
            .build();
    var user = new User();
    user.setId("user");
    var authentication = UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
    int expected =
        switch (reason) {
          case INVALID_INPUT -> 400;
          case NOT_LINKED -> 404;
          default -> 409;
        };
    mvc.perform(post("/account/external-identities/example/unlink").principal(authentication))
        .andExpect(status().is(expected))
        .andExpect(jsonPath("$.code").value("OIDC_BINDING_" + reason.name()))
        .andExpect(jsonPath("$.messageKey").value("external-idp.binding." + reason.name()))
        .andExpect(jsonPath("$.message").doesNotExist());
  }

  @SuppressWarnings("unchecked")
  @Test
  void handoffConsumesSingleUseTicketAndStartsExternalAuthorization() throws Exception {
    var accounts = mock(ExternalIdentityAccountService.class);
    var linkFlow = mock(ExternalIdentityLinkFlow.class);
    var providers = mock(ExternalIdentityProviderService.class);
    var ticketStore = mock(ExternalIdentityLinkTicketStore.class);
    ObjectProvider<ExternalIdentityLinkTicketStore> ticketProvider = mock(ObjectProvider.class);
    when(ticketProvider.getIfAvailable()).thenReturn(ticketStore);

    var resolved = mock(ResolvedExternalIdentityProvider.class);
    when(resolved.registrationId()).thenReturn("github");
    when(providers.resolve("github")).thenReturn(resolved);
    when(accounts.isLinked("u-1", "github")).thenReturn(false);
    when(ticketStore.consume("valid-ticket"))
        .thenReturn(
            Optional.of(
                new ExternalIdentityLinkTicketStore.LinkTicketPayload(
                    "u-1", "github", Instant.now().plusSeconds(60))));
    when(ticketStore.consume("expired-ticket")).thenReturn(Optional.empty());

    var mvc =
        MockMvcBuilders.standaloneSetup(
                new ExternalIdentityAccountController(accounts, linkFlow, providers, ticketProvider))
            .build();

    mvc.perform(get("/account/external-identities/handoff").param("ticket", "valid-ticket"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/oauth2/authorization/github"));
    verify(linkFlow).begin(any(), eq("u-1"), eq(resolved), eq(false));

    mvc.perform(get("/account/external-identities/handoff").param("ticket", "expired-ticket"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login?error=invalid_link_ticket"));
  }
}
