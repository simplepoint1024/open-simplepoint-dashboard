package org.simplepoint.plugin.invoice.service.provider;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.service.InvoiceProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Validates outbound HTTP webhook endpoints against SSRF attacks (HTTPS enforcement for
 * non-allowlisted endpoints, userInfo rejection, trailing-dot normalization, metadata host
 * blocking, and comprehensive private/loopback/CGNAT/reserved/ULA/NAT64 IP range rejection).
 */
@Component
public class WebhookEndpointValidator {

  private final InvoiceProperties properties;

  /** Creates a validator with default invoice properties. */
  public WebhookEndpointValidator() {
    this(new InvoiceProperties());
  }

  /**
   * Creates a validator backed by configured invoice properties.
   *
   * @param properties invoice properties
   */
  @Autowired
  public WebhookEndpointValidator(final InvoiceProperties properties) {
    this.properties = properties == null ? new InvoiceProperties() : properties;
  }

  /**
   * Validates that {@code rawUrl} is an explicit {@code https} endpoint (or allowlisted
   * {@code http}/{@code https} endpoint), contains no userinfo credentials, and does not resolve
   * to any restricted local, private, CGNAT, reserved, ULA, NAT64, or cloud metadata address.
   *
   * @param rawUrl configured endpoint URL
   * @return validated {@link URI}
   */
  public URI validate(final String rawUrl) {
    if (rawUrl == null || rawUrl.isBlank()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "外部通道地址不能为空");
    }
    URI uri;
    try {
      uri = URI.create(rawUrl.trim());
    } catch (IllegalArgumentException ex) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "外部通道地址格式无效", ex);
    }
    if (uri.getRawUserInfo() != null) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "外部通道地址不允许包含用户信息凭据");
    }
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null
        || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
        || host == null
        || host.isBlank()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "外部通道仅允许配置合法的 https 地址");
    }
    String normalizedHost = normalizeHost(host);
    if (normalizedHost.isEmpty()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "外部通道主机名无效");
    }
    if (isExplicitlyAllowlisted(normalizedHost)) {
      return uri;
    }
    if (!"https".equalsIgnoreCase(scheme)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "非白名单外部通道必须使用 https 安全协议");
    }
    if (isBlockedHostname(normalizedHost)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "安全策略禁止外部通道访问本机、内网或元数据地址");
    }
    try {
      for (InetAddress address : InetAddress.getAllByName(normalizedHost)) {
        if (isRestrictedAddress(address)) {
          throw new InvoiceException(
              InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "安全策略禁止外部通道访问内网、保留或回环地址");
        }
      }
    } catch (UnknownHostException ex) {
      // Allow saving syntactically valid public DNS hostnames before DNS is reachable.
      if (!normalizedHost.matches("^[a-z0-9.-]+$") || !normalizedHost.contains(".")) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_PROVIDER_UNSAFE_ENDPOINT, "无法识别的外部通道主机名", ex);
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

    // 0.0.0.0/8 ("This host on this network")
    if (b0 == 0) {
      return true;
    }
    // 10.0.0.0/8 (RFC 1918 private)
    if (b0 == 10) {
      return true;
    }
    // 100.64.0.0/10 (RFC 6598 Shared Address Space / CGNAT)
    if (b0 == 100 && (b1 & 0xC0) == 64) {
      return true;
    }
    // 127.0.0.0/8 (Loopback)
    if (b0 == 127) {
      return true;
    }
    // 169.254.0.0/16 (Link-local / cloud metadata)
    if (b0 == 169 && b1 == 254) {
      return true;
    }
    // 172.16.0.0/12 (RFC 1918 private)
    if (b0 == 172 && b1 >= 16 && b1 <= 31) {
      return true;
    }
    // 192.0.0.0/24 (IETF Protocol Assignments)
    if (b0 == 192 && b1 == 0 && b2 == 0) {
      return true;
    }
    // 192.168.0.0/16 (RFC 1918 private)
    if (b0 == 192 && b1 == 168) {
      return true;
    }
    // 198.18.0.0/15 (Benchmarking)
    if (b0 == 198 && (b1 == 18 || b1 == 19)) {
      return true;
    }
    // 224.0.0.0/4 (Multicast) & 240.0.0.0/4 (Reserved / Broadcast 255.255.255.255)
    return b0 >= 224;
  }

  private static boolean isRestrictedIpv6(final byte[] bytes) {
    final int b0 = bytes[0] & 0xFF;
    final int b1 = bytes[1] & 0xFF;
    final int b2 = bytes[2] & 0xFF;
    final int b3 = bytes[3] & 0xFF;

    // fc00::/7 (Unique Local Addresses - ULA)
    if ((b0 & 0xFE) == 0xFC) {
      return true;
    }
    // fe80::/10 (Link-local)
    if (b0 == 0xFE && (b1 & 0xC0) == 0x80) {
      return true;
    }
    // ff00::/8 (Multicast)
    if (b0 == 0xFF) {
      return true;
    }
    // 64:ff9b::/96 (NAT64 Well-Known Prefix)
    if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B && isZeroRange(bytes, 4, 12)) {
      return true;
    }
    // ::ffff:0:0/96 (IPv4-mapped IPv6)
    if (isZeroRange(bytes, 0, 10)
        && (bytes[10] & 0xFF) == 0xFF
        && (bytes[11] & 0xFF) == 0xFF) {
      byte[] mappedIpv4 = new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]};
      return isRestrictedIpv4(mappedIpv4);
    }
    // ::/128 (unspecified) or ::1/128 (loopback)
    return isZeroRange(bytes, 0, 15) && ((bytes[15] & 0xFF) == 0 || (bytes[15] & 0xFF) == 1);
  }

  private static boolean isZeroRange(final byte[] bytes, final int fromInclusive, final int toExclusive) {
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

  private static String normalizeHost(final String host) {
    String cleaned = host.trim().toLowerCase(Locale.ROOT);
    if (cleaned.startsWith("[") && cleaned.endsWith("]") && cleaned.length() > 2) {
      cleaned = cleaned.substring(1, cleaned.length() - 1);
    }
    while (cleaned.endsWith(".")) {
      cleaned = cleaned.substring(0, cleaned.length() - 1);
    }
    return cleaned;
  }

  private boolean isExplicitlyAllowlisted(final String normalizedHost) {
    for (String allowed : properties.getAllowedWebhookHosts()) {
      if (allowed == null || allowed.isBlank()) {
        continue;
      }
      String norm = normalizeHost(allowed);
      if (!norm.isEmpty() && (normalizedHost.equals(norm) || normalizedHost.endsWith("." + norm))) {
        return true;
      }
    }
    return false;
  }
}
