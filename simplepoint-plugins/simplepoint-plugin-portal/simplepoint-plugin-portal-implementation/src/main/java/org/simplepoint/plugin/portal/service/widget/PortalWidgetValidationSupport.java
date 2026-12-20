package org.simplepoint.plugin.portal.service.widget;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.simplepoint.plugin.portal.api.PortalException;

/**
 * Shared server-side validation primitives reused by declarative {@code @PortalWidget}
 * specifications (safe URLs, XSS-hardened Markdown, allowlisted HTTPS hosts, and preset filters).
 */
public final class PortalWidgetValidationSupport {

  /** Maximum Unicode code points allowed in a Markdown announcement widget. */
  public static final int MAX_MARKDOWN_CODE_POINTS = 8000;

  /** Maximum quick link entries in one widget. */
  public static final int MAX_QUICK_LINKS = 16;

  /** Maximum quick-create business form entries in one widget. */
  public static final int MAX_QUICK_CREATE_ITEMS = 16;

  /** Maximum analytics widget IDs in a slice widget. */
  public static final int MAX_SLICE_WIDGET_IDS = 12;

  /** Maximum child tabs in one {@code layout.tabs} container. */
  public static final int MAX_TABS = 8;

  /** Maximum slides in one banner carousel widget. */
  public static final int MAX_BANNER_SLIDES = 10;

  /** Maximum curated policy documents in one widget. */
  public static final int MAX_FEATURED_DOCS = 20;

  /** Maximum AI quick prompt chips in one widget. */
  public static final int MAX_AI_PROMPTS = 8;

  /** Maximum preset filters in one widget. */
  public static final int MAX_PRESET_FILTERS = 5;

  private static final Pattern UNSAFE_MARKDOWN_HTML =
      Pattern.compile(
          "(?is)<\\s*/?\\s*(script|iframe|object|embed|style|form|input|svg|math|link|meta|base)\\b"
              + "|\\bon[a-z]+\\s*="
              + "|javascript\\s*:"
              + "|vbscript\\s*:"
              + "|data\\s*:\\s*text/html");

  private static final Pattern SAFE_HOST_PATTERN =
      Pattern.compile(
          "^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"
              + "(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$");

  private static final Set<String> VALID_FILTER_OPERATORS =
      Set.of("EQ", "NE", "CONTAINS", "IN", "GT", "GTE", "LT", "LTE", "IS_NULL", "IS_NOT_NULL");

  private static final Set<String> VALID_DATE_RANGES =
      Set.of(
          "ALL",
          "TODAY",
          "LAST_7_DAYS",
          "LAST_30_DAYS",
          "THIS_MONTH",
          "THIS_QUARTER",
          "THIS_YEAR");

  private PortalWidgetValidationSupport() {}

