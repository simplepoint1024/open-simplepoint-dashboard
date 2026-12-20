package org.simplepoint.plugin.registry.api;

import org.simplepoint.remoting.RemoteErrorDecoder;

/**
 * Reconstructs typed {@link PluginRegistryException} business rejections across modular RPC
 * boundaries so callers preserve status, error code, and localized message keys instead of
 * receiving generic 500 transport failures.
 */
public final class PluginRegistryErrorDecoder implements RemoteErrorDecoder {

  /** Wire prefix identifying plugin-registry domain remote business errors. */
  public static final String PREFIX = "PLUGIN_REGISTRY:";

  static String encode(final int httpStatus, final String code, final String messageKey) {
    String safeCode = code == null ? "PLUGIN_ERROR" : code;
    String safeKey = messageKey == null ? "plugin.error.unknown" : messageKey;
    return PREFIX + httpStatus + ":" + safeCode + ":" + safeKey;
  }

  @Override
  public PluginRegistryException decode(final String code, final String message) {
    if (code == null || !code.startsWith(PREFIX)) {
      return null;
    }
    String payload = code.substring(PREFIX.length());
    String[] parts = payload.split(":", 3);
    if (parts.length != 3) {
      return null;
    }
    try {
      int httpStatus = Integer.parseInt(parts[0]);
      if (httpStatus < 400 || httpStatus > 599 || parts[1].isBlank() || parts[2].isBlank()) {
        return null;
      }
      return new PluginRegistryException(httpStatus, parts[1], parts[2], message);
    } catch (NumberFormatException invalid) {
      return null;
    }
  }
}
