package org.simplepoint.plugin.settings.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.cache.CacheService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.simplepoint.plugin.settings.api.constants.SystemSettingKeys;
import org.simplepoint.plugin.settings.api.entity.SystemSettingEntity;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateItem;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingCreateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingValueView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingView;
import org.simplepoint.plugin.settings.repository.SystemSettingRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class SystemSettingServiceImplTest {

  private SystemSettingRepository repository;
  private CacheService cacheService;
  private Map<String, SystemSettingEntity> store;
  private SystemSettingServiceImpl service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    store = new LinkedHashMap<>();
    repository = mock(SystemSettingRepository.class);
    cacheService = mock(CacheService.class);

    when(repository.findBySettingKey(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0, String.class))));
    when(repository.findBySettingKeyAndDeletedAtIsNull(anyString()))
        .thenAnswer(
            inv -> {
              SystemSettingEntity entity = store.get(inv.getArgument(0, String.class));
              return entity != null && entity.getDeletedAt() == null
                  ? Optional.of(entity)
                  : Optional.empty();
            });
    when(repository.findAllByDeletedAtIsNullOrderBySortOrderAscSettingKeyAsc())
        .thenAnswer(
            inv ->
                store.values().stream()
                    .filter(e -> e.getDeletedAt() == null)
                    .sorted(
                        Comparator.comparingInt(SystemSettingEntity::getSortOrder)
                            .thenComparing(SystemSettingEntity::getSettingKey))
                    .toList());
    when(repository.findByPublicReadableTrueAndDeletedAtIsNull())
        .thenAnswer(
            inv ->
                store.values().stream()
                    .filter(e -> e.getDeletedAt() == null && e.isPublicReadable())
                    .toList());
    when(repository.save(any(SystemSettingEntity.class)))
        .thenAnswer(
            inv -> {
              SystemSettingEntity entity = inv.getArgument(0, SystemSettingEntity.class);
              entity.setVersion(entity.getVersion() == null ? 0L : entity.getVersion() + 1L);
              store.put(entity.getSettingKey(), entity);
              return entity;
            });

    ObjectProvider<CacheService> cacheProvider = mock(ObjectProvider.class);
    when(cacheProvider.getIfAvailable()).thenReturn(cacheService);
    ObjectProvider<ObjectMapper> mapperProvider = mock(ObjectProvider.class);
    when(mapperProvider.getIfAvailable(any())).thenReturn(new ObjectMapper());

    service = new SystemSettingServiceImpl(repository, cacheProvider, mapperProvider);
    setSystemAdminContext("sys-admin-1", "System Admin");
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void ensureBuiltInSettingsIsIdempotentAndHandlesConcurrentInsert() {
    service.ensureBuiltInSettings();
    assertEquals(3, store.size());

    SystemSettingEntity email =
        store.get(SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION);
    assertNotNull(email);
    assertEquals("AUTH", email.getCategory());
    assertEquals("BOOLEAN", email.getValueType());
    assertEquals("false", email.getDefaultValue());
    assertEquals("false", email.getSettingValue());
    assertTrue(email.isBuiltIn());
    assertTrue(email.isPublicReadable());
    assertFalse(email.isSensitive());
    assertEquals(10, email.getSortOrder());
    assertEquals("用户注册时强制验证邮箱", email.getName());

    SystemSettingEntity phone =
        store.get(SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION);
    assertNotNull(phone);
    assertEquals("AUTH", phone.getCategory());
    assertEquals(20, phone.getSortOrder());
    assertEquals("用户注册时强制验证手机号码", phone.getName());

    SystemSettingEntity twoFactor = store.get(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    assertNotNull(twoFactor);
    assertEquals("SECURITY", twoFactor.getCategory());
    assertEquals(30, twoFactor.getSortOrder());
    assertEquals("强制用户开启2FA", twoFactor.getName());

    // Calling again does not duplicate or overwrite
    email.setSettingValue("true");
    service.ensureBuiltInSettings();
    assertEquals(3, store.size());
    assertEquals("true", email.getSettingValue());
    verify(repository, times(3)).save(any(SystemSettingEntity.class));

    // Concurrent race during initial seeding is swallowed cleanly
    store.clear();
    when(repository.save(any(SystemSettingEntity.class)))
        .thenThrow(new DataIntegrityViolationException("duplicate key"));
    service.ensureBuiltInSettings();
  }

  @Test
  void listSupportsCategoryAndKeywordFiltering() {
    service.create(
        new SystemSettingCreateRequest(
            "general.site.title",
            "GENERAL",
            "站点标题",
            "Web 门户顶部标题",
            "STRING",
            "SimplePoint",
            "SimplePoint",
            null,
            false,
            true,
            50));

    List<SystemSettingView> all = service.list(null, null);
    assertEquals(4, all.size());
    assertEquals(
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION,
        all.get(0).settingKey());
    assertEquals(
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION,
        all.get(1).settingKey());
    assertEquals(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, all.get(2).settingKey());
    assertEquals("general.site.title", all.get(3).settingKey());

    List<SystemSettingView> authOnly = service.list("auth", null);
    assertEquals(2, authOnly.size());

    List<SystemSettingView> byKeywordKey = service.list(null, "enforce_2fa");
    assertEquals(1, byKeywordKey.size());
    assertEquals(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, byKeywordKey.get(0).settingKey());

    List<SystemSettingView> byKeywordDesc = service.list("GENERAL", "门户顶部");
    assertEquals(1, byKeywordDesc.size());
    assertEquals("general.site.title", byKeywordDesc.get(0).settingKey());

    assertTrue(service.list("MOBILE", "nonexistent").isEmpty());
  }

  @Test
  void queryPageSupportsFilteringSortingPaginationMaskingAndAccessChecks() {
    service.create(
        new SystemSettingCreateRequest(
            "general.site.title",
            "GENERAL",
            "站点标题",
            "门户标题",
            "STRING",
            "SimplePoint",
            "SimplePoint",
            null,
            false,
            true,
            50));
    service.create(
        new SystemSettingCreateRequest(
            "notification.sms.secret",
            "NOTIFICATION",
            "短信密钥",
            null,
            "SECRET",
            "raw-top-secret-value",
            null,
            null,
            true,
            false,
            60));

    // Default sortOrder asc + settingKey asc with pagination
    Page<SystemSettingView> firstPage = service.queryPage(Map.of(), PageRequest.of(0, 2));
    assertEquals(5, firstPage.getTotalElements());
    assertEquals(2, firstPage.getContent().size());
    assertEquals(
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION,
        firstPage.getContent().get(0).settingKey());
    assertEquals(
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION,
        firstPage.getContent().get(1).settingKey());

    // Null pageable falls back cleanly to default page size
    Page<SystemSettingView> defaultPage = service.queryPage(null, null);
    assertEquals(5, defaultPage.getTotalElements());
    assertEquals(TablePagination.DEFAULT_PAGE_SIZE, defaultPage.getSize());

    // Filter by category and builtIn
    Page<SystemSettingView> customGeneral =
        service.queryPage(
            Map.of("category", "equals:GENERAL", "builtIn", "equals:false"),
            PageRequest.of(0, 50));
    assertEquals(1, customGeneral.getTotalElements());
    assertEquals("general.site.title", customGeneral.getContent().get(0).settingKey());

    // Explicit descending sort
    Page<SystemSettingView> sortedDesc =
        service.queryPage(
            Map.of(), PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "settingKey")));
    assertEquals("notification.sms.secret", sortedDesc.getContent().get(0).settingKey());

    // Secret values remain masked and plaintext secret cannot be matched via query inference
    Page<SystemSettingView> secretProbe =
        service.queryPage(Map.of("value", "like:raw-top-secret"), PageRequest.of(0, 50));
    assertEquals(0, secretProbe.getTotalElements());

    // Invalid query field or oversized page rejected with InvalidQueryException
    assertThrows(
        InvalidQueryException.class,
        () -> service.queryPage(Map.of("unknownField", "equals:x"), PageRequest.of(0, 50)));
    assertThrows(
        InvalidQueryException.class,
        () ->
            service.queryPage(
                Map.of(), PageRequest.of(0, TablePagination.MAX_PAGE_SIZE + 1)));

    // SYSTEM viewer is allowed; PLATFORM admin is rejected
    setContext("sys-viewer", AuthorizationScopeType.SYSTEM, false, Set.of("system.settings.view"));
    assertEquals(5, service.queryPage(Map.of(), PageRequest.of(0, 50)).getTotalElements());

    setContext("plat-admin", AuthorizationScopeType.PLATFORM, true, Set.of("system.settings.manage"));
    assertEquals(
        "SETTINGS_SYSTEM_SCOPE_REQUIRED",
        assertThrows(
                SystemSettingException.class,
                () -> service.queryPage(Map.of(), PageRequest.of(0, 50)))
            .code());
  }

  @Test
  void createSupportsAllSevenTypesMasksSecretsAndPreventsSensitivePublic() {
    // SECRET automatically sets sensitive=true and masks non-empty value
    SystemSettingView secretView =
        service.create(
            new SystemSettingCreateRequest(
                "notification.sms.api_secret",
                "NOTIFICATION",
                "短信服务密钥",
                "阿里云短信 AccessSecret",
                "SECRET",
                "super-secret-token",
                null,
                null,
                false,
                false,
                40));
    assertTrue(secretView.sensitive());
    assertTrue(secretView.hasValue());
    assertEquals(SystemSettingModels.SENSITIVE_MASK, secretView.value());
    assertFalse(secretView.builtIn());
    assertFalse(secretView.publicReadable());

    // Internal lookup still gets real value
    SystemSettingValueView internalSecret = service.getSettingValue("notification.sms.api_secret");
    assertTrue(internalSecret.found());
    assertEquals("super-secret-token", internalSecret.value());

    // Sensitive with empty/null value is not masked and hasValue=false
    SystemSettingView emptySecret =
        service.create(
            new SystemSettingCreateRequest(
                "notification.mail.password",
                "NOTIFICATION",
                "邮箱密码",
                null,
                "STRING",
                null,
                null,
                null,
                true,
                false,
                45));
    assertTrue(emptySecret.sensitive());
    assertFalse(emptySecret.hasValue());
    assertNull(emptySecret.value());

    // Sensitive + publicReadable must be rejected
    SystemSettingException pubSecretEx =
        assertThrows(
            SystemSettingException.class,
            () ->
                service.create(
                    new SystemSettingCreateRequest(
                        "security.bad.secret",
                        "SECURITY",
                        "Bad",
                        null,
                        "SECRET",
                        "abc",
                        null,
                        null,
                        true,
                        true,
                        100)));
    assertEquals(400, pubSecretEx.httpStatus());
    assertEquals("SETTINGS_SENSITIVE_PUBLIC_FORBIDDEN", pubSecretEx.code());

    // ENUM, INTEGER, DECIMAL, JSON
    SystemSettingView enumView =
        service.create(
            new SystemSettingCreateRequest(
                "mobile.update.channel",
                "MOBILE",
                "移动端更新通道",
                null,
                "ENUM",
                "stable",
                "stable",
                "[{\"label\":\"稳定版\",\"value\":\"stable\"},{\"label\":\"测试版\",\"value\":\"beta\"}]",
                false,
                true,
                null));
    assertEquals("stable", enumView.value());
    assertEquals(100, enumView.sortOrder());

    SystemSettingView intView =
        service.create(
            new SystemSettingCreateRequest(
                "security.session.timeout_minutes",
                "SECURITY",
                "会话超时分钟数",
                null,
                "INTEGER",
                " +120 ",
                "60",
                "{\"min\":5,\"max\":1440}",
                false,
                false,
                55));
    assertEquals("120", intView.value());

    SystemSettingView decView =
        service.create(
            new SystemSettingCreateRequest(
                "general.rate.factor",
                "GENERAL",
                "倍率系数",
                null,
                "DECIMAL",
                "1.25",
                "1.0",
                null,
                false,
                false,
                56));
    assertEquals("1.25", decView.value());

    SystemSettingView jsonView =
        service.create(
            new SystemSettingCreateRequest(
                "general.cors.config",
                "GENERAL",
                "跨域配置",
                null,
                "JSON",
                " { \"allowCredentials\" : true } ",
                "{}",
                null,
                false,
                false,
                57));
    assertEquals("{\"allowCredentials\":true}", jsonView.value());

    // Duplicate key rejected with 409
    SystemSettingException dup =
        assertThrows(
            SystemSettingException.class,
            () ->
                service.create(
                    new SystemSettingCreateRequest(
                        "general.cors.config",
                        "GENERAL",
                        "Dup",
                        null,
                        "JSON",
                        "{}",
                        "{}",
                        null,
                        false,
                        false,
                        58)));
    assertEquals(409, dup.httpStatus());
    assertEquals("SETTINGS_ALREADY_EXISTS", dup.code());

    // Null request rejected
    SystemSettingException nullReq =
        assertThrows(SystemSettingException.class, () -> service.create(null));
    assertEquals(400, nullReq.httpStatus());
  }

  @Test
  void updatePreservesMaskedSecretsValidatesOptionsAndInvalidatesCache() {
    service.create(
        new SystemSettingCreateRequest(
            "notification.webhook.token",
            "NOTIFICATION",
            "Webhook Token",
            "old desc",
            "SECRET",
            "real-token-1",
            null,
            null,
            true,
            false,
            80));

    // Sending masked placeholder preserves stored secret
    SystemSettingView updatedMeta =
        service.update(
            "notification.webhook.token",
            new SystemSettingUpdateRequest(
                "Webhook 新密钥",
                "new desc",
                "SECURITY",
                SystemSettingModels.SENSITIVE_MASK,
                null,
                false,
                85));
    assertEquals("Webhook 新密钥", updatedMeta.name());
    assertEquals("SECURITY", updatedMeta.category());
    assertEquals(85, updatedMeta.sortOrder());
    assertEquals(SystemSettingModels.SENSITIVE_MASK, updatedMeta.value());
    assertEquals("real-token-1", store.get("notification.webhook.token").getSettingValue());

    // Sending real new secret replaces stored secret
    service.update(
        "notification.webhook.token",
        new SystemSettingUpdateRequest(null, null, null, "real-token-2", null, null, null));
    assertEquals("real-token-2", store.get("notification.webhook.token").getSettingValue());

    // Cannot flip sensitive setting to publicReadable=true
    SystemSettingException forbiddenPub =
        assertThrows(
            SystemSettingException.class,
            () ->
                service.update(
                    "notification.webhook.token",
                    new SystemSettingUpdateRequest(null, null, null, null, null, true, null)));
    assertEquals(400, forbiddenPub.httpStatus());

    // Updating optionsJson without value re-validates existing value
    service.create(
        new SystemSettingCreateRequest(
            "general.env.mode",
            "GENERAL",
            "运行模式",
            null,
            "ENUM",
            "dev",
            "dev",
            "[{\"label\":\"开发\",\"value\":\"dev\"},{\"label\":\"生产\",\"value\":\"prod\"}]",
            false,
            false,
            90));
    SystemSettingException invalidExisting =
        assertThrows(
            SystemSettingException.class,
            () ->
                service.update(
                    "general.env.mode",
                    new SystemSettingUpdateRequest(
                        null,
                        null,
                        null,
                        null,
                        "[{\"label\":\"生产\",\"value\":\"prod\"}]",
                        null,
                        null)));
    assertEquals(400, invalidExisting.httpStatus());

    // Null update request rejected
    assertThrows(
        SystemSettingException.class,
        () -> service.update("general.env.mode", null));

    verify(cacheService, times(4)).delete(SystemSettingServiceImpl.AUTH_POLICY_CACHE_KEY);
  }

  @Test
  void batchUpdateUpdatesAtomicallyPreservesSecretMaskAndRejectsInvalidBatches() {
    service.create(
        new SystemSettingCreateRequest(
            "notification.push.key",
            "NOTIFICATION",
            "推送密钥",
            null,
            "SECRET",
            "push-secret",
            null,
            null,
            true,
            false,
            60));

    List<SystemSettingView> updated =
        service.batchUpdate(
            new SystemSettingBatchUpdateRequest(
                List.of(
                    new SystemSettingBatchUpdateItem(
                        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION, "TRUE"),
                    new SystemSettingBatchUpdateItem(
                        SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "true"),
                    new SystemSettingBatchUpdateItem(
                        "notification.push.key", SystemSettingModels.SENSITIVE_MASK))));
    assertEquals(3, updated.size());
    assertEquals("true", updated.get(0).value());
    assertEquals("true", updated.get(1).value());
    assertEquals(SystemSettingModels.SENSITIVE_MASK, updated.get(2).value());
    assertEquals("push-secret", store.get("notification.push.key").getSettingValue());

    // Atomic validation failure: second item invalid -> first item is NOT mutated!
    SystemSettingException batchFail =
        assertThrows(
            SystemSettingException.class,
            () ->
                service.batchUpdate(
                    new SystemSettingBatchUpdateRequest(
                        List.of(
                            new SystemSettingBatchUpdateItem(
                                SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION,
                                "true"),
                            new SystemSettingBatchUpdateItem(
                                SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "not-a-bool")))));
    assertEquals(400, batchFail.httpStatus());
    assertEquals(
        "false",
        store.get(SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION)
            .getSettingValue());

    // Empty, null item, duplicate keys, and >100 items rejected
    assertEquals(
        400,
        assertThrows(
                SystemSettingException.class,
                () -> service.batchUpdate(new SystemSettingBatchUpdateRequest(List.of())))
            .httpStatus());
    List<SystemSettingBatchUpdateItem> withNull = new ArrayList<>();
    withNull.add(null);
    assertEquals(
        400,
        assertThrows(
                SystemSettingException.class,
                () -> service.batchUpdate(new SystemSettingBatchUpdateRequest(withNull)))
            .httpStatus());
    assertEquals(
        400,
        assertThrows(
                SystemSettingException.class,
                () ->
                    service.batchUpdate(
                        new SystemSettingBatchUpdateRequest(
                            List.of(
                                new SystemSettingBatchUpdateItem(
                                    SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "true"),
                                new SystemSettingBatchUpdateItem(
                                    SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "false")))))
            .httpStatus());

    List<SystemSettingBatchUpdateItem> tooMany = new ArrayList<>();
    for (int i = 0; i < 101; i++) {
      tooMany.add(new SystemSettingBatchUpdateItem("k.item_" + i, "true"));
    }
    assertEquals(
        400,
        assertThrows(
                SystemSettingException.class,
                () -> service.batchUpdate(new SystemSettingBatchUpdateRequest(tooMany)))
            .httpStatus());
  }

  @Test
  void resetToDefaultAndDeleteEnforceBuiltInProtectionAndReviveSoftDeletedCustomKeys() {
    service.update(
        SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA,
        new SystemSettingUpdateRequest(null, null, null, "true", null, null, null));
    assertEquals("true", service.getByKey(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA).value());

    SystemSettingView reset = service.resetToDefault(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    assertEquals("false", reset.value());

    // Deleting built-in setting MUST fail with 409
    SystemSettingException deleteBuiltIn =
        assertThrows(
            SystemSettingException.class,
            () -> service.delete(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA));
    assertEquals(409, deleteBuiltIn.httpStatus());
    assertEquals("SETTINGS_BUILTIN_PROTECTED", deleteBuiltIn.code());

    // Custom setting can be deleted and later recreated cleanly
    service.create(
        new SystemSettingCreateRequest(
            "general.banner.text",
            "GENERAL",
            "横幅文案",
            null,
            "STRING",
            "欢迎使用",
            "默认欢迎",
            null,
            false,
            true,
            70));
    service.delete("general.banner.text");
    assertNotNull(store.get("general.banner.text").getDeletedAt());
    assertEquals(
        404,
        assertThrows(SystemSettingException.class, () -> service.getByKey("general.banner.text"))
            .httpStatus());

    // Re-creating previously soft-deleted custom key revives row cleanly
    SystemSettingView revived =
        service.create(
            new SystemSettingCreateRequest(
                "general.banner.text",
                "GENERAL",
                "新横幅文案",
                null,
                "STRING",
                "重新启用",
                "默认欢迎",
                null,
                false,
                true,
                71));
    assertEquals("重新启用", revived.value());
    assertNull(store.get("general.banner.text").getDeletedAt());
  }

  @Test
  void authSecurityPolicyUsesCacheInvalidatesOnWritesAndSurvivesCacheFailure() {
    AuthSecurityPolicyView cached = new AuthSecurityPolicyView(true, true, false);
    when(cacheService.get(
            SystemSettingServiceImpl.AUTH_POLICY_CACHE_KEY, AuthSecurityPolicyView.class))
        .thenReturn(cached);

    AuthSecurityPolicyView fromCache = service.getAuthSecurityPolicy();
    assertEquals(cached, fromCache);
    verify(repository, never()).findBySettingKeyAndDeletedAtIsNull(anyString());

    // Cache miss -> seeds built-ins and populates cache with 60s TTL
    when(cacheService.get(
            SystemSettingServiceImpl.AUTH_POLICY_CACHE_KEY, AuthSecurityPolicyView.class))
        .thenReturn(null);
    AuthSecurityPolicyView initial = service.getAuthSecurityPolicy();
    assertFalse(initial.requireEmailVerificationOnRegister());
    assertFalse(initial.requirePhoneVerificationOnRegister());
    assertFalse(initial.enforceTwoFactor());
    verify(cacheService)
        .put(
            eq(SystemSettingServiceImpl.AUTH_POLICY_CACHE_KEY),
            eq(initial),
            eq(SystemSettingServiceImpl.AUTH_POLICY_CACHE_TTL_SECONDS));

    // Update toggle with active transaction synchronization -> evicts immediately + afterCommit
    TransactionSynchronizationManager.initSynchronization();
    service.update(
        SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA,
        new SystemSettingUpdateRequest(null, null, null, "true", null, null, null));
    for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
      sync.afterCommit();
    }
    TransactionSynchronizationManager.clearSynchronization();
    verify(cacheService, times(2)).delete(SystemSettingServiceImpl.AUTH_POLICY_CACHE_KEY);

    AuthSecurityPolicyView refreshed = service.getAuthSecurityPolicy();
    assertTrue(refreshed.enforceTwoFactor());

    // Cache exceptions on get/put/delete never break service operations
    when(cacheService.get(anyString(), eq(AuthSecurityPolicyView.class)))
        .thenThrow(new RuntimeException("redis down"));
    doThrow(new RuntimeException("redis down")).when(cacheService).put(anyString(), any(), anyLong());
    doThrow(new RuntimeException("redis down")).when(cacheService).delete(anyString());

    assertTrue(service.getAuthSecurityPolicy().enforceTwoFactor());
    service.resetToDefault(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    assertFalse(service.getAuthSecurityPolicy().enforceTwoFactor());
  }

  @Test
  void worksWithoutCacheProviderAndFiltersPublicSettingsSafely() {
    SystemSettingServiceImpl noCacheService = new SystemSettingServiceImpl(repository, null, null);
    noCacheService.ensureBuiltInSettings();

    // Tampered DB row: sensitive + publicReadable must NEVER appear in getPublicSettings()
    SystemSettingEntity tampered = new SystemSettingEntity();
    tampered.setId("tampered-1");
    tampered.setSettingKey("security.leaked.secret");
    tampered.setCategory("SECURITY");
    tampered.setName("Leaked");
    tampered.setValueType("SECRET");
    tampered.setSettingValue("do-not-expose");
    tampered.setSensitive(true);
    tampered.setPublicReadable(true);
    tampered.setSortOrder(1);
    tampered.setCreatedAt(Instant.now());
    tampered.setUpdatedAt(Instant.now());
    store.put(tampered.getSettingKey(), tampered);

    Map<String, String> pub = noCacheService.getPublicSettings();
    assertEquals(3, pub.size());
    assertFalse(pub.containsKey("security.leaked.secret"));
    assertEquals("false", pub.get(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA));

    // getSettingValue handles blank, unknown, and built-in keys
    assertFalse(noCacheService.getSettingValue(" ").found());
    assertFalse(noCacheService.getSettingValue("non.existent.key").found());
    SystemSettingValueView builtIn =
        noCacheService.getSettingValue(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    assertTrue(builtIn.found());
    assertEquals("false", builtIn.value());
  }

  @Test
  void enforcesSystemScopeAndGranularPermissionsWhileAllowingAuthenticatedPolicyReads() {
    // Missing context -> 403
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    assertEquals(
        "SETTINGS_SYSTEM_SCOPE_REQUIRED",
        assertThrows(SystemSettingException.class, () -> service.list(null, null)).code());

    // PLATFORM administrator MUST still be rejected from SYSTEM settings management
    setContext("plat-admin", AuthorizationScopeType.PLATFORM, true, Set.of("system.settings.manage"));
    assertEquals(
        "SETTINGS_SYSTEM_SCOPE_REQUIRED",
        assertThrows(SystemSettingException.class, () -> service.list(null, null)).code());

    // TENANT user rejected from management, but CAN read auth-policy & public settings
    setContext("tenant-user", AuthorizationScopeType.TENANT, false, Set.of());
    assertEquals(
        "SETTINGS_SYSTEM_SCOPE_REQUIRED",
        assertThrows(SystemSettingException.class, () -> service.getByKey("a.b")).code());
    assertNotNull(service.getAuthSecurityPolicy());
    assertEquals(3, service.getPublicSettings().size());

    // SYSTEM user without permissions -> 403 SETTINGS_FORBIDDEN
    setContext("sys-guest", AuthorizationScopeType.SYSTEM, false, Set.of());
    assertEquals(
        "SETTINGS_FORBIDDEN",
        assertThrows(SystemSettingException.class, () -> service.list(null, null)).code());

    // SYSTEM user with view permission -> can list & getByKey, cannot create/update/delete
    setContext("sys-viewer", AuthorizationScopeType.SYSTEM, false, Set.of("system.settings.view"));
    assertEquals(3, service.list(null, null).size());
    assertEquals(
        SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA,
        service.getByKey(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA).settingKey());
    assertEquals(
        "SETTINGS_FORBIDDEN",
        assertThrows(
                SystemSettingException.class,
                () -> service.resetToDefault(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA))
            .code());

    // SYSTEM user with manage authority via Spring Security Authentication -> can manage
    setContext("sys-manager", AuthorizationScopeType.SYSTEM, false, Set.of());
    SecurityContextHolder.getContext()
        .setAuthentication(
            new TestingAuthenticationToken("manager-alice", "n/a", "system.settings.manage"));
    SystemSettingView updated =
        service.update(
            SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA,
            new SystemSettingUpdateRequest(null, null, null, "true", null, null, null));
    assertEquals("sys-manager", updated.updatedBy());
    assertEquals("manager-alice", updated.updatedByName());
  }

  private void setSystemAdminContext(final String userId, final String displayName) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.SYSTEM);
    ctx.setIsAdministrator(true);
    ctx.setAttributes(Map.of("X-User-Name", displayName));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private void setContext(
      final String userId,
      final AuthorizationScopeType scope,
      final boolean isAdmin,
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(scope);
    ctx.setIsAdministrator(isAdmin);
    ctx.setResources(resources);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
