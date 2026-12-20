package org.simplepoint.plugin.contacts.service;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Validates external directory HTTP(S) and LDAP(S) endpoints against SSRF, credential embedding,
 * metadata hosts, and malformed LDAP DN/filter expressions.
 */
@Component
public class DirectoryEndpointSafetyValidator {

  private static final String ALLOWED_HOSTS_PROPERTY =
      "simplepoint.contacts.directory.allowed-hosts";

  private final Set<String> allowedHosts;

  /** Creates a validator reading optional allowlisted hosts from Spring {@link Environment}. */
  @Autowired
  public DirectoryEndpointSafetyValidator(final Environment environment) {
    this(parseAllowedHosts(environment == null ? null : environment.getProperty(ALLOWED_HOSTS_PROPERTY)));
  }

  /** Creates a validator with an explicit host allowlist (for tests or controlled deployments). */
  public DirectoryEndpointSafetyValidator(final Set<String> allowedHosts) {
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

  /**
   * Validates an HTTP(S) base URL for WeCom / DingTalk / Feishu connectors with strict SSRF
   * checks when not explicitly allowlisted.
   */
  public URI validateHttpEndpoint(final String rawUrl) {
    if (rawUrl == null || rawUrl.isBlank()) {
      throw unsafeEndpoint("外部目录接口地址不能为空");
    }
    URI uri = parseUri(rawUrl);
    if (uri.getRawUserInfo() != null) {
      throw unsafeEndpoint("外部目录接口地址不允许包含用户信息凭据");
    }
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null
        || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
        || host == null
        || host.isBlank()) {
      throw unsafeEndpoint("外部目录接口仅允许合法的 https 地址");
    }
    String normalizedHost = normalizeHost(host);
    if (normalizedHost.isEmpty()) {
      throw unsafeEndpoint("外部目录接口主机名无效");
    }
    if (isAllowlisted(normalizedHost)) {
      return stripTrailingSlash(uri);
    }
    if (!"https".equalsIgnoreCase(scheme)) {
      throw unsafeEndpoint("非白名单外部目录接口必须使用 https 安全协议");
    }
    if (isBlockedHostname(normalizedHost)) {
      throw unsafeEndpoint("安全策略禁止访问本机、内网或云元数据地址");
    }
    try {
      for (InetAddress address : InetAddress.getAllByName(normalizedHost)) {
        if (isRestrictedAddress(address)) {
          throw unsafeEndpoint("安全策略禁止外部目录接口访问内网、保留或回环地址");
        }
      }
    } catch (UnknownHostException ex) {
      if (!normalizedHost.matches("^[a-z0-9.-]+$") || !normalizedHost.contains(".")) {
        throw unsafeEndpoint("无法识别的外部目录主机名");
      }
    }
    return stripTrailingSlash(uri);
  }

