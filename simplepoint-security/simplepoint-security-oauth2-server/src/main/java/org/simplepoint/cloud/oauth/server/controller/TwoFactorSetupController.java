package org.simplepoint.cloud.oauth.server.controller;

import lombok.RequiredArgsConstructor;
import org.simplepoint.plugin.rbac.authentication.mfa.TwoFactorSetupService;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.QrCodeSvgGenerator;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Controller for enabling and configuring TOTP-based two-factor authentication for the currently
 * authenticated user.
 */
@Controller
@RequestMapping("/account/2fa")
@RequiredArgsConstructor
public class TwoFactorSetupController {

  private final TwoFactorSetupService twoFactorSetupService;
  private final org.simplepoint.plugin.rbac.core.api.service.UserManagementService usersService;

  /** Show simple 2FA settings page (enabled/disabled + actions). */
  @GetMapping
  public String settings(
      Model model,
      Authentication authentication,
      @RequestParam(name = "gateway", defaultValue = "false") boolean gateway) {
    if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
      return redirectTo(gateway, "/login");
    }
    addNavigationUrls(model, gateway);
    model.addAttribute(
        "twoFactorEnabled",
        usersService
            .findByIdForAuthorization(user.getId())
            .map(value -> Boolean.TRUE.equals(value.getTwoFactorEnabled()))
            .orElse(false));
    return "two-factor-settings";
  }

  /**
   * Generate a new TOTP secret for the current user and show setup info. The user must scan the QR
   * code and confirm with a valid code to finish enabling 2FA.
   */
  @PostMapping("/enable")
  public String enable(
      Model model,
      Authentication authentication,
      @RequestParam(name = "gateway", defaultValue = "false") boolean gateway) {
    if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
      return redirectTo(gateway, "/login");
    }
    var result = twoFactorSetupService.enable(user);

    addNavigationUrls(model, gateway);
    model.addAttribute("secret", result.secret());
    model.addAttribute("otpauthUrl", result.otpauthUrl());
    model.addAttribute("qrCodeSvg", QrCodeSvgGenerator.generateSvg(result.otpauthUrl(), 200));
    return "two-factor-setup";
  }

  /** Confirm enabling 2FA by verifying the first TOTP code from the authenticator app. */
  @PostMapping("/confirm")
  public String confirm(
      jakarta.servlet.http.HttpServletRequest request,
      jakarta.servlet.http.HttpServletResponse response,
      @RequestParam("code") String code,
      Model model,
      Authentication authentication,
      @RequestParam(name = "gateway", defaultValue = "false") boolean gateway) {
    if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
      return redirectTo(gateway, "/login");
    }
    addNavigationUrls(model, gateway);
    if (code == null || code.trim().isEmpty()) {
      model.addAttribute("error", "验证码不能为空");
      // re-render setup info
      var result = twoFactorSetupService.enable(user);
      model.addAttribute("secret", result.secret());
      model.addAttribute("otpauthUrl", result.otpauthUrl());
      model.addAttribute("qrCodeSvg", QrCodeSvgGenerator.generateSvg(result.otpauthUrl(), 200));
      return "two-factor-setup";
    }

    boolean success = twoFactorSetupService.confirm(user, code.trim());
    if (!success) {
      model.addAttribute("error", "验证码不正确，请重新输入");
      // 重新提供同一个 secret/otpauthUrl 供用户再次尝试
      var result = twoFactorSetupService.currentPending(user);
      if (result == null) {
        // 若不存在 pending，则重新生成一次
        result = twoFactorSetupService.enable(user);
      }
      model.addAttribute("secret", result.secret());
      model.addAttribute("otpauthUrl", result.otpauthUrl());
      model.addAttribute("qrCodeSvg", QrCodeSvgGenerator.generateSvg(result.otpauthUrl(), 200));
      return "two-factor-setup";
    }

    org.simplepoint.cloud.oauth.server.service.LoginSession.clear(request, response);
    return redirectTo(gateway, "/login");
  }

  /** Disable 2FA for the current user. */
  @PostMapping("/disable")
  public String disable(
      jakarta.servlet.http.HttpServletRequest request,
      jakarta.servlet.http.HttpServletResponse response,
      Authentication authentication,
      @RequestParam("password") String password,
      @RequestParam("code") String code,
      @RequestParam(name = "gateway", defaultValue = "false") boolean gateway) {
    if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
      return redirectTo(gateway, "/login");
    }
    twoFactorSetupService.disable(user, password, code);
    org.simplepoint.cloud.oauth.server.service.LoginSession.clear(request, response);
    return redirectTo(gateway, "/login");
  }

  private void addNavigationUrls(Model model, boolean gateway) {
    String prefix = gateway ? "/authorization" : "";
    String query = gateway ? "?gateway=true" : "";
    model.addAttribute("twoFactorCssUrl", prefix + "/two-factor.css");
    model.addAttribute("twoFactorEnableUrl", prefix + "/account/2fa/enable" + query);
    model.addAttribute("twoFactorConfirmUrl", prefix + "/account/2fa/confirm" + query);
    model.addAttribute("twoFactorDisableUrl", prefix + "/account/2fa/disable" + query);
  }

  private String redirectTo(boolean gateway, String path) {
    String prefix = gateway ? "/authorization" : "";
    String query = gateway && "/account/2fa".equals(path) ? "?gateway=true" : "";
    return "redirect:" + prefix + path + query;
  }
}
