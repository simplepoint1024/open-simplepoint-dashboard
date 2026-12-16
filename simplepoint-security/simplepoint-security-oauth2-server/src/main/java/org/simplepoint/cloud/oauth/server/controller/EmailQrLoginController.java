/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.controller;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.cloud.oauth.server.handler.LoginAuthenticationSuccessHandler;
import org.simplepoint.cloud.oauth.server.service.LoginSession;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.rbac.authentication.LoginProtection;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.DeviceMetadataParser;
import org.simplepoint.security.token.QrCodeSvgGenerator;
import org.simplepoint.security.token.QrLoginTicketStore;
import org.simplepoint.security.token.VerificationCodeStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Handles the two extended browser sign-in methods on the authorization server: email verification
 * code login and mobile app QR-code login. Both delegate successful authentication through
 * {@link LoginAuthenticationSuccessHandler} so 2FA, Remember-Me, session fixation protection,
 * browser session indexing, audit logging, and OAuth2 saved-request redirects are preserved.
 */
@Slf4j
@Controller
public class EmailQrLoginController {

  private static final String EMAIL_REGEX = "^[\\w._%+\\-]+@[\\w.\\-]+\\.[A-Za-z]{2,}$";
  private static final String EMAIL_LOGIN_TEMPLATE_CODE = "auth.email_login_code";
  private static final String QR_POLL_SECRET_SESSION_PREFIX = "sp.qr.login.secret.";
  private static final int QR_SVG_SIZE = 220;

  private final UserManagementService usersService;
  private final LoginAuthenticationSuccessHandler successHandler;
  private final MessageSource messageSource;
  private final ObjectProvider<LoginProtection> loginProtectionProvider;
  private final ObjectProvider<VerificationCodeStore> verificationCodeStoreProvider;
  private final ObjectProvider<MailDispatchContract> mailDispatchContractProvider;
  private final ObjectProvider<QrLoginTicketStore> qrLoginTicketStoreProvider;

  /** Creates the extended email &amp; mobile QR login controller. */
  public EmailQrLoginController(
      final UserManagementService usersService,
      final LoginAuthenticationSuccessHandler successHandler,
      final MessageSource messageSource,
      final ObjectProvider<LoginProtection> loginProtectionProvider,
      final ObjectProvider<VerificationCodeStore> verificationCodeStoreProvider,
      final ObjectProvider<MailDispatchContract> mailDispatchContractProvider,
      final ObjectProvider<QrLoginTicketStore> qrLoginTicketStoreProvider) {
    this.usersService = usersService;
    this.successHandler = successHandler;
    this.messageSource = messageSource;
    this.loginProtectionProvider = loginProtectionProvider;
    this.verificationCodeStoreProvider = verificationCodeStoreProvider;
    this.mailDispatchContractProvider = mailDispatchContractProvider;
    this.qrLoginTicketStoreProvider = qrLoginTicketStoreProvider;
  }