  /**
   * Validates an LDAP or LDAPS server URL (blocks non-ldap schemes, embedded userinfo, cloud
   * metadata/link-local addresses, and invalid ports).
   */
  public URI validateLdapEndpoint(final String rawUrl) {
    if (rawUrl == null || rawUrl.isBlank()) {
      throw unsafeEndpoint("LDAP 服务器地址不能为空");
    }
    URI uri = parseUri(rawUrl);
    if (uri.getRawUserInfo() != null) {
      throw unsafeEndpoint("LDAP 地址不允许内嵌凭据，请使用 Bind DN 和密码字段");
    }
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null
        || (!"ldap".equalsIgnoreCase(scheme) && !"ldaps".equalsIgnoreCase(scheme))
        || host == null
        || host.isBlank()) {
      throw unsafeEndpoint("LDAP 端点仅支持 ldap:// 或 ldaps:// 协议");
    }
    int port = uri.getPort();
    if (port != -1 && (port < 1 || port > 65535)) {
      throw unsafeEndpoint("LDAP 端口超出有效范围");
    }
    String normalizedHost = normalizeHost(host);
    if (normalizedHost.isEmpty()) {
      throw unsafeEndpoint("LDAP 主机名无效");
    }
    if (isAllowlisted(normalizedHost)) {
      return uri;
    }
    if (isCloudMetadataHost(normalizedHost)) {
      throw unsafeEndpoint("安全策略禁止 LDAP 连接访问云元数据地址");
    }
    try {
      for (InetAddress address : InetAddress.getAllByName(normalizedHost)) {
        if (address.isAnyLocalAddress()
            || address.isLinkLocalAddress()
            || address.isMulticastAddress()) {
          throw unsafeEndpoint("安全策略禁止 LDAP 连接访问链路本地、未指定或组播地址");
        }
      }
    } catch (UnknownHostException ex) {
      if (!normalizedHost.matches("^[a-z0-9.-]+$")) {
        throw unsafeEndpoint("无法识别的 LDAP 主机名");
      }
    }
    return uri;
  }

  /** Validates an LDAP Base DN or Bind DN against control characters and excessive length. */
  public static String validateLdapDn(final String rawDn, final String fieldLabel) {
    if (rawDn == null || rawDn.isBlank()) {
      throw new ContactsException(
          400,
          "CONTACTS_LDAP_DN_INVALID",
          "contacts.error.ldapDnInvalid",
          fieldLabel + " 不能为空");
    }
    String trimmed = rawDn.trim();
    if (trimmed.length() > 255
        || trimmed.indexOf('\0') >= 0
        || trimmed.indexOf('\r') >= 0
        || trimmed.indexOf('\n') >= 0
        || !trimmed.contains("=")) {
      throw new ContactsException(
          400,
          "CONTACTS_LDAP_DN_INVALID",
          "contacts.error.ldapDnInvalid",
          fieldLabel + " 格式无效");
    }
    return trimmed;
  }

  /** Validates an LDAP search filter for balanced parentheses, bounded length, and no NUL/CR/LF. */
  public static String validateLdapFilter(final String rawFilter, final String defaultFilter) {
    if (rawFilter == null || rawFilter.isBlank()) {
      return defaultFilter;
    }
    String trimmed = rawFilter.trim();
    if (trimmed.length() > 512
        || trimmed.indexOf('\0') >= 0
        || trimmed.indexOf('\r') >= 0
        || trimmed.indexOf('\n') >= 0
        || !trimmed.startsWith("(")
        || !trimmed.endsWith(")")) {
      throw new ContactsException(
          400,
          "CONTACTS_LDAP_FILTER_INVALID",
          "contacts.error.ldapFilterInvalid",
          "LDAP 过滤表达式格式无效");
    }
    int depth = 0;
    for (int i = 0; i < trimmed.length(); i++) {
      char ch = trimmed.charAt(i);
      if (ch == '(') {
        depth++;
      } else if (ch == ')') {
        depth--;
        if (depth < 0) {
          throw new ContactsException(
              400,
              "CONTACTS_LDAP_FILTER_INVALID",
              "contacts.error.ldapFilterInvalid",
              "LDAP 过滤表达式括号不匹配");
        }
        if (depth == 0 && i < trimmed.length() - 1) {
          throw new ContactsException(
              400,
              "CONTACTS_LDAP_FILTER_INVALID",
              "contacts.error.ldapFilterInvalid",
              "LDAP 过滤表达式包含多余尾部片段");
        }
      }
    }
    if (depth != 0) {
      throw new ContactsException(
          400,
          "CONTACTS_LDAP_FILTER_INVALID",
          "contacts.error.ldapFilterInvalid",
          "LDAP 过滤表达式括号未闭合");
    }
    return trimmed;
  }

  /** Escapes an untrusted value for safe interpolation inside an RFC 4515 LDAP search filter. */
  public static String escapeLdapFilterValue(final String raw) {
    if (raw == null || raw.isEmpty()) {
      return "";
    }
    StringBuilder out = new StringBuilder(raw.length() + 8);
    for (int i = 0; i < raw.length(); i++) {
      char ch = raw.charAt(i);
      switch (ch) {
        case '\\' -> out.append("\\5c");
        case '*' -> out.append("\\2a");
        case '(' -> out.append("\\28");
        case ')' -> out.append("\\29");
        case '\0' -> out.append("\\00");
        default -> out.append(ch);
      }
    }
    return out.toString();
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
        || isCloudMetadataHost(normalizedHost);
  }

  private static boolean isCloudMetadataHost(final String normalizedHost) {
    return "169.254.169.254".equals(normalizedHost)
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

  private static URI parseUri(final String rawUrl) {
    try {
      return URI.create(rawUrl.trim());
    } catch (IllegalArgumentException ex) {
      throw unsafeEndpoint("外部目录地址格式无效");
    }
  }

  private static URI stripTrailingSlash(final URI uri) {
    String text = uri.toString();
    if (text.endsWith("/")) {
      return URI.create(text.substring(0, text.length() - 1));
    }
    return uri;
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

  private static ContactsException unsafeEndpoint(final String message) {
    return new ContactsException(
        400, "CONTACTS_DIRECTORY_UNSAFE_ENDPOINT", "contacts.error.unsafeEndpoint", message);
  }
}
