/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.cache.CacheService;
import org.simplepoint.cloud.oauth.server.browser.BrowserSessionController;
import org.simplepoint.cloud.oauth.server.client.ExternalIdentityLinkFlow;
import org.simplepoint.cloud.oauth.server.configuration.MobileDiscoveryProperties;
import org.simplepoint.cloud.oauth.server.handler.LoginAuthenticationSuccessHandler;
import org.simplepoint.cloud.oauth.server.oidc.OpenidOidcUserInfoAuthentication;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.simplepoint.cloud.oauth.server.service.SmsVerificationSender;
import org.simplepoint.platform.composition.ModulePlan;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseContract;
import org.simplepoint.plugin.rbac.authentication.LoginProtection;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.QrLoginTicketStore;
import org.simplepoint.security.token.VerificationCodeStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;

class EmailQrLoginAndRegisterPolicyTest {

  private UserManagementService usersService;
  private LoginAuthenticationSuccessHandler successHandler;
  private MailDispatchContract mailContract;
  private SystemSettingContract settingContract;
  private MobileReleaseContract mobileReleaseContract;
  private VerificationCodeStore codeStore;
  private QrLoginTicketStore qrStore;
  private StaticMessageSource messageSource;

  @BeforeEach
  void setUp() {
    usersService = mock(UserManagementService.class);
    successHandler = mock(LoginAuthenticationSuccessHandler.class);
    mailContract = mock(MailDispatchContract.class);
    settingContract = mock(SystemSettingContract.class);
    mobileReleaseContract = mock(MobileReleaseContract.class);
    InMemoryCacheService cache = new InMemoryCacheService();
    codeStore = new VerificationCodeStore(cache);
    qrStore = new QrLoginTicketStore(cache);
    messageSource = new StaticMessageSource();
  }

