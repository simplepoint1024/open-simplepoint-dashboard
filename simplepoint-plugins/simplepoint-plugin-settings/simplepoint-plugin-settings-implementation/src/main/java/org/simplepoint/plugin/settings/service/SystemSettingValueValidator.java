package org.simplepoint.plugin.settings.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.simplepoint.plugin.settings.api.model.SystemSettingCategory;
import org.simplepoint.plugin.settings.api.model.SystemSettingValueType;

/**
 * Strict schema validator and canonical value normalizer for all supported system setting value
 * types, keys, categories, and JSON option/constraint specifications.
 */
public final class SystemSettingValueValidator {

  /** Maximum allowed length for STRING and SECRET setting values. */
  public static final int MAX_TEXT_VALUE_LENGTH = 8192;

  /** Maximum allowed length for setting display names. */
  public static final int MAX_NAME_LENGTH = 160;

  /** Maximum allowed length for setting descriptions. */
  public static final int MAX_DESCRIPTION_LENGTH = 500;

  /** Maximum allowed length for optionsJson definitions. */
  public static final int MAX_OPTIONS_JSON_LENGTH = 16384;

  /** Maximum allowed length for regex constraints inside optionsJson. */
  public static final int MAX_REGEX_LENGTH = 256;

  private static final Pattern SETTING_KEY_PATTERN =
      Pattern.compile("^[a-z][a-z0-9._-]{1,127}$");

  private final ObjectMapper strictMapper;

  /** Creates a validator backed by a default strict Jackson ObjectMapper. */
  public SystemSettingValueValidator() {
    this(new ObjectMapper());
  }

  /**
   * Creates a validator using a strict copy of the supplied Jackson ObjectMapper.
   *
   * @param objectMapper base ObjectMapper instance
   */
  public SystemSettingValueValidator(final ObjectMapper objectMapper) {
    ObjectMapper base = objectMapper == null ? new ObjectMapper() : objectMapper;
    this.strictMapper =
        base.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  }

