/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.oidc;

import static org.springframework.security.oauth2.jwt.JwtClaimNames.SUB;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.simplepoint.cloud.oauth.server.expansion.oidc.AbstractOidcUserInfoAuthentication;
import org.simplepoint.core.oidc.OidcScopes;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.security.entity.User;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Default implementation for OpenID Connect (OIDC) UserInfo authentication.
 * 默认的 OpenID Connect (OIDC) 用户信息认证实现
 */
public class OpenidOidcUserInfoAuthentication extends AbstractOidcUserInfoAuthentication {


  private final ObjectProvider<SystemSettingContract> systemSettingContractProvider;

  /**
   * Constructs a default implementation of OIDC user info authentication.
   * Calls the superclass constructor to initialize the user service dependency.
   *
   * <p>构造 OIDC 用户信息认证的默认实现
   * 调用父类构造方法以初始化用户服务依赖</p>
   *
   * @param usersService The service responsible for managing user information.
   *                     用户服务，负责管理用户信息
   */
  public OpenidOidcUserInfoAuthentication(
      final UserManagementService usersService
  ) {
    this(usersService, null);
  }

  /**
   * Constructs OIDC user info authentication with optional system settings policy lookup.
   *
   * @param usersService user management service
   * @param systemSettingContractProvider optional system settings contract provider
   */
  public OpenidOidcUserInfoAuthentication(
      final UserManagementService usersService,
      final ObjectProvider<SystemSettingContract> systemSettingContractProvider
  ) {
    super(usersService);
    this.systemSettingContractProvider = systemSettingContractProvider;
  }


  /**
   * Applies the authentication context to extract OIDC user information.
   * 应用认证上下文以提取 OIDC 用户信息
   *
   * @param context the authentication context 认证上下文
   * @return OIDC user information OIDC 用户信息
   */
  @Override
  public OidcUserInfo apply(OidcUserInfoAuthenticationContext context) {
    var claims = new LinkedHashMap<String, Object>();
    // Retrieve authentication token from the context
    // 从上下文中获取认证令牌
    OidcUserInfoAuthenticationToken authentication = context.getAuthentication();
    // Extract JWT authentication token
    // 提取 JWT 认证令牌
    JwtAuthenticationToken principal = (JwtAuthenticationToken) authentication.getPrincipal();
    if (principal != null) {
      claims.put(SUB, principal.getName());
      Collection<GrantedAuthority> scopeAuthorities = principal.getAuthorities();
      if (scopeAuthorities.contains(OidcScopes.getScopeAuthority(OidcScopes.OPENID))) {
        Optional<User> user = loadUser(principal.getName());
        if (user.isPresent()) {
          claims.put(SUB, user.get().getId());
          setClaims(claims, user.get(), principal);
        }
      }
    }

    // Construct OIDC user information from token claims
    // 从令牌声明构造 OIDC 用户信息
    return new OidcUserInfo(claims);
  }

  private Optional<User> loadUser(String subject) {
    if (subject == null || subject.isBlank()) {
      return Optional.empty();
    }
    Optional<User> user = usersService.findByIdForAuthorization(subject);
    if (user.isPresent()) {
      return user;
    }
    try {
      UserDetails userDetails = usersService.loadUserByUsername(subject);
      return userDetails instanceof User loaded ? Optional.of(loaded) : Optional.empty();
    } catch (UsernameNotFoundException ex) {
      return Optional.empty();
    }
  }

  private void setClaims(Map<String, Object> claims, User user, JwtAuthenticationToken principal) {
    Collection<GrantedAuthority> authorities = principal.getAuthorities();
    if (authorities.contains(OidcScopes.getScopeAuthority(OidcScopes.PROFILE))) {
      // A profile-scoped name must not expose email unless the separate email scope permits it.
      claims.put("name", org.simplepoint.security.identity.UserDisplayName.fullName(user));
      claims.put("given_name", user.getGivenName());
      claims.put("family_name", user.getFamilyName());
      claims.put("middle_name", user.getMiddleName());
      claims.put("nickname", user.getNickname());
      claims.put("preferred_username", user.getUsername());
      if (user.getPicture() != null && !user.getPicture().isBlank()) {
        claims.put("picture", user.getPicture());
      }
      boolean twoFactorEnabled = Boolean.TRUE.equals(user.getTwoFactorEnabled());
      boolean twoFactorEnforced = isTwoFactorEnforced();
      claims.put("twoFactorEnabled", twoFactorEnabled);
      claims.put("twoFactorEnforced", twoFactorEnforced);
      claims.put("twoFactorSetupRequired", twoFactorEnforced && !twoFactorEnabled);
    }

    if (authorities.contains(OidcScopes.getScopeAuthority(OidcScopes.EMAIL))) {
      claims.put(OidcScopes.EMAIL, user.getEmail());
      claims.put("email_verified", user.getEmailVerified());
    }

    if (authorities.contains(OidcScopes.getScopeAuthority(OidcScopes.ADDRESS))) {
      claims.put(OidcScopes.ADDRESS, user.getAddress());
    }

    if (authorities.contains(OidcScopes.getScopeAuthority(OidcScopes.PHONE))) {
      claims.put("phone_number", user.getPhoneNumber());
      claims.put("phone_number_verified", user.getPhoneNumberVerified());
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
}