  /** Issues and sends a 6-digit email verification code for email sign-in. */
  @PostMapping("/login/email/code")
  @ResponseBody
  public ResponseEntity<Map<String, Object>> sendEmailLoginCode(
      @RequestBody(required = false) final EmailCodeRequest request,
      final Locale locale) {
    String email = request == null || request.email() == null ? "" : request.email().trim();
    if (!email.matches(EMAIL_REGEX)) {
      return ResponseEntity.badRequest()
          .body(Map.of("message", message("login.email.error.invalidEmail", locale)));
    }
    VerificationCodeStore codeStore = verificationCodeStore();
    MailDispatchContract mailContract = mailDispatchContract();
    if (codeStore == null || mailContract == null || !safeIsMailConfigured(mailContract)) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", message("login.email.error.mailUnavailable", locale)));
    }
    User account = findActiveUserByEmail(email);
    if (account == null) {
      return ResponseEntity.badRequest()
          .body(Map.of("message", message("login.email.error.accountNotFound", locale)));
    }
    VerificationCodeStore.IssuedCode issued;
    try {
      issued = codeStore.issue(VerificationCodeStore.Purpose.EMAIL_LOGIN, email);
    } catch (VerificationCodeStore.CooldownActiveException ex) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
          .body(
              Map.of(
                  "message",
                  message("login.email.error.cooldown", new Object[] {ex.remainingSeconds()}, locale),
                  "cooldownSeconds",
                  ex.remainingSeconds()));
    }
    long expiresMinutes = Math.max(1L, issued.expiresInSeconds() / 60L);
    try {
      MailSendResult result =
          mailContract.sendSystemMail(
              new SystemMailDispatchRequest(
                  null,
                  EMAIL_LOGIN_TEMPLATE_CODE,
                  Map.of(
                      "code", issued.code(),
                      "expiresMinutes", String.valueOf(expiresMinutes),
                      "appName", "SimplePoint"),
                  List.of(email),
                  List.of(),
                  List.of(),
                  null,
                  null,
                  null,
                  null,
                  null,
                  MailPriority.HIGH,
                  "auth.email_login",
                  account.getId(),
                  null));
      if (result == null || result.status() == MailMessageStatus.FAILED) {
        codeStore.clear(VerificationCodeStore.Purpose.EMAIL_LOGIN, email);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("message", message("login.email.error.sendFailed", locale)));
      }
    } catch (RuntimeException ex) {
      log.warn("Failed to send email login verification code", ex);
      codeStore.clear(VerificationCodeStore.Purpose.EMAIL_LOGIN, email);
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", message("login.email.error.sendFailed", locale)));
    }
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            Map.of(
                "maskedEmail", VerificationCodeStore.maskEmail(email),
                "expiresInSeconds", issued.expiresInSeconds(),
                "cooldownSeconds", issued.cooldownSeconds()));
  }

  /** Completes browser sign-in with an email address and a 6-digit verification code. */
  @PostMapping("/login/email")
  public void loginWithEmail(
      @RequestParam("email") final String email,
      @RequestParam("code") final String code,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway,
      final HttpServletRequest request,
      final HttpServletResponse response)
      throws IOException, ServletException {
    String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    if (!normalizedEmail.matches(EMAIL_REGEX) || !StringUtils.hasText(code)) {
      redirectLoginError(request, response, gateway, "invalid_email_code", "email");
      return;
    }
    LoginProtection protection =
        loginProtectionProvider == null ? null : loginProtectionProvider.getIfAvailable();
    if (protection != null) {
      try {
        protection.reservePasswordInput(normalizedEmail);
      } catch (org.springframework.security.core.AuthenticationException ex) {
        redirectLoginError(request, response, gateway, "email_code_locked", "email");
        return;
      }
    }
    VerificationCodeStore codeStore = verificationCodeStore();
    if (codeStore == null
        || !codeStore.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, normalizedEmail, code.trim())) {
      redirectLoginError(request, response, gateway, "invalid_email_code", "email");
      return;
    }
    User user = findActiveUserByEmail(normalizedEmail);
    if (user == null) {
      redirectLoginError(request, response, gateway, "invalid_email_code", "email");
      return;
    }
    if (!Boolean.TRUE.equals(user.getEmailVerified())) {
      try {
        user = usersService.markEmailVerified(user.getId(), normalizedEmail);
      } catch (RuntimeException ex) {
        log.warn("Could not persist email verification during email sign-in for {}", user.getId(), ex);
      }
    }
    if (protection != null) {
      protection.passwordInputSucceeded(normalizedEmail);
    }
    successHandler.onAuthenticationSuccess(request, response, LoginSession.authenticated(user));
  }

  /** Creates a short-lived mobile QR-code login ticket bound to the originating browser session. */
  @PostMapping("/login/qr")
  @ResponseBody
  public ResponseEntity<Map<String, Object>> createQrLogin(
      @RequestBody(required = false) final CreateQrRequest requestBody,
      final HttpServletRequest request,
      final HttpSession session,
      final Locale locale) {
    QrLoginTicketStore store = qrLoginTicketStore();
    if (store == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", message("login.qr.error.unavailable", locale)));
    }
    String ip =
        DeviceMetadataParser.resolveClientIp(
            request.getHeader("X-Forwarded-For"),
            request.getHeader("X-Real-IP"),
            request.getRemoteAddr());
    String userAgent = request.getHeader("User-Agent");
    DeviceMetadataParser.ParsedDeviceMetadata metadata =
        DeviceMetadataParser.parse(null, null, userAgent, ip, null);
    String deviceSummary =
        metadata != null && StringUtils.hasText(metadata.deviceName())
            ? metadata.deviceName()
            : "Web Browser";
    boolean rememberMe = requestBody != null && Boolean.TRUE.equals(requestBody.rememberMe());
    QrLoginTicketStore.CreatedQrLogin created =
        store.create(ip, userAgent, deviceSummary, rememberMe);
    session.setAttribute(QR_POLL_SECRET_SESSION_PREFIX + created.ticket(), created.pollSecret());
    String serverBaseUrl = resolvePublicBaseUrl(request);
    String qrContent =
        "simplepoint://qr-login?ticket="
            + URLEncoder.encode(created.ticket(), StandardCharsets.UTF_8)
            + "&server="
            + URLEncoder.encode(serverBaseUrl, StandardCharsets.UTF_8);
    String qrSvg = QrCodeSvgGenerator.generateSvg(qrContent, QR_SVG_SIZE);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("ticket", created.ticket());
    body.put("qrContent", qrContent);
    body.put("qrCodeSvg", qrSvg);
    body.put("expiresInSeconds", created.expiresInSeconds());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
  }

  /** Polls the live status of a browser QR login ticket bound to the current HTTP session. */
  @GetMapping("/login/qr/{ticket}/status")
  @ResponseBody
  public ResponseEntity<Map<String, Object>> pollQrLogin(
      @PathVariable("ticket") final String ticket,
      final HttpSession session) {
    QrLoginTicketStore store = qrLoginTicketStore();
    if (store == null || session == null) {
      return ResponseEntity.ok()
          .cacheControl(CacheControl.noStore())
          .body(Map.of("status", QrLoginTicketStore.Status.EXPIRED.name(), "expiresInSeconds", 0L));
    }
    Object secretAttr = session.getAttribute(QR_POLL_SECRET_SESSION_PREFIX + ticket);
    String pollSecret = secretAttr instanceof String value ? value : null;
    QrLoginTicketStore.QrLoginPollResult result = store.poll(ticket, pollSecret);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("ticket", ticket);
    body.put("status", result.status().name());
    body.put("expiresInSeconds", result.expiresInSeconds());
    if (result.displayName() != null) {
      body.put("displayName", result.displayName());
    }
    if (result.exchangeToken() != null) {
      body.put("exchangeToken", result.exchangeToken());
    }
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
  }

  /** Consumes a mobile-confirmed QR login ticket and establishes the authenticated web session. */
  @PostMapping("/login/qr/{ticket}/complete")
  public void completeQrLogin(
      @PathVariable("ticket") final String ticket,
      @RequestParam("exchangeToken") final String exchangeToken,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway,
      final HttpServletRequest request,
      final HttpServletResponse response)
      throws IOException, ServletException {
    QrLoginTicketStore store = qrLoginTicketStore();
    HttpSession session = request.getSession(false);
    String pollSecret = null;
    if (session != null) {
      Object secretAttr = session.getAttribute(QR_POLL_SECRET_SESSION_PREFIX + ticket);
      if (secretAttr instanceof String value) {
        pollSecret = value;
      }
      session.removeAttribute(QR_POLL_SECRET_SESSION_PREFIX + ticket);
    }
    if (store == null || !StringUtils.hasText(pollSecret) || !StringUtils.hasText(exchangeToken)) {
      redirectLoginError(request, response, gateway, "qr_invalid", "qr");
      return;
    }
    var consumed = store.consumeConfirmed(ticket, pollSecret, exchangeToken.trim());
    if (consumed.isEmpty()) {
      redirectLoginError(request, response, gateway, "qr_invalid", "qr");
      return;
    }
    var record = consumed.get();
    User user = usersService.findByIdForAuthorization(record.confirmedByUserId()).orElse(null);
    if (!isActiveAccount(user)) {
      redirectLoginError(request, response, gateway, "qr_invalid", "qr");
      return;
    }
    if (record.rememberMe() && session != null) {
      session.setAttribute(LoginSession.PENDING_PERSISTENT, Boolean.TRUE);
    }
    successHandler.onAuthenticationSuccess(request, response, LoginSession.authenticated(user));
  }

  private User findActiveUserByEmail(final String email) {
    if (!StringUtils.hasText(email)) {
      return null;
    }
    String normalized = email.trim();
    User user = usersService.loadUserByPhoneOrEmail(normalized);
    if (!isActiveAccount(user)) {
      return null;
    }
    return user.getEmail() != null && user.getEmail().trim().equalsIgnoreCase(normalized)
        ? user
        : null;
  }

  private static boolean isActiveAccount(final User user) {
    return user != null
        && user.isEnabled()
        && user.isAccountNonLocked()
        && user.isAccountNonExpired()
        && user.isCredentialsNonExpired();
  }

  private void redirectLoginError(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final boolean gateway,
      final String errorCode,
      final String tab)
      throws IOException {
    String prefix = gateway ? "/authorization" : request.getContextPath();
    String target =
        prefix
            + "/login?error="
            + errorCode
            + "&tab="
            + tab
            + (gateway ? "&gateway=true" : "");
    response.sendRedirect(target);
  }

  private static String resolvePublicBaseUrl(final HttpServletRequest request) {
    String url = request.getRequestURL().toString();
    String contextPath = request.getContextPath();
    String base =
        UriComponentsBuilder.fromUriString(url)
            .replacePath(StringUtils.hasText(contextPath) ? contextPath : "")
            .replaceQuery(null)
            .fragment(null)
            .build()
            .toUriString();
    while (base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }
    return base;
  }

  private VerificationCodeStore verificationCodeStore() {
    return verificationCodeStoreProvider == null
        ? null
        : verificationCodeStoreProvider.getIfAvailable();
  }

  private MailDispatchContract mailDispatchContract() {
    return mailDispatchContractProvider == null
        ? null
        : mailDispatchContractProvider.getIfAvailable();
  }

  private QrLoginTicketStore qrLoginTicketStore() {
    return qrLoginTicketStoreProvider == null
        ? null
        : qrLoginTicketStoreProvider.getIfAvailable();
  }

  private boolean safeIsMailConfigured(final MailDispatchContract contract) {
    if (contract == null) {
      return false;
    }
    try {
      return contract.isMailConfigured();
    } catch (RuntimeException ex) {
      return false;
    }
  }

  private String message(final String key, final Locale locale) {
    return messageSource.getMessage(key, null, key, locale);
  }

  private String message(final String key, final Object[] args, final Locale locale) {
    return messageSource.getMessage(key, args, key, locale);
  }

  /** Request body to send a login verification code to an email address. */
  public record EmailCodeRequest(String email) {}

  /** Optional request body when generating a new QR-code login ticket. */
  public record CreateQrRequest(Boolean rememberMe) {}
}
