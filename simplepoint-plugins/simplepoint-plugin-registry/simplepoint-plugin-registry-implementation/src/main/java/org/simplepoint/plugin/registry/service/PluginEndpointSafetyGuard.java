package org.simplepoint.plugin.registry.service;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Enforces SSRF protection on Tier 2 remote plugin endpoints by blocking loopback, cloud metadata,
 * link-local, private RFC1918/ULA targets, and insecure plain-HTTP schemes unless explicitly
 * permitted by the development host allowlist.
 */
@Component
public class PluginEndpointSafetyGuard {

  private static final int MAX_FRONTEND_ENTRY_LENGTH = 512;

  private static final int MAX_SRI_LENGTH = 256;

  private static final Pattern FRONTEND_REMOTE_NAME_PATTERN =
      Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_-]{1,63}$");

  private static final Pattern FRONTEND_MF_VERSION_PATTERN =
      Pattern.compile("^[0-9A-Za-z._-]{1,32}$");

  private static final Pattern FRONTEND_SRI_PATTERN =
      Pattern.compile(
          "^(sha256|sha384|sha512)-[A-Za-z0-9+/=]{16,128}"
              + "(\\s+(sha256|sha384|sha512)-[A-Za-z0-9+/=]{16,128})*$");

  private static final Set<String> BLOCKED_HOSTNAMES =
      Set.of(
          "localhost",
          "localhost.localdomain",
          "ip6-localhost",
          "ip6-loopback",
          "metadata.google.internal",
          "metadata",
          "instance-data");

  private final PluginRegistryProperties properties;
  private final HostAddressResolver addressResolver;

  /**
   * Creates the SSRF guard using the platform DNS resolver.
   *
   * @param properties registry configuration properties
   */
  @Autowired
  public PluginEndpointSafetyGuard(final PluginRegistryProperties properties) {
    this(properties, InetAddress::getAllByName);
  }

  /**
   * Creates the SSRF guard with an injectable host address resolver for deterministic testing.
   *
   * @param properties registry configuration properties
   * @param addressResolver host-to-address resolver
   */
  PluginEndpointSafetyGuard(
      final PluginRegistryProperties properties, final HostAddressResolver addressResolver) {
    this.properties = properties;
    this.addressResolver = addressResolver;
  }

  /**
   * Validates and normalizes a Tier 2 remote plugin endpoint URL against SSRF rules.
   *
   * @param rawEndpoint raw endpoint string submitted by an operator or manifest
   * @return normalized safe endpoint URI string without trailing slash
   * @throws PluginRegistryException when the endpoint violates URL or SSRF security rules
   */
  public String validateAndNormalize(final String rawEndpoint) {
    if (rawEndpoint == null || rawEndpoint.isBlank()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_REMOTE_ENDPOINT_REQUIRED",
          "plugin.error.remoteEndpointRequired",
          "远程插件必须配置有效的服务端点地址");
    }
    URI uri;
    try {
      uri = new URI(rawEndpoint.trim());
    } catch (URISyntaxException ex) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_REMOTE_ENDPOINT_INVALID",
          "plugin.error.remoteEndpointInvalid",
          "远程插件端点地址格式非法",
          ex);
    }

    final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    String host = uri.getHost();
    if (host == null || host.isBlank()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_REMOTE_ENDPOINT_INVALID",
          "plugin.error.remoteEndpointInvalid",
          "远程插件端点缺少合法主机名");
    }
    if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isBlank()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_REMOTE_ENDPOINT_USERINFO_FORBIDDEN",
          "plugin.error.remoteEndpointUserInfoForbidden",
          "远程插件端点不允许包含内嵌凭据信息");
    }

    String normalizedHost = stripTrailingDots(stripBrackets(host).toLowerCase(Locale.ROOT));
    if (normalizedHost.isEmpty()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_REMOTE_ENDPOINT_INVALID",
          "plugin.error.remoteEndpointInvalid",
          "远程插件端点缺少合法主机名");
    }
    boolean explicitlyDevAllowed = isDevAllowlisted(normalizedHost);

    if ("http".equals(scheme)) {
      if (!(properties.isAllowInsecureHttpForDev() && explicitlyDevAllowed)) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_REMOTE_ENDPOINT_HTTPS_REQUIRED",
            "plugin.error.remoteEndpointHttpsRequired",
            "远程插件端点必须使用 HTTPS 协议");
      }
    } else if (!"https".equals(scheme)) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_REMOTE_ENDPOINT_SCHEME_UNSUPPORTED",
          "plugin.error.remoteEndpointSchemeUnsupported",
          "远程插件端点仅支持 HTTPS 协议");
    }

    if (!explicitlyDevAllowed) {
      rejectUnsafeHostname(normalizedHost);
      rejectUnsafeResolvedAddresses(normalizedHost);
    }

    String normalized = uri.normalize().toString();
    while (normalized.endsWith("/")) {
      normalized = normalized.substring(0, normalized.length() - 1);
    }
    return normalized;
  }

  /**
   * Validates and normalizes a Module Federation remote entry URL or same-origin relative path.
   *
   * <p>Permits either:
   *
   * <ul>
   *   <li>Safe same-origin relative paths starting with {@code /} (rejecting {@code //}, {@code
   *       ..}, encoded traversal, backslashes, whitespace, and control characters)
   *   <li>Absolute HTTPS URLs validated by the SSRF guard (or dev-allowlisted HTTP URLs when {@code
   *       allowInsecureHttpForDev} is enabled), strictly rejecting {@code javascript:}, {@code
   *       data:}, loopback, RFC1918, ULA, link-local, and cloud metadata targets.
   * </ul>
   *
   * @param entryUrl raw frontend remote entry URL or path
   * @return validated and normalized safe remote entry URL or path
   * @throws PluginRegistryException when the entry violates origin, syntax, or SSRF safety rules
   */
  public String validateFrontendRemoteEntry(final @Nullable String entryUrl) {
    if (entryUrl == null || entryUrl.isBlank()) {
      throw invalidFrontendEntry("前端远程模块入口地址不能为空");
    }
    String trimmed = entryUrl.trim();
    if (trimmed.length() > MAX_FRONTEND_ENTRY_LENGTH) {
      throw invalidFrontendEntry("前端远程模块入口地址长度超过 512 字符上限");
    }
    for (int i = 0; i < trimmed.length(); i++) {
      char ch = trimmed.charAt(i);
      if (ch <= 0x20 || ch == 0x7F || Character.isWhitespace(ch) || ch == '\\') {
        throw invalidFrontendEntry("前端远程模块入口地址包含非法空白、控制字符或反斜杠");
      }
    }

    if (trimmed.startsWith("/")) {
      return validateRelativeFrontendEntry(trimmed);
    }

    int schemeEnd = findSchemeEnd(trimmed);
    if (schemeEnd <= 0) {
      throw invalidFrontendEntry("前端远程模块入口必须是以 / 开头的同源路径或受信任的 HTTPS 地址");
    }
    String scheme = trimmed.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
    if (!"https".equals(scheme) && !"http".equals(scheme)) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_FRONTEND_REMOTE_ENTRY_SCHEME_UNSUPPORTED",
          "plugin.error.frontendRemoteEntrySchemeUnsupported",
          "前端远程模块入口不支持的协议: " + scheme);
    }

    final String normalizedAbsolute = validateAndNormalize(trimmed);
    URI parsed;
    try {
      parsed = new URI(trimmed);
    } catch (URISyntaxException ex) {
      throw invalidFrontendEntry("前端远程模块入口地址格式非法", ex);
    }
    String rawPath = parsed.getRawPath();
    if (rawPath == null || rawPath.isBlank() || "/".equals(rawPath)) {
      throw invalidFrontendEntry("前端远程模块入口地址必须指向有效的清单或脚本路径");
    }
    rejectUnsafePathTraversal(rawPath);
    return normalizedAbsolute;
  }

  /**
   * Validates a Module Federation remote container identifier ({@code
   * ^[a-zA-Z_][a-zA-Z0-9_-]{1,63}$}).
   *
   * @param rawRemoteName raw remote container name
   * @return validated trimmed remote name
   */
  public String validateFrontendRemoteName(final @Nullable String rawRemoteName) {
    String trimmed = PluginActorAccess.trimToNull(rawRemoteName);
    if (trimmed == null || !FRONTEND_REMOTE_NAME_PATTERN.matcher(trimmed).matches()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_FRONTEND_REMOTE_NAME_INVALID",
          "plugin.error.frontendRemoteNameInvalid",
          "前端远程模块名称格式非法，仅允许字母或下划线开头并包含字母、数字、下划线或连字符（2~64 字符）");
    }
    return trimmed;
  }

  /**
   * Validates a Module Federation protocol version string, defaulting to {@code 2.0} when absent.
   *
   * @param rawMfVersion optional MF protocol version
   * @return validated MF version string
   */
  public String validateFrontendMfVersion(final @Nullable String rawMfVersion) {
    String trimmed = PluginActorAccess.trimToNull(rawMfVersion);
    if (trimmed == null) {
      return PluginRegistryModels.DEFAULT_MF_VERSION;
    }
    if (!FRONTEND_MF_VERSION_PATTERN.matcher(trimmed).matches()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_FRONTEND_MF_VERSION_INVALID",
          "plugin.error.frontendMfVersionInvalid",
          "前端 Module Federation 协议版本格式非法");
    }
    return trimmed;
  }

  /**
   * Validates an optional W3C Subresource Integrity (SRI) digest such as {@code sha384-...}.
   *
   * @param rawIntegrity optional SRI integrity string
   * @return validated trimmed SRI string, or {@code null} when absent
   */
  public @Nullable String validateFrontendRemoteIntegrity(final @Nullable String rawIntegrity) {
    String trimmed = PluginActorAccess.trimToNull(rawIntegrity);
    if (trimmed == null) {
      return null;
    }
    if (trimmed.length() > MAX_SRI_LENGTH || !FRONTEND_SRI_PATTERN.matcher(trimmed).matches()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_FRONTEND_REMOTE_INTEGRITY_INVALID",
          "plugin.error.frontendRemoteIntegrityInvalid",
          "前端远程模块完整性摘要格式非法，应为 sha256-/sha384-/sha512- 开头的 SRI 哈希");
    }
    return trimmed;
  }

  private static String validateRelativeFrontendEntry(final String trimmed) {
    if (trimmed.startsWith("//") || "/".equals(trimmed)) {
      throw invalidFrontendEntry("前端远程模块同源路径不允许使用协议相对前缀 // 或空根路径");
    }
    URI uri;
    try {
      uri = new URI(trimmed);
    } catch (URISyntaxException ex) {
      throw invalidFrontendEntry("前端远程模块同源路径格式非法", ex);
    }
    if (uri.getScheme() != null || uri.getRawAuthority() != null) {
      throw invalidFrontendEntry("前端远程模块同源路径不允许携带外部主机或协议");
    }
    String rawPath = uri.getRawPath();
    if (rawPath == null || rawPath.isBlank() || "/".equals(rawPath)) {
      throw invalidFrontendEntry("前端远程模块同源路径不能为空");
    }
    rejectUnsafePathTraversal(rawPath);
    return trimmed;
  }

  private static void rejectUnsafePathTraversal(final String rawPath) {
    String lowered = rawPath.toLowerCase(Locale.ROOT);
    if (lowered.contains("%2e%2e")
        || lowered.contains("%2f")
        || lowered.contains("%5c")
        || lowered.contains("\\")) {
      throw invalidFrontendEntry("前端远程模块路径包含非法穿越或编码字符");
    }
    for (String segment : rawPath.split("/")) {
      if ("..".equals(segment)) {
        throw invalidFrontendEntry("前端远程模块路径不允许包含目录穿越片段 ..");
      }
    }
  }

  private static int findSchemeEnd(final String value) {
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == ':') {
        return i;
      }
      if (ch == '/' || ch == '?' || ch == '#') {
        return -1;
      }
    }
    return -1;
  }

  private static PluginRegistryException invalidFrontendEntry(final String message) {
    return new PluginRegistryException(
        400,
        "PLUGIN_FRONTEND_REMOTE_ENTRY_INVALID",
        "plugin.error.frontendRemoteEntryInvalid",
        message);
  }

  private static PluginRegistryException invalidFrontendEntry(
      final String message, final Throwable cause) {
    return new PluginRegistryException(
        400,
        "PLUGIN_FRONTEND_REMOTE_ENTRY_INVALID",
        "plugin.error.frontendRemoteEntryInvalid",
        message,
        cause);
  }

  private boolean isDevAllowlisted(final String normalizedHost) {
    List<String> allowed = properties.getDevAllowedHosts();
    return allowed.contains(normalizedHost);
  }

  private static void rejectUnsafeHostname(final String host) {
    if (BLOCKED_HOSTNAMES.contains(host)
        || host.endsWith(".localhost")
        || host.endsWith(".local")
        || host.endsWith(".internal")
        || "127.0.0.1".equals(host)
        || "0.0.0.0".equals(host)
        || "169.254.169.254".equals(host)
        || "::1".equals(host)
        || "::".equals(host)
        || "0:0:0:0:0:0:0:1".equals(host)) {
      throw ssrfBlocked(host);
    }
  }

  private void rejectUnsafeResolvedAddresses(final String host) {
    InetAddress[] addresses;
    try {
      addresses = addressResolver.resolve(host);
    } catch (UnknownHostException ex) {
      if (looksLikeIpLiteral(host)) {
        throw ssrfBlocked(host);
      }
      // Allow domain registration even in offline/air-gapped test environments when DNS is
      // unavailable, while still blocking any literal IP or reserved hostname above.
      return;
    }
    if (addresses == null || addresses.length == 0) {
      return;
    }
    for (InetAddress address : addresses) {
      if (isBlockedAddress(address)) {
        throw ssrfBlocked(host);
      }
    }
  }

  private static boolean isBlockedAddress(final InetAddress address) {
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
    byte[] raw = address.getAddress();
    if (raw.length == 4) {
      final int b0 = raw[0] & 0xFF;
      final int b1 = raw[1] & 0xFF;
      final int b2 = raw[2] & 0xFF;
      // 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (CGNAT), 127.0.0.0/8, 169.254.0.0/16,
      // 172.16.0.0/12, 192.0.0.0/24 (IETF), 192.168.0.0/16, 198.18.0.0/15 (benchmarking),
      // 240.0.0.0/4 (reserved/broadcast)
      if (b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 240) {
        return true;
      }
      if (b0 == 100 && b1 >= 64 && b1 <= 127) {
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
    } else if (raw.length == 16) {
      int b0 = raw[0] & 0xFF;
      int b1 = raw[1] & 0xFF;
      // IPv6 ULA fc00::/7 or link-local fe80::/10
      if ((b0 & 0xFE) == 0xFC) {
        return true;
      }
      if (b0 == 0xFE && (b1 & 0xC0) == 0x80) {
        return true;
      }
      // NAT64 well-known prefix 64:ff9b::/96 and local-use 64:ff9b:1::/48
      if (isNat64(raw)) {
        return true;
      }
      // IPv4-mapped IPv6 ::ffff:a.b.c.d
      if (isIpv4Mapped(raw)) {
        byte[] v4 = new byte[] {raw[12], raw[13], raw[14], raw[15]};
        try {
          return isBlockedAddress(InetAddress.getByAddress(v4));
        } catch (UnknownHostException ignored) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean isNat64(final byte[] raw) {
    boolean wellKnownPrefix =
        raw[0] == 0x00
            && (raw[1] & 0xFF) == 0x64
            && (raw[2] & 0xFF) == 0xFF
            && (raw[3] & 0xFF) == 0x9B;
    if (!wellKnownPrefix) {
      return false;
    }
    // 64:ff9b:1::/48 local-use NAT64
    if (raw[4] == 0x00 && raw[5] == 0x01) {
      return true;
    }
    // 64:ff9b::/96 well-known NAT64
    for (int i = 4; i < 12; i++) {
      if (raw[i] != 0) {
        return false;
      }
    }
    return true;
  }

  private static boolean isIpv4Mapped(final byte[] raw) {
    for (int i = 0; i < 10; i++) {
      if (raw[i] != 0) {
        return false;
      }
    }
    return (raw[10] & 0xFF) == 0xFF && (raw[11] & 0xFF) == 0xFF;
  }

  private static boolean looksLikeIpLiteral(final String host) {
    if (host.contains(":")) {
      return true;
    }
    boolean hasDigit = false;
    for (int i = 0; i < host.length(); i++) {
      char ch = host.charAt(i);
      if (ch >= '0' && ch <= '9') {
        hasDigit = true;
      } else if (ch != '.') {
        return false;
      }
    }
    return hasDigit;
  }

  private static String stripBrackets(final String host) {
    if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
      return host.substring(1, host.length() - 1);
    }
    return host;
  }

  private static String stripTrailingDots(final String host) {
    String result = host;
    while (result.endsWith(".")) {
      result = result.substring(0, result.length() - 1);
    }
    return result;
  }

  private static PluginRegistryException ssrfBlocked(final String host) {
    return new PluginRegistryException(
        400,
        "PLUGIN_REMOTE_ENDPOINT_SSRF_BLOCKED",
        "plugin.error.remoteEndpointSsrfBlocked",
        "远程插件端点命中内网或元数据安全防护策略，已拒绝访问");
  }

  /** Functional interface abstracting DNS lookup for SSRF verification and unit testing. */
  @FunctionalInterface
  interface HostAddressResolver {
    InetAddress[] resolve(String host) throws UnknownHostException;
  }
}
