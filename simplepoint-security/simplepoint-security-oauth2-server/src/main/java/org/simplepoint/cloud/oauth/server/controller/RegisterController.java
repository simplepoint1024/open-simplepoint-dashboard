/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.controller;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.cloud.oauth.server.client.ExternalIdentityLinkFlow;
import org.simplepoint.cloud.oauth.server.service.SmsVerificationSender;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.VerificationCodeStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Controller handling user self-registration page and policy-enforced email/phone verification.
 * 处理用户自助注册及系统策略校验的控制器
 */
@Slf4j
@Controller
public class RegisterController {

  private static final String EMAIL_REGEX = "^[\\w._%+\\-]+@[\\w.\\-]+\\.[A-Za-z]{2,}$";
  private static final String PHONE_REGEX = "^[+]?[0-9]{7,20}$";
  private static final String REGISTER_EMAIL_TEMPLATE_CODE = "auth.register_email_code";

  private final UserManagementService usersService;
  private final MessageSource messageSource;
  private final ExternalIdentityLinkFlow externalIdentityLinkFlow;
  private final ObjectProvider<SystemSettingContract> systemSettingContractProvider;
  private final ObjectProvider<MailDispatchContract> mailDispatchContractProvider;
  private final ObjectProvider<VerificationCodeStore> verificationCodeStoreProvider;
  private final ObjectProvider<SmsVerificationSender> smsVerificationSenderProvider;

  /** Creates a registration controller without optional policy/mail/SMS providers. */
  public RegisterController(
      final UserManagementService usersService,
      final MessageSource messageSource,
      final ExternalIdentityLinkFlow externalIdentityLinkFlow) {
    this(usersService, messageSource, externalIdentityLinkFlow, null, null, null, null);
  }

  /** Creates a registration controller wired with optional policy, mail, OTP, and SMS services. */
  @Autowired
  public RegisterController(
      final UserManagementService usersService,
      final MessageSource messageSource,
      final ExternalIdentityLinkFlow externalIdentityLinkFlow,
      final ObjectProvider<SystemSettingContract> systemSettingContractProvider,
      final ObjectProvider<MailDispatchContract> mailDispatchContractProvider,
      final ObjectProvider<VerificationCodeStore> verificationCodeStoreProvider,
      final ObjectProvider<SmsVerificationSender> smsVerificationSenderProvider) {
    this.usersService = usersService;
    this.messageSource = messageSource;
    this.externalIdentityLinkFlow = externalIdentityLinkFlow;
    this.systemSettingContractProvider = systemSettingContractProvider;
    this.mailDispatchContractProvider = mailDispatchContractProvider;
    this.verificationCodeStoreProvider = verificationCodeStoreProvider;
    this.smsVerificationSenderProvider = smsVerificationSenderProvider;
  }

  /** Serves the registration page with live registration verification policy flags. */
  @GetMapping("/register")
  public String registerPage(
      final Model model,
      final HttpSession session,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway) {
    addPageModel(model, session, gateway, null, null, null);
    return "register";
  }

