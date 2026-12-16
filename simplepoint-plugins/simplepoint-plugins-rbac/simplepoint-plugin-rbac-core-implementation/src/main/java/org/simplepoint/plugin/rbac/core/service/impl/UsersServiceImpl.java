/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.rbac.core.service.impl;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.authority.RoleGrantedAuthority;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.plugin.auditing.logging.api.pojo.command.ResourceGrantLogRecordCommand;
import org.simplepoint.plugin.auditing.logging.api.service.ResourceGrantLogRemoteService;
import org.simplepoint.plugin.rbac.core.api.pojo.command.ChangePasswordCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.command.UserProfileUpdateCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.dto.UserRoleRelevanceDto;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.RoleRelevanceVo;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.UserPickerItem;
import org.simplepoint.plugin.rbac.core.api.repository.RoleRepository;
import org.simplepoint.plugin.rbac.core.api.repository.UserRepository;
import org.simplepoint.plugin.rbac.core.api.repository.UserRoleRelevanceRepository;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.plugin.rbac.core.service.configuration.SystemUserBootstrap;
import org.simplepoint.plugin.rbac.tenant.api.entity.Tenant;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantUserRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.PersonalTenantProvisioningService;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.security.entity.Role;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.entity.UserRoleRelevance;
import org.simplepoint.security.identity.UserDisplayName;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service implementation class for managing User entities
 * in the RBAC (Role-Based Access Control) system.
 * This class extends BaseServiceImpl to inherit common CRUD operations and implements both
 * UserManagementService and UserDetailsService interfaces to handle user-specific operations and
 * authentication-related logic.
 */