  @Test
  void emailLoginSendsOtpVerifiesCodeMarksEmailVerifiedAndDelegatesSuccess() throws Exception {
    User alice = activeUser("u-alice", "alice@example.com");
    alice.setEmailVerified(false);
    when(mailContract.isMailConfigured()).thenReturn(true);
    when(usersService.loadUserByPhoneOrEmail("alice@example.com")).thenReturn(alice);
    when(mailContract.sendSystemMail(any()))
        .thenReturn(
            new MailSendResult(
                "m-1", MailMessageStatus.SENT, "primary", "smtp-1", null, null, Instant.now()));
    User verifiedAlice = activeUser("u-alice", "alice@example.com");
    verifiedAlice.setEmailVerified(true);
    when(usersService.markEmailVerified("u-alice", "alice@example.com")).thenReturn(verifiedAlice);

    LoginProtection protection = mock(LoginProtection.class);

    EmailQrLoginController controller =
        new EmailQrLoginController(
            usersService,
            successHandler,
            messageSource,
            providerOf(protection),
            providerOf(codeStore),
            providerOf(mailContract),
            providerOf(qrStore));

    var sendResp =
        controller.sendEmailLoginCode(
            new EmailQrLoginController.EmailCodeRequest("alice@example.com"), Locale.ENGLISH);
    assertThat(sendResp.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(sendResp.getBody()).containsEntry("maskedEmail", "al***@example.com");

    ArgumentCaptor<SystemMailDispatchRequest> mailCaptor =
        ArgumentCaptor.forClass(SystemMailDispatchRequest.class);
    verify(mailContract).sendSystemMail(mailCaptor.capture());
    assertThat(mailCaptor.getValue().templateCode()).isEqualTo("auth.email_login_code");
    final String code = String.valueOf(mailCaptor.getValue().templateVariables().get("code"));

    // Immediate resend triggers 429 cooldown
    var cooldownResp =
        controller.sendEmailLoginCode(
            new EmailQrLoginController.EmailCodeRequest("alice@example.com"), Locale.ENGLISH);
    assertThat(cooldownResp.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

    // Wrong code redirects back to email tab
    MockHttpServletRequest badReq = new MockHttpServletRequest("POST", "/login/email");
    MockHttpServletResponse badResp = new MockHttpServletResponse();
    controller.loginWithEmail("alice@example.com", "000000", false, badReq, badResp);
    assertThat(badResp.getRedirectedUrl()).isEqualTo("/login?error=invalid_email_code&tab=email");
    verify(successHandler, never()).onAuthenticationSuccess(any(), any(), any());

    // Valid code authenticates and marks email verified
    MockHttpServletRequest okReq = new MockHttpServletRequest("POST", "/login/email");
    MockHttpServletResponse okResp = new MockHttpServletResponse();
    controller.loginWithEmail("alice@example.com", code, false, okReq, okResp);
    verify(usersService).markEmailVerified("u-alice", "alice@example.com");
    verify(protection).passwordInputSucceeded("alice@example.com");
    verify(successHandler).onAuthenticationSuccess(eq(okReq), eq(okResp), any(Authentication.class));
  }

  @Test
  void mobileQrLoginEndToEndLifecycleEstablishesSessionAndBlocksReplay() throws Exception {
    User bob = activeUser("u-bob", "bob@example.com");
    when(usersService.findByIdForAuthorization("u-bob")).thenReturn(Optional.of(bob));

    EmailQrLoginController controller =
        new EmailQrLoginController(
            usersService,
            successHandler,
            messageSource,
            providerOf(null),
            providerOf(codeStore),
            providerOf(mailContract),
            providerOf(qrStore));

    MockHttpServletRequest createReq = new MockHttpServletRequest("POST", "/login/qr");
    createReq.setScheme("https");
    createReq.setServerName("app.simplepoint.test");
    createReq.setServerPort(443);
    createReq.addHeader("User-Agent", "Mozilla/5.0 Chrome/130.0");
    MockHttpSession browserSession = new MockHttpSession();

    var createdResp =
        controller.createQrLogin(
            new EmailQrLoginController.CreateQrRequest(true),
            createReq,
            browserSession,
            Locale.ENGLISH);
    assertThat(createdResp.getStatusCode()).isEqualTo(HttpStatus.OK);
    Map<String, Object> body = createdResp.getBody();
    assertThat(body).isNotNull();
    String ticket = String.valueOf(body.get("ticket"));
    assertThat(String.valueOf(body.get("qrContent")))
        .startsWith("simplepoint://qr-login?ticket=" + ticket)
        .contains("server=https%3A%2F%2Fapp.simplepoint.test");
    assertThat(String.valueOf(body.get("qrCodeSvg"))).startsWith("<svg").contains("</svg>");

    // PENDING on originating session; EXPIRED on foreign session
    assertThat(controller.pollQrLogin(ticket, browserSession).getBody())
        .containsEntry("status", "PENDING");
    assertThat(controller.pollQrLogin(ticket, new MockHttpSession()).getBody())
        .containsEntry("status", "EXPIRED");

    // Mobile scans & confirms
    assertThat(qrStore.markScanned(ticket, "u-bob", "Bob")).isPresent();
    assertThat(controller.pollQrLogin(ticket, browserSession).getBody())
        .containsEntry("status", "SCANNED")
        .containsEntry("displayName", "Bob");

    assertThat(qrStore.confirm(ticket, "u-bob", "Bob")).isPresent();
    Map<String, Object> confirmedPoll = controller.pollQrLogin(ticket, browserSession).getBody();
    assertThat(confirmedPoll).containsEntry("status", "CONFIRMED");
    String exchangeToken = String.valueOf(confirmedPoll.get("exchangeToken"));
    assertThat(exchangeToken).isNotBlank();

    // Browser completes sign-in
    MockHttpServletRequest completeReq =
        new MockHttpServletRequest("POST", "/login/qr/" + ticket + "/complete");
    completeReq.setSession(browserSession);
    MockHttpServletResponse completeResp = new MockHttpServletResponse();
    controller.completeQrLogin(ticket, exchangeToken, false, completeReq, completeResp);

    assertThat(browserSession.getAttribute(LoginSession.PENDING_PERSISTENT)).isEqualTo(Boolean.TRUE);
    verify(successHandler)
        .onAuthenticationSuccess(eq(completeReq), eq(completeResp), any(Authentication.class));

    // Replay must fail and redirect to login?error=qr_invalid&tab=qr
    MockHttpServletResponse replayResp = new MockHttpServletResponse();
    controller.completeQrLogin(ticket, exchangeToken, false, completeReq, replayResp);
    assertThat(replayResp.getRedirectedUrl()).isEqualTo("/login?error=qr_invalid&tab=qr");
  }

  @Test
  void registerEnforcesEmailAndPhoneVerificationPoliciesWhenEnabled() {
    when(settingContract.getAuthSecurityPolicy())
        .thenReturn(new AuthSecurityPolicyView(true, true, false));
    when(mailContract.isMailConfigured()).thenReturn(true);
    when(mailContract.sendSystemMail(any()))
        .thenReturn(
            new MailSendResult(
                "m-2", MailMessageStatus.SENT, "primary", "smtp-2", null, null, Instant.now()));
    SmsVerificationSender smsSender = mock(SmsVerificationSender.class);
    when(smsSender.isConfigured()).thenReturn(true);

    ExternalIdentityLinkFlow linkFlow = mock(ExternalIdentityLinkFlow.class);
    RegisterController controller =
        new RegisterController(
            usersService,
            messageSource,
            linkFlow,
            providerOf(settingContract),
            providerOf(mailContract),
            providerOf(codeStore),
            providerOf(smsSender));

    ExtendedModelMap pageModel = new ExtendedModelMap();
    MockHttpSession session = new MockHttpSession();
    assertThat(controller.registerPage(pageModel, session, false)).isEqualTo("register");
    assertThat(pageModel.get("requireEmailVerification")).isEqualTo(true);
    assertThat(pageModel.get("requirePhoneVerification")).isEqualTo(true);

    // Missing codes rejected
    ExtendedModelMap missingModel = new ExtendedModelMap();
    assertThat(
            controller.register(
                "newuser@example.com",
                "secret123",
                "secret123",
                "New User",
                null,
                "+8613800138000",
                null,
                false,
                session,
                Locale.ENGLISH,
                missingModel))
        .isEqualTo("register");
    assertThat(missingModel.get("error")).isNotNull();
    verify(usersService, never()).create(any(User.class));

    // Issue both codes
    var emailCodeResp =
        controller.sendRegisterEmailCode(
            new RegisterController.EmailCodeRequest("newuser@example.com"), Locale.ENGLISH);
    assertThat(emailCodeResp.getStatusCode()).isEqualTo(HttpStatus.OK);
    ArgumentCaptor<SystemMailDispatchRequest> mailCaptor =
        ArgumentCaptor.forClass(SystemMailDispatchRequest.class);
    verify(mailContract).sendSystemMail(mailCaptor.capture());
    String emailCode = String.valueOf(mailCaptor.getValue().templateVariables().get("code"));

    var phoneCodeResp =
        controller.sendRegisterPhoneCode(
            new RegisterController.PhoneCodeRequest("+8613800138000"), Locale.ENGLISH);
    assertThat(phoneCodeResp.getStatusCode()).isEqualTo(HttpStatus.OK);
    ArgumentCaptor<String> phoneCodeCaptor = ArgumentCaptor.forClass(String.class);
    verify(smsSender)
        .sendVerificationCode(eq("+8613800138000"), phoneCodeCaptor.capture(), any(Long.class));
    String phoneCode = phoneCodeCaptor.getValue();

    // Valid codes succeed and mark both email & phone verified
    ExtendedModelMap okModel = new ExtendedModelMap();
    String view =
        controller.register(
            "newuser@example.com",
            "secret123",
            "secret123",
            "New User",
            emailCode,
            "+8613800138000",
            phoneCode,
            false,
            session,
            Locale.ENGLISH,
            okModel);
    assertThat(view).isEqualTo("redirect:/login?registered");

    ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
    verify(usersService).create(userCaptor.capture());
    assertThat(userCaptor.getValue().getEmail()).isEqualTo("newuser@example.com");
    assertThat(userCaptor.getValue().getEmailVerified()).isTrue();
    assertThat(userCaptor.getValue().getPhoneNumber()).isEqualTo("+8613800138000");
    assertThat(userCaptor.getValue().getPhoneNumberVerified()).isTrue();
  }

  @Test
  void userinfoAndOidcUserinfoExposeTwoFactorEnforcementPolicyClaims() {
    when(settingContract.getAuthSecurityPolicy())
        .thenReturn(new AuthSecurityPolicyView(false, false, true));
    User user = activeUser("u-2fa", "twofa@example.com");
    user.setTwoFactorEnabled(false);
    user.setPhoneNumberVerified(true);

    BrowserSessionController browserController =
        new BrowserSessionController(mock(ModulePlan.class), null, providerOf(settingContract));
    var browserResp = browserController.userinfo(user, new MockHttpServletRequest());
    assertThat(browserResp.getBody())
        .containsEntry("twoFactorEnabled", false)
        .containsEntry("twoFactorEnforced", true)
        .containsEntry("twoFactorSetupRequired", true)
        .containsEntry("phone_number_verified", true);

    when(usersService.findByIdForAuthorization("u-2fa")).thenReturn(Optional.of(user));
    OpenidOidcUserInfoAuthentication oidcUserInfo =
        new OpenidOidcUserInfoAuthentication(usersService, providerOf(settingContract));
    Jwt jwt =
        Jwt.withTokenValue("tok")
            .header("alg", "none")
            .subject("u-2fa")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    JwtAuthenticationToken principal =
        new JwtAuthenticationToken(
            jwt,
            List.of(
                new SimpleGrantedAuthority("SCOPE_openid"),
                new SimpleGrantedAuthority("SCOPE_profile")));
    OidcUserInfoAuthenticationToken token = mock(OidcUserInfoAuthenticationToken.class);
    when(token.getPrincipal()).thenReturn(principal);
    OidcUserInfoAuthenticationContext ctx = mock(OidcUserInfoAuthenticationContext.class);
    when(ctx.getAuthentication()).thenReturn(token);

    var claims = oidcUserInfo.apply(ctx).getClaims();
    assertThat(claims)
        .containsEntry("twoFactorEnabled", false)
        .containsEntry("twoFactorEnforced", true)
        .containsEntry("twoFactorSetupRequired", true);

    user.setTwoFactorEnabled(true);
    assertThat(oidcUserInfo.apply(ctx).getClaims())
        .containsEntry("twoFactorEnabled", true)
        .containsEntry("twoFactorSetupRequired", false);
  }

  @Test
  void mobileDiscoveryAdvertisesQrLoginAndDynamicLatestPublishedReleases() {
    MobileReleaseView android =
        new MobileReleaseView(
            "rel-a",
            "ANDROID",
            "1.2.0",
            612161800L,
            "PUBLISHED",
            true,
            612010000L,
            "Added QR login",
            "/common/mobile-releases/rel-a/download",
            "obj-1",
            "simplepoint-1.2.0.apk",
            25_000_000L,
            "abc123",
            true,
            Instant.now(),
            "admin",
            Instant.now(),
            Instant.now(),
            "admin",
            "admin",
            1L);
    when(mobileReleaseContract.getLatestPublishedReleases())
        .thenReturn(new MobileLatestReleasesView(android, null));

    MobileDiscoveryController controller =
        new MobileDiscoveryController(
            providerOf(new MobileDiscoveryProperties()),
            providerOf(null),
            providerOf(null),
            providerOf(mobileReleaseContract));

    MockHttpServletRequest req = new MockHttpServletRequest("GET", "/.well-known/simplepoint-mobile");
    req.setScheme("https");
    req.setServerName("app.simplepoint.test");
    req.setServerPort(443);

    Map<String, Object> body = controller.discover(req).getBody();
    assertThat(body).isNotNull();
    @SuppressWarnings("unchecked")
    Map<String, Object> endpoints = (Map<String, Object>) body.get("endpoints");
    assertThat(endpoints)
        .containsEntry("qrLogin", "/common/oidc/account/qr-login")
        .containsEntry("mobileReleaseCheck", "/common/mobile-releases/check")
        .containsEntry("authPolicy", "/common/system/settings/auth-policy");
    @SuppressWarnings("unchecked")
    Map<String, Object> capabilities = (Map<String, Object>) body.get("capabilities");
    assertThat(capabilities).containsEntry("qrLogin", true);
    @SuppressWarnings("unchecked")
    Map<String, Object> release = (Map<String, Object>) body.get("appRelease");
    assertThat(release)
        .containsEntry("latestVersion", "1.2.0")
        .containsEntry("latestBuildNumber", 612161800L)
        .containsEntry("androidBuildNumber", 612161800L)
        .containsEntry("androidDownloadUrl", "/common/mobile-releases/rel-a/download")
        .containsEntry("forceUpdate", true);
  }

  private static User activeUser(final String id, final String email) {
    User user = new User();
    user.setId(id);
    user.setEmail(email);
    user.setEnabled(true);
    user.setAccountNonLocked(true);
    user.setAccountNonExpired(true);
    user.setCredentialsNonExpired(true);
    return user;
  }

  @SuppressWarnings("unchecked")
  private static <T> ObjectProvider<T> providerOf(final T instance) {
    ObjectProvider<T> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(instance);
    when(provider.getIfAvailable(any())).thenAnswer(inv -> instance != null ? instance : ((java.util.function.Supplier<T>) inv.getArgument(0)).get());
    return provider;
  }

  private static final class InMemoryCacheService implements CacheService {
    private final Map<String, Object> store = new ConcurrentHashMap<>();

    @Override
    public <T extends Serializable> void put(final String key, final T value, final long ttlSeconds) {
      store.put(key, value);
    }

    @Override
    public <T extends Serializable> void put(final String key, final T value) {
      store.put(key, value);
    }

    @Override
    public <T extends Serializable> T get(final String key, final Class<T> type) {
      Object value = store.get(key);
      return type.isInstance(value) ? type.cast(value) : null;
    }

    @Override
    public <T extends Serializable> T get(
        final String key, final Class<T> type, final long ttlSeconds) {
      return get(key, type);
    }

    @Override
    public <T extends Serializable> Collection<T> multipleGet(
        final Collection<String> keys, final Class<T> type) {
      return List.of();
    }

    @Override
    public <T extends Serializable> Map<String, T> multipleGetAsMap(
        final Collection<String> keys, final Class<T> type) {
      return Map.of();
    }

    @Override
    public void delete(final String key) {
      store.remove(key);
    }

    @Override
    public <T extends Serializable> Collection<T> getAll(final String key, final Class<T> type) {
      return List.of();
    }
  }
}
