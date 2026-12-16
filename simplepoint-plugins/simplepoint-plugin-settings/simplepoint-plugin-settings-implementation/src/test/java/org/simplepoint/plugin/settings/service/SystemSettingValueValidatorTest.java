package org.simplepoint.plugin.settings.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.simplepoint.plugin.settings.api.model.SystemSettingCategory;
import org.simplepoint.plugin.settings.api.model.SystemSettingValueType;

class SystemSettingValueValidatorTest {

  private SystemSettingValueValidator validator;

  @BeforeEach
  void setUp() {
    validator = new SystemSettingValueValidator(new ObjectMapper());
  }

  @Test
  void defaultConstructorAndNullMapperFallbackWork() {
    SystemSettingValueValidator defaultValidator = new SystemSettingValueValidator();
    SystemSettingValueValidator nullMapperValidator = new SystemSettingValueValidator(null);
    assertEquals(
        "true",
        defaultValidator.validateAndNormalizeValue(SystemSettingValueType.BOOLEAN, "TRUE", null));
    assertEquals(
        "{\"a\":1}",
        nullMapperValidator.validateAndNormalizeValue(
            SystemSettingValueType.JSON, " { \"a\" : 1 } ", null));
  }

  @Test
  void keyValidationAcceptsValidKeysAndRejectsMalformedOnes() {
    assertEquals(
        "auth.security.enforce_2fa", validator.validateKey("  auth.security.enforce_2fa  "));
    assertEquals("a1", validator.validateKey("a1"));
    assertEquals("mobile.app-update_v2", validator.validateKey("mobile.app-update_v2"));
    assertEquals("a" + "b".repeat(127), validator.validateKey("a" + "b".repeat(127)));

    assertInvalidKey(null);
    assertInvalidKey("   ");
    assertInvalidKey("a");
    assertInvalidKey("A.upper");
    assertInvalidKey("1numeric");
    assertInvalidKey(".leading.dot");
    assertInvalidKey("bad space");
    assertInvalidKey("bad/slash");
    assertInvalidKey("a" + "b".repeat(128));
  }

  @Test
  void categoryAndValueTypeValidationAreCaseInsensitiveAndStrict() {
    assertEquals(SystemSettingCategory.AUTH, validator.validateCategory("auth"));
    assertEquals(SystemSettingCategory.SECURITY, validator.validateCategory(" SECURITY "));
    assertEquals(SystemSettingCategory.GENERAL, validator.validateCategory("General"));
    assertEquals(SystemSettingCategory.NOTIFICATION, validator.validateCategory("NOTIFICATION"));
    assertEquals(SystemSettingCategory.MOBILE, validator.validateCategory("mobile"));

    assertBadRequest(() -> validator.validateCategory(null), "SETTINGS_INVALID_CATEGORY");
    assertBadRequest(() -> validator.validateCategory("  "), "SETTINGS_INVALID_CATEGORY");
    assertBadRequest(() -> validator.validateCategory("UNKNOWN"), "SETTINGS_INVALID_CATEGORY");

    for (SystemSettingValueType type : SystemSettingValueType.values()) {
      assertEquals(type, validator.validateValueType(type.name().toLowerCase()));
    }
    assertBadRequest(() -> validator.validateValueType(null), "SETTINGS_INVALID_VALUE_TYPE");
    assertBadRequest(() -> validator.validateValueType(""), "SETTINGS_INVALID_VALUE_TYPE");
    assertBadRequest(() -> validator.validateValueType("FLOAT"), "SETTINGS_INVALID_VALUE_TYPE");
  }

  @Test
  void nameAndDescriptionValidationEnforceBounds() {
    assertEquals("系统名称", validator.validateName("  系统名称  "));
    assertBadRequest(() -> validator.validateName(null), "SETTINGS_INVALID_NAME");
    assertBadRequest(() -> validator.validateName("  "), "SETTINGS_INVALID_NAME");
    assertBadRequest(() -> validator.validateName("x".repeat(161)), "SETTINGS_INVALID_NAME");

    assertNull(validator.validateDescription(null));
    assertNull(validator.validateDescription("   "));
    assertEquals("说明内容", validator.validateDescription("  说明内容 "));
    assertBadRequest(
        () -> validator.validateDescription("d".repeat(501)), "SETTINGS_INVALID_DESCRIPTION");
  }