@Slf4j
@Service
public class UsersServiceImpl extends BaseServiceImpl<UserRepository, User, String>
    implements UserManagementService, SystemUserBootstrap {

  private static final int USER_PICKER_MIN_SEARCH_LENGTH = 3;
  private static final int USER_PICKER_MAX_SELECTED_IDS = 100;

  private final UserRoleRelevanceRepository userRoleRelevanceRepository;
  private final TenantRepository tenantRepository;
  private final TenantUserRelevanceRepository tenantUserRelevanceRepository;
  private final RoleRepository roleRepository;
  private final ResourceAuthorizationVersionService resourceAuthorizationVersionService;
  private final ResourceGrantLogRemoteService resourceGrantLogRemoteService;
  private final PersonalTenantProvisioningService personalTenants;
  private final UserRoleCandidateQuery roleCandidateQuery;
  private final UserPickerQuery pickerQuery;

  private final jakarta.persistence.EntityManager permissionEntityManager;

  /**
     * Optional password encoder for encrypting user passwords.
     * If no encoder is configured, passwords will not be encrypted.
     */
  private final PasswordEncoder passwordEncoder;

  /**
   * Constructs a UsersServiceImpl with the specified repository and optional metadata sync service.
   *
   * @param passwordEncoder the optional PasswordEncoder for encrypting user passwords
   * @param usersRepository the repository used for user operations
   * @param detailsProviderService the access control service for managing resource grants
   * @param userRoleRelevanceRepository the repository for managing UserRoleRelevance entities
   */
  public UsersServiceImpl(
      final PasswordEncoder passwordEncoder,
      final UserRepository usersRepository,
      final DetailsProviderService detailsProviderService,
      final UserRoleRelevanceRepository userRoleRelevanceRepository,
      @Autowired(required = false) final TenantRepository tenantRepository,
      @Autowired(required = false)
          final TenantUserRelevanceRepository tenantUserRelevanceRepository,
      final RoleRepository roleRepository,
      final ResourceAuthorizationVersionService resourceAuthorizationVersionService,
      final ResourceGrantLogRemoteService resourceGrantLogRemoteService,
      final PersonalTenantProvisioningService personalTenants,
      final UserRoleCandidateQuery roleCandidateQuery,
      final UserPickerQuery pickerQuery,
      final jakarta.persistence.EntityManager permissionEntityManager) {
    super(usersRepository, detailsProviderService);
    this.passwordEncoder = passwordEncoder;
    this.userRoleRelevanceRepository = userRoleRelevanceRepository;
    this.tenantRepository = tenantRepository;
    this.tenantUserRelevanceRepository = tenantUserRelevanceRepository;
    this.roleRepository = roleRepository;
    this.pickerQuery = pickerQuery;
    this.resourceAuthorizationVersionService = resourceAuthorizationVersionService;
    this.resourceGrantLogRemoteService = resourceGrantLogRemoteService;
    this.personalTenants = personalTenants;
    this.roleCandidateQuery = roleCandidateQuery;
    this.permissionEntityManager = permissionEntityManager;
  }



  private String permissionTenant() {
    if (currentTenantId() == null && AuthorizationScopeGuards.isGlobalAdministrator(getAuthorizationContext())) {
      return null;
    }
    return resolveCurrentTenantScope();
  }

  @Override
  protected boolean isDataScopeApplicable() {
    return permissionTenant() != null;
  }

  @Override
  protected boolean useInheritedDataScope() {
    return false;
  }

  /** User scope is defined by membership in this tenant, never the global account's audit organization. */
  @Override
  protected org.simplepoint.core.datascopeannotation.DataScopeCondition buildDefaultDataScopeCondition() {
    String tenantId = permissionTenant();
    if (tenantId == null || tenantId.isBlank()) {
      return super.buildDefaultDataScopeCondition();
    }
    var context = getAuthorizationContext();
    var rule = context == null ? null : context.activeDataScope();
    Set<String> allowed;
    if (rule == null || "ALL".equals(rule.type())) {
      allowed = currentTenantUserIds(tenantId);
    } else if (!rule.expressions().isEmpty()) {
      allowed = expressionMemberIds(tenantId, rule);
    } else {
      allowed =
          new LinkedHashSet<>(
              tenantUserRelevanceRepository.authorizedForScope(
                  tenantId,
                  rule.type(),
                  rule.departmentIds().isEmpty()
                      ? Set.of("__no_department__")
                      : rule.departmentIds(),
                  context.getUserId(),
                  rule.includeSelf()));
    }
    return new org.simplepoint.core.datascopeannotation.DataScopeCondition("CUSTOM", "id", "id",
        context == null ? null : context.getUserId(), allowed, false);
  }

  @Override
  protected boolean isAccessible(User user) {
    if (user == null) {
      return false;
    }
    String tenantId = permissionTenant();
    if (tenantId == null || tenantId.isBlank()) {
      return super.isAccessible(user);
    }
    var context = getAuthorizationContext();
    var rule = context.activeDataScope();
    if (rule == null || rule.expressions().isEmpty()) {
      return buildDefaultDataScopeCondition().getDeptIds().contains(user.getId());
    }
    var member = tenantUserRelevanceRepository.findByTenantIdAndUserIdAndDeletedAtIsNull(tenantId, user.getId()).orElse(null);
    if (member == null) {
      return false;
    }
    boolean self = user.getId().equals(context.getUserId());
    boolean builtin =
        switch (rule.type()) {
          case "ALL" -> true;
          case "SELF" -> self;
          case "CUSTOM", "DEPT", "DEPT_AND_BELOW" ->
              member.getOrgId() != null && rule.departmentIds().contains(member.getOrgId())
                  || rule.includeSelf() && self;
          default -> false;
        };
    if (builtin) {
      return true;
    }
    return rule.condition("orgId", "userId", context).getExpressions().stream()
        .anyMatch(
            node ->
                org.simplepoint.core.permission.PermissionExpressionEvaluator.matches(
                    node,
                    field ->
                    switch (field) {
                      case "orgId" -> member.getOrgId();
                      case "enabled" -> member.getEnabled() == null || member.getEnabled();
                      case "userId" -> user.getId();
                      case "name" -> UserDisplayName.display(user);
                      default -> permissionFieldValue(user, field);
                    }));
  }

  private Set<String> expressionMemberIds(String tenantId, org.simplepoint.core.ResourceDataScope rule) {
    var cb = permissionEntityManager.getCriteriaBuilder();
    var query = cb.createQuery(String.class);
    var member = query.from(org.simplepoint.plugin.rbac.tenant.api.entity.TenantUserRelevance.class);
    var user = query.from(User.class);
    var fields = new java.util.LinkedHashMap<String, jakarta.persistence.criteria.Expression<?>>();
    permissionEntityManager.getMetamodel().entity(User.class).getAttributes()
        .forEach(attribute -> fields.put(attribute.getName(), user.get(attribute.getName())));
    fields.put("orgId", member.get("orgId"));
    fields.put("userId", member.get("userId"));
    fields.put("enabled", cb.coalesce(member.<Boolean>get("enabled"), true));
    fields.put("name", UserDisplayName.expression(cb, user));
    var policy =
        org.simplepoint.data.jpa.DataScopePredicates.compile(
            rule.condition("orgId", "userId", getAuthorizationContext()), fields, cb);
    query
        .select(member.get("userId"))
        .where(
            cb.equal(member.get("tenantId"), tenantId),
            cb.isNull(member.get("deletedAt")),
            cb.equal(member.get("userId"), user.get("id")),
            cb.isNull(user.get("deletedAt")),
            policy);
    return new LinkedHashSet<>(permissionEntityManager.createQuery(query).getResultList());
  }

  @Override
  public Optional<User> findByIdForAuthorization(String userId) {
    return getRepository().findByIdForAuthorization(userId);
  }

  @Override
  public Collection<User> findAllByIdsForAuthorization(Collection<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return List.of();
    }
    LinkedHashSet<String> normalizedIds = userIds.stream()
        .map(this::trimToNull)
        .filter(Objects::nonNull)
        .collect(Collectors.toCollection(LinkedHashSet::new));
    if (normalizedIds.isEmpty()) {
      return List.of();
    }
    return getRepository().findAllByIdsForAuthorization(normalizedIds);
  }

  @Override
  public Page<UserPickerItem> searchPickerItems(String keyword, Pageable pageable) {
    String normalizedKeyword = trimToNull(keyword);
    if (normalizedKeyword == null || normalizedKeyword.length() < USER_PICKER_MIN_SEARCH_LENGTH) {
      return Page.empty(pageable);
    }
    return pickerQuery.search(normalizedKeyword, pageable);
  }

  @Override
  public Collection<UserPickerItem> resolvePickerItems(Collection<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return List.of();
    }
    LinkedHashSet<String> normalizedIds = userIds.stream()
        .map(this::trimToNull)
        .filter(Objects::nonNull)
        .collect(Collectors.toCollection(LinkedHashSet::new));
    if (normalizedIds.size() > USER_PICKER_MAX_SELECTED_IDS) {
      throw new IllegalArgumentException("单次最多回显 100 个用户");
    }
    if (normalizedIds.isEmpty()) {
      return List.of();
    }
    Map<String, UserPickerItem> itemsById = pickerQuery.selected(normalizedIds)
        .stream()
        .collect(Collectors.toMap(UserPickerItem::id, item -> item));
    return normalizedIds.stream()
        .map(itemsById::get)
        .filter(Objects::nonNull)
        .toList();
  }


  /**
     * Loads a user by their username for authentication purposes.
     * This method retrieves the user from the repository and sets their roles as authorities.
     *
     * @param subject the email/phone of the user to load
     * @return the User object with populated authorities
     * @throws UsernameNotFoundException if no user or multiple
     *                                   users are found with the given username
     */
  @Override
  @Transactional(rollbackFor = Exception.class)
  public UserDetails loadUserByUsername(String subject) throws UsernameNotFoundException {
    var user = loadUserByPhoneOrEmail(subject);
    if (user == null) {
      log.warn("User not found: {}", subject);
      throw new UsernameNotFoundException("User not found: " + subject);
    }
    personalTenants.ensureForUser(user.getId());
    return user;
  }

  /**
     * Loads roles associated with the given username.
     *
     * @param tenantId the tenant ID to which the user belongs
     * @param userId   the username of the user
     * @return a list of role authorities assigned to the user
     */
  @Override
  public Collection<RoleGrantedAuthority> loadRolesByUserId(String tenantId, String userId) {
    return getRepository().loadRolesByUserId(tenantId, userId);
  }

  /**
   * Loads resources associated with the given roles.
   *
   * @param roleIds a list of role ids
   * @return resource codes granted to the specified roles
   */
  @Override
  public Collection<String> loadResourcesInRoleIds(List<String> roleIds) {
    return getRepository().loadResourcesInRoleIds(roleIds);
  }

  /**
     * Adds a new user to the system.
     * This method validates the uniqueness of the username and
     * optionally encrypts the user's password
     * if a PasswordEncoder is configured.
     *
     * @param entity the User object to add
     * @param <S>    the type of the User entity
     * @return the added User object
     */
  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends User> S create(S entity) {
    if (Boolean.TRUE.equals(entity.getSuperAdmin())) {
      throw new AccessDeniedException("普通账号创建接口不能授予超级管理员");
    }
    AuthorizationContext context = getAuthorizationContext();
    if (context != null
        && (context.getScopeType() != org.simplepoint.core.AuthorizationScopeType.PLATFORM
            || (!Boolean.TRUE.equals(context.getIsAdministrator())
                && !context.getResources().contains("platform.accounts.create")))) {
      throw new AccessDeniedException("租户请通过成员邀请入口添加已有账号");
    }
    S created = createAccount(entity);
    personalTenants.ensureForUser(created.getId());
    return created;
  }

  @Override
  @Transactional
  public List<User> create(Collection<User> entities) {
    return entities.stream().map(this::create).toList();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public User createBootstrapAccount(User account) {
    if (org.springframework.web.context.request.RequestContextHolder.getRequestAttributes() != null
        || getAuthorizationContext() != null) {
      throw new AccessDeniedException("System account bootstrap is unavailable in request contexts");
    }
    boolean root = Boolean.TRUE.equals(account.getSuperAdmin());
    User created = createAccount(account);
    if (root) {
      // Trusted startup configuration only; commit account and configured root identity atomically.
      created.setSuperAdmin(true);
      created = getRepository().save(created);
    }
    return created;
  }

  private <S extends User> S createAccount(S entity) {
    entity.setSuperAdmin(false);
    entity.setAuthorizationVersion(0L);
    entity.setTwoFactorSecret(null);
    entity.setTwoFactorEnabled(false);
    entity.setPicture(normalizePicture(entity.getPicture()));
    entity.setPassword(passwordEncoder.encode(entity.getPassword()));
    return super.create(entity);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends User> User modifyById(S entity) {
    throw new AccessDeniedException("全局账号请通过平台账号管理修改；个人资料请使用个人设置接口");
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public User updateCurrentProfile(String userId, UserProfileUpdateCommand command) {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("当前用户不能为空");
    }
    if (command == null) {
      throw new IllegalArgumentException("个人资料不能为空");
    }
    String name = UserDisplayName.text(command.getName());
    if (name != null && name.codePointCount(0, name.length()) > 100) {
      throw new IllegalArgumentException("姓名不能超过 100 个字符");
    }
    User user = getRepository().findByIdForAuthorization(userId)
        .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
    if (command.isNameProvided()) {
      user.setName(name);
    }
    user.setNickname(trimToNull(command.getNickname()));
    String nextEmail = trimToNull(command.getEmail());
    String previousEmail = trimToNull(user.getEmail());
    user.setEmail(nextEmail);
    if (nextEmail == null || previousEmail == null || !nextEmail.equalsIgnoreCase(previousEmail)) {
      user.setEmailVerified(false);
    }
    String nextPhone = trimToNull(command.getPhoneNumber());
    String previousPhone = trimToNull(user.getPhoneNumber());
    user.setPhoneNumber(nextPhone);
    if (nextPhone == null || previousPhone == null || !nextPhone.equals(previousPhone)) {
      user.setPhoneNumberVerified(false);
    }
    user.setPicture(normalizePicture(command.getPicture()));
    user.setAddress(trimToNull(command.getAddress()));
    user.setBirthdate(command.getBirthdate());
    user.setFamilyName(trimToNull(command.getFamilyName()));
    user.setGivenName(trimToNull(command.getGivenName()));
    user.setMiddleName(trimToNull(command.getMiddleName()));
    user.setGender(trimToNull(command.getGender()));
    user.setProfile(trimToNull(command.getProfile()));
    user.setWebsite(trimToNull(command.getWebsite()));
    user.setLocale(trimToNull(command.getLocale()));
    user.setZoneinfo(trimToNull(command.getZoneinfo()));
    return getRepository().updateById(user);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public User updateCurrentPicture(String userId, String picture) {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("当前用户不能为空");
    }
    String normalized = normalizePicture(picture);
    if (getRepository().updateCurrentPicture(userId, normalized, Instant.now()) != 1) {
      throw new IllegalArgumentException("用户不存在");
    }
    return getRepository().findByIdForAuthorization(userId)
        .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public User markEmailVerified(String userId, String expectedEmail) {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("当前用户不能为空");
    }
    String normalizedExpected = trimToNull(expectedEmail);
    if (normalizedExpected == null) {
      throw new IllegalArgumentException("邮箱不能为空");
    }
    User user = getRepository().findByIdForAuthorization(userId)
        .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
    String currentEmail = trimToNull(user.getEmail());
    if (currentEmail == null || !currentEmail.equalsIgnoreCase(normalizedExpected)) {
      throw new IllegalArgumentException("待验证邮箱与当前账号绑定邮箱不一致");
    }
    user.setEmailVerified(true);
    return getRepository().updateById(user);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public User markPhoneVerified(String userId, String expectedPhone) {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("当前用户不能为空");
    }
    String normalizedExpected = trimToNull(expectedPhone);
    if (normalizedExpected == null) {
      throw new IllegalArgumentException("手机号不能为空");
    }
    User user = getRepository().findByIdForAuthorization(userId)
        .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
    String currentPhone = trimToNull(user.getPhoneNumber());
    if (currentPhone == null || !currentPhone.equals(normalizedExpected)) {
      throw new IllegalArgumentException("待验证手机号与当前账号绑定手机号不一致");
    }
    user.setPhoneNumberVerified(true);
    return getRepository().updateById(user);
  }

  private String normalizePicture(String picture) {
    String normalized = trimToNull(picture);
    if (normalized == null) {
      return null;
    }
    if (normalized.startsWith("/common/object-storage/images/")
        || normalized.startsWith("https://")
        || normalized.startsWith("http://")) {
      return normalized;
    }
    throw new IllegalArgumentException("头像必须使用 OSS 图片地址");
  }

  private String trimToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void removeByIds(Collection<String> ids) {
    requireTenantOwnerOrAdministratorIfTenantScoped();
    String tenantId = currentTenantId();
    if (tenantId == null || tenantId.isBlank()) {
      throw new AccessDeniedException("成员操作需要明确租户");
    }
    validateUsersBelongToCurrentTenant(ids);
    var tenant = tenantRepository.findById(tenantId).orElseThrow();
    if (ids.contains(tenant.getOwnerId())) {
      throw new AccessDeniedException("不能移除租户所有者，请先转移所有权");
    }
    for (String userId : ids) {
      var roleIds = new HashSet<>(getRepository().authorized(tenantId, userId));
      if (!roleIds.isEmpty()) {
        userRoleRelevanceRepository.unauthorized(tenantId, userId, roleIds);
      }
    }
    tenantUserRelevanceRepository.unauthorized(tenantId, new HashSet<>(ids));
    refreshCurrentTenantAuthorizationVersion();
  }

  @Override
  @Transactional
  public void removeById(String id) {
    removeByIds(List.of(id));
  }

  @Override
  public void removeAll() {
    throw new AccessDeniedException("不支持全局删除账号");
  }


  @Override
  public Collection<String> authorized(String userId) {
    requireTenantOwnerOrAdministratorIfTenantScoped();
    return getRepository().authorized(resolveCurrentTenantScope(), userId);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public Collection<UserRoleRelevance> authorize(UserRoleRelevanceDto dto) {
    requireTenantOwnerOrAdministratorIfTenantScoped();
    validateUserBelongsToCurrentTenant(dto.getUserId());
    Set<String> roleIds = dto.getRoleIds() == null ? Set.of() : dto.getRoleIds();
    validateRoleBatch(roleIds);
    if (roleIds.isEmpty()) {
      return List.of();
    }
    validateRolesBelongToCurrentTenant(roleIds);
    String tenantScope = resolveCurrentTenantScope();
    var existing = userRoleRelevanceRepository.findAllByTenantIdAndUserIdAndRoleIdIn(tenantScope, dto.getUserId(), roleIds);
    Set<UserRoleRelevance> authorities = new HashSet<>(roleIds.size());
    for (String roleId : roleIds) {
      if (existing.stream().anyMatch(item -> roleId.equals(item.getRoleId()) && item.getDeletedAt() == null)) {
        continue;
      }
      UserRoleRelevance relevance = existing.stream().filter(item -> roleId.equals(item.getRoleId()))
          .findFirst().orElseGet(UserRoleRelevance::new);
      relevance.setDeletedAt(null);
      relevance.setUserId(dto.getUserId());
      relevance.setRoleId(roleId);
      relevance.setTenantId(tenantScope);
      authorities.add(relevance);
    }
    if (authorities.isEmpty()) {
      return List.of();
    }
    Collection<UserRoleRelevance> saved = userRoleRelevanceRepository.saveAll(authorities);
    refreshCurrentTenantAuthorizationVersion();
    recordResourceGrantChange("AUTHORIZE", dto);
    return saved;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void unauthorized(UserRoleRelevanceDto dto) {
    requireTenantOwnerOrAdministratorIfTenantScoped();
    validateUserBelongsToCurrentTenant(dto.getUserId());
    Set<String> roleIds = dto.getRoleIds() == null ? Set.of() : dto.getRoleIds();
    validateRoleBatch(roleIds);
    if (roleIds.isEmpty()) {
      return;
    }
    validateRolesBelongToCurrentTenant(roleIds);
    userRoleRelevanceRepository.unauthorized(resolveCurrentTenantScope(), dto.getUserId(), roleIds);
    refreshCurrentTenantAuthorizationVersion();
    recordResourceGrantChange("UNAUTHORIZE", dto);
  }

  @Override
  public Page<RoleRelevanceVo> roleCandidates(Pageable pageable) {
    requireTenantOwnerOrAdministratorIfTenantScoped();
    return roleRepository.roleSelectItems(resolveCurrentTenantScope(), pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<RoleRelevanceVo> roleCandidates(String userId, Boolean selected, Map<String, String> filters, Pageable pageable) {
    requireRoleAssignmentMember(userId);
    return roleCandidateQuery.list(resolveCurrentTenantScope(), userId, selected, filters, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public Object roleCandidatesSchema(String userId) {
    requireRoleAssignmentMember(userId);
    return getTableSchemaProvider().schema(RoleRelevanceVo.class, getAuthorizationContext());
  }

  private void requireRoleAssignmentMember(String userId) {
    var context = getAuthorizationContext();
    if (context == null || context.getScopeType() == org.simplepoint.core.AuthorizationScopeType.PERSONAL) {
      throw new AccessDeniedException("个人空间不支持租户角色分配");
    }
    requireTenantOwnerOrAdministratorIfTenantScoped();
    roleCandidateQuery.requireMember(resolveCurrentTenantScope(), userId);
  }

  private void validateRoleBatch(Set<String> roleIds) {
    if (roleIds.size() > 100 || roleIds.stream().anyMatch(id -> id == null || id.isBlank())) {
      throw new IllegalArgumentException("每次只能分配或移除最多 100 个有效角色");
    }
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void changePassword(String userId, ChangePasswordCommand command) {
    if (command.getCurrentPassword() == null || command.getCurrentPassword().isBlank()) {
      throw new IllegalArgumentException("当前密码不能为空");
    }
    if (command.getNewPassword() == null || command.getNewPassword().isBlank()) {
      throw new IllegalArgumentException("新密码不能为空");
    }
    if (command.getNewPassword().length() < 6) {
      throw new IllegalArgumentException("新密码长度不能少于 6 位");
    }
    if (!Objects.equals(command.getNewPassword(), command.getConfirmPassword())) {
      throw new IllegalArgumentException("新密码与确认密码不一致");
    }
    User user = findById(userId)
        .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
    if (!passwordEncoder.matches(command.getCurrentPassword(), user.getPassword())) {
      throw new AccessDeniedException("当前密码不正确");
    }
    user.setPassword(passwordEncoder.encode(command.getNewPassword()));
    super.modifyById(user);
  }

  @Override
  public User loadUserByPhoneOrEmail(String phoneOrEmail) {
    return userRoleRelevanceRepository.loadUserByPhoneOrEmail(phoneOrEmail);
  }

  private void validateRolesBelongToCurrentTenant(Set<String> roleIds) {
    if (roleIds == null || roleIds.isEmpty()) {
      return;
    }
    String tenantId = resolveCurrentTenantScope();
    Set<String> currentTenantRoleIds = roleRepository.findAllByIds(roleIds).stream()
        .filter(Objects::nonNull)
        .filter(role -> role.getDeletedAt() == null)
        .filter(role -> Objects.equals(role.getTenantId(), tenantId))
        .map(Role::getId)
        .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    if (currentTenantRoleIds.size() == roleIds.size()) {
      return;
    }
    LinkedHashSet<String> invalidRoleIds = new LinkedHashSet<>(roleIds);
    invalidRoleIds.removeAll(currentTenantRoleIds);
    throw new IllegalArgumentException("角色不存在或不属于当前租户: " + String.join(",", invalidRoleIds));
  }

  private void validateUserBelongsToCurrentTenant(String userId) {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("用户ID不能为空");
    }
    String tenantId = resolveCurrentTenantScope();
    if (tenantId == null || tenantId.isBlank()) {
      return;
    }
    roleCandidateQuery.requireMember(tenantId, userId);
  }

  private void validateUsersBelongToCurrentTenant(Collection<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return;
    }
    String tenantId = resolveCurrentTenantScope();
    if (tenantId == null || tenantId.isBlank()) {
      return;
    }
    Set<String> currentTenantUserIds = currentTenantUserIds(tenantId);
    LinkedHashSet<String> invalidUserIds = userIds.stream()
        .filter(userId -> userId != null && !userId.isBlank())
        .filter(userId -> !currentTenantUserIds.contains(userId))
        .collect(Collectors.toCollection(LinkedHashSet::new));
    if (!invalidUserIds.isEmpty()) {
      throw new IllegalArgumentException("用户不存在或不属于当前租户: " + String.join(",", invalidUserIds));
    }
  }

  private Set<String> currentTenantUserIds(String tenantId) {
    if (tenantId == null || tenantId.isBlank() || tenantUserRelevanceRepository == null) {
      return Set.of();
    }
    return tenantUserRelevanceRepository.authorized(tenantId).stream()
        .filter(userId -> userId != null && !userId.isBlank())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private void requireTenantOwnerOrAdministratorIfTenantScoped() {
    String tenantId = resolveCurrentTenantScope();
    if (tenantId == null || tenantId.isBlank()) {
      return;
    }
    AuthorizationContext ctx = getAuthorizationContext();
    if (Boolean.TRUE.equals(ctx.getIsAdministrator())) {
      return;
    }
    var tenant = tenantRepository.findById(tenantId)
        .orElseThrow(() -> new IllegalArgumentException("租户不存在"));
    if (tenant.getTenantType() == org.simplepoint.plugin.rbac.tenant.api.entity.TenantType.PERSONAL) {
      throw new AccessDeniedException("个人空间不支持租户角色分配");
    }
    if (!AuthorizationScopeGuards.isTenantManager(ctx, tenant.getOwnerId())) {
      throw new AccessDeniedException("仅租户所有者或租户管理员可以为成员分配当前租户角色");
    }
  }

  private String resolveCurrentTenantScope() {
    String tenantId = currentTenantId();
    if (tenantId != null && !tenantId.isBlank()) {
      return tenantId;
    }
    if (tenantRepository == null) {
      return null;
    }
    var ctx = getAuthorizationContext();
    String userId = ctx != null ? ctx.getUserId() : null;
    if (userId == null || userId.isBlank()) {
      return null;
    }
    return tenantRepository.findPersonalTenantByOwnerId(userId)
        .map(Tenant::getId)
        .orElse(null);
  }

  private void refreshCurrentTenantAuthorizationVersion() {
    String tenantId = resolveCurrentTenantScope();
    if (tenantId == null || tenantId.isBlank()) {
      return;
    }
    resourceAuthorizationVersionService.refreshTenant(tenantId);
  }

  private void recordResourceGrantChange(String action, UserRoleRelevanceDto dto) {
    AuthorizationContext authorizationContext = getAuthorizationContext();
    if (authorizationContext == null || authorizationContext.getUserId() == null || authorizationContext.getUserId().isBlank()) {
      return;
    }

    Set<String> roleIds = dto.getRoleIds() == null ? Set.of() : dto.getRoleIds();
    ResourceGrantLogRecordCommand command = new ResourceGrantLogRecordCommand();
    command.setChangedAt(Instant.now());
    command.setChangeType("USER_ROLE");
    command.setAction(action);
    command.setSubjectType("USER");
    command.setSubjectId(dto.getUserId());
    command.setSubjectLabel(resolveUserLabel(dto.getUserId()));
    command.setTargetType("ROLE");
    command.setTargetSummary(resolveRoleSummary(roleIds));
    command.setTargetCount(roleIds.size());
    command.setOperatorId(authorizationContext.getUserId());
    command.setTenantId(resolveCurrentTenantScope());
    command.setContextId(authorizationContext.getContextId());
    command.setSourceService("common");
    command.setDescription(
        action
            + " USER_ROLE ["
            + command.getSubjectLabel()
            + "] -> ["
            + command.getTargetSummary()
            + "]");
    resourceGrantLogRemoteService.record(command);
  }

  private String resolveUserLabel(String userId) {
    return findById(userId)
        .map(UserDisplayName::display)
        .orElse("用户信息不可用");
  }

  private String resolveRoleSummary(Set<String> roleIds) {
    if (roleIds == null || roleIds.isEmpty()) {
      return "";
    }
    LinkedHashSet<String> labels = roleRepository.findAllByIds(roleIds).stream()
        .filter(Objects::nonNull)
        .map(role -> firstNonBlank(role.getAuthority(), role.getRoleName(), role.getId()))
        .filter(label -> label != null && !label.isBlank())
        .collect(Collectors.toCollection(LinkedHashSet::new));
    if (labels.isEmpty()) {
      labels.addAll(roleIds);
    }
    return String.join(",", labels);
  }

  private String firstNonBlank(String... values) {
    if (values == null) {
      return null;
    }
    for (String value : values) {
      if (value != null && !value.isBlank()) {
        return value;
      }
    }
    return null;
  }

}
