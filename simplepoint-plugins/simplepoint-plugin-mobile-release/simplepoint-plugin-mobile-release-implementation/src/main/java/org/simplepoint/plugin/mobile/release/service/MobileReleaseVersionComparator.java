package org.simplepoint.plugin.mobile.release.service;

import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.simplepoint.plugin.mobile.release.api.MobileReleaseException;
import org.simplepoint.plugin.mobile.release.api.entity.MobileAppReleaseEntity;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleasePlatform;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseStatus;

/** Pure validation, normalization, URL safety, checksum, and SemVer comparison helpers. */
final class MobileReleaseVersionComparator {

  static final String APK_MEDIA_TYPE = "application/vnd.android.package-archive";
  static final String OCTET_STREAM_MEDIA_TYPE = "application/octet-stream";
  static final String INTERNAL_DOWNLOAD_PREFIX = "/common/mobile-releases/";

  private static final int MAX_VERSION_NAME_LENGTH = 64;
  private static final int MAX_DOWNLOAD_URL_LENGTH = 1024;
  private static final int MAX_STORAGE_OBJECT_ID_LENGTH = 64;
  private static final int MAX_FILE_NAME_LENGTH = 255;
  private static final int MAX_RELEASE_NOTES_LENGTH = 16_000;
  private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");
  private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".apk", ".aab", ".ipa");

  private MobileReleaseVersionComparator() {}

  static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  static String normalizePlatform(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_PLATFORM",
          "mobileRelease.error.invalidPlatform",
          "移动平台不能为空，仅支持 ANDROID 或 IOS");
    }
    try {
      return MobileReleasePlatform.valueOf(trimmed.toUpperCase(Locale.ROOT)).name();
    } catch (IllegalArgumentException ex) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_PLATFORM",
          "mobileRelease.error.invalidPlatform",
          "不支持的移动平台: " + trimmed,
          ex);
    }
  }

  static String normalizeStatus(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_STATUS",
          "mobileRelease.error.invalidStatus",
          "发布状态不能为空");
    }
    try {
      return MobileReleaseStatus.valueOf(trimmed.toUpperCase(Locale.ROOT)).name();
    } catch (IllegalArgumentException ex) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_STATUS",
          "mobileRelease.error.invalidStatus",
          "不支持的发布状态: " + trimmed,
          ex);
    }
  }

  static String validateVersionName(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null
        || trimmed.length() > MAX_VERSION_NAME_LENGTH
        || containsControlChars(trimmed)) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_VERSION_NAME",
          "mobileRelease.error.invalidVersionName",
          "版本号不能为空且长度不能超过 64 个字符");
    }
    return trimmed;
  }

  static long validateBuildNumber(final Long buildNumber) {
    if (buildNumber == null || buildNumber <= 0L) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_BUILD_NUMBER",
          "mobileRelease.error.invalidBuildNumber",
          "构建号必须为大于 0 的整数");
    }
    return buildNumber;
  }

  static Long validateMinSupportedBuildNumber(
      final Long minSupportedBuildNumber, final long buildNumber) {
    if (minSupportedBuildNumber == null) {
      return null;
    }
    if (minSupportedBuildNumber <= 0L || minSupportedBuildNumber > buildNumber) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_MIN_SUPPORTED_BUILD",
          "mobileRelease.error.invalidMinSupportedBuild",
          "最低兼容构建号必须大于 0 且不能高于当前构建号");
    }
    return minSupportedBuildNumber;
  }

  static String validateReleaseNotes(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed != null && trimmed.length() > MAX_RELEASE_NOTES_LENGTH) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_REQUEST",
          "mobileRelease.error.invalidRequest",
          "更新说明长度不能超过 16000 个字符");
    }
    return trimmed;
  }

  static String validateStorageObjectId(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed != null
        && (trimmed.length() > MAX_STORAGE_OBJECT_ID_LENGTH || containsControlChars(trimmed))) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_REQUEST",
          "mobileRelease.error.invalidRequest",
          "对象存储标识格式无效");
    }
    return trimmed;
  }

  static String validateDownloadUrl(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    if (trimmed.length() > MAX_DOWNLOAD_URL_LENGTH
        || containsControlChars(trimmed)
        || containsWhitespace(trimmed)) {
      throw invalidDownloadUrl();
    }
    if (trimmed.startsWith(INTERNAL_DOWNLOAD_PREFIX)) {
      if (trimmed.contains("..") || trimmed.contains("//") || trimmed.contains("\\")) {
        throw invalidDownloadUrl();
      }
      return trimmed;
    }
    URI uri;
    try {
      uri = URI.create(trimmed);
    } catch (IllegalArgumentException ex) {
      throw invalidDownloadUrl();
    }
    String scheme = uri.getScheme();
    if (scheme == null) {
      throw invalidDownloadUrl();
    }
    String lowerScheme = scheme.toLowerCase(Locale.ROOT);
    if (!"https".equals(lowerScheme) && !"http".equals(lowerScheme)) {
      throw invalidDownloadUrl();
    }
    if (trimToNull(uri.getHost()) == null) {
      throw invalidDownloadUrl();
    }
    return trimmed;
  }

  static String sanitizePackageFileName(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null || containsControlChars(trimmed)) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_FILE",
          "mobileRelease.error.invalidFile",
          "安装包文件名无效");
    }
    int slashIndex = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
    String baseName = slashIndex >= 0 ? trimmed.substring(slashIndex + 1).trim() : trimmed;
    if (baseName.isEmpty()
        || baseName.length() > MAX_FILE_NAME_LENGTH
        || baseName.contains("..")) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_FILE",
          "mobileRelease.error.invalidFile",
          "安装包文件名不合法");
    }
    int dotIndex = baseName.lastIndexOf('.');
    if (dotIndex <= 0) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_FILE_TYPE",
          "mobileRelease.error.invalidFileType",
          "仅支持上传 .apk、.aab 或 .ipa 安装包文件");
    }
    String extension = baseName.substring(dotIndex).toLowerCase(Locale.ROOT);
    if (!ALLOWED_EXTENSIONS.contains(extension)) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_FILE_TYPE",
          "mobileRelease.error.invalidFileType",
          "不支持的安装包格式: " + extension + "，仅支持 .apk、.aab 或 .ipa");
    }
    return baseName;
  }

  static String sanitizeOptionalFileName(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    if (trimmed.length() > MAX_FILE_NAME_LENGTH
        || containsControlChars(trimmed)
        || trimmed.contains("/")
        || trimmed.contains("\\")
        || trimmed.contains("..")) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_FILE",
          "mobileRelease.error.invalidFile",
          "安装包文件名不合法");
    }
    return trimmed;
  }

  static Long validateOptionalFileSize(final Long fileSize) {
    if (fileSize != null && fileSize < 0L) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_REQUEST",
          "mobileRelease.error.invalidRequest",
          "文件大小不能为负数");
    }
    return fileSize;
  }

  static String normalizeOptionalSha256(final String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    String lower = trimmed.toLowerCase(Locale.ROOT);
    if (!SHA256_PATTERN.matcher(lower).matches()) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_INVALID_SHA256",
          "mobileRelease.error.invalidSha256",
          "SHA-256 校验值格式无效，应为 64 位十六进制字符");
    }
    return lower;
  }

  static String sha256Hex(final byte[] bytes) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(bytes));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
    }
  }

  static String contentTypeForFileName(final String fileName) {
    if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
      return APK_MEDIA_TYPE;
    }
    return OCTET_STREAM_MEDIA_TYPE;
  }

  static String resolveEffectiveDownloadUrl(final MobileAppReleaseEntity entity) {
    String explicit = trimToNull(entity.getDownloadUrl());
    if (explicit != null) {
      return explicit;
    }
    if (trimToNull(entity.getStorageObjectId()) != null && trimToNull(entity.getId()) != null) {
      return INTERNAL_DOWNLOAD_PREFIX + entity.getId().trim() + "/download";
    }
    return null;
  }

  /**
   * Compares two dot-separated SemVer strings numerically. Leading {@code v}/{@code V} prefixes and
   * {@code +build} suffixes are ignored; a final release ranks higher than a pre-release carrying
   * the same numeric core.
   *
   * @param left left version string
   * @param right right version string
   * @return positive if {@code left > right}, zero if equal, negative if {@code left < right}
   */
  static int compareSemVer(final String left, final String right) {
    ParsedVersion a = ParsedVersion.parse(left);
    ParsedVersion b = ParsedVersion.parse(right);
    int maxLen = Math.max(a.segments.length, b.segments.length);
    for (int index = 0; index < maxLen; index++) {
      String segA = index < a.segments.length ? a.segments[index] : "0";
      String segB = index < b.segments.length ? b.segments[index] : "0";
      int cmp = compareSegment(segA, segB);
      if (cmp != 0) {
        return cmp;
      }
    }
    if (a.preRelease == null && b.preRelease == null) {
      return 0;
    }
    if (a.preRelease == null) {
      return 1;
    }
    if (b.preRelease == null) {
      return -1;
    }
    return a.preRelease.compareToIgnoreCase(b.preRelease);
  }

  private static int compareSegment(final String left, final String right) {
    Long numA = tryParseNonNegativeLong(left);
    Long numB = tryParseNonNegativeLong(right);
    if (numA != null && numB != null) {
      return Long.compare(numA, numB);
    }
    return left.compareToIgnoreCase(right);
  }

  private static Long tryParseNonNegativeLong(final String segment) {
    if (segment == null || segment.isEmpty()) {
      return 0L;
    }
    for (int i = 0; i < segment.length(); i++) {
      char ch = segment.charAt(i);
      if (ch < '0' || ch > '9') {
        return null;
      }
    }
    try {
      return Long.parseLong(segment);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static boolean containsControlChars(final String value) {
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch < 0x20 || ch == 0x7F) {
        return true;
      }
    }
    return false;
  }

  private static boolean containsWhitespace(final String value) {
    for (int i = 0; i < value.length(); i++) {
      if (Character.isWhitespace(value.charAt(i))) {
        return true;
      }
    }
    return false;
  }

  private static MobileReleaseException invalidDownloadUrl() {
    return new MobileReleaseException(
        400,
        "MOBILE_RELEASE_INVALID_DOWNLOAD_URL",
        "mobileRelease.error.invalidDownloadUrl",
        "下载地址仅支持 https://、http:// 或 /common/mobile-releases/... 路径");
  }

  private record ParsedVersion(String[] segments, String preRelease) {

    private static ParsedVersion parse(final String raw) {
      String cleaned = trimToNull(raw);
      if (cleaned == null) {
        return new ParsedVersion(new String[] {"0"}, null);
      }
      if ((cleaned.startsWith("v") || cleaned.startsWith("V")) && cleaned.length() > 1) {
        cleaned = cleaned.substring(1);
      }
      int plusIndex = cleaned.indexOf('+');
      if (plusIndex >= 0) {
        cleaned = cleaned.substring(0, plusIndex);
      }
      String preRelease = null;
      int dashIndex = cleaned.indexOf('-');
      if (dashIndex >= 0) {
        preRelease = trimToNull(cleaned.substring(dashIndex + 1));
        cleaned = cleaned.substring(0, dashIndex);
      }
      String[] segments = cleaned.isEmpty() ? new String[] {"0"} : cleaned.split("\\.");
      return new ParsedVersion(segments, preRelease);
    }
  }
}