  /** Issues and sends a 6-digit email verification code for new-user registration. */
  @PostMapping("/register/email-code")
  @ResponseBody
  public ResponseEntity<Map<String, Object>> sendRegisterEmailCode(
      @RequestBody(required = false) final EmailCodeRequest request,
      final Locale locale) {
    String email = request == null || request.email() == null ? "" : request.email().trim();
    if (!email.matches(EMAIL_REGEX)) {
      return ResponseEntity.badRequest()
          .body(Map.of("message", message("register.error.emailInvalid", locale)));
    }
    VerificationCodeStore codeStore = verificationCodeStore();
    MailDispatchContract mailContract = mailDispatchContract();
    if (codeStore == null || mailContract == null || !safeIsMailConfigured(mailContract)) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", message("register.error.mailUnavailable", locale)));
    }
    VerificationCodeStore.IssuedCode issued;
    try {
      issued = codeStore.issue(VerificationCodeStore.Purpose.REGISTER_EMAIL, email);
    } catch (VerificationCodeStore.CooldownActiveException ex) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
          .body(
              Map.of(
                  "message",
                  message("register.error.codeCooldown", new Object[] {ex.remainingSeconds()}, locale),
                  "cooldownSeconds",
                  ex.remainingSeconds()));
    }
    long expiresMinutes = Math.max(1L, issued.expiresInSeconds() / 60L);
    try {
      MailSendResult result =
          mailContract.sendSystemMail(
              new SystemMailDispatchRequest(
                  null,
                  REGISTER_EMAIL_TEMPLATE_CODE,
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
                  "auth.register_email",
                  null,
                  null));
      if (result == null || result.status() == MailMessageStatus.FAILED) {
        codeStore.clear(VerificationCodeStore.Purpose.REGISTER_EMAIL, email);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("message", message("register.error.emailCodeSendFailed", locale)));
      }
    } catch (RuntimeException ex) {
      log.warn("Failed to dispatch registration email code", ex);
      codeStore.clear(VerificationCodeStore.Purpose.REGISTER_EMAIL, email);
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", message("register.error.emailCodeSendFailed", locale)));
    }
    return ResponseEntity.ok(
        Map.of(
            "maskedTarget", VerificationCodeStore.maskEmail(email),
            "expiresInSeconds", issued.expiresInSeconds(),
            "cooldownSeconds", issued.cooldownSeconds()));
  }

  /** Issues and sends a 6-digit SMS verification code for new-user registration. */
  @PostMapping("/register/phone-code")
  @ResponseBody
  public ResponseEntity<Map<String, Object>> sendRegisterPhoneCode(
      @RequestBody(required = false) final PhoneCodeRequest request,
      final Locale locale) {
    String phone = normalizePhone(request == null ? null : request.phoneNumber());
    if (!phone.matches(PHONE_REGEX)) {
      return ResponseEntity.badRequest()
          .body(Map.of("message", message("register.error.phoneInvalid", locale)));
    }
    VerificationCodeStore codeStore = verificationCodeStore();
    SmsVerificationSender smsSender = smsVerificationSender();
    if (codeStore == null || smsSender == null || !smsSender.isConfigured()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", message("register.error.smsUnavailable", locale)));
    }
    VerificationCodeStore.IssuedCode issued;
    try {
      issued = codeStore.issue(VerificationCodeStore.Purpose.REGISTER_PHONE, phone);
    } catch (VerificationCodeStore.CooldownActiveException ex) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
          .body(
              Map.of(
                  "message",
                  message("register.error.codeCooldown", new Object[] {ex.remainingSeconds()}, locale),
                  "cooldownSeconds",
                  ex.remainingSeconds()));
    }
    try {
      smsSender.sendVerificationCode(phone, issued.code(), issued.expiresInSeconds());
    } catch (RuntimeException ex) {
      log.warn("Failed to dispatch registration SMS code", ex);
      codeStore.clear(VerificationCodeStore.Purpose.REGISTER_PHONE, phone);
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("message", message("register.error.phoneCodeSendFailed", locale)));
    }
    return ResponseEntity.ok(
        Map.of(
            "maskedTarget", VerificationCodeStore.maskPhone(phone),
            "expiresInSeconds", issued.expiresInSeconds(),
            "cooldownSeconds", issued.cooldownSeconds()));
  }

  /**
   * Handles registration form submission, enforcing configured email and/or phone verification
   * policies on the server before creating the user account.
   */
  @PostMapping("/register")
  public String register(
      @RequestParam("email") final String email,
      @RequestParam("password") final String password,
      @RequestParam("confirmPassword") final String confirmPassword,
      @RequestParam(value = "nickname", required = false) final String nickname,
      @RequestParam(value = "emailCode", required = false) final String emailCode,
      @RequestParam(value = "phoneNumber", required = false) final String phoneNumber,
      @RequestParam(value = "phoneCode", required = false) final String phoneCode,
      @RequestParam(name = "gateway", defaultValue = "false") final boolean gateway,
      final HttpSession session,
      final Locale locale,
      final Model model) {
    String trimmedEmail = email == null ? "" : email.trim();
    String normalizedPhone = normalizePhone(phoneNumber);
    addPageModel(model, session, gateway, trimmedEmail, nickname, normalizedPhone);

    if (trimmedEmail.isBlank()) {
      model.addAttribute("error", message("register.error.emailRequired", locale));
      return "register";
    }
    if (!trimmedEmail.matches(EMAIL_REGEX)) {
      model.addAttribute("error", message("register.error.emailInvalid", locale));
      return "register";
    }
    if (password == null || password.length() < 6) {
      model.addAttribute("error", message("register.error.passwordLength", locale));
      return "register";
    }
    if (!password.equals(confirmPassword)) {
      model.addAttribute("error", message("register.error.passwordMismatch", locale));
      return "register";
    }

    AuthSecurityPolicyView policy = resolvePolicy();
    VerificationCodeStore codeStore = verificationCodeStore();
    boolean emailVerified = false;
    boolean phoneVerified = false;

    if (policy.requireEmailVerificationOnRegister()) {
      if (!StringUtils.hasText(emailCode)) {
        model.addAttribute("error", message("register.error.emailCodeRequired", locale));
        return "register";
      }
      if (codeStore == null
          || !codeStore.verifyAndConsume(
              VerificationCodeStore.Purpose.REGISTER_EMAIL, trimmedEmail, emailCode.trim())) {
        model.addAttribute("error", message("register.error.emailCodeInvalid", locale));
        return "register";
      }
      emailVerified = true;
    }

    if (policy.requirePhoneVerificationOnRegister()) {
      if (!normalizedPhone.matches(PHONE_REGEX)) {
        model.addAttribute("error", message("register.error.phoneInvalid", locale));
        return "register";
      }
      if (!StringUtils.hasText(phoneCode)) {
        model.addAttribute("error", message("register.error.phoneCodeRequired", locale));
        return "register";
      }
      if (codeStore == null
          || !codeStore.verifyAndConsume(
              VerificationCodeStore.Purpose.REGISTER_PHONE, normalizedPhone, phoneCode.trim())) {
        model.addAttribute("error", message("register.error.phoneCodeInvalid", locale));
        return "register";
      }
      phoneVerified = true;
    } else if (!normalizedPhone.isBlank() && !normalizedPhone.matches(PHONE_REGEX)) {
      model.addAttribute("error", message("register.error.phoneInvalid", locale));
      return "register";
    }

    try {
      User user = new User();
      user.setEmail(trimmedEmail);
      user.setEmailVerified(emailVerified);
      if (!normalizedPhone.isBlank()) {
        user.setPhoneNumber(normalizedPhone);
        user.setPhoneNumberVerified(phoneVerified);
      }
      user.setPassword(password);
      if (nickname != null && !nickname.isBlank()) {
        user.setNickname(nickname.trim());
      }
      usersService.create(user);
      String prefix = gateway ? "/authorization" : "";
      String query = gateway ? "?gateway=true&registered" : "?registered";
      return "redirect:" + prefix + "/login" + query;
    } catch (DataIntegrityViolationException e) {
      log.warn("Registration failed for email {}: duplicate entry", trimmedEmail);
      model.addAttribute("error", message("register.error.duplicate", locale));
      return "register";
    } catch (Exception e) {
      log.error("Registration error for email {}", trimmedEmail, e);
      model.addAttribute("error", message("register.error.failed", locale));
      return "register";
    }
  }

  private void addPageModel(
      final Model model,
      final HttpSession session,
      final boolean gateway,
      final String enteredEmail,
      final String enteredNickname,
      final String enteredPhone) {
    String prefix = gateway ? "/authorization" : "";
    String query = gateway ? "?gateway=true" : "";
    ExternalIdentityLinkFlow.PendingLink pending = externalIdentityLinkFlow.pending(session);
    String suggestedEmail =
        StringUtils.hasText(enteredEmail)
            ? enteredEmail
            : (pending == null ? null : pending.email());
    AuthSecurityPolicyView policy = resolvePolicy();
    model.addAttribute("suggestedEmail", suggestedEmail);
    model.addAttribute("enteredNickname", enteredNickname);
    model.addAttribute("enteredPhone", enteredPhone);
    model.addAttribute("registerAction", prefix + "/register" + query);
    model.addAttribute("emailCodeAction", prefix + "/register/email-code");
    model.addAttribute("phoneCodeAction", prefix + "/register/phone-code");
    model.addAttribute("loginUrl", prefix + "/login" + query);
    model.addAttribute(
        "requireEmailVerification", policy.requireEmailVerificationOnRegister());
    model.addAttribute(
        "requirePhoneVerification", policy.requirePhoneVerificationOnRegister());
    model.addAttribute("mailConfigured", safeIsMailConfigured(mailDispatchContract()));
    SmsVerificationSender smsSender = smsVerificationSender();
    model.addAttribute("smsConfigured", smsSender != null && smsSender.isConfigured());
  }

  private AuthSecurityPolicyView resolvePolicy() {
    SystemSettingContract contract =
        systemSettingContractProvider == null ? null : systemSettingContractProvider.getIfAvailable();
    if (contract == null) {
      return new AuthSecurityPolicyView(false, false, false);
    }
    try {
      AuthSecurityPolicyView policy = contract.getAuthSecurityPolicy();
      return policy == null ? new AuthSecurityPolicyView(false, false, false) : policy;
    } catch (RuntimeException ex) {
      log.warn("Could not query system auth policy; defaulting registration verification off", ex);
      return new AuthSecurityPolicyView(false, false, false);
    }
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

  private SmsVerificationSender smsVerificationSender() {
    return smsVerificationSenderProvider == null
        ? null
        : smsVerificationSenderProvider.getIfAvailable();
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

  private static String normalizePhone(final String phone) {
    if (phone == null) {
      return "";
    }
    return phone.trim().replace(" ", "").replace("-", "");
  }

  /** Request payload to send a registration email verification code. */
  public record EmailCodeRequest(String email) {}

  /** Request payload to send a registration SMS verification code. */
  public record PhoneCodeRequest(String phoneNumber) {}
}
