package org.simplepoint.plugin.notification.service.webhook;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.simplepoint.plugin.notification.api.WebhookException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Strict SSRF validator for outbound webhook target URLs. Blocks cloud metadata endpoints
 * ({@code 169.254.169.254}), loopback, link-local, RFC 1918 private networks, CGNAT, ULA, NAT64,
 * multicast, and non-HTTPS URLs unless the host is explicitly allowlisted.
 */
@Component("notificationWebhookEndpointValidator")
public class WebhookEndpointValidator {

  private static final String ALLOWED_HOSTS_PROPERTY =
      "simplepoint.notification.webhook.allowed-hosts";

  private final Set<String> allowedHosts;

  /** Creates a validator reading optional allowlisted hosts from Spring {@link Environment}. */
  @Autowired
  public WebhookEndpointValidator(final Environment environment) {
    this(
        parseAllowedHosts(
            environment == null ? null : environment.getProperty(ALLOWED_HOSTS_PROPERTY)));
  }

  /** Creates a validator with an explicit host allowlist (for controlled environments or tests). */
  public WebhookEndpointValidator(final Set<String> allowedHosts) {
    Set<String> normalized = new LinkedHashSet<>();
    if (allowedHosts != null) {
      for (String host : allowedHosts) {
        String norm = normalizeHost(host);
        if (!norm.isEmpty()) {
          normalized.add(norm);
        }
      }
    }
    this.allowedHosts = Set.copyOf(normalized);
  }

