/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

import java.util.Locale;
import org.springframework.util.StringUtils;

/**
 * Extracts bounded, human-readable client/device metadata from standard HTTP headers
 * ({@code X-SimplePoint-Client}, {@code X-SimplePoint-Device-Name}, {@code User-Agent}, and proxy
 * IP headers) without retaining sensitive header values.
 */
public final class DeviceMetadataParser {

  /** Standard client descriptor header sent by SimplePoint native mobile apps. */
  public static final String HEADER_CLIENT = "X-SimplePoint-Client";

  /** Optional device model name header sent by SimplePoint native mobile apps. */
  public static final String HEADER_DEVICE_NAME = "X-SimplePoint-Device-Name";

  private static final int MAX_FIELD_LENGTH = 120;

  private DeviceMetadataParser() {}

  /** Parsed, display-ready device and network summary for an authenticated session. */
  public record ParsedDeviceMetadata(
      String clientType,
      String deviceName,
      String osName,
      String appVersion,
      String ipAddress) {}

  /**
   * Parses client headers and fallback OAuth client identifier into normalized session metadata.
   *
   * @param spClientHeader value of {@code X-SimplePoint-Client} (e.g. {@code mobile/android/1.0.0})
   * @param spDeviceNameHeader value of {@code X-SimplePoint-Device-Name} (e.g. {@code Samsung SM-S9260})
   * @param userAgent standard HTTP {@code User-Agent}
   * @param ipAddress resolved client IP address
   * @param fallbackClientId optional OAuth2 {@code clientId} used when headers are absent
   * @return normalized device metadata
   */
  public static ParsedDeviceMetadata parse(
      final String spClientHeader,
      final String spDeviceNameHeader,
      final String userAgent,
      final String ipAddress,
      final String fallbackClientId) {
    String cleanIp = sanitize(ipAddress, 64);
    String explicitDevice = sanitize(spDeviceNameHeader, MAX_FIELD_LENGTH);

    // 1. Native SimplePoint mobile header takes highest precedence: mobile/{android|ios}/{version}
    if (StringUtils.hasText(spClientHeader)) {
      String[] parts = spClientHeader.trim().split("/");
      if (parts.length >= 2 && "mobile".equalsIgnoreCase(parts[0].trim())) {
        String platform = parts[1].trim().toLowerCase(Locale.ROOT);
        String version = parts.length >= 3 ? sanitize(parts[2], 32) : null;
        if ("android".equals(platform)) {
          return new ParsedDeviceMetadata(
              "ANDROID",
              explicitDevice != null ? explicitDevice : "SimplePoint Android",
              "Android",
              version,
              cleanIp);
        }
        if ("ios".equals(platform)) {
          return new ParsedDeviceMetadata(
              "IOS",
              explicitDevice != null ? explicitDevice : "SimplePoint iOS",
              "iOS",
              version,
              cleanIp);
        }
      }
    }

    // 2. Fallback to User-Agent inspection
    String ua = userAgent == null ? "" : userAgent.trim();
    String uaLower = ua.toLowerCase(Locale.ROOT);
    if (uaLower.contains("simplepoint") && uaLower.contains("android")) {
      return new ParsedDeviceMetadata(
          "ANDROID",
          explicitDevice != null ? explicitDevice : "SimplePoint Android",
          "Android",
          null,
          cleanIp);
    }
    if (uaLower.contains("simplepoint") && (uaLower.contains("ios") || uaLower.contains("darwin"))) {
      return new ParsedDeviceMetadata(
          "IOS",
          explicitDevice != null ? explicitDevice : "SimplePoint iOS",
          "iOS",
          null,
          cleanIp);
    }

    if (StringUtils.hasText(fallbackClientId)
        && fallbackClientId.toLowerCase(Locale.ROOT).contains("mobile")) {
      String os = detectOs(uaLower);
      String type = "iOS".equals(os) ? "IOS" : "ANDROID";
      return new ParsedDeviceMetadata(
          type,
          explicitDevice != null ? explicitDevice : ("IOS".equals(type) ? "SimplePoint iOS" : "SimplePoint Android"),
          os != null ? os : ("IOS".equals(type) ? "iOS" : "Android"),
          null,
          cleanIp);
    }

    String os = detectOs(uaLower);
    String browser = detectBrowser(uaLower);
    String clientType = "WEB";
    if (!StringUtils.hasText(browser) && !StringUtils.hasText(os)) {
      if (StringUtils.hasText(fallbackClientId) && !"browser".equalsIgnoreCase(fallbackClientId)) {
        clientType = "CLIENT";
      }
    }
    String deviceName;
    if (explicitDevice != null) {
      deviceName = explicitDevice;
    } else if (browser != null && os != null) {
      deviceName = browser + " · " + os;
    } else if (browser != null) {
      deviceName = browser;
    } else if (os != null) {
      deviceName = os;
    } else if (StringUtils.hasText(fallbackClientId)) {
      deviceName = sanitize(fallbackClientId, MAX_FIELD_LENGTH);
    } else {
      deviceName = "Web Browser";
    }
    return new ParsedDeviceMetadata(clientType, deviceName, os, null, cleanIp);
  }