  /** Allows only app-internal paths or explicit http/https URLs; blocks javascript:/data:/etc. */
  public static boolean isSafeUrl(final String url) {
    if (url == null) {
      return false;
    }
    String trimmed = url.trim();
    if (trimmed.isEmpty() || trimmed.length() > 500) {
      return false;
    }
    if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
      return true;
    }
    String lower = trimmed.toLowerCase(Locale.ROOT);
    return lower.startsWith("https://") || lower.startsWith("http://");
  }

  /** Rejects oversized or XSS/script-bearing Markdown text. */
  public static void validateSafeMarkdownText(final String markdown) {
    if (markdown.codePointCount(0, markdown.length()) > MAX_MARKDOWN_CODE_POINTS) {
      throw badConfig(
          "PORTAL_MARKDOWN_TOO_LONG",
          "portal.error.markdownTooLong",
          "Markdown 公告内容长度超出上限");
    }
    if (UNSAFE_MARKDOWN_HTML.matcher(markdown).find()) {
      throw badConfig(
          "PORTAL_MARKDOWN_UNSAFE",
          "portal.error.markdownUnsafe",
          "Markdown 内容禁止包含原始 HTML 脚本或不安全协议链接");
    }
  }

  /** Validates Markdown content and optional localized translations map. */
  public static void validateMarkdownMap(final Map<String, Object> config) {
    String content = stringValue(config.get("content"));
    if (content != null) {
      validateSafeMarkdownText(content);
    }
    Object localized = config.get("contentLocalization");
    if (localized instanceof Map<?, ?> map) {
      Object def = map.get("defaultValue");
      if (def instanceof String text && !text.isBlank()) {
        validateSafeMarkdownText(text);
      }
      Object translations = map.get("translations");
      if (translations instanceof Map<?, ?> transMap) {
        for (Object value : transMap.values()) {
          if (value instanceof String text && !text.isBlank()) {
            validateSafeMarkdownText(text);
          }
        }
      }
    }
  }

  /** Validates preset filter list bounds, required field IDs, and allowed operators. */
  public static void validatePresetFilters(final Object rawFilters) {
    if (rawFilters == null) {
      return;
    }
    if (!(rawFilters instanceof List<?> list)) {
      throw badConfig("PORTAL_FILTER_INVALID", "portal.error.filterInvalid", "预设筛选条件格式无效");
    }
    if (list.size() > MAX_PRESET_FILTERS) {
      throw badConfig("PORTAL_FILTER_LIMIT", "portal.error.filterLimit", "单个组件最多配置 5 条预设筛选条件");
    }
    for (Object entry : list) {
      if (!(entry instanceof Map<?, ?> filter)) {
        throw badConfig("PORTAL_FILTER_INVALID", "portal.error.filterInvalid", "预设筛选条件条目格式无效");
      }
      if (stringValue(filter.get("field")) == null) {
        throw badConfig(
            "PORTAL_FILTER_FIELD_REQUIRED",
            "portal.error.filterFieldRequired",
            "预设筛选条件必须指定字段");
      }
      String op = stringValue(filter.get("operator"));
      if (op != null && !VALID_FILTER_OPERATORS.contains(op.toUpperCase(Locale.ROOT))) {
        throw badConfig(
            "PORTAL_FILTER_INVALID_OPERATOR",
            "portal.error.filterInvalidOperator",
            "不支持的预设筛选运算符: " + op);
      }
    }
  }

  /** Validates optional analytics date range preset values. */
  public static void validateDateRangePreset(final String dateRange) {
    if (dateRange != null && !VALID_DATE_RANGES.contains(dateRange)) {
      throw badConfig(
          "PORTAL_ANALYTICS_INVALID_DATE_RANGE",
          "portal.error.invalidDateRange",
          "驾驶舱默认时间范围配置无效");
    }
  }

  /** Validates HTTPS-only embed URL, explicit host allowlist, and bounded pixel height. */
  public static void validateTrustedEmbedConfig(final Map<String, Object> config) {
    String rawUrl = stringValue(config.get("url"));
    if (rawUrl == null) {
      throw badConfig(
          "PORTAL_EMBED_URL_REQUIRED",
          "portal.error.embedUrlRequired",
          "受控外部嵌入组件必须配置 HTTPS 目标地址");
    }
    URI uri;
    try {
      uri = URI.create(rawUrl);
    } catch (IllegalArgumentException ex) {
      throw badConfig(
          "PORTAL_EMBED_INVALID_URL",
          "portal.error.embedInvalidUrl",
          "外部嵌入地址格式无效");
    }
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null || !"https".equalsIgnoreCase(scheme) || host == null || host.isBlank()) {
      throw badConfig(
          "PORTAL_EMBED_HTTPS_REQUIRED",
          "portal.error.embedHttpsRequired",
          "受控外部嵌入仅允许配置显式 HTTPS 协议地址");
    }
    Object rawHosts = config.get("allowedHosts");
    if (!(rawHosts instanceof List<?> hostList) || hostList.isEmpty()) {
      throw badConfig(
          "PORTAL_EMBED_ALLOWLIST_REQUIRED",
          "portal.error.embedAllowlistRequired",
          "受控外部嵌入必须显式配置域名白名单");
    }
    String normalizedHost = host.toLowerCase(Locale.ROOT);
    boolean matched = false;
    for (Object item : hostList) {
      String allowed = stringValue(item);
      if (allowed == null) {
        continue;
      }
      String lowerAllowed = allowed.toLowerCase(Locale.ROOT);
      if (!SAFE_HOST_PATTERN.matcher(lowerAllowed).matches()) {
        throw badConfig(
            "PORTAL_EMBED_INVALID_HOST",
            "portal.error.embedInvalidHost",
            "外部嵌入白名单域名格式无效: " + allowed);
      }
      if (normalizedHost.equals(lowerAllowed) || normalizedHost.endsWith("." + lowerAllowed)) {
        matched = true;
      }
    }
    if (!matched) {
      throw badConfig(
          "PORTAL_EMBED_HOST_NOT_ALLOWED",
          "portal.error.embedHostNotAllowed",
          "目标嵌入地址域名不在已配置的受信任白名单内");
    }
    Object rawHeight = config.get("height");
    if (rawHeight instanceof Number number) {
      int height = number.intValue();
      if (height < 180 || height > 1200) {
        throw badConfig(
            "PORTAL_EMBED_INVALID_HEIGHT",
            "portal.error.embedInvalidHeight",
            "外部嵌入高度须在 180 到 1200 像素之间");
      }
    }
  }

  /** Validates an optional integer bound when present in a widget config map. */
  public static void validateBoundedInt(
      final Object rawValue,
      final int min,
      final int max,
      final String code,
      final String messageKey,
      final String message) {
    if (rawValue instanceof Number number) {
      int value = number.intValue();
      if (value < min || value > max) {
        throw badConfig(code, messageKey, message);
      }
    }
  }

  /** Trims a nullable raw config value to null when empty. */
  public static String stringValue(final Object raw) {
    if (raw == null) {
      return null;
    }
    String text = String.valueOf(raw).trim();
    return text.isEmpty() ? null : text;
  }

  /** Creates a standard 400 validation exception with stable code and messageKey. */
  public static PortalException badConfig(
      final String code, final String messageKey, final String message) {
    return new PortalException(400, code, messageKey, message);
  }
}
