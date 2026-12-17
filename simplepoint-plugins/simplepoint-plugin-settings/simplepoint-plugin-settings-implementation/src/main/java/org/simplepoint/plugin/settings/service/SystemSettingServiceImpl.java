package org.simplepoint.plugin.settings.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.cache.CacheService;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.simplepoint.plugin.settings.api.constants.SystemSettingKeys;
import org.simplepoint.plugin.settings.api.entity.SystemSettingEntity;
import org.simplepoint.plugin.settings.api.model.SystemSettingCategory;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateItem;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingCreateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingValueView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingView;
import org.simplepoint.plugin.settings.api.model.SystemSettingValueType;
import org.simplepoint.plugin.settings.api.service.SystemSettingService;
import org.simplepoint.plugin.settings.repository.SystemSettingRepository;
import org.simplepoint.plugin.settings.service.SystemSettingAccessGuard.ActorIdentity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Owning domain service for global system settings CRUD, built-in policy seeding, strict typed
 * validation, sensitive value masking, and cached authentication security policy lookups.
 */
@Service
public class SystemSettingServiceImpl implements SystemSettingService {

  /** Cache key storing the effective {@link AuthSecurityPolicyView} snapshot. */
  public static final String AUTH_POLICY_CACHE_KEY = "simplepoint:settings:auth-policy:v1";

  /** Cache TTL in seconds for {@link AuthSecurityPolicyView}. */
  public static final long AUTH_POLICY_CACHE_TTL_SECONDS = 60L;

  private static final int MAX_BATCH_SIZE = 100;
  private static final int DEFAULT_SORT_ORDER = 100;
  private static final String SYSTEM_ACTOR = "system";

  private static final Logger log = LoggerFactory.getLogger(SystemSettingServiceImpl.class);

  private static final List<BuiltInSettingSpec> BUILT_IN_SETTINGS =
      List.of(
          new BuiltInSettingSpec(
              SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION,
              SystemSettingCategory.AUTH,
              "用户注册时强制验证邮箱",
              "开启后，新用户自助注册时必须完成邮箱验证码验证方可创建账号",
              SystemSettingValueType.BOOLEAN,
              "false",
              "false",
              false,
              true,
              10),
          new BuiltInSettingSpec(
              SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION,
              SystemSettingCategory.AUTH,
              "用户注册时强制验证手机号码",
              "开启后，新用户自助注册时必须填写手机号并完成短信验证码验证方可创建账号",
              SystemSettingValueType.BOOLEAN,
              "false",
              "false",
              false,
              true,
              20),
          new BuiltInSettingSpec(
              SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA,
              SystemSettingCategory.SECURITY,
              "强制用户开启2FA",
              "开启后，尚未启用两步验证（2FA）的现有用户登录后（Web 端与移动端）将强制弹出引导窗口完成两步验证配置",
              SystemSettingValueType.BOOLEAN,
              "false",
              "false",
              false,
              true,
              30));

  private static final Map<String, BuiltInSettingSpec> BUILT_IN_BY_KEY = indexBuiltIns();

  private final SystemSettingRepository repository;
  private final ObjectProvider<CacheService> cacheServiceProvider;
  private final SystemSettingValueValidator validator;

  /**
   * Creates the settings domain service backed by its module-owned JPA repository and optional
   * cache and Jackson mapper beans.
   *
   * @param repository module-owned JPA repository
   * @param cacheServiceProvider optional distributed cache provider
   * @param objectMapperProvider optional Jackson ObjectMapper provider
   */
  public SystemSettingServiceImpl(
      final SystemSettingRepository repository,
      final ObjectProvider<CacheService> cacheServiceProvider,
      final ObjectProvider<ObjectMapper> objectMapperProvider) {
    this.repository = repository;
    this.cacheServiceProvider = cacheServiceProvider;
    ObjectMapper mapper =
        objectMapperProvider == null ? new ObjectMapper() : objectMapperProvider.getIfAvailable(ObjectMapper::new);
    this.validator = new SystemSettingValueValidator(mapper);
  }