  /**
   * Resolves the client IP address from {@code X-Forwarded-For}, {@code X-Real-IP}, or remote addr.
   *
   * @param forwardedFor value of {@code X-Forwarded-For}
   * @param realIp value of {@code X-Real-IP}
   * @param remoteAddr servlet remote address
   * @return sanitized client IP address, or {@code null}
   */
  public static String resolveClientIp(
      final String forwardedFor, final String realIp, final String remoteAddr) {
    if (StringUtils.hasText(forwardedFor)) {
      String first = forwardedFor.split(",")[0].trim();
      if (StringUtils.hasText(first)) {
        return sanitize(first, 64);
      }
    }
    if (StringUtils.hasText(realIp)) {
      return sanitize(realIp, 64);
    }
    return sanitize(remoteAddr, 64);
  }

  private static String detectOs(final String uaLower) {
    if (!StringUtils.hasText(uaLower)) {
      return null;
    }
    if (uaLower.contains("iphone") || uaLower.contains("ipad") || uaLower.contains("ipod")
        || uaLower.contains("cpu os")) {
      return "iOS";
    }
    if (uaLower.contains("android")) {
      return "Android";
    }
    if (uaLower.contains("windows")) {
      return "Windows";
    }
    if (uaLower.contains("mac os x") || uaLower.contains("macintosh")) {
      return "macOS";
    }
    if (uaLower.contains("harmonyos")) {
      return "HarmonyOS";
    }
    if (uaLower.contains("linux")) {
      return "Linux";
    }
    return null;
  }

  private static String detectBrowser(final String uaLower) {
    if (!StringUtils.hasText(uaLower)) {
      return null;
    }
    if (uaLower.contains("edg/") || uaLower.contains("edge/")) {
      return "Edge";
    }
    if (uaLower.contains("opr/") || uaLower.contains("opera")) {
      return "Opera";
    }
    if (uaLower.contains("firefox/")) {
      return "Firefox";
    }
    if (uaLower.contains("chrome/") || uaLower.contains("crios/")) {
      return "Chrome";
    }
    if (uaLower.contains("safari/") && !uaLower.contains("chrome/")) {
      return "Safari";
    }
    if (uaLower.contains("ktor") || uaLower.contains("okhttp")) {
      return "Mobile App";
    }
    return null;
  }

  private static String sanitize(final String raw, final int maxLen) {
    if (!StringUtils.hasText(raw)) {
      return null;
    }
    String cleaned = raw.replaceAll("[\\r\\n\\t]+", " ").trim();
    if (cleaned.isEmpty()) {
      return null;
    }
    return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) : cleaned;
  }
}