  @Test
  void booleanValidationNormalizesCaseAndRejectsNonBooleans() {
    assertNull(validator.validateAndNormalizeValue(SystemSettingValueType.BOOLEAN, null, null));
    assertEquals(
        "true", validator.validateAndNormalizeValue(SystemSettingValueType.BOOLEAN, "true", null));
    assertEquals(
        "true",
        validator.validateAndNormalizeValue(SystemSettingValueType.BOOLEAN, "  TRUE ", null));
    assertEquals(
        "false",
        validator.validateAndNormalizeValue(SystemSettingValueType.BOOLEAN, "False", null));

    assertInvalidValue(SystemSettingValueType.BOOLEAN, "", null);
    assertInvalidValue(SystemSettingValueType.BOOLEAN, "1", null);
    assertInvalidValue(SystemSettingValueType.BOOLEAN, "0", null);
    assertInvalidValue(SystemSettingValueType.BOOLEAN, "yes", null);
  }

  @Test
  void integerValidationParsesLongAndEnforcesConstraints() {
    assertEquals(
        "42", validator.validateAndNormalizeValue(SystemSettingValueType.INTEGER, " +42 ", null));
    assertEquals(
        "-100",
        validator.validateAndNormalizeValue(SystemSettingValueType.INTEGER, "-100", null));
    String bounds = "{\"min\":1,\"max\":60}";
    assertEquals(
        "30", validator.validateAndNormalizeValue(SystemSettingValueType.INTEGER, "30", bounds));

    assertInvalidValue(SystemSettingValueType.INTEGER, "0", bounds);
    assertInvalidValue(SystemSettingValueType.INTEGER, "61", bounds);
    assertInvalidValue(SystemSettingValueType.INTEGER, "", null);
    assertInvalidValue(SystemSettingValueType.INTEGER, "3.14", null);
    assertInvalidValue(SystemSettingValueType.INTEGER, "not-a-number", null);
  }

  @Test
  void decimalValidationParsesBigDecimalAndEnforcesConstraints() {
    assertEquals(
        "3.14",
        validator.validateAndNormalizeValue(SystemSettingValueType.DECIMAL, " 3.14 ", null));
    assertEquals(
        "-0.25",
        validator.validateAndNormalizeValue(SystemSettingValueType.DECIMAL, "-0.25", null));
    String bounds = "{\"min\":0.5,\"max\":10.5}";
    assertEquals(
        "5.25",
        validator.validateAndNormalizeValue(SystemSettingValueType.DECIMAL, "5.25", bounds));

    assertInvalidValue(SystemSettingValueType.DECIMAL, "0.49", bounds);
    assertInvalidValue(SystemSettingValueType.DECIMAL, "10.51", bounds);
    assertInvalidValue(SystemSettingValueType.DECIMAL, "  ", null);
    assertInvalidValue(SystemSettingValueType.DECIMAL, "NaN", null);
  }