  /** Idempotently seeds all required built-in system settings if not yet present in storage. */
  @Transactional
  public void ensureBuiltInSettings() {
    Instant now = Instant.now();
    for (BuiltInSettingSpec spec : BUILT_IN_SETTINGS) {
      if (repository.findBySettingKey(spec.settingKey()).isPresent()) {
        continue;
      }
      SystemSettingEntity entity = buildBuiltInEntity(spec, now);
      try {
        repository.save(entity);
      } catch (DataIntegrityViolationException ex) {
        // Another instance seeded the built-in setting concurrently; keep startup idempotent.
        log.debug("Built-in system setting {} already seeded concurrently", spec.settingKey(), ex);
      }
    }
  }

  @Override
  @Transactional
  public List<SystemSettingView> list(final String category, final String keyword) {
    SystemSettingAccessGuard.requireViewAccess();
    ensureBuiltInSettings();
    String categoryFilter = normalizeFilter(category);
    String keywordFilter = normalizeKeyword(keyword);
    List<SystemSettingEntity> entities =
        repository.findAllByDeletedAtIsNullOrderBySortOrderAscSettingKeyAsc();
    List<SystemSettingView> views = new ArrayList<>();
    for (SystemSettingEntity entity : entities) {
      if (categoryFilter != null
          && (entity.getCategory() == null
              || !entity.getCategory().equalsIgnoreCase(categoryFilter))) {
        continue;
      }
      if (keywordFilter != null && !matchesKeyword(entity, keywordFilter)) {
        continue;
      }
      views.add(toView(entity));
    }
    return Collections.unmodifiableList(views);
  }

  @Override
  @Transactional
  public Page<SystemSettingView> queryPage(
      final Map<String, String> filters, final Pageable pageable) {
    SystemSettingAccessGuard.requireViewAccess();
    Pageable effectivePageable =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    CollectionQuery.Prepared<SystemSettingView> query =
        CollectionQuery.prepare(
            SystemSettingView.class,
            filters,
            effectivePageable,
            Comparator.comparing(
                SystemSettingView::settingKey, Comparator.nullsLast(String::compareTo)));
    ensureBuiltInSettings();
    List<SystemSettingView> allViews =
        repository.findAllByDeletedAtIsNullOrderBySortOrderAscSettingKeyAsc().stream()
            .map(SystemSettingServiceImpl::toView)
            .toList();
    return query.page(allViews);
  }

  @Override
  @Transactional
  public SystemSettingView getByKey(final String settingKey) {
    SystemSettingAccessGuard.requireViewAccess();
    String key = requireNonBlankKey(settingKey);
    SystemSettingEntity entity = findActiveOrSeedBuiltIn(key);
    return toView(entity);
  }

  @Override
  @Transactional
  public SystemSettingView create(final SystemSettingCreateRequest request) {
    final ActorIdentity actor = SystemSettingAccessGuard.requireManageAccess();
    if (request == null) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_REQUEST", "settings.error.invalidRequest", "请求参数不能为空");
    }
    final String key = validator.validateKey(request.settingKey());
    final SystemSettingCategory category = validator.validateCategory(request.category());
    final SystemSettingValueType valueType = validator.validateValueType(request.valueType());
    final String name = validator.validateName(request.name());
    final String description = validator.validateDescription(request.description());
    final String optionsJson = validator.validateOptionsJson(valueType, request.optionsJson());
    final boolean sensitive =
        valueType == SystemSettingValueType.SECRET || Boolean.TRUE.equals(request.sensitive());
    final boolean publicReadable = Boolean.TRUE.equals(request.publicReadable());
    if (sensitive && publicReadable) {
      throw SystemSettingException.badRequest(
          "SETTINGS_SENSITIVE_PUBLIC_FORBIDDEN",
          "settings.error.sensitivePublicForbidden",
          "敏感或密钥类型的系统参数不允许设为公开可读");
    }
    final String normalizedDefault =
        validator.validateAndNormalizeValue(valueType, request.defaultValue(), optionsJson);
    final String normalizedValue =
        validator.validateAndNormalizeValue(valueType, request.value(), optionsJson);

    if (repository.findBySettingKeyAndDeletedAtIsNull(key).isPresent()) {
      throw SystemSettingException.conflict(
          "SETTINGS_ALREADY_EXISTS",
          "settings.error.alreadyExists",
          "系统参数键已存在: " + key);
    }