  /** Validates and normalizes an outbound webhook target URL against SSRF rules. */
  public URI validate(final String rawUrl) {
    if (rawUrl == null || rawUrl.isBlank()) {
      throw unsafeUrl("Webhook 目标地址不能为空");
    }
    String trimmed = rawUrl.trim();
    if (trimmed.length() > 1024) {
      throw unsafeUrl("Webhook 目标地址长度不能超过 1024 个字符");
    }
    URI uri;
    try {
      uri = URI.create(trimmed);
    } catch (IllegalArgumentException ex) {
      throw unsafeUrl("Webhook 目标地址格式无效");
    }
    if (uri.getRawUserInfo() != null) {
      throw unsafeUrl("Webhook 目标地址不允许包含内嵌凭据");
    }
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null
        || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
        || host == null
        || host.isBlank()) {
      throw unsafeUrl("Webhook 目标地址必须为合法的 https 协议地址");
    }
    String normalizedHost = normalizeHost(host);
    if (normalizedHost.isEmpty()) {
      throw unsafeUrl("Webhook 目标主机名无效");
    }
    if (isAllowlisted(normalizedHost)) {
      return uri;
    }
    if (!"https".equalsIgnoreCase(scheme)) {
      throw unsafeUrl("非白名单 Webhook 目标地址必须使用 https 安全协议");
    }
    if (isBlockedHostname(normalizedHost)) {
      throw unsafeUrl("安全策略禁止 Webhook 访问本机、内网或云元数据地址");
    }
    try {
      for (InetAddress address : InetAddress.getAllByName(normalizedHost)) {
        if (isRestrictedAddress(address)) {
          throw unsafeUrl("安全策略禁止 Webhook 访问内网、保留或回环 IP 地址");
        }
      }
    } catch (UnknownHostException ex) {
      if (!normalizedHost.matches("^[a-z0-9.-]+$") || !normalizedHost.contains(".")) {
        throw unsafeUrl("无法识别的 Webhook 目标主机名");
      }
    }
    return uri;
  }

  static boolean isRestrictedAddress(final InetAddress address) {
    if (address == null) {
      return true;
    }
    if (address.isAnyLocalAddress()
        || address.isLoopbackAddress()
        || address.isLinkLocalAddress()
        || address.isSiteLocalAddress()
        || address.isMulticastAddress()) {
      return true;
    }
    byte[] bytes = address.getAddress();
    if (bytes.length == 4) {
      return isRestrictedIpv4(bytes);
    }
    if (bytes.length == 16) {
      return isRestrictedIpv6(bytes);
    }
    return true;
  }

  private static boolean isRestrictedIpv4(final byte[] bytes) {
    final int b0 = bytes[0] & 0xFF;
    final int b1 = bytes[1] & 0xFF;
    final int b2 = bytes[2] & 0xFF;
    if (b0 == 0 || b0 == 10 || b0 == 127) {
      return true;
    }
    if (b0 == 100 && (b1 & 0xC0) == 64) {
      return true;
    }
    if (b0 == 169 && b1 == 254) {
      return true;
    }
    if (b0 == 172 && b1 >= 16 && b1 <= 31) {
      return true;
    }
    if (b0 == 192 && b1 == 0 && b2 == 0) {
      return true;
    }
    if (b0 == 192 && b1 == 168) {
      return true;
    }
    if (b0 == 198 && (b1 == 18 || b1 == 19)) {
      return true;
    }
    return b0 >= 224;
  }

  private static boolean isRestrictedIpv6(final byte[] bytes) {
    final int b0 = bytes[0] & 0xFF;
    final int b1 = bytes[1] & 0xFF;
    final int b2 = bytes[2] & 0xFF;
    final int b3 = bytes[3] & 0xFF;
    if ((b0 & 0xFE) == 0xFC) {
      return true;
    }
    if (b0 == 0xFE && (b1 & 0xC0) == 0x80) {
      return true;
    }
    if (b0 == 0xFF) {
      return true;
    }
    if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B && isZeroRange(bytes, 4, 12)) {
      return true;
    }
    if (isZeroRange(bytes, 0, 10)
        && (bytes[10] & 0xFF) == 0xFF
        && (bytes[11] & 0xFF) == 0xFF) {
      return isRestrictedIpv4(new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]});
    }
    return isZeroRange(bytes, 0, 15) && ((bytes[15] & 0xFF) == 0 || (bytes[15] & 0xFF) == 1);
  }

  private static boolean isZeroRange(
      final byte[] bytes, final int fromInclusive, final int toExclusive) {
    for (int i = fromInclusive; i < toExclusive; i++) {
      if (bytes[i] != 0) {
        return false;
      }
    }
    return true;
  }

  private static boolean isBlockedHostname(final String normalizedHost) {
    return "localhost".equals(normalizedHost)
        || normalizedHost.endsWith(".localhost")
        || normalizedHost.endsWith(".internal")
        || normalizedHost.endsWith(".local")
        || "169.254.169.254".equals(normalizedHost)
        || "metadata.google.internal".equals(normalizedHost)
        || "metadata".equals(normalizedHost);
  }

  private boolean isAllowlisted(final String normalizedHost) {
    for (String allowed : allowedHosts) {
      if (normalizedHost.equals(allowed) || normalizedHost.endsWith("." + allowed)) {
        return true;
      }
    }
    return false;
  }

  private static String normalizeHost(final String host) {
    if (host == null) {
      return "";
    }
    String cleaned = host.trim().toLowerCase(Locale.ROOT);
    if (cleaned.startsWith("[") && cleaned.endsWith("]") && cleaned.length() > 2) {
      cleaned = cleaned.substring(1, cleaned.length() - 1);
    }
    while (cleaned.endsWith(".")) {
      cleaned = cleaned.substring(0, cleaned.length() - 1);
    }
    return cleaned;
  }

  private static Set<String> parseAllowedHosts(final String csv) {
    if (csv == null || csv.isBlank()) {
      return Set.of();
    }
    Set<String> set = new LinkedHashSet<>();
    Arrays.stream(csv.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .forEach(set::add);
    return set;
  }

  private static WebhookException unsafeUrl(final String message) {
    return new WebhookException(
        400, "WEBHOOK_UNSAFE_URL", "notifications.webhooks.error.unsafeUrl", message);
  }
}
