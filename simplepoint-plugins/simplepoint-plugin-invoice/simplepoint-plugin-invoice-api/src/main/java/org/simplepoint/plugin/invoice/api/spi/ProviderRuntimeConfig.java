package org.simplepoint.plugin.invoice.api.spi;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;

/**
 * Resolved runtime configuration passed to pluggable OCR and invoice verification providers.
 *
 * @param providerId persisted provider identifier (nullable for built-in fallback)
 * @param providerCode logical provider code
 * @param providerType provider SPI type key
 * @param category provider category (OCR or VERIFICATION)
 * @param endpointUrl optional external HTTP endpoint URL
 * @param appId optional application identifier
 * @param appKey optional application key
 * @param appSecret decrypted application secret (never logged or returned in API views)
 * @param extraConfig additional provider-specific key-value configuration
 * @param timeoutMs request timeout in milliseconds
 */
public record ProviderRuntimeConfig(
    String providerId,
    String providerCode,
    String providerType,
    ProviderCategory category,
    String endpointUrl,
    String appId,
    String appKey,
    String appSecret,
    Map<String, String> extraConfig,
    int timeoutMs) {

  /** Normalizes timeout defaults and defensively copies extra configuration. */
  public ProviderRuntimeConfig {
    timeoutMs = timeoutMs <= 0 ? 8000 : timeoutMs;
    if (extraConfig == null || extraConfig.isEmpty()) {
      extraConfig = Map.of();
    } else {
      Map<String, String> copy = new LinkedHashMap<>();
      extraConfig.forEach(
          (k, v) -> {
            if (k != null) {
              copy.put(k, v);
            }
          });
      extraConfig = Collections.unmodifiableMap(copy);
    }
  }
}
