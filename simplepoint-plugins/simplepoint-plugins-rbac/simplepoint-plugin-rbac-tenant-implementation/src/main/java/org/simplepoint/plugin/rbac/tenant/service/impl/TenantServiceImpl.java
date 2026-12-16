package org.simplepoint.plugin.rbac.tenant.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.authority.RoleGrantedAuthority;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.plugin.rbac.tenant.api.constants.TenantContextIds;
import org.simplepoint.plugin.rbac.tenant.api.entity.Tenant;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantPackageRelevance;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResourceMode;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantUserRelevance;
import org.simplepoint.plugin.rbac.tenant.api.error.TenantPackageException;
import org.simplepoint.plugin.rbac.tenant.api.pojo.command.TenantProfileUpdateCommand;
import org.simplepoint.plugin.rbac.tenant.api.pojo.dto.TenantPackagesRelevanceDto;
import org.simplepoint.plugin.rbac.tenant.api.pojo.dto.TenantUsersRelevanceDto;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantPackageRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantUserRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.PersonalTenantProvisioningService;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantResourceProvisioningService;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantService;
import org.simplepoint.plugin.rbac.tenant.api.vo.NamedTenantVo;
import org.simplepoint.plugin.rbac.tenant.api.vo.TenantContextType;
import org.simplepoint.plugin.rbac.tenant.api.vo.UserRelevanceVo;
import org.simplepoint.security.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tenant service implementation. */
@Service
public class TenantServiceImpl extends BaseServiceImpl<TenantRepository, Tenant, String>
    implements TenantService {

  private final TenantPackageRelevanceRepository tenantPackageRelevanceRepository;
  private final TenantUserRelevanceRepository tenantUserRelevanceRepository;
  private final ResourceAuthorizationVersionService resourceAuthorizationVersionService;
  private final UserManagementService usersService;
  private final PersonalTenantProvisioningService personalTenants;
  private final TenantUserCandidateQuery userCandidateQuery;
  private final TenantResourceProvisioningService resourceProvisioning;

  /** Tenant Service Impl. */
  public TenantServiceImpl(
      TenantRepository repository,
      DetailsProviderService detailsProviderService,
      TenantPackageRelevanceRepository tenantPackageRelevanceRepository,
      TenantUserRelevanceRepository tenantUserRelevanceRepository,
      ResourceAuthorizationVersionService resourceAuthorizationVersionService,
      UserManagementService usersService,
      PersonalTenantProvisioningService personalTenants,
      TenantUserCandidateQuery userCandidateQuery,
      TenantResourceProvisioningService resourceProvisioning) {
    super(repository, detailsProviderService);
    this.tenantPackageRelevanceRepository = tenantPackageRelevanceRepository;
    this.tenantUserRelevanceRepository = tenantUserRelevanceRepository;
    this.resourceAuthorizationVersionService = resourceAuthorizationVersionService;
    this.usersService = usersService;
    this.personalTenants = personalTenants;
    this.userCandidateQuery = userCandidateQuery;
    this.resourceProvisioning = resourceProvisioning;
  }

  @Override
  protected Set<Map<String, Object>> getButtonDeclarationsSchema(Class<Tenant> domainClass) {
    var context = getAuthorizationContext();
    boolean administrator =
        context != null
            && context.getScopeType() == AuthorizationScopeType.PLATFORM
            && AuthorizationScopeGuards.isPlatformAdministrator(context);
    return super.getButtonDeclarationsSchema(domainClass).stream()
        .filter(button -> administrator || !"config.package".equals(button.get("key")))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  @Override
  protected boolean isDataScopeApplicable() {
    return false;
  }

  @Override
  public <S extends Tenant> Page<S> limit(Map<String, String> attributes, Pageable pageable) {
    if (isSuperAdministrator()) {
      return decorateTenantOwners(super.limit(attributes, pageable));
    }
    Set<String> tenantIds =
        getCurrentUserTenants().stream()
            .map(NamedTenantVo::tenantId)
            .filter(id -> id != null && !id.isBlank())
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return decorateTenantOwners(super.limitInScope(attributes, "id", tenantIds, pageable));
  }

  @Override
  public Optional<Tenant> findById(String id) {
    Optional<Tenant> tenant = super.findById(id);
    if (tenant.isEmpty()) {
      return Optional.empty();
    }
    if (isSuperAdministrator()) {
      decorateTenantOwners(List.of(tenant.get()));
      return tenant;
    }
    final Authentication authentication = getRequiredAuthentication();
    if (!getRepository().hasUser(id, authentication.getName())) {
      return Optional.empty();
    }
    decorateTenantOwners(List.of(tenant.get()));
    return tenant;
  }

  @Override
  public Set<NamedTenantVo> getTenantsByUserId(String userId) {
    return getRepository().getTenantsByUserId(userId);
  }

  @Override
  public Set<NamedTenantVo> getCurrentUserTenants() {
    Authentication authentication = getRequiredAuthentication();
    final Tenant personalTenant = ensurePersonalTenantExists(authentication.getName());
    Set<NamedTenantVo> tenants = new LinkedHashSet<>();
    if (hasSystemAccess(authentication)) {
      tenants.add(
          new NamedTenantVo(TenantContextIds.SYSTEM, "系统工作台", TenantContextType.SYSTEM));
    }
    if (hasPlatformAccess(authentication)) {
      tenants.add(
          new NamedTenantVo(TenantContextIds.PLATFORM, "平台工作台", TenantContextType.PLATFORM));
    }
    tenants.addAll(this.getTenantsByUserId(authentication.getName()));
    if (personalTenant != null) {
      tenants.add(
          new NamedTenantVo(
              personalTenant.getId(),
              personalTenant.getName(),
              personalTenant.getTenantType(),
              personalTenant.getLogo()));
    }
    return tenants;
  }

  @Override
  public Tenant getCurrentTenantProfile() {
    String tenantId = requireActiveTenantId();
    Tenant tenant = findById(tenantId).orElseThrow(() -> new AccessDeniedException("无权访问当前租户资料"));
    tenant.setProfileEditable(canManageTenantProfile(tenant));
    decorateOwnerCapabilities(tenant);
    return tenant;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public Tenant updateCurrentTenantProfile(TenantProfileUpdateCommand command) {
    if (command == null) {
      throw new IllegalArgumentException("租户资料不能为空");
    }
    String tenantId = requireActiveTenantId();
    Tenant tenant = findById(tenantId).orElseThrow(() -> new AccessDeniedException("无权访问当前租户资料"));
    if (!canManageTenantProfile(tenant)) {
      throw new AccessDeniedException("仅租户所有者或租户管理员可以修改租户资料");
    }
    String name = trimToNull(command.getName());
    if (name == null) {
      throw new IllegalArgumentException("租户名称不能为空");
    }
    if (name.length() > 128) {
      throw new IllegalArgumentException("租户名称不能超过 128 个字符");
    }
    if (getRepository().existsByNameAndIdNot(name, tenantId)) {
      throw new IllegalArgumentException("租户名称已存在");
    }
    String description = trimToNull(command.getDescription());
    if (description != null && description.length() > 512) {
      throw new IllegalArgumentException("租户描述不能超过 512 个字符");
    }
    tenant.setName(name);
    tenant.setDescription(description);
    tenant.setLogo(normalizeOssImage(command.getLogo(), "租户 Logo"));
    tenant.setBackgroundImage(normalizeOssImage(command.getBackgroundImage(), "租户背景图片"));
    Tenant updated = getRepository().updateById(tenant);
    decorateTenantOwners(List.of(updated));
    updated.setProfileEditable(true);
    decorateOwnerCapabilities(updated);
    return updated;
  }

  @Override
  public Collection<RoleGrantedAuthority> getCurrentUserRoles(String tenantId) {
    Authentication authentication = getRequiredAuthentication();
    String resolvedTenantId = resolveRequestedTenantId(tenantId, authentication);
    return loadEffectiveRoles(resolvedTenantId, authentication.getName());
  }

  @Override
  public String calculateAuthorizationContextId(String tenantId, String roleId) {
    Authentication authentication = getRequiredAuthentication();
    String resolvedTenantId = resolveRequestedTenantId(tenantId, authentication);
    String normalizedRoleId = trimToNull(roleId);
    if (normalizedRoleId != null) {
      boolean roleAllowed =
          loadEffectiveRoles(resolvedTenantId, authentication.getName()).stream()
              .anyMatch(role -> normalizedRoleId.equals(role.getId()));
      if (!roleAllowed) {
        throw new AccessDeniedException("当前用户未拥有指定角色");
      }
    }
    Long authorizationVersion = 0L;
    if (resolvedTenantId != null && !resolvedTenantId.isBlank()) {
      authorizationVersion = getRepository().getTenantAuthorizationVersion(resolvedTenantId);
    }
    if (authorizationVersion == null) {
      authorizationVersion = 0L;
    }
    String requestedTrimmed = trimToNull(tenantId);
    String contextBucket =
        TenantContextIds.SYSTEM.equals(requestedTrimmed)
            ? TenantContextIds.SYSTEM
            : resolvedTenantId != null ? resolvedTenantId : "";
    return sha256(
        contextBucket
            + ":"
            + authentication.getName()
            + ":"
            + authorizationVersion
            + (normalizedRoleId == null ? "" : ":" + normalizedRoleId));
  }

  private String resolveRequestedTenantId(String tenantId, Authentication authentication) {
    String trimmed = trimToNull(tenantId);
    if (TenantContextIds.SYSTEM.equals(trimmed)) {
      if (!hasSystemAccess(authentication)) {
        throw new AccessDeniedException("仅系统管理员或授权系统运维人员可以进入系统工作台");
      }
      return null;
    }
    if (TenantContextIds.PLATFORM.equals(trimmed)) {
      if (!hasPlatformAccess(authentication)) {
        throw new AccessDeniedException("仅平台管理员或授权平台人员可以进入平台工作台");
      }
      return null;
    }
    String normalizedTenantId = normalizeTenantId(tenantId);
    if (normalizedTenantId != null
        && !getRepository().hasUser(normalizedTenantId, authentication.getName())) {
      throw new AccessDeniedException("当前用户未加入指定租户");
    }
    return normalizedTenantId == null
        ? Optional.ofNullable(ensurePersonalTenantExists(authentication.getName()))
            .map(Tenant::getId)
            .orElse(null)
        : normalizedTenantId;
  }

  private String normalizeTenantId(String tenantId) {
    if (tenantId == null) {
      return null;
    }
    String trimmed = tenantId.trim();
    if (trimmed.isEmpty() || "default".equals(trimmed)) {
      return null;
    }
    return trimmed;
  }

  @Override
  public Collection<String> authorizedPackages(String tenantId) {
    throw new TenantPackageException(TenantPackageException.Code.LEGACY_ASSIGNMENT_RETIRED);
  }

  @Override
  public Page<UserRelevanceVo> ownerItems(String keyword, Pageable pageable) {
    String normalizedKeyword = normalizeKeyword(keyword);
    return normalizedKeyword == null
        ? tenantUserRelevanceRepository.items(pageable)
        : tenantUserRelevanceRepository.searchItems(normalizedKeyword, pageable);
  }

  @Override
  public Page<UserRelevanceVo> userItems(String tenantId, String keyword, Pageable pageable) {
    String normalizedKeyword = normalizeKeyword(keyword);
    return userItems(
        tenantId,
        null,
        normalizedKeyword == null ? Map.of() : Map.of("keyword", normalizedKeyword),
        pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<UserRelevanceVo> userItems(
      String tenantId, Boolean selected, Map<String, String> filters, Pageable pageable) {
    Tenant tenant = requireTenantMemberManager(tenantId);
    return userCandidateQuery.list(tenant, selected, filters, pageable);
  }

  @Override
  public Map<String, Object> userItemsSchema(String tenantId) {
    requireTenantMemberManager(tenantId);
    return getTableSchemaProvider().schema(UserRelevanceVo.class, getAuthorizationContext());
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Boolean> userManagementCapabilities(String tenantId) {
    try {
      requireTenantMemberManager(tenantId);
      return Map.of("canConfigureMembers", true);
    } catch (AccessDeniedException | IllegalArgumentException unavailable) {
      // A missing/inaccessible tenant and an ineligible manager have the same capability response.
      return Map.of("canConfigureMembers", false);
    }
  }

  private String normalizeKeyword(String keyword) {
    if (keyword == null) {
      return null;
    }
    String normalized = keyword.trim();
    return normalized.isEmpty() ? null : normalized;
  }

  @Override
  public Collection<String> authorizedUsers(String tenantId) {
    Tenant tenant = requireTenantMemberManager(tenantId);
    LinkedHashSet<String> userIds =
        new LinkedHashSet<>(tenantUserRelevanceRepository.authorized(tenant.getId()));
    if (tenant.getOwnerId() != null && !tenant.getOwnerId().isBlank()) {
      userIds.add(tenant.getOwnerId());
    }
    return userIds;
  }

  @Override
  public Collection<String> resolveActiveMemberIds(
      final String tenantId, final Collection<String> userIds) {
    Tenant tenant = requireDirectoryValidationTenant(tenantId);
    Set<String> requested = normalizeCodes(userIds);
    if (requested.size() > 50) {
      throw new IllegalArgumentException("每次最多校验 50 个租户成员");
    }
    return requested.isEmpty()
        ? Set.of()
        : getRepository().resolveActiveUserIds(tenant.getId(), requested);
  }

  @Override
  public Collection<String> resolveActiveRoleAuthorities(
      final String tenantId, final Collection<String> authorities) {
    Tenant tenant = requireDirectoryValidationTenant(tenantId);
    Set<String> requested = normalizeCodes(authorities);
    if (requested.size() > 50) {
      throw new IllegalArgumentException("每次最多校验 50 个租户角色");
    }
    return requested.isEmpty()
        ? Set.of()
        : getRepository().resolveActiveRoleAuthorities(tenant.getId(), requested);
  }

  @Override
  public Collection<String> resolveActiveRoleMemberIds(
      String tenantId, Collection<String> authorities, String afterUserId, int limit) {
    Authentication authentication = getRequiredAuthentication();
    if (!isAdministrator(authentication) && !isServiceRouterCaller(authentication)) {
      throw new AccessDeniedException("仅内部服务可以解析角色通知接收人");
    }
    Tenant tenant = requireTenant(tenantId);
    Set<String> requested = normalizeCodes(authorities);
    String after = trimToNull(afterUserId);
    if (requested.size() > 50
        || limit < 1
        || limit > 200
        || (after != null && after.length() > 64)) {
      throw new IllegalArgumentException("每次最多解析 50 个角色、200 个接收人，游标长度不能超过 64");
    }
    return requested.isEmpty()
        ? List.of()
        : getRepository()
            .resolveActiveRoleMemberIds(
                tenant.getId(),
                requested,
                after,
                org.springframework.data.domain.PageRequest.of(0, limit));
  }

  private Tenant requireDirectoryValidationTenant(final String tenantId) {
    Tenant tenant = requireTenant(tenantId);
    Authentication authentication = getRequiredAuthentication();
    if (!isAdministrator(authentication)
        && !isServiceRouterCaller(authentication)
        && getRepository()
            .resolveActiveUserIds(tenant.getId(), Set.of(authentication.getName()))
            .isEmpty()) {
      throw new AccessDeniedException("当前用户未加入指定租户");
    }
    return tenant;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public Collection<TenantPackageRelevance> authorizePackages(TenantPackagesRelevanceDto dto) {
    throw new TenantPackageException(TenantPackageException.Code.LEGACY_ASSIGNMENT_RETIRED);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void unauthorizedPackages(String tenantId, Set<String> packageCodes) {
    throw new TenantPackageException(TenantPackageException.Code.LEGACY_ASSIGNMENT_RETIRED);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public Collection<TenantUserRelevance> authorizeUsers(TenantUsersRelevanceDto dto) {
    final Tenant tenant = requireTenantMemberManager(dto.getTenantId());
    Set<String> userIds = normalizeCodes(dto.getUserIds());
    if (userIds.size() > 100) {
      throw new IllegalArgumentException("每次最多配置100个成员");
    }
    if (userIds.isEmpty()) {
      return List.of();
    }
    validateUsersExist(userIds);

    Map<String, TenantUserRelevance> existing =
        tenantUserRelevanceRepository.findAllByTenantIdAndUserIdIn(tenant.getId(), userIds).stream()
            .collect(Collectors.toMap(TenantUserRelevance::getUserId, relation -> relation));
    LinkedHashSet<TenantUserRelevance> relations = new LinkedHashSet<>();
    for (String userId : userIds) {
      TenantUserRelevance relevance = existing.get(userId);
      if (relevance != null && relevance.getDeletedAt() == null) {
        continue;
      }
      if (relevance == null) {
        relevance = new TenantUserRelevance();
      }
      relevance.setDeletedAt(null);
      relevance.setOrgId(null);
      relevance.setEnabled(true);
      relevance.setTenantId(tenant.getId());
      relevance.setUserId(userId);
      relations.add(relevance);
    }

    if (relations.isEmpty()) {
      return List.of();
    }

    Collection<TenantUserRelevance> saved = tenantUserRelevanceRepository.saveAll(relations);
    resourceAuthorizationVersionService.refreshTenant(tenant.getId());
    return saved;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void unauthorizedUsers(String tenantId, Set<String> userIds) {
    Tenant tenant = requireTenantMemberManager(tenantId);
    Set<String> normalizedUserIds = normalizeCodes(userIds);
    if (normalizedUserIds.size() > 100) {
      throw new IllegalArgumentException("每次最多配置100个成员");
    }
    if (normalizedUserIds.isEmpty()) {
      return;
    }
    if (tenant.getOwnerId() != null && normalizedUserIds.contains(tenant.getOwnerId())) {
      throw new IllegalArgumentException("租户所有者不能移出租户成员");
    }
    tenantUserRelevanceRepository.unauthorized(tenant.getId(), normalizedUserIds);
    resourceAuthorizationVersionService.refreshTenant(tenant.getId());
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends Tenant> S create(S entity) {
    requirePlatformAdministrator();
    entity.setResourceMode(TenantResourceMode.PLATFORM);
    entity.setLogo(normalizeOssImage(entity.getLogo(), "租户 Logo"));
    entity.setBackgroundImage(normalizeOssImage(entity.getBackgroundImage(), "租户背景图片"));
    if (entity.getAuthorizationVersion() == null) {
      entity.setAuthorizationVersion(0L);
    }
    if (entity.getOwnerId() == null || entity.getOwnerId().isBlank()) {
      entity.setOwnerId(getRequiredAuthentication().getName());
    }
    validateUsersExist(Set.of(entity.getOwnerId()));
    S created = super.create(entity);
    ensureOwnerMembership(created.getId(), created.getOwnerId());
    resourceProvisioning.initialize(created.getId());
    return created;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public List<Tenant> create(Collection<Tenant> entities) {
    requirePlatformAdministrator();
    Objects.requireNonNull(entities, "tenants");
    // Every entry must pass the same owner and directory preparation as single creation.
    return entities.stream().map(this::create).toList();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends Tenant> Tenant modifyById(S entity) {
    requirePlatformAdministrator();
    Tenant current =
        super.findById(entity.getId()).orElseThrow(() -> new IllegalArgumentException("租户不存在"));
    entity.setResourceMode(current.getResourceMode());
    entity.setLogo(normalizeOssImage(entity.getLogo(), "租户 Logo"));
    entity.setBackgroundImage(normalizeOssImage(entity.getBackgroundImage(), "租户背景图片"));
    if (entity.getAuthorizationVersion() == null) {
      entity.setAuthorizationVersion(current.getAuthorizationVersion());
    }
    if (entity.getOwnerId() == null || entity.getOwnerId().isBlank()) {
      entity.setOwnerId(current.getOwnerId());
    }
    validateUsersExist(Set.of(entity.getOwnerId()));
    boolean ownerChanged = !Objects.equals(current.getOwnerId(), entity.getOwnerId());
    Tenant modified = super.modifyById(entity);
    boolean ownerMembershipAdded = ensureOwnerMembership(modified.getId(), modified.getOwnerId());
    if (ownerChanged || ownerMembershipAdded) {
      resourceAuthorizationVersionService.refreshTenant(modified.getId());
    }
    return modified;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void removeByIds(Collection<String> ids) {
    requirePlatformAdministrator();
    if (ids == null || ids.isEmpty()) {
      return;
    }
    tenantPackageRelevanceRepository.deleteAllByTenantIds(ids);
    tenantUserRelevanceRepository.deleteAllByTenantIds(ids);
    super.removeByIds(ids);
  }

  private static String sha256(String input) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));

      StringBuilder hexString = new StringBuilder();
      for (byte b : hash) {
        String hex = Integer.toHexString(0xff & b);
        if (hex.length() == 1) {
          hexString.append('0');
        }
        hexString.append(hex);
      }
      return hexString.toString();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private Authentication getRequiredAuthentication() {
    SecurityContext context = SecurityContextHolder.getContext();
    Authentication authentication = context == null ? null : context.getAuthentication();
    if (authentication == null
        || authentication.getName() == null
        || authentication.getName().isBlank()) {
      throw new IllegalStateException("当前未认证用户");
    }
    return authentication;
  }

  private Tenant requireTenantMemberManager(String tenantId) {
    Tenant tenant = requireTenant(tenantId);
    Authentication authentication = getRequiredAuthentication();
    if (tenant.getTenantType()
        == org.simplepoint.plugin.rbac.tenant.api.entity.TenantType.PERSONAL) {
      throw new AccessDeniedException("个人空间不支持组织成员管理");
    }
    AuthorizationContext context = getAuthorizationContext();
    if (!isAdministrator(authentication)
        && !Boolean.TRUE.equals(context == null ? null : context.getIsAdministrator())
        && context != null
        && context.getScopeType() != null
        && (context.getScopeType() == org.simplepoint.core.AuthorizationScopeType.PERSONAL
            || (context.getScopeType() == org.simplepoint.core.AuthorizationScopeType.TENANT
                && !Objects.equals(tenant.getId(), context.getAttribute("X-Tenant-Id"))))) {
      throw new AccessDeniedException("不能跨授权上下文配置租户成员");
    }
    if (AuthorizationScopeGuards.isTenantManager(context, tenant.getOwnerId())
        || isAdministrator(authentication)
        || isTenantAdmin(authentication)
        || Objects.equals(authentication.getName(), tenant.getOwnerId())) {
      return tenant;
    }
    throw new AccessDeniedException("仅管理员或租户所有者可以配置租户成员");
  }

  private Tenant requireTenant(String tenantId) {
    String requiredTenantId = requireTenantId(tenantId);
    return super.findById(requiredTenantId)
        .orElseThrow(() -> new IllegalArgumentException("租户不存在"));
  }

  private String resolveCurrentTenantScope() {
    String tenantId = currentTenantId();
    if (tenantId != null && !tenantId.isBlank()) {
      return tenantId;
    }
    Authentication authentication = getRequiredAuthentication();
    return resolveTenantId(null, authentication.getName());
  }

  private void requirePlatformAdministrator() {
    AuthorizationContext context = getAuthorizationContext();
    if (isSuperAdministrator()) {
      return;
    }
    AuthorizationScopeGuards.requirePlatformAdministrator(context);
  }

  private boolean isSuperAdministrator() {
    AuthorizationContext context = getAuthorizationContext();
    if (context != null && Boolean.TRUE.equals(context.getIsAdministrator())) {
      return true;
    }
    return isAdministrator(getRequiredAuthentication());
  }

  private boolean ensureOwnerMembership(String tenantId, String ownerId) {
    if (ownerId == null || ownerId.isBlank()) {
      return false;
    }
    Collection<String> authorizedUserIds = tenantUserRelevanceRepository.authorized(tenantId);
    Set<String> existingUserIds =
        new LinkedHashSet<>(authorizedUserIds == null ? List.of() : authorizedUserIds);
    if (existingUserIds.contains(ownerId)) {
      return false;
    }
    TenantUserRelevance relevance = new TenantUserRelevance();
    relevance.setTenantId(tenantId);
    relevance.setUserId(ownerId);
    tenantUserRelevanceRepository.saveAll(List.of(relevance));
    return true;
  }

  private Tenant ensurePersonalTenantExists(String userId) {
    return personalTenants.ensureForUser(userId);
  }

  private void validateUsersExist(Set<String> userIds) {
    Set<String> normalizedUserIds = normalizeCodes(userIds);
    if (normalizedUserIds.isEmpty()) {
      throw new IllegalArgumentException("用户ID不能为空");
    }
    Set<String> existingUserIds = tenantUserRelevanceRepository.existingUserIds(normalizedUserIds);
    if (existingUserIds.size() == normalizedUserIds.size()) {
      return;
    }
    LinkedHashSet<String> missingUserIds = new LinkedHashSet<>(normalizedUserIds);
    missingUserIds.removeAll(existingUserIds);
    throw new IllegalArgumentException("用户不存在: " + String.join(",", missingUserIds));
  }

  private static Set<String> normalizeCodes(Collection<String> codes) {
    if (codes == null || codes.isEmpty()) {
      return Set.of();
    }
    return codes.stream()
        .filter(code -> code != null && !code.isBlank())
        .collect(Collectors.toSet());
  }

  private Collection<RoleGrantedAuthority> loadEffectiveRoles(String tenantId, String userId) {
    Map<String, RoleGrantedAuthority> rolesById = new java.util.LinkedHashMap<>();
    usersService.loadRolesByUserId(tenantId, userId).stream()
        .filter(role -> role.getId() != null && !role.getId().isBlank())
        .forEach(role -> rolesById.putIfAbsent(role.getId(), role));
    if (tenantId != null && !tenantId.isBlank()) {
      usersService.loadRolesByUserId(null, userId).stream()
          .filter(role -> role.getId() != null && !role.getId().isBlank())
          .forEach(role -> rolesById.putIfAbsent(role.getId(), role));
    }
    return List.copyOf(rolesById.values());
  }

  private <S extends Tenant> Page<S> decorateTenantOwners(Page<S> page) {
    decorateTenantOwners(page.getContent());
    return page;
  }

  private void decorateTenantOwners(Collection<? extends Tenant> tenants) {
    if (tenants == null || tenants.isEmpty()) {
      return;
    }
    Set<String> ownerIds =
        tenants.stream()
            .map(Tenant::getOwnerId)
            .map(TenantServiceImpl::trimToNull)
            .filter(Objects::nonNull)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    if (ownerIds.isEmpty()) {
      return;
    }
    Collection<User> loadedOwners = usersService.findAllByIdsForAuthorization(ownerIds);
    Map<String, User> owners =
        Optional.ofNullable(loadedOwners).orElse(List.of()).stream()
            .filter(user -> user.getId() != null)
            .collect(Collectors.toMap(User::getId, user -> user, (left, right) -> left));
    tenants.forEach(
        tenant -> {
          User owner = owners.get(tenant.getOwnerId());
          if (owner == null) {
            return;
          }
          tenant.setOwnerName(resolveOwnerName(owner));
          tenant.setOwnerGender(owner.getGender());
          tenant.setOwnerPhoneNumber(owner.getPhoneNumber());
          tenant.setOwnerEmail(owner.getEmail());
          tenant.setOwnerPicture(owner.getPicture());
        });
  }

  private static String resolveOwnerName(User owner) {
    return org.simplepoint.security.identity.UserDisplayName.display(owner);
  }

  private String requireActiveTenantId() {
    String tenantId = trimToNull(currentTenantId());
    if (tenantId == null
        || TenantContextIds.SYSTEM.equals(tenantId)
        || TenantContextIds.PLATFORM.equals(tenantId)) {
      throw new AccessDeniedException("请先切换到具体租户后再访问租户资料");
    }
    return tenantId;
  }

  private void decorateOwnerCapabilities(Tenant tenant) {
    var context = getAuthorizationContext();
    boolean owner =
        context != null
            && Objects.equals(context.getUserId(), getRequiredAuthentication().getName())
            && Objects.equals(context.getUserId(), tenant.getOwnerId())
            && Objects.equals(context.getAttribute("X-Tenant-Id"), tenant.getId())
            && (context.getScopeType() == org.simplepoint.core.AuthorizationScopeType.TENANT
                    && tenant.getTenantType()
                        == org.simplepoint.plugin.rbac.tenant.api.entity.TenantType.ORGANIZATION
                || context.getScopeType() == org.simplepoint.core.AuthorizationScopeType.PERSONAL
                    && tenant.getTenantType()
                        == org.simplepoint.plugin.rbac.tenant.api.entity.TenantType.PERSONAL);
    // These are UI capabilities only; each resource/package operation revalidates database
    // ownership.
    tenant.setResourceManageable(owner);
    tenant.setPackageManageable(owner);
  }

  private boolean canManageTenantProfile(Tenant tenant) {
    Authentication authentication = getRequiredAuthentication();
    if (isSuperAdministrator() || Objects.equals(authentication.getName(), tenant.getOwnerId())) {
      return true;
    }
    AuthorizationContext context = getAuthorizationContext();
    return tenant.getTenantType()
            != org.simplepoint.plugin.rbac.tenant.api.entity.TenantType.PERSONAL
        && (AuthorizationScopeGuards.isTenantManager(context, tenant.getOwnerId())
            || isTenantAdmin(authentication));
  }

  private static String normalizeOssImage(String value, String label) {
    String normalized = trimToNull(value);
    if (normalized == null) {
      return null;
    }
    if (normalized.length() > 1024) {
      throw new IllegalArgumentException(label + " 地址不能超过 1024 个字符");
    }
    if (normalized.startsWith("/common/object-storage/images/")
        || normalized.startsWith("https://")
        || normalized.startsWith("http://")) {
      return normalized;
    }
    throw new IllegalArgumentException(label + " 必须使用 OSS 图片地址");
  }

  private static String trimToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String requireTenantId(String tenantId) {
    if (tenantId == null || tenantId.isBlank()) {
      throw new IllegalArgumentException("租户ID不能为空");
    }
    return tenantId;
  }

  private String resolveTenantId(String tenantId, String userId) {
    if (tenantId != null && !tenantId.isBlank()) {
      return tenantId;
    }

    // Prefer org tenants (sorted first) then personal tenant
    return getTenantsByUserId(userId).stream()
        .map(NamedTenantVo::tenantId)
        .filter(Objects::nonNull)
        .findFirst()
        .orElse(null);
  }

  private static boolean isAdministrator(Authentication authentication) {
    return authentication.getAuthorities().stream()
        .anyMatch(authority -> "ROLE_Administrator".equals(authority.getAuthority()));
  }

  private static boolean isServiceRouterCaller(Authentication authentication) {
    return org.simplepoint.core.security.ServiceClientIdentity.authenticatedClientId(authentication)
        .isPresent();
  }

  private static boolean hasSystemAccess(Authentication authentication) {
    return isAdministrator(authentication)
        || authentication.getAuthorities().stream()
            .anyMatch(authority -> "system.access".equals(authority.getAuthority()));
  }

  private static boolean hasPlatformAccess(Authentication authentication) {
    return isAdministrator(authentication)
        || authentication.getAuthorities().stream()
            .anyMatch(authority -> "platform.access".equals(authority.getAuthority()));
  }

  private static boolean isTenantAdmin(Authentication authentication) {
    return authentication.getAuthorities().stream()
        .anyMatch(
            authority ->
                "tenant.admin".equals(authority.getAuthority())
                    || "ROLE_TENANT_ADMIN".equals(authority.getAuthority()));
  }
}
