/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.rbac.core.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.base.controller.BaseController;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.utils.StringUtil;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.rbac.authentication.mfa.TwoFactorSetupService;
import org.simplepoint.plugin.rbac.core.api.pojo.command.ChangePasswordCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.command.UserPictureUpdateCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.command.UserProfileUpdateCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.dto.UserRoleRelevanceDto;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.RoleRelevanceVo;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.UserPickerItem;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.entity.UserRoleRelevance;
import org.simplepoint.security.token.QrCodeSvgGenerator;
import org.simplepoint.security.token.VerificationCodeStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * REST controller for managing User entities in the RBAC (Role-Based Access Control) system. This
 * controller provides endpoints for retrieving, creating, updating, and deleting users.
 */
@RestController
@RequestMapping("/users")
@Tag(name = "用户管理", description = "用于管理系统中的用户")
public class UsersController extends BaseController<UserManagementService, User, String> {

  private static final int USER_PICKER_MAX_PAGE_SIZE = 50;

  private static final int TWO_FACTOR_QR_SIZE = 240;

  private static final long TWO_FACTOR_PENDING_TTL_SECONDS = 300L;

  private static final String EMAIL_VERIFY_TEMPLATE_CODE = "user.email_verification_code";

  private static final String USER_PICKER_ACCESS =
      "hasRole('Administrator') or hasAnyAuthority('system.accounts.view',"
          + " 'platform.accounts.view', 'tenants.create', 'tenants.edit', 'users.view')";

  private final ObjectProvider<VerificationCodeStore> verificationCodeStoreProvider;

  private final ObjectProvider<MailDispatchContract> mailDispatchContractProvider;

  private final ObjectProvider<SystemSettingContract> systemSettingContractProvider;

  private final ObjectProvider<TwoFactorSetupService> twoFactorSetupServiceProvider;

  /**
   * Constructs a UsersController with the specified service and optional security/mail providers.
   *
   * @param service The UserManagementService instance to be used.
   * @param verificationCodeStoreProvider optional verification-code store provider
   * @param mailDispatchContractProvider optional outbound mail contract provider
   * @param systemSettingContractProvider optional system settings contract provider
   * @param twoFactorSetupServiceProvider optional 2FA setup service provider
   */
  @Autowired
  public UsersController(
      final UserManagementService service,
      final ObjectProvider<VerificationCodeStore> verificationCodeStoreProvider,
      final ObjectProvider<MailDispatchContract> mailDispatchContractProvider,
      final ObjectProvider<SystemSettingContract> systemSettingContractProvider,
      final ObjectProvider<TwoFactorSetupService> twoFactorSetupServiceProvider) {
    super(service);
    this.verificationCodeStoreProvider = verificationCodeStoreProvider;
    this.mailDispatchContractProvider = mailDispatchContractProvider;
    this.systemSettingContractProvider = systemSettingContractProvider;
    this.twoFactorSetupServiceProvider = twoFactorSetupServiceProvider;
  }

  /**
   * Constructs a UsersController with only the core user management service.
   *
   * @param service The UserManagementService instance to be used.
   */
  public UsersController(final UserManagementService service) {
    this(service, null, null, null, null);
  }

  /**
   * Retrieves a paginated list of users based on the provided attributes and pageable parameters.
   *
   * @param attributes a map of attributes to filter the users
   * @param pageable the pagination and sorting information
   * @return a paginated response containing users that match the given attributes
   */
  @GetMapping
  @Operation(summary = "分页查询用户", description = "根据提供的属性和分页参数，检索用户的分页列表")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.view')")
  public Response<Page<User>> limit(
      @RequestParam Map<String, String> attributes, Pageable pageable) {
    return limit(service.limit(attributes, pageable), User.class);
  }