    Instant now = Instant.now();
    SystemSettingEntity entity = repository.findBySettingKey(key).orElseGet(SystemSettingEntity::new);
    if (entity.getId() == null) {
      entity.setId(UUID.randomUUID().toString());
      entity.setCreatedAt(now);
      entity.setCreatedBy(actor.userId());
    }
    entity.setSettingKey(key);
    entity.setCategory(category.name());
    entity.setName(name);
    entity.setDescription(description);
    entity.setValueType(valueType.name());
    entity.setSettingValue(normalizedValue);
    entity.setDefaultValue(normalizedDefault);
    entity.setOptionsJson(optionsJson);
    entity.setSensitive(sensitive);
    entity.setBuiltIn(false);
    entity.setPublicReadable(publicReadable);
    entity.setSortOrder(
        request.sortOrder() == null ? DEFAULT_SORT_ORDER : request.sortOrder());
    entity.setDeletedAt(null);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedByName(actor.displayName());

    SystemSettingEntity saved = repository.save(entity);
    evictAuthPolicyCache();
    return toView(saved);
  }

  @Override
  @Transactional
  public SystemSettingView update(
      final String settingKey, final SystemSettingUpdateRequest request) {
    final ActorIdentity actor = SystemSettingAccessGuard.requireManageAccess();
    if (request == null) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_REQUEST", "settings.error.invalidRequest", "请求参数不能为空");
    }
    final String key = requireNonBlankKey(settingKey);
    final SystemSettingEntity entity = findActiveOrSeedBuiltIn(key);
    final SystemSettingValueType valueType = validator.validateValueType(entity.getValueType());

    if (request.category() != null) {
      entity.setCategory(validator.validateCategory(request.category()).name());
    }
    if (request.name() != null) {
      entity.setName(validator.validateName(request.name()));
    }
    if (request.description() != null) {
      entity.setDescription(validator.validateDescription(request.description()));
    }
    if (request.optionsJson() != null) {
      entity.setOptionsJson(validator.validateOptionsJson(valueType, request.optionsJson()));
    }
    if (request.publicReadable() != null) {
      if (Boolean.TRUE.equals(request.publicReadable()) && entity.isSensitive()) {
        throw SystemSettingException.badRequest(
            "SETTINGS_SENSITIVE_PUBLIC_FORBIDDEN",
            "settings.error.sensitivePublicForbidden",
            "敏感或密钥类型的系统参数不允许设为公开可读");
      }
      entity.setPublicReadable(request.publicReadable());
    }
    if (request.sortOrder() != null) {
      entity.setSortOrder(request.sortOrder());
    }
    if (request.value() != null) {
      if (!(entity.isSensitive() && SystemSettingModels.SENSITIVE_MASK.equals(request.value()))) {
        String normalizedValue =
            validator.validateAndNormalizeValue(valueType, request.value(), entity.getOptionsJson());
        entity.setSettingValue(normalizedValue);
      }
    } else if (request.optionsJson() != null && entity.getSettingValue() != null) {
      validator.validateAndNormalizeValue(
          valueType, entity.getSettingValue(), entity.getOptionsJson());
    }

    entity.setUpdatedAt(Instant.now());
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedByName(actor.displayName());
    SystemSettingEntity saved = repository.save(entity);
    evictAuthPolicyCache();
    return toView(saved);
  }

  @Override
  @Transactional
  public List<SystemSettingView> batchUpdate(final SystemSettingBatchUpdateRequest request) {
    final ActorIdentity actor = SystemSettingAccessGuard.requireManageAccess();
    if (request == null || request.items() == null || request.items().isEmpty()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_REQUEST", "settings.error.emptyBatch", "批量更新列表不能为空");
    }
    if (request.items().size() > MAX_BATCH_SIZE) {
      throw SystemSettingException.badRequest(
          "SETTINGS_BATCH_TOO_LARGE",
          "settings.error.batchTooLarge",
          "单次批量更新的系统参数数量不能超过 100 项");
    }

    Set<String> seenKeys = new HashSet<>();
    List<PendingValueUpdate> pendingUpdates = new ArrayList<>(request.items().size());
    for (SystemSettingBatchUpdateItem item : request.items()) {
      if (item == null) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_REQUEST", "settings.error.invalidRequest", "批量更新项不能为空");
      }
      String key = requireNonBlankKey(item.settingKey());
      if (!seenKeys.add(key)) {
        throw SystemSettingException.badRequest(
            "SETTINGS_DUPLICATE_KEY_IN_BATCH",
            "settings.error.duplicateKeyInBatch",
            "批量更新中存在重复的系统参数键: " + key);
      }
      SystemSettingEntity entity = findActiveOrSeedBuiltIn(key);
      SystemSettingValueType valueType = validator.validateValueType(entity.getValueType());
      String nextValue;
      if (entity.isSensitive() && SystemSettingModels.SENSITIVE_MASK.equals(item.value())) {
        nextValue = entity.getSettingValue();
      } else {
        nextValue =
            validator.validateAndNormalizeValue(valueType, item.value(), entity.getOptionsJson());
      }
      pendingUpdates.add(new PendingValueUpdate(entity, nextValue));
    }

    Instant now = Instant.now();
    List<SystemSettingView> updatedViews = new ArrayList<>(pendingUpdates.size());
    for (PendingValueUpdate pending : pendingUpdates) {
      SystemSettingEntity entity = pending.entity();
      entity.setSettingValue(pending.normalizedValue());
      entity.setUpdatedAt(now);
      entity.setUpdatedBy(actor.userId());
      entity.setUpdatedByName(actor.displayName());
      SystemSettingEntity saved = repository.save(entity);
      updatedViews.add(toView(saved));
    }
    evictAuthPolicyCache();
    return Collections.unmodifiableList(updatedViews);
  }

  @Override
  @Transactional
  public SystemSettingView resetToDefault(final String settingKey) {
    ActorIdentity actor = SystemSettingAccessGuard.requireManageAccess();
    String key = requireNonBlankKey(settingKey);
    SystemSettingEntity entity = findActiveOrSeedBuiltIn(key);
    entity.setSettingValue(entity.getDefaultValue());
    entity.setUpdatedAt(Instant.now());
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedByName(actor.displayName());
    SystemSettingEntity saved = repository.save(entity);
    evictAuthPolicyCache();
    return toView(saved);
  }

  @Override
  @Transactional
  public void delete(final String settingKey) {
    final ActorIdentity actor = SystemSettingAccessGuard.requireManageAccess();
    String key = requireNonBlankKey(settingKey);
    SystemSettingEntity entity = findActiveOrSeedBuiltIn(key);
    if (entity.isBuiltIn()) {
      throw SystemSettingException.conflict(
          "SETTINGS_BUILTIN_PROTECTED",
          "settings.error.builtInProtected",
          "内置系统参数不允许删除: " + key);
    }
    Instant now = Instant.now();
    entity.setDeletedAt(now);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedByName(actor.displayName());
    repository.save(entity);
    evictAuthPolicyCache();
  }

  @Override
  @Transactional
  public AuthSecurityPolicyView getAuthSecurityPolicy() {
    AuthSecurityPolicyView cached = readCachedAuthPolicy();
    if (cached != null) {
      return cached;
    }
    Optional<SystemSettingEntity> emailSetting =
        repository.findBySettingKeyAndDeletedAtIsNull(
            SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION);
    Optional<SystemSettingEntity> phoneSetting =
        repository.findBySettingKeyAndDeletedAtIsNull(
            SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION);
    Optional<SystemSettingEntity> twoFactorSetting =
        repository.findBySettingKeyAndDeletedAtIsNull(
            SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);

    if (emailSetting.isEmpty() || phoneSetting.isEmpty() || twoFactorSetting.isEmpty()) {
      ensureBuiltInSettings();
      emailSetting =
          repository.findBySettingKeyAndDeletedAtIsNull(
              SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION);
      phoneSetting =
          repository.findBySettingKeyAndDeletedAtIsNull(
              SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION);
      twoFactorSetting =
          repository.findBySettingKeyAndDeletedAtIsNull(
              SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    }

    AuthSecurityPolicyView policy =
        new AuthSecurityPolicyView(
            parseBooleanSetting(emailSetting),
            parseBooleanSetting(phoneSetting),
            parseBooleanSetting(twoFactorSetting));
    cacheAuthPolicy(policy);
    return policy;
  }

  @Override
  @Transactional
  public SystemSettingValueView getSettingValue(final String settingKey) {
    if (settingKey == null || settingKey.isBlank()) {
      return new SystemSettingValueView("", null, null, null, false);
    }
    String key = settingKey.trim();
    Optional<SystemSettingEntity> found = repository.findBySettingKeyAndDeletedAtIsNull(key);
    if (found.isEmpty() && BUILT_IN_BY_KEY.containsKey(key)) {
      ensureBuiltInSettings();
      found = repository.findBySettingKeyAndDeletedAtIsNull(key);
      if (found.isEmpty()) {
        BuiltInSettingSpec spec = BUILT_IN_BY_KEY.get(key);
        return new SystemSettingValueView(
            spec.settingKey(),
            spec.valueType().name(),
            spec.initialValue(),
            spec.defaultValue(),
            true);
      }
    }
    if (found.isEmpty()) {
      return new SystemSettingValueView(key, null, null, null, false);
    }
    SystemSettingEntity entity = found.get();
    String effective = resolveEffectiveValue(entity);
    return new SystemSettingValueView(
        entity.getSettingKey(),
        entity.getValueType(),
        effective,
        entity.getDefaultValue(),
        true);
  }

  @Override
  @Transactional
  public Map<String, String> getPublicSettings() {
    ensureBuiltInSettings();
    List<SystemSettingEntity> publicEntities =
        new ArrayList<>(repository.findByPublicReadableTrueAndDeletedAtIsNull());
    publicEntities.sort(
        Comparator.comparingInt(SystemSettingEntity::getSortOrder)
            .thenComparing(
                SystemSettingEntity::getSettingKey, Comparator.nullsLast(String::compareTo)));
    Map<String, String> result = new LinkedHashMap<>();
    for (SystemSettingEntity entity : publicEntities) {
      if (entity.isSensitive()
          || SystemSettingValueType.SECRET.name().equals(entity.getValueType())) {
        continue;
      }
      String effective = resolveEffectiveValue(entity);
      result.put(entity.getSettingKey(), effective == null ? "" : effective);
    }
    return Collections.unmodifiableMap(result);
  }

  private SystemSettingEntity findActiveOrSeedBuiltIn(final String key) {
    Optional<SystemSettingEntity> existing = repository.findBySettingKeyAndDeletedAtIsNull(key);
    if (existing.isPresent()) {
      return existing.get();
    }
    if (BUILT_IN_BY_KEY.containsKey(key)) {
      ensureBuiltInSettings();
      existing = repository.findBySettingKeyAndDeletedAtIsNull(key);
      if (existing.isPresent()) {
        return existing.get();
      }
    }
    throw SystemSettingException.notFound(
        "SETTINGS_NOT_FOUND", "settings.error.notFound", "系统参数不存在: " + key);
  }

  private AuthSecurityPolicyView readCachedAuthPolicy() {
    CacheService cacheService = resolveCacheService();
    if (cacheService == null) {
      return null;
    }
    try {
      return cacheService.get(AUTH_POLICY_CACHE_KEY, AuthSecurityPolicyView.class);
    } catch (RuntimeException ex) {
      log.warn("Failed to read auth security policy from cache; falling back to database", ex);
      return null;
    }
  }

  private void cacheAuthPolicy(final AuthSecurityPolicyView policy) {
    CacheService cacheService = resolveCacheService();
    if (cacheService == null) {
      return;
    }
    try {
      cacheService.put(AUTH_POLICY_CACHE_KEY, policy, AUTH_POLICY_CACHE_TTL_SECONDS);
    } catch (RuntimeException ex) {
      log.warn("Failed to cache auth security policy", ex);
    }
  }

  private void evictAuthPolicyCache() {
    CacheService cacheService = resolveCacheService();
    if (cacheService == null) {
      return;
    }
    deleteAuthPolicyCacheQuietly(cacheService);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              deleteAuthPolicyCacheQuietly(cacheService);
            }
          });
    }
  }

  private void deleteAuthPolicyCacheQuietly(final CacheService cacheService) {
    try {
      cacheService.delete(AUTH_POLICY_CACHE_KEY);
    } catch (RuntimeException ex) {
      log.warn("Failed to invalidate auth security policy cache", ex);
    }
  }

  private CacheService resolveCacheService() {
    return cacheServiceProvider == null ? null : cacheServiceProvider.getIfAvailable();
  }

  private static boolean parseBooleanSetting(final Optional<SystemSettingEntity> setting) {
    if (setting.isEmpty()) {
      return false;
    }
    String effective = resolveEffectiveValue(setting.get());
    return "true".equalsIgnoreCase(effective);
  }

  private static String resolveEffectiveValue(final SystemSettingEntity entity) {
    return entity.getSettingValue() != null ? entity.getSettingValue() : entity.getDefaultValue();
  }

  private static SystemSettingView toView(final SystemSettingEntity entity) {
    String rawValue = entity.getSettingValue();
    boolean hasValue = rawValue != null && !rawValue.isEmpty();
    String exposedValue =
        entity.isSensitive() && hasValue ? SystemSettingModels.SENSITIVE_MASK : rawValue;
    return new SystemSettingView(
        entity.getId(),
        entity.getSettingKey(),
        entity.getCategory(),
        entity.getName(),
        entity.getDescription(),
        entity.getValueType(),
        exposedValue,
        hasValue,
        entity.getDefaultValue(),
        entity.getOptionsJson(),
        entity.isSensitive(),
        entity.isBuiltIn(),
        entity.isPublicReadable(),
        entity.getSortOrder(),
        entity.getUpdatedAt(),
        entity.getUpdatedBy(),
        entity.getUpdatedByName(),
        entity.getVersion());
  }

  private static SystemSettingEntity buildBuiltInEntity(
      final BuiltInSettingSpec spec, final Instant now) {
    SystemSettingEntity entity = new SystemSettingEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setSettingKey(spec.settingKey());
    entity.setCategory(spec.category().name());
    entity.setName(spec.name());
    entity.setDescription(spec.description());
    entity.setValueType(spec.valueType().name());
    entity.setSettingValue(spec.initialValue());
    entity.setDefaultValue(spec.defaultValue());
    entity.setSensitive(spec.sensitive());
    entity.setBuiltIn(true);
    entity.setPublicReadable(spec.publicReadable());
    entity.setSortOrder(spec.sortOrder());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(SYSTEM_ACTOR);
    entity.setUpdatedBy(SYSTEM_ACTOR);
    entity.setUpdatedByName(SYSTEM_ACTOR);
    return entity;
  }

  private static String requireNonBlankKey(final String rawKey) {
    if (rawKey == null || rawKey.isBlank()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_KEY", "settings.error.invalidKey", "系统参数键不能为空");
    }
    return rawKey.trim();
  }

  private static String normalizeFilter(final String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return raw.trim().toUpperCase(Locale.ROOT);
  }

  private static String normalizeKeyword(final String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return raw.trim().toLowerCase(Locale.ROOT);
  }

  private static boolean matchesKeyword(final SystemSettingEntity entity, final String keyword) {
    return containsIgnoreCase(entity.getSettingKey(), keyword)
        || containsIgnoreCase(entity.getName(), keyword)
        || containsIgnoreCase(entity.getDescription(), keyword);
  }

  private static boolean containsIgnoreCase(final String value, final String lowerKeyword) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKeyword);
  }

  private static Map<String, BuiltInSettingSpec> indexBuiltIns() {
    Map<String, BuiltInSettingSpec> map = new LinkedHashMap<>();
    for (BuiltInSettingSpec spec : BUILT_IN_SETTINGS) {
      map.put(spec.settingKey(), spec);
    }
    return Collections.unmodifiableMap(map);
  }

  private record BuiltInSettingSpec(
      String settingKey,
      SystemSettingCategory category,
      String name,
      String description,
      SystemSettingValueType valueType,
      String defaultValue,
      String initialValue,
      boolean sensitive,
      boolean publicReadable,
      int sortOrder) {}

  private record PendingValueUpdate(SystemSettingEntity entity, String normalizedValue) {}
}