  /** Validates and normalizes a setting key against {@code ^[a-z][a-z0-9._-]{1,127}$}. */
  public String validateKey(final String rawKey) {
    if (rawKey == null || rawKey.isBlank()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_KEY", "settings.error.invalidKey", "系统参数键不能为空");
    }
    String normalized = rawKey.trim();
    if (!SETTING_KEY_PATTERN.matcher(normalized).matches()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_KEY",
          "settings.error.invalidKey",
          "系统参数键格式无效，需以小写字母开头并仅包含小写字母、数字、点、下划线或连字符（2-128位）");
    }
    return normalized;
  }

  /** Validates and normalizes a category name against {@link SystemSettingCategory}. */
  public SystemSettingCategory validateCategory(final String rawCategory) {
    if (rawCategory == null || rawCategory.isBlank()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_CATEGORY", "settings.error.invalidCategory", "系统参数分类不能为空");
    }
    String normalized = rawCategory.trim().toUpperCase(Locale.ROOT);
    try {
      return SystemSettingCategory.valueOf(normalized);
    } catch (IllegalArgumentException ex) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_CATEGORY", "settings.error.invalidCategory", "不支持的系统参数分类");
    }
  }

  /** Validates and normalizes a value type name against {@link SystemSettingValueType}. */
  public SystemSettingValueType validateValueType(final String rawValueType) {
    if (rawValueType == null || rawValueType.isBlank()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE_TYPE", "settings.error.invalidValueType", "系统参数值类型不能为空");
    }
    String normalized = rawValueType.trim().toUpperCase(Locale.ROOT);
    try {
      return SystemSettingValueType.valueOf(normalized);
    } catch (IllegalArgumentException ex) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE_TYPE", "settings.error.invalidValueType", "不支持的系统参数值类型");
    }
  }

  /** Validates and trims a required display name within the column length bound. */
  public String validateName(final String rawName) {
    if (rawName == null || rawName.isBlank()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_NAME", "settings.error.invalidName", "系统参数名称不能为空");
    }
    String trimmed = rawName.trim();
    if (trimmed.length() > MAX_NAME_LENGTH
        || trimmed.codePointCount(0, trimmed.length()) > MAX_NAME_LENGTH) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_NAME",
          "settings.error.invalidName",
          "系统参数名称长度不能超过 160 个字符");
    }
    return trimmed;
  }

  /** Validates and trims an optional description within the column length bound. */
  public String validateDescription(final String rawDescription) {
    if (rawDescription == null || rawDescription.isBlank()) {
      return null;
    }
    String trimmed = rawDescription.trim();
    if (trimmed.length() > MAX_DESCRIPTION_LENGTH
        || trimmed.codePointCount(0, trimmed.length()) > MAX_DESCRIPTION_LENGTH) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_DESCRIPTION",
          "settings.error.invalidDescription",
          "系统参数说明长度不能超过 500 个字符");
    }
    return trimmed;
  }

  /**
   * Validates and canonically serializes {@code optionsJson} according to the setting's value type.
   *
   * @param valueType setting value type
   * @param rawOptionsJson optional JSON array of enum options or constraint object
   * @return canonical JSON string or null when absent for non-ENUM types
   */
  public String validateOptionsJson(
      final SystemSettingValueType valueType, final String rawOptionsJson) {
    if (rawOptionsJson == null || rawOptionsJson.isBlank()) {
      if (valueType == SystemSettingValueType.ENUM) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_OPTIONS",
            "settings.error.invalidOptions",
            "枚举类型系统参数必须配置有效的 optionsJson 选项列表");
      }
      return null;
    }
    String trimmed = rawOptionsJson.trim();
    if (trimmed.length() > MAX_OPTIONS_JSON_LENGTH) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_OPTIONS",
          "settings.error.invalidOptions",
          "optionsJson 长度超出最大限制");
    }
    JsonNode root = parseJson(trimmed, "SETTINGS_INVALID_OPTIONS", "settings.error.invalidOptions");
    if (valueType == SystemSettingValueType.ENUM) {
      extractEnumValues(root);
    } else if (root.isObject()) {
      validateConstraintsObject(root);
    }
    return writeCanonicalJson(root, "SETTINGS_INVALID_OPTIONS", "settings.error.invalidOptions");
  }

  /**
   * Validates and canonically normalizes a setting value according to its declared value type and
   * optional {@code optionsJson} schema.
   *
   * @param valueType declared setting value type
   * @param rawValue raw input value (may be null to represent an unset value)
   * @param optionsJson optional enum options or value constraints JSON
   * @return canonically normalized value, or null when {@code rawValue} is null
   */
  public String validateAndNormalizeValue(
      final SystemSettingValueType valueType,
      final String rawValue,
      final String optionsJson) {
    if (rawValue == null) {
      return null;
    }
    return switch (valueType) {
      case BOOLEAN -> validateBoolean(rawValue);
      case INTEGER -> validateInteger(rawValue, optionsJson);
      case DECIMAL -> validateDecimal(rawValue, optionsJson);
      case ENUM -> validateEnum(rawValue, optionsJson);
      case JSON -> validateJson(rawValue);
      case STRING, SECRET -> validateText(rawValue, optionsJson);
    };
  }

  private String validateBoolean(final String rawValue) {
    String trimmed = rawValue.trim();
    if ("true".equalsIgnoreCase(trimmed)) {
      return "true";
    }
    if ("false".equalsIgnoreCase(trimmed)) {
      return "false";
    }
    throw SystemSettingException.badRequest(
        "SETTINGS_INVALID_VALUE",
        "settings.error.invalidBooleanValue",
        "布尔类型参数仅支持 true 或 false");
  }

  private String validateInteger(final String rawValue, final String optionsJson) {
    String trimmed = rawValue.trim();
    if (trimmed.isEmpty()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.invalidIntegerValue",
          "整数类型参数值不能为空白");
    }
    final long parsed;
    try {
      parsed = Long.parseLong(trimmed);
    } catch (NumberFormatException ex) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.invalidIntegerValue",
          "整数类型参数值格式无效");
    }
    JsonNode constraints = parseOptionalConstraints(optionsJson);
    if (constraints != null) {
      BigDecimal value = BigDecimal.valueOf(parsed);
      enforceNumericBounds(value, constraints);
    }
    return Long.toString(parsed);
  }

  private String validateDecimal(final String rawValue, final String optionsJson) {
    String trimmed = rawValue.trim();
    if (trimmed.isEmpty()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.invalidDecimalValue",
          "数值类型参数值不能为空白");
    }
    final BigDecimal decimal;
    try {
      decimal = new BigDecimal(trimmed);
    } catch (NumberFormatException ex) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.invalidDecimalValue",
          "小数类型参数值格式无效");
    }
    JsonNode constraints = parseOptionalConstraints(optionsJson);
    if (constraints != null) {
      enforceNumericBounds(decimal, constraints);
    }
    return decimal.toPlainString();
  }

  private String validateEnum(final String rawValue, final String optionsJson) {
    if (optionsJson == null || optionsJson.isBlank()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_OPTIONS",
          "settings.error.invalidOptions",
          "枚举类型系统参数缺少 optionsJson 选项定义");
    }
    JsonNode root =
        parseJson(optionsJson.trim(), "SETTINGS_INVALID_OPTIONS", "settings.error.invalidOptions");
    Set<String> allowedValues = extractEnumValues(root);
    String trimmed = rawValue.trim();
    if (!allowedValues.contains(trimmed)) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.invalidEnumValue",
          "枚举类型参数值不在允许的选项范围内");
    }
    return trimmed;
  }

  private String validateJson(final String rawValue) {
    String trimmed = rawValue.trim();
    if (trimmed.isEmpty()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.invalidJsonValue",
          "JSON 类型参数值不能为空白");
    }
    JsonNode node = parseJson(trimmed, "SETTINGS_INVALID_VALUE", "settings.error.invalidJsonValue");
    return writeCanonicalJson(node, "SETTINGS_INVALID_VALUE", "settings.error.invalidJsonValue");
  }

  private String validateText(final String rawValue, final String optionsJson) {
    if (rawValue.length() > MAX_TEXT_VALUE_LENGTH) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.valueTooLong",
          "文本或密钥类型参数值长度不能超过 8192 个字符");
    }
    JsonNode constraints = parseOptionalConstraints(optionsJson);
    if (constraints != null) {
      JsonNode maxLengthNode = constraints.get("maxLength");
      if (maxLengthNode != null && !maxLengthNode.isNull()) {
        int maxLength = maxLengthNode.asInt();
        if (rawValue.codePointCount(0, rawValue.length()) > maxLength) {
          throw SystemSettingException.badRequest(
              "SETTINGS_INVALID_VALUE",
              "settings.error.valueTooLong",
              "参数值长度超出配置的 maxLength 限制");
        }
      }
      JsonNode regexNode = constraints.get("regex");
      if (regexNode != null && regexNode.isTextual() && !regexNode.asText().isBlank()) {
        Pattern pattern = compileRegex(regexNode.asText());
        if (!pattern.matcher(rawValue).matches()) {
          throw SystemSettingException.badRequest(
              "SETTINGS_INVALID_VALUE",
              "settings.error.valuePatternMismatch",
              "参数值不符合配置的正则校验规则");
        }
      }
    }
    return rawValue;
  }

  private Set<String> extractEnumValues(final JsonNode root) {
    if (!root.isArray() || root.isEmpty()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_OPTIONS",
          "settings.error.invalidOptions",
          "枚举类型 optionsJson 必须为非空数组，包含 {label, value} 项");
    }
    Set<String> allowed = new LinkedHashSet<>();
    for (JsonNode item : root) {
      if (!item.isObject()) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_OPTIONS",
            "settings.error.invalidOptions",
            "枚举选项元素必须为 JSON 对象");
      }
      JsonNode valueNode = item.get("value");
      if (valueNode == null || !valueNode.isTextual() || valueNode.asText().isBlank()) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_OPTIONS",
            "settings.error.invalidOptions",
            "枚举选项必须包含非空的字符串 value 字段");
      }
      JsonNode labelNode = item.get("label");
      if (labelNode != null && !labelNode.isNull() && !labelNode.isTextual()) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_OPTIONS",
            "settings.error.invalidOptions",
            "枚举选项 label 字段必须为字符串");
      }
      String optionValue = valueNode.asText().trim();
      if (!allowed.add(optionValue)) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_OPTIONS",
            "settings.error.invalidOptions",
            "枚举选项中存在重复的 value 定义");
      }
    }
    return allowed;
  }

  private void validateConstraintsObject(final JsonNode constraints) {
    BigDecimal min = readOptionalBound(constraints, "min");
    BigDecimal max = readOptionalBound(constraints, "max");
    if (min != null && max != null && min.compareTo(max) > 0) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_OPTIONS",
          "settings.error.invalidOptions",
          "约束配置中 min 不能大于 max");
    }
    JsonNode maxLengthNode = constraints.get("maxLength");
    if (maxLengthNode != null && !maxLengthNode.isNull()) {
      if (!maxLengthNode.isIntegralNumber()
          || maxLengthNode.asInt() <= 0
          || maxLengthNode.asInt() > MAX_TEXT_VALUE_LENGTH) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_OPTIONS",
            "settings.error.invalidOptions",
            "约束配置中 maxLength 必须为 1 到 8192 之间的整数");
      }
    }
    JsonNode regexNode = constraints.get("regex");
    if (regexNode != null && !regexNode.isNull()) {
      if (!regexNode.isTextual()) {
        throw SystemSettingException.badRequest(
            "SETTINGS_INVALID_OPTIONS",
            "settings.error.invalidOptions",
            "约束配置中 regex 必须为字符串");
      }
      String patternText = regexNode.asText();
      if (!patternText.isBlank()) {
        compileRegex(patternText);
      }
    }
  }

  private void enforceNumericBounds(final BigDecimal value, final JsonNode constraints) {
    BigDecimal min = readOptionalBound(constraints, "min");
    if (min != null && value.compareTo(min) < 0) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.valueOutOfRange",
          "数值参数小于允许的最小值");
    }
    BigDecimal max = readOptionalBound(constraints, "max");
    if (max != null && value.compareTo(max) > 0) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_VALUE",
          "settings.error.valueOutOfRange",
          "数值参数大于允许的最大值");
    }
  }

  private BigDecimal readOptionalBound(final JsonNode constraints, final String fieldName) {
    JsonNode node = constraints.get(fieldName);
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isNumber()) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_OPTIONS",
          "settings.error.invalidOptions",
          "约束配置中数值边界必须为数字类型");
    }
    return node.decimalValue();
  }

  private JsonNode parseOptionalConstraints(final String optionsJson) {
    if (optionsJson == null || optionsJson.isBlank()) {
      return null;
    }
    JsonNode root =
        parseJson(optionsJson.trim(), "SETTINGS_INVALID_OPTIONS", "settings.error.invalidOptions");
    return root.isObject() ? root : null;
  }

  private Pattern compileRegex(final String regex) {
    if (regex.length() > MAX_REGEX_LENGTH) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_OPTIONS",
          "settings.error.invalidOptions",
          "正则表达式长度不能超过 256 个字符");
    }
    try {
      return Pattern.compile(regex);
    } catch (PatternSyntaxException ex) {
      throw SystemSettingException.badRequest(
          "SETTINGS_INVALID_OPTIONS",
          "settings.error.invalidOptions",
          "正则表达式语法无效");
    }
  }

  private JsonNode parseJson(
      final String json, final String errorCode, final String messageKey) {
    try {
      return strictMapper.readTree(json);
    } catch (JsonProcessingException ex) {
      throw SystemSettingException.badRequest(
          errorCode, messageKey, "无效的 JSON 格式内容");
    }
  }

  private String writeCanonicalJson(
      final JsonNode node, final String errorCode, final String messageKey) {
    try {
      return strictMapper.writeValueAsString(node);
    } catch (JsonProcessingException ex) {
      throw SystemSettingException.badRequest(
          errorCode, messageKey, "无法序列化 JSON 内容");
    }
  }
}