  /**
   * Searches enabled users for JSON-Schema user-picker fields. The service requires a meaningful
   * email or phone prefix, so this endpoint never serves as an unbounded user-directory listing.
   */
  @GetMapping("/picker/items")
  @Operation(summary = "搜索选人候选项", description = "按邮箱或手机号前缀分页搜索可选用户")
  @PreAuthorize(USER_PICKER_ACCESS)
  public Response<Page<UserPickerItem>> pickerItems(
      @RequestParam(name = "keyword", required = false) String keyword, Pageable pageable) {
    try {
      return ok(service.searchPickerItems(keyword, boundedPickerPageable(pageable)));
    } catch (IllegalArgumentException error) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST, "选人搜索参数无效，请检查搜索前缀与分页范围");
    }
  }

  /** Resolves persisted picker IDs without exposing a broad directory query. */
  @GetMapping("/picker/selected")
  @Operation(summary = "回显已选用户", description = "批量解析选人字段中已经保存的用户ID")
  @PreAuthorize(USER_PICKER_ACCESS)
  public Response<Collection<UserPickerItem>> selectedPickerItems(@RequestParam("ids") String ids) {
    try {
      return ok(service.resolvePickerItems(StringUtil.stringToSet(ids)));
    } catch (IllegalArgumentException error) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST, "已选用户回显参数无效，单次最多100个用户");
    }
  }

  /**
   * Adds a new user to the system.
   *
   * @param data the User object to be added
   * @return a response containing the added User object
   * @throws Exception if an error occurs during creation
   */
  @PostMapping
  @Operation(summary = "添加用户", description = "添加一个新的用户到系统中")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.member.add')")
  public Response<User> add(@RequestBody User data) throws Exception {
    throw new org.springframework.security.access.AccessDeniedException("请使用平台账号创建或租户成员邀请入口");
  }

  /**
   * Updates an existing user in the system.
   *
   * @param data the User object with updated information
   * @return a response containing the updated User object
   */
  @PutMapping
  @Operation(summary = "修改用户", description = "修改一个已存在的用户信息")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.member.edit')")
  public Response<User> modify(@RequestBody User data) {
    return ok(service.modifyById(data));
  }

  /**
   * Deletes one or more users identified by their IDs.
   *
   * @param ids a comma-separated string of user IDs to be deleted
   * @return a response indicating the success of the deletion operation
   */
  @DeleteMapping
  @Operation(summary = "删除用户", description = "根据提供的用户ID集合，删除一个或多个用户")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.member.remove')")
  public Response<Set<String>> remove(@RequestParam("ids") String ids) {
    Set<String> idSet = StringUtil.stringToSet(ids);
    service.removeByIds(idSet);
    return ok(idSet);
  }

  /**
   * Retrieves a collection of role authorities associated with a specific userId.
   *
   * @param userId The userId to filter the role authorities.
   * @return A response containing a collection of role authorities for the given userId.
   */
  @GetMapping("/authorized")
  @Operation(summary = "获取用户角色权限", description = "根据用户名获取该用户")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.config.role')")
  public Response<Collection<String>> authorized(@RequestParam("userId") String userId) {
    return ok(service.authorized(userId));
  }

  /**
   * Authorize user roles based on the provided UserRoleRelevance.
   *
   * @param dto The RoleSelectDto containing role information.
   * @return A collection of UserRoleRelevance entities after authorization.
   */
  @PostMapping("/authorize")
  @Operation(summary = "授权角色用户关联关系", description = "根据一组角色")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.config.role')")
  public Response<Collection<UserRoleRelevance>> authorize(@RequestBody UserRoleRelevanceDto dto) {
    try {
      return ok(service.authorize(dto));
    } catch (IllegalArgumentException exception) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST, "角色分配不符合当前成员、租户或批量限制");
    }
  }

  /**
   * Cancel the authorization of user roles based on the provided UserRoleRelevance.
   *
   * @param dto The RoleSelectDto containing role information.
   * @return A response indicating the success of the unauthorization operation.
   */
  @PostMapping("/unauthorized")
  @Operation(summary = "取消授权角色用户关联关系", description = "根据角色用户关联关系取消授权")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.config.role')")
  public Response<Void> unauthorized(@RequestBody UserRoleRelevanceDto dto) {
    try {
      service.unauthorized(dto);
    } catch (IllegalArgumentException exception) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST, "角色分配不符合当前成员、租户或批量限制");
    }
    return Response.okay();
  }

  /**
   * @ Get Mapping.
   */
  @GetMapping("/role-candidates")
  @Operation(summary = "获取用户管理可分配角色列表", description = "获取用户管理中可分配的角色列表，始终使用默认租户范围")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.config.role')")
  public Response<Page<Map<String, Object>>> roleCandidates(
      @RequestParam("userId") String userId,
      @RequestParam(value = "selected", required = false) Boolean selected,
      @RequestParam Map<String, String> attributes,
      Pageable pageable) {
    var filters = new java.util.LinkedHashMap<>(attributes);
    filters.remove("userId");
    filters.remove("selected");
    return ok(
        service.roleCandidates(userId, selected, filters, pageable).map(RoleRelevanceVo::project));
  }

  /** Returns the candidate contract only after authorizing the target member. */
  @GetMapping("/role-candidates/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('users.config.role')")
  public Response<Object> roleCandidatesSchema(@RequestParam("userId") String userId) {
    return ok(service.roleCandidatesSchema(userId));
  }

  /**
   * Changes the password for the currently authenticated user.
   *
   * @param command the change-password command with current, new, and confirm passwords
   * @return an empty success response
   */
  @PostMapping("/change-password")
  @Operation(summary = "修改当前用户密码", description = "验证旧密码后，将当前用户密码修改为新密码")
  @PreAuthorize("isAuthenticated()")
  public Response<Void> changePassword(@RequestBody ChangePasswordCommand command) {
    service.changePassword(currentUserId(), command);
    return Response.okay();
  }

  /** Returns the persisted profile of the currently authenticated user. */
  @GetMapping("/me")
  @Operation(summary = "查询当前用户资料", description = "返回当前登录用户可编辑的完整个人资料")
  @PreAuthorize("isAuthenticated()")
  public Response<User> currentProfile() {
    return ok(
        service
            .findByIdForAuthorization(currentUserId())
            .orElseThrow(() -> new IllegalArgumentException("用户不存在")));
  }

  /** Updates only the current user's personal profile fields. */
  @PutMapping("/me")
  @Operation(summary = "修改当前用户资料", description = "修改当前登录用户的个人资料和 OSS 头像")
  @PreAuthorize("isAuthenticated()")
  public Response<User> updateCurrentProfile(@RequestBody UserProfileUpdateCommand command) {
    return ok(service.updateCurrentProfile(currentUserId(), command));
  }

  /** Updates only the current user's profile picture. */
  @PutMapping("/me/picture")
  @Operation(summary = "修改当前用户头像", description = "仅更新当前登录用户的 OSS 头像，不覆盖其他个人资料")
  @PreAuthorize("isAuthenticated()")
  public Response<User> updateCurrentPicture(@RequestBody UserPictureUpdateCommand command) {
    return ok(service.updateCurrentPicture(currentUserId(), command.picture()));
  }

  /** Returns the current user's email verification status and whether outbound mail is ready. */
  @GetMapping("/me/email-verification/status")
  @Operation(summary = "查询当前用户邮箱验证状态", description = "返回当前用户的邮箱地址、是否已验证及系统发信服务就绪状态")
  @PreAuthorize("isAuthenticated()")
  public Response<EmailVerificationStatusResponse> emailVerificationStatus() {
    User user = requireCurrentUser();
    return ok(
        new EmailVerificationStatusResponse(
            user.getEmail(),
            Boolean.TRUE.equals(user.getEmailVerified()),
            isMailConfigured()));
  }

  /** Issues and emails a 6-digit verification code to the authenticated user's configured email. */
  @PostMapping("/me/email-verification/send")
  @Operation(summary = "发送当前用户邮箱验证码", description = "向当前用户已绑定的邮箱发送 6 位数字验证码")
  @PreAuthorize("isAuthenticated()")
  public Response<EmailVerificationSendResponse> sendEmailVerificationCode() {
    User user = requireCurrentUser();
    String email = user.getEmail();
    if (email == null || email.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先在个人资料中填写邮箱地址");
    }
    if (Boolean.TRUE.equals(user.getEmailVerified())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前邮箱已完成验证，无需重复验证");
    }
    VerificationCodeStore codeStore =
        verificationCodeStoreProvider == null ? null : verificationCodeStoreProvider.getIfAvailable();
    MailDispatchContract mailContract =
        mailDispatchContractProvider == null ? null : mailDispatchContractProvider.getIfAvailable();
    if (codeStore == null || mailContract == null || !safeIsMailConfigured(mailContract)) {
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "邮件服务尚未配置，请联系系统管理员配置发信邮箱");
    }
    VerificationCodeStore.IssuedCode issued;
    try {
      issued = codeStore.issue(VerificationCodeStore.Purpose.USER_EMAIL_VERIFY, email);
    } catch (VerificationCodeStore.CooldownActiveException ex) {
      throw new ResponseStatusException(
          HttpStatus.TOO_MANY_REQUESTS,
          "验证码发送过于频繁，请 " + ex.remainingSeconds() + " 秒后再试");
    }
    long expiresMinutes = Math.max(1L, issued.expiresInSeconds() / 60L);
    MailSendResult result;
    try {
      result =
          mailContract.sendSystemMail(
              new SystemMailDispatchRequest(
                  null,
                  EMAIL_VERIFY_TEMPLATE_CODE,
                  Map.of(
                      "code", issued.code(),
                      "expiresMinutes", String.valueOf(expiresMinutes),
                      "appName", "SimplePoint"),
                  List.of(email.trim()),
                  List.of(),
                  List.of(),
                  null,
                  null,
                  null,
                  null,
                  null,
                  MailPriority.HIGH,
                  "user.email_verification",
                  user.getId(),
                  null));
    } catch (RuntimeException ex) {
      codeStore.clear(VerificationCodeStore.Purpose.USER_EMAIL_VERIFY, email);
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "邮箱验证码发送失败，请稍后重试或联系系统管理员");
    }
    if (result == null || result.status() == MailMessageStatus.FAILED) {
      codeStore.clear(VerificationCodeStore.Purpose.USER_EMAIL_VERIFY, email);
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "邮箱验证码发送失败，请稍后重试或联系系统管理员");
    }
    return ok(
        new EmailVerificationSendResponse(
            VerificationCodeStore.maskEmail(email),
            issued.expiresInSeconds(),
            issued.cooldownSeconds()));
  }

  /** Verifies the 6-digit email verification code and marks the current user's email verified. */
  @PostMapping("/me/email-verification/confirm")
  @Operation(summary = "确认验证当前用户邮箱", description = "校验邮箱验证码并将用户邮箱标记为已验证")
  @PreAuthorize("isAuthenticated()")
  public Response<User> confirmEmailVerification(
      @RequestBody final VerificationCodeConfirmRequest request) {
    User user = requireCurrentUser();
    String email = user.getEmail();
    if (email == null || email.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前账号尚未绑定邮箱");
    }
    if (request == null || request.code() == null || request.code().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入 6 位邮箱验证码");
    }
    VerificationCodeStore codeStore =
        verificationCodeStoreProvider == null ? null : verificationCodeStoreProvider.getIfAvailable();
    if (codeStore == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "验证码服务暂不可用");
    }
    boolean verified =
        codeStore.verifyAndConsume(
            VerificationCodeStore.Purpose.USER_EMAIL_VERIFY, email, request.code().trim());
    if (!verified) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "验证码错误或已过期，请检查后重试");
    }
    return ok(service.markEmailVerified(user.getId(), email));
  }

  /** Returns current user 2FA enrollment state combined with platform-wide enforcement policy. */
  @GetMapping("/me/2fa/status")
  @Operation(summary = "查询当前用户 2FA 状态与强制策略", description = "返回用户是否已启用 2FA 及平台是否强制要求开启")
  @PreAuthorize("isAuthenticated()")
  public Response<TwoFactorStatusResponse> twoFactorStatus() {
    User user = requireCurrentUser();
    boolean enabled = Boolean.TRUE.equals(user.getTwoFactorEnabled());
    boolean enforced = isTwoFactorEnforced();
    TwoFactorSetupService setupService =
        twoFactorSetupServiceProvider == null ? null : twoFactorSetupServiceProvider.getIfAvailable();
    boolean pending = !enabled && setupService != null && setupService.currentPending(user) != null;
    return ok(new TwoFactorStatusResponse(enabled, enforced, enforced && !enabled, pending));
  }

  /** Initializes an inline TOTP 2FA setup challenge with a server-rendered SVG QR code. */
  @PostMapping("/me/2fa/setup")
  @Operation(summary = "初始化当前用户 2FA 绑定", description = "生成 TOTP 密钥、otpauth URI 与内联 SVG 二维码")
  @PreAuthorize("isAuthenticated()")
  public Response<TwoFactorSetupResponse> setupTwoFactor() {
    User user = requireCurrentUser();
    if (Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前账号已开启两步验证");
    }
    TwoFactorSetupService setupService =
        twoFactorSetupServiceProvider == null ? null : twoFactorSetupServiceProvider.getIfAvailable();
    if (setupService == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "两步验证配置服务暂不可用");
    }
    TwoFactorSetupService.EnableResult result;
    try {
      result = setupService.enable(user);
    } catch (org.springframework.security.authentication.BadCredentialsException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前账号暂无法初始化两步验证");
    }
    String qrSvg = QrCodeSvgGenerator.generateSvg(result.otpauthUrl(), TWO_FACTOR_QR_SIZE);
    return ok(
        new TwoFactorSetupResponse(
            result.secret(), result.otpauthUrl(), qrSvg, TWO_FACTOR_PENDING_TTL_SECONDS));
  }

  /** Verifies the first TOTP code and enables 2FA for the authenticated user. */
  @PostMapping("/me/2fa/confirm")
  @Operation(summary = "确认启用当前用户 2FA", description = "校验 6 位动态口令并激活两步验证")
  @PreAuthorize("isAuthenticated()")
  public Response<TwoFactorConfirmResponse> confirmTwoFactor(
      @RequestBody final VerificationCodeConfirmRequest request) {
    User user = requireCurrentUser();
    if (request == null || request.code() == null || request.code().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入 6 位动态验证码");
    }
    TwoFactorSetupService setupService =
        twoFactorSetupServiceProvider == null ? null : twoFactorSetupServiceProvider.getIfAvailable();
    if (setupService == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "两步验证配置服务暂不可用");
    }
    boolean confirmed;
    try {
      confirmed = setupService.confirm(user, request.code().trim());
    } catch (org.springframework.security.authentication.LockedException ex) {
      throw new ResponseStatusException(
          HttpStatus.TOO_MANY_REQUESTS, "两步验证尝试过于频繁，请稍后再试");
    }
    if (!confirmed) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "两步验证码错误或绑定已过期，请重试");
    }
    return ok(new TwoFactorConfirmResponse(true, false));
  }

  /** Disables TOTP 2FA after verifying current password and TOTP code unless platform-enforced. */
  @PostMapping("/me/2fa/disable")
  @Operation(summary = "关闭当前用户 2FA", description = "校验当前登录密码和 6 位动态口令后关闭两步验证")
  @PreAuthorize("isAuthenticated()")
  public Response<TwoFactorStatusResponse> disableTwoFactor(
      @RequestBody final TwoFactorDisableRequest request) {
    User user = requireCurrentUser();
    if (isTwoFactorEnforced()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "系统已开启强制两步验证策略，当前不允许关闭两步验证");
    }
    if (!Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
      return ok(new TwoFactorStatusResponse(false, false, false, false));
    }
    if (request == null
        || request.password() == null
        || request.password().isBlank()
        || request.code() == null
        || request.code().trim().length() != 6) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入当前登录密码和 6 位动态验证码");
    }
    TwoFactorSetupService setupService =
        twoFactorSetupServiceProvider == null ? null : twoFactorSetupServiceProvider.getIfAvailable();
    if (setupService == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "两步验证配置服务暂不可用");
    }
    try {
      setupService.disable(user, request.password(), request.code().trim());
    } catch (org.springframework.security.authentication.LockedException ex) {
      throw new ResponseStatusException(
          HttpStatus.TOO_MANY_REQUESTS, "验证失败次数过多，请稍后再试");
    } catch (org.springframework.security.authentication.BadCredentialsException ex) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "当前登录密码或 6 位动态验证码不正确，请检查后重试");
    }
    return ok(new TwoFactorStatusResponse(false, false, false, false));
  }

  private User requireCurrentUser() {
    return service
        .findByIdForAuthorization(currentUserId())
        .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
  }

  private boolean isMailConfigured() {
    MailDispatchContract contract =
        mailDispatchContractProvider == null ? null : mailDispatchContractProvider.getIfAvailable();
    return safeIsMailConfigured(contract);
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

  /** Status payload for the authenticated user's email verification card. */
  public record EmailVerificationStatusResponse(
      String email, boolean emailVerified, boolean mailConfigured) {}

  /** Metadata returned after issuing and emailing an email verification code. */
  public record EmailVerificationSendResponse(
      String maskedEmail, long expiresInSeconds, long cooldownSeconds) {}

  /** Single 6-digit verification code confirmation request body. */
  public record VerificationCodeConfirmRequest(String code) {}

  /** Password + 6-digit TOTP code verification payload to disable 2FA. */
  public record TwoFactorDisableRequest(String password, String code) {}

  /** Combined 2FA enrollment and enforcement status for the authenticated user. */
  public record TwoFactorStatusResponse(
      boolean twoFactorEnabled,
      boolean twoFactorEnforced,
      boolean twoFactorSetupRequired,
      boolean pending) {}

  /** Inline TOTP setup challenge payload including server-rendered SVG QR code. */
  public record TwoFactorSetupResponse(
      String secret, String otpauthUrl, String qrCodeSvg, long expiresInSeconds) {}

  /** Confirmation result after enabling 2FA inline. */
  public record TwoFactorConfirmResponse(boolean twoFactorEnabled, boolean requiresRelogin) {}

  private String currentUserId() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated()) {
      throw new IllegalStateException("当前未认证用户");
    }
    if (auth.getPrincipal() instanceof User user && user.getId() != null) {
      return user.getId();
    }
    return auth.getName();
  }

  private Pageable boundedPickerPageable(Pageable pageable) {
    int page = Math.max(0, pageable.getPageNumber());
    int size = Math.min(Math.max(1, pageable.getPageSize()), USER_PICKER_MAX_PAGE_SIZE);
    return PageRequest.of(page, size);
  }
}
