/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.rest.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.oidc.api.entity.ExternalIdentityProvider;
import org.simplepoint.plugin.oidc.api.error.ExternalIdentityBindingException;
import org.simplepoint.plugin.oidc.api.model.ExternalIdentityBinding;
import org.simplepoint.plugin.oidc.api.model.ExternalIdentityConnectionView;
import org.simplepoint.plugin.oidc.api.model.ExternalIdentityProviderConnectionTestResult;
import org.simplepoint.plugin.oidc.api.model.ExternalIdentityProviderPreset;
import org.simplepoint.plugin.oidc.api.model.ExternalIdentityProviderView;
import org.simplepoint.plugin.oidc.api.model.OnlineDeviceSessionView;
import org.simplepoint.plugin.oidc.api.model.ResolvedExternalIdentityProvider;
import org.simplepoint.plugin.oidc.api.service.AccountSessionService;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityAccountService;
import org.simplepoint.plugin.oidc.api.service.ExternalIdentityProviderService;
import org.simplepoint.security.token.ExternalIdentityLinkTicketStore;
import org.simplepoint.security.token.QrLoginTicketStore;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.TestingAuthenticationToken;

class AccountSecurityControllerTest {

  @Test
  void servesSessionsExternalIdentitiesAndLinkTicketsForAuthenticatedUser() {
    List<String> revokedIds = new ArrayList<>();
    List<String> unlinked = new ArrayList<>();

    AccountSessionService sessionService =
        new AccountSessionService() {
          @Override
          public List<OnlineDeviceSessionView> listActiveSessions(
              String userId,
              String currentAccessTokenValue,
              String currentJwtId,
              String currentBrowserSessionId) {
            return List.of(
                new OnlineDeviceSessionView(
                    "browser:s1",
                    "BROWSER",
                    "WEB",
                    "browser",
                    "Chrome · Linux",
                    "Linux",
                    null,
                    "127.0.0.1",
                    Instant.now(),
                    Instant.now(),
                    Instant.now().plusSeconds(3600),
                    true));
          }

          @Override
          public void revokeSession(String userId, String sessionKey) {
            if ("oauth:missing".equals(sessionKey)) {
              throw new NoSuchElementException("missing");
            }
            revokedIds.add(userId + "|" + sessionKey);
          }

          @Override
          public int revokeOtherSessions(
              String userId,
              String currentAccessTokenValue,
              String currentJwtId,
              String currentBrowserSessionId) {
            return 2;
          }
        };

    ExternalIdentityAccountService externalAccountService =
        new ExternalIdentityAccountService() {
          @Override
          public Optional<ExternalIdentityBinding> find(String providerId, String subject) {
            return Optional.empty();
          }

          @Override
          public ExternalIdentityBinding bind(
              String providerId, String subject, String email, String userId) {
            throw new UnsupportedOperationException();
          }

          @Override
          public void recordLogin(ExternalIdentityBinding binding) {}

          @Override
          public List<ExternalIdentityConnectionView> connections(String userId) {
            return List.of(
                new ExternalIdentityConnectionView(
                    "github",
                    "GitHub",
                    ExternalIdentityProviderPreset.GITHUB,
                    true,
                    false,
                    null,
                    null,
                    null));
          }

          @Override
          public boolean isLinked(String userId, String registrationId) {
            return "already".equals(registrationId);
          }

          @Override
          public void unlink(String userId, String registrationId) {
            unlinked.add(userId + "|" + registrationId);
          }
        };

    ExternalIdentityProviderService providerService =
        (ExternalIdentityProviderService)
            java.lang.reflect.Proxy.newProxyInstance(
                ExternalIdentityProviderService.class.getClassLoader(),
                new Class<?>[] {ExternalIdentityProviderService.class},
                (proxy, method, args) -> {
                  if ("resolve".equals(method.getName())) {
                    return new ResolvedExternalIdentityProvider(
                        "pid-1",
                        "github",
                        "GitHub",
                        ExternalIdentityProviderPreset.GITHUB,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        false,
                        false,
                        Instant.now());
                  }
                  throw new UnsupportedOperationException(method.getName());
                });

    ExternalIdentityLinkTicketStore ticketStore =
        new ExternalIdentityLinkTicketStore() {
          @Override
          public String issue(String userId, String registrationId) {
            return "ticket-xyz";
          }
        };

    ObjectProvider<ExternalIdentityLinkTicketStore> ticketProvider =
        new ObjectProvider<>() {
          @Override
          public ExternalIdentityLinkTicketStore getObject() throws BeansException {
            return ticketStore;
          }

          @Override
          public ExternalIdentityLinkTicketStore getObject(Object... args) throws BeansException {
            return ticketStore;
          }

          @Override
          public ExternalIdentityLinkTicketStore getIfAvailable() throws BeansException {
            return ticketStore;
          }

          @Override
          public ExternalIdentityLinkTicketStore getIfUnique() throws BeansException {
            return ticketStore;
          }
        };

    var auth = new TestingAuthenticationToken("u-1", "n/a", "ROLE_USER");
    auth.setAuthenticated(true);

    var controller =
        new AccountSecurityController(
            sessionService, externalAccountService, providerService, ticketProvider);

    var sessionsResp = controller.sessions(auth);
    assertNotNull(sessionsResp.getBody());
    assertEquals(1, sessionsResp.getBody().size());

    var othersResp = controller.revokeOtherSessions(auth);
    assertEquals(2, othersResp.getBody().revokedCount());

    controller.revokeSession("oauth:a1", auth);
    assertEquals(List.of("u-1|oauth:a1"), revokedIds);

    assertThrows(
        NoSuchElementException.class, () -> controller.revokeSession("oauth:missing", auth));

    var extResp = controller.externalIdentities(auth);
    assertEquals(1, extResp.getBody().size());

    var ticketResp = controller.issueExternalLinkTicket("github", auth);
    assertEquals("ticket-xyz", ticketResp.getBody().ticket());
    assertEquals(
        "/account/external-identities/handoff?ticket=ticket-xyz",
        ticketResp.getBody().linkPath());

    assertThrows(
        ExternalIdentityBindingException.class,
        () -> controller.issueExternalLinkTicket("already", auth));

    controller.unlinkExternalIdentity("github", auth);
    assertEquals(List.of("u-1|github"), unlinked);

    QrLoginTicketStore qrStore =
        new QrLoginTicketStore() {
          @Override
          public Optional<QrLoginTicketRecord> markScanned(
              String ticket, String userId, String displayName) {
            if ("expired".equals(ticket)) {
              return Optional.empty();
            }
            return Optional.of(
                new QrLoginTicketRecord(
                    ticket,
                    "poll",
                    null,
                    Status.SCANNED,
                    "10.0.0.1",
                    "Chrome",
                    "Chrome on Linux",
                    false,
                    userId,
                    null,
                    displayName,
                    Instant.now(),
                    Instant.now().plusSeconds(120)));
          }

          @Override
          public Optional<QrLoginTicketRecord> confirm(
              String ticket, String userId, String displayName) {
            return Optional.of(
                new QrLoginTicketRecord(
                    ticket,
                    "poll",
                    "exch",
                    Status.CONFIRMED,
                    "10.0.0.1",
                    "Chrome",
                    "Chrome on Linux",
                    false,
                    userId,
                    userId,
                    displayName,
                    Instant.now(),
                    Instant.now().plusSeconds(120)));
          }

          @Override
          public Optional<QrLoginTicketRecord> reject(String ticket, String userId) {
            return Optional.of(
                new QrLoginTicketRecord(
                    ticket,
                    "poll",
                    null,
                    Status.REJECTED,
                    "10.0.0.1",
                    "Chrome",
                    "Chrome on Linux",
                    false,
                    userId,
                    null,
                    null,
                    Instant.now(),
                    Instant.now().plusSeconds(120)));
          }
        };
    ObjectProvider<QrLoginTicketStore> qrProvider =
        new ObjectProvider<>() {
          @Override
          public QrLoginTicketStore getObject() throws BeansException {
            return qrStore;
          }

          @Override
          public QrLoginTicketStore getObject(Object... args) throws BeansException {
            return qrStore;
          }

          @Override
          public QrLoginTicketStore getIfAvailable() throws BeansException {
            return qrStore;
          }

          @Override
          public QrLoginTicketStore getIfUnique() throws BeansException {
            return qrStore;
          }
        };
    var qrController =
        new AccountSecurityController(
            sessionService, externalAccountService, providerService, ticketProvider, qrProvider);
    var scanResp = qrController.scanQrLogin("t-1", auth);
    assertEquals("SCANNED", scanResp.getBody().status());
    assertEquals("Chrome on Linux", scanResp.getBody().deviceSummary());
    assertThrows(NoSuchElementException.class, () -> qrController.scanQrLogin("expired", auth));
    assertEquals("CONFIRMED", qrController.confirmQrLogin("t-1", auth).getBody().status());
    assertEquals("REJECTED", qrController.rejectQrLogin("t-1", auth).getBody().status());
  }
}
