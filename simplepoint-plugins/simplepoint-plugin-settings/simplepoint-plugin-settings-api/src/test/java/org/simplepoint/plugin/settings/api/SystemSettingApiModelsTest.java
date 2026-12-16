package org.simplepoint.plugin.settings.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.settings.api.constants.SystemSettingKeys;
import org.simplepoint.plugin.settings.api.entity.SystemSettingEntity;
import org.simplepoint.plugin.settings.api.model.SystemSettingCategory;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateItem;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingCreateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingOption;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingValueView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingView;
import org.simplepoint.plugin.settings.api.model.SystemSettingValueType;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

class SystemSettingApiModelsTest {

  @Test
  void exceptionFactoriesExposeHttpStatusCodeAndMessageKey() {
    IllegalStateException cause = new IllegalStateException("root");
    SystemSettingException withCause =
        new SystemSettingException(
            500, "SETTINGS_INTERNAL", "settings.error.internal", "内部错误", cause);
    assertEquals(500, withCause.httpStatus());
    assertEquals("SETTINGS_INTERNAL", withCause.code());
    assertEquals("settings.error.internal", withCause.messageKey());
    assertEquals("内部错误", withCause.getMessage());
    assertSame(cause, withCause.getCause());

    SystemSettingException bad =
        SystemSettingException.badRequest("BAD", "settings.error.bad", "bad");
    assertEquals(400, bad.httpStatus());
    assertEquals("BAD", bad.code());

    SystemSettingException forbidden =
        SystemSettingException.forbidden("DENIED", "settings.error.denied", "denied");
    assertEquals(403, forbidden.httpStatus());

    SystemSettingException notFound =
        SystemSettingException.notFound("MISSING", "settings.error.missing", "missing");
    assertEquals(404, notFound.httpStatus());

    SystemSettingException conflict =
        SystemSettingException.conflict("CONFLICT", "settings.error.conflict", "conflict");
    assertEquals(409, conflict.httpStatus());
  }

  @Test
  void entityAccessorsAndDefaultsWorkCleanly() {
    final Instant now = Instant.parse("2026-12-16T08:00:00Z");
    SystemSettingEntity entity = new SystemSettingEntity();
    assertFalse(entity.isSensitive());
    assertFalse(entity.isBuiltIn());
    assertFalse(entity.isPublicReadable());
    assertEquals(100, entity.getSortOrder());

    entity.setId("id-1");
    entity.setSettingKey(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    entity.setCategory(SystemSettingCategory.SECURITY.name());
    entity.setName("强制用户开启2FA");
    entity.setDescription("desc");
    entity.setValueType(SystemSettingValueType.BOOLEAN.name());
    entity.setSettingValue("true");
    entity.setDefaultValue("false");
    entity.setOptionsJson("{\"min\":1}");
    entity.setSensitive(true);
    entity.setBuiltIn(true);
    entity.setPublicReadable(true);
    entity.setSortOrder(30);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setDeletedAt(now);
    entity.setCreatedBy("u-1");
    entity.setUpdatedBy("u-2");
    entity.setUpdatedByName("Admin");
    entity.setVersion(2L);

    assertEquals("id-1", entity.getId());
    assertEquals(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, entity.getSettingKey());
    assertEquals("SECURITY", entity.getCategory());
    assertEquals("强制用户开启2FA", entity.getName());
    assertEquals("desc", entity.getDescription());
    assertEquals("BOOLEAN", entity.getValueType());
    assertEquals("true", entity.getSettingValue());
    assertEquals("false", entity.getDefaultValue());
    assertEquals("{\"min\":1}", entity.getOptionsJson());
    assertTrue(entity.isSensitive());
    assertTrue(entity.isBuiltIn());
    assertTrue(entity.isPublicReadable());
    assertEquals(30, entity.getSortOrder());
    assertEquals(now, entity.getCreatedAt());
    assertEquals(now, entity.getUpdatedAt());
    assertEquals(now, entity.getDeletedAt());
    assertEquals("u-1", entity.getCreatedBy());
    assertEquals("u-2", entity.getUpdatedBy());
    assertEquals("Admin", entity.getUpdatedByName());
    assertEquals(2L, entity.getVersion());
  }

  @Test
  void dtoRecordsAndEnumsExposeExpectedContracts() {
    assertEquals(
        "auth.registration.require_email_verification",
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION);
    assertEquals(
        "auth.registration.require_phone_verification",
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION);
    assertEquals("auth.security.enforce_2fa", SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    assertEquals(7, SystemSettingValueType.values().length);
    assertEquals(5, SystemSettingCategory.values().length);
    assertEquals("******", SystemSettingModels.SENSITIVE_MASK);

    SystemSettingOption option = new SystemSettingOption("启用", "enabled");
    assertEquals("启用", option.label());
    assertEquals("enabled", option.value());

    SystemSettingBatchUpdateRequest nullBatch = new SystemSettingBatchUpdateRequest(null);
    assertTrue(nullBatch.items().isEmpty());

    SystemSettingBatchUpdateItem item = new SystemSettingBatchUpdateItem("a.b", "true");
    SystemSettingBatchUpdateRequest batch = new SystemSettingBatchUpdateRequest(List.of(item));
    assertEquals(1, batch.items().size());
    assertEquals("a.b", batch.items().get(0).settingKey());

    Instant now = Instant.now();
    SystemSettingView view =
        new SystemSettingView(
            "1",
            "a.b",
            "AUTH",
            "Name",
            "Desc",
            "BOOLEAN",
            "true",
            true,
            "false",
            null,
            false,
            true,
            true,
            10,
            now,
            "u-1",
            "Admin",
            1L);
    assertEquals("a.b", view.settingKey());
    assertTrue(view.hasValue());

    SystemSettingCreateRequest create =
        new SystemSettingCreateRequest(
            "a.b", "AUTH", "Name", "Desc", "BOOLEAN", "true", "false", null, false, true, 10);
    assertEquals("a.b", create.settingKey());

    SystemSettingUpdateRequest update =
        new SystemSettingUpdateRequest("Name2", "Desc2", "SECURITY", "false", null, false, 20);
    assertEquals("Name2", update.name());

    SystemSettingValueView valueView =
        new SystemSettingValueView("a.b", "BOOLEAN", "true", "false", true);
    assertTrue(valueView.found());

    AuthSecurityPolicyView policy = new AuthSecurityPolicyView(true, false, true);
    assertTrue(policy.requireEmailVerificationOnRegister());
    assertFalse(policy.requirePhoneVerificationOnRegister());
    assertTrue(policy.enforceTwoFactor());
  }

  @Test
  void remoteContractDeclaresNameVersionAndIdempotentReadOperations() {
    RemoteContract contract = SystemSettingContract.class.getAnnotation(RemoteContract.class);
    assertNotNull(contract);
    assertEquals("settings.system", contract.name());
    assertEquals("1", contract.version());

    List<Method> methods = Arrays.asList(SystemSettingContract.class.getDeclaredMethods());
    assertEquals(3, methods.size());
    for (Method method : methods) {
      RemoteOperation op = method.getAnnotation(RemoteOperation.class);
      assertNotNull(op, "Missing @RemoteOperation on " + method.getName());
      assertTrue(op.idempotent(), "Expected idempotent=true on " + method.getName());
    }
  }
}