  @Test
  void enumValidationChecksDeclaredOptionsAndRejectsInvalidSchemas() {
    String options = "[{\"label\":\"低\",\"value\":\"low\"},{\"label\":\"高\",\"value\":\"high\"}]";
    String normalizedOptions = validator.validateOptionsJson(SystemSettingValueType.ENUM, options);
    assertEquals(
        "low",
        validator.validateAndNormalizeValue(
            SystemSettingValueType.ENUM, " low ", normalizedOptions));

    assertInvalidValue(SystemSettingValueType.ENUM, "medium", normalizedOptions);
    assertBadRequest(
        () -> validator.validateAndNormalizeValue(SystemSettingValueType.ENUM, "low", null),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.ENUM, null),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.ENUM, "[]"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.ENUM, "{}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.ENUM, "[\"a\"]"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.ENUM, "[{\"label\":\"x\"}]"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () ->
            validator.validateOptionsJson(
                SystemSettingValueType.ENUM, "[{\"label\":123,\"value\":\"a\"}]"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () ->
            validator.validateOptionsJson(
                SystemSettingValueType.ENUM,
                "[{\"label\":\"A\",\"value\":\"dup\"},{\"label\":\"B\",\"value\":\"dup\"}]"),
        "SETTINGS_INVALID_OPTIONS");
  }

  @Test
  void jsonValidationParsesCleanlyAndRejectsTrailingTokens() {
    assertEquals(
        "{\"enabled\":true,\"retries\":3}",
        validator.validateAndNormalizeValue(
            SystemSettingValueType.JSON, " { \"enabled\" : true, \"retries\" : 3 } ", null));
    assertEquals(
        "[1,2,3]",
        validator.validateAndNormalizeValue(SystemSettingValueType.JSON, "[1, 2, 3]", null));

    assertInvalidValue(SystemSettingValueType.JSON, "   ", null);
    assertInvalidValue(SystemSettingValueType.JSON, "{broken", null);
    assertInvalidValue(SystemSettingValueType.JSON, "{\"a\":1} trailing", null);
  }

  @Test
  void stringAndSecretValidationEnforceMaxLengthAndRegex() {
    String exact8192 = "a".repeat(8192);
    assertEquals(
        exact8192,
        validator.validateAndNormalizeValue(SystemSettingValueType.STRING, exact8192, null));
    assertEquals(
        "sk-live-secret",
        validator.validateAndNormalizeValue(
            SystemSettingValueType.SECRET, "sk-live-secret", null));
    assertEquals(
        "", validator.validateAndNormalizeValue(SystemSettingValueType.STRING, "", null));

    assertInvalidValue(SystemSettingValueType.STRING, "a".repeat(8193), null);
    assertInvalidValue(SystemSettingValueType.SECRET, "s".repeat(8193), null);

    String constraints =
        validator.validateOptionsJson(
            SystemSettingValueType.STRING, "{\"maxLength\":10,\"regex\":\"^[a-z0-9-]+$\"}");
    assertEquals(
        "abc-123",
        validator.validateAndNormalizeValue(SystemSettingValueType.STRING, "abc-123", constraints));
    assertInvalidValue(SystemSettingValueType.STRING, "too-long-value", constraints);
    assertInvalidValue(SystemSettingValueType.STRING, "BAD_CHAR", constraints);
  }

  @Test
  void optionsJsonConstraintsRejectInvalidDefinitions() {
    assertNull(validator.validateOptionsJson(SystemSettingValueType.STRING, "  "));
    assertEquals(
        "{\"min\":1,\"max\":10}",
        validator.validateOptionsJson(SystemSettingValueType.INTEGER, "{\"min\":1,\"max\":10}"));

    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.INTEGER, "{\"min\":10,\"max\":1}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.INTEGER, "{\"min\":\"abc\"}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.STRING, "{\"maxLength\":0}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.STRING, "{\"maxLength\":9000}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.STRING, "{\"regex\":123}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () -> validator.validateOptionsJson(SystemSettingValueType.STRING, "{\"regex\":\"[unclosed\"}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () ->
            validator.validateOptionsJson(
                SystemSettingValueType.STRING, "{\"regex\":\"" + "a".repeat(257) + "\"}"),
        "SETTINGS_INVALID_OPTIONS");
    assertBadRequest(
        () ->
            validator.validateOptionsJson(
                SystemSettingValueType.STRING, "\"" + "x".repeat(16385) + "\""),
        "SETTINGS_INVALID_OPTIONS");
  }

  private void assertInvalidKey(final String key) {
    assertBadRequest(() -> validator.validateKey(key), "SETTINGS_INVALID_KEY");
  }

  private void assertInvalidValue(
      final SystemSettingValueType type, final String value, final String optionsJson) {
    assertBadRequest(
        () -> validator.validateAndNormalizeValue(type, value, optionsJson),
        "SETTINGS_INVALID_VALUE");
  }

  private void assertBadRequest(final Runnable action, final String expectedCode) {
    SystemSettingException ex = assertThrows(SystemSettingException.class, action::run);
    assertEquals(400, ex.httpStatus());
    assertEquals(expectedCode, ex.code());
  }
}
