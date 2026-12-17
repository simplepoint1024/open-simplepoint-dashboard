package org.simplepoint.plugin.invoice.service.provider;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceProviderConfigEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderScope;
import org.simplepoint.plugin.invoice.api.spi.InvoiceOcrProvider;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationProvider;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.repository.InvoiceProviderConfigRepository;
import org.simplepoint.plugin.invoice.service.InvoiceCredentialCipher;
import org.simplepoint.plugin.invoice.service.InvoiceJsonSupport;
import org.springframework.stereotype.Component;

/**
 * Central SPI registry and dual-scope channel router for OCR and invoice verification providers.
 *
 * <p>Routing precedence: explicit {@code providerCode} (tenant then platform) -> tenant default ->
 * platform default -> built-in fallback ({@code BUILTIN_SANDBOX} for verification).
 */
@Component
public class InvoiceProviderRegistry {

  private final InvoiceProviderConfigRepository providerRepository;
  private final InvoiceCredentialCipher credentialCipher;
  private final InvoiceJsonSupport jsonSupport;
  private final Map<String, InvoiceOcrProvider> ocrProviders;
  private final Map<String, InvoiceVerificationProvider> verificationProviders;

  /**
   * Creates the provider registry indexing all discovered OCR and verification SPI beans.
   *
   * @param providerRepository provider config repository
   * @param credentialCipher credential cipher
   * @param jsonSupport JSON helper
   * @param ocrProviderList discovered OCR provider implementations
   * @param verificationProviderList discovered verification provider implementations
   */
  public InvoiceProviderRegistry(
      final InvoiceProviderConfigRepository providerRepository,
      final InvoiceCredentialCipher credentialCipher,
      final InvoiceJsonSupport jsonSupport,
      final List<InvoiceOcrProvider> ocrProviderList,
      final List<InvoiceVerificationProvider> verificationProviderList) {
    this.providerRepository = providerRepository;
    this.credentialCipher = credentialCipher;
    this.jsonSupport = jsonSupport;
    Map<String, InvoiceOcrProvider> ocrMap = new LinkedHashMap<>();
    if (ocrProviderList != null) {
      for (InvoiceOcrProvider provider : ocrProviderList) {
        if (provider != null && provider.providerType() != null) {
          ocrMap.put(provider.providerType().trim().toUpperCase(Locale.ROOT), provider);
        }
      }
    }
    this.ocrProviders = Map.copyOf(ocrMap);

    Map<String, InvoiceVerificationProvider> verMap = new LinkedHashMap<>();
    if (verificationProviderList != null) {
      for (InvoiceVerificationProvider provider : verificationProviderList) {
        if (provider != null && provider.providerType() != null) {
          verMap.put(provider.providerType().trim().toUpperCase(Locale.ROOT), provider);
        }
      }
    }
    this.verificationProviders = Map.copyOf(verMap);
  }

  /** Looks up an OCR SPI implementation by {@code providerType}. */
  public Optional<InvoiceOcrProvider> findOcrSpi(final String providerType) {
    if (providerType == null || providerType.isBlank()) {
      return Optional.empty();
    }
    return Optional.ofNullable(ocrProviders.get(providerType.trim().toUpperCase(Locale.ROOT)));
  }

  /** Looks up a verification SPI implementation by {@code providerType}. */
  public Optional<InvoiceVerificationProvider> findVerificationSpi(final String providerType) {
    if (providerType == null || providerType.isBlank()) {
      return Optional.empty();
    }
    return Optional.ofNullable(
        verificationProviders.get(providerType.trim().toUpperCase(Locale.ROOT)));
  }

  /** Resolves an enabled OCR channel and SPI for a tenant, or empty when no L2 OCR is configured. */
  public Optional<ResolvedOcrProvider> resolveOcr(
      final String tenantId, final String explicitCode) {
    Optional<InvoiceProviderConfigEntity> configEntity =
        resolveConfig(tenantId, ProviderCategory.OCR, explicitCode);
    if (configEntity.isEmpty()) {
      return Optional.empty();
    }
    InvoiceProviderConfigEntity entity = configEntity.get();
    Optional<InvoiceOcrProvider> spi = findOcrSpi(entity.getProviderType());
    if (spi.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new ResolvedOcrProvider(spi.get(), withTenantId(toRuntimeConfig(entity), tenantId)));
  }

  /**
   * Resolves an enabled OCR channel matching a specific {@code providerType} (for example
   * {@code AI_VISION}), preferring tenant scope over platform scope and default channels first.
   */
  public Optional<ResolvedOcrProvider> resolveOcrByType(
      final String tenantId, final String providerType) {
    if (providerType == null || providerType.isBlank()) {
      return Optional.empty();
    }
    String normalizedType = providerType.trim().toUpperCase(Locale.ROOT);
    Optional<InvoiceOcrProvider> spi = findOcrSpi(normalizedType);
    if (spi.isEmpty()) {
      return Optional.empty();
    }
    Optional<InvoiceProviderConfigEntity> configEntity =
        resolveConfigByType(tenantId, ProviderCategory.OCR, normalizedType);
    return configEntity.map(
        entity ->
            new ResolvedOcrProvider(spi.get(), withTenantId(toRuntimeConfig(entity), tenantId)));
  }

  /**
   * Resolves a verification channel and SPI for a tenant, falling back seamlessly to
   * {@code BUILTIN_SANDBOX} when no external verification channel is configured.
   */
  public ResolvedVerificationProvider resolveVerification(
      final String tenantId, final String explicitCode) {
    Optional<InvoiceProviderConfigEntity> configEntity =
        resolveConfig(tenantId, ProviderCategory.VERIFICATION, explicitCode);
    if (configEntity.isPresent()) {
      InvoiceProviderConfigEntity entity = configEntity.get();
      InvoiceVerificationProvider spi =
          findVerificationSpi(entity.getProviderType())
              .orElseThrow(
                  () ->
                      new InvoiceException(
                          InvoiceErrorCode.INVOICE_PROVIDER_NOT_FOUND,
                          "未找到验真通道驱动实现：" + entity.getProviderType()));
      return new ResolvedVerificationProvider(spi, toRuntimeConfig(entity));
    }
    if (explicitCode != null && !explicitCode.isBlank()) {
      if ("builtin-sandbox".equalsIgnoreCase(explicitCode.trim())
          || BuiltinSandboxVerificationProvider.PROVIDER_TYPE.equalsIgnoreCase(
              explicitCode.trim())) {
        return builtinSandboxFallback();
      }
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PROVIDER_NOT_FOUND, "未找到指定的验真通道编码：" + explicitCode);
    }
    return builtinSandboxFallback();
  }

  /** Converts a persisted channel config entity into a decrypted {@link ProviderRuntimeConfig}. */
  public ProviderRuntimeConfig toRuntimeConfig(final InvoiceProviderConfigEntity entity) {
    Map<String, String> extra = new LinkedHashMap<>(jsonSupport.parseStringMap(entity.getExtraConfigJson()));
    extra
        .keySet()
        .removeIf(k -> k != null && AiVisionOcrProvider.CONFIG_TENANT_ID.equalsIgnoreCase(k.trim()));
    return new ProviderRuntimeConfig(
        entity.getId(),
        entity.getCode(),
        entity.getProviderType(),
        ProviderCategory.valueOf(entity.getCategory()),
        entity.getEndpointUrl(),
        entity.getAppId(),
        entity.getAppKey(),
        credentialCipher.decrypt(entity.getEncryptedSecret()),
        extra,
        entity.getTimeoutMs());
  }

  /**
   * Returns a copy of {@code config} with any pre-existing {@code tenantId} key unconditionally
   * stripped and replaced by the authoritative execution {@code tenantId} (or removed when
   * {@code tenantId} is null/blank).
   */
  public static ProviderRuntimeConfig withTenantId(
      final ProviderRuntimeConfig config, final String tenantId) {
    if (config == null) {
      return null;
    }
    Map<String, String> merged = new LinkedHashMap<>(config.extraConfig());
    merged
        .keySet()
        .removeIf(k -> k != null && AiVisionOcrProvider.CONFIG_TENANT_ID.equalsIgnoreCase(k.trim()));
    if (tenantId != null && !tenantId.isBlank()) {
      merged.put(AiVisionOcrProvider.CONFIG_TENANT_ID, tenantId.trim());
    }
    return new ProviderRuntimeConfig(
        config.providerId(),
        config.providerCode(),
        config.providerType(),
        config.category(),
        config.endpointUrl(),
        config.appId(),
        config.appKey(),
        config.appSecret(),
        merged,
        config.timeoutMs());
  }

  private ResolvedVerificationProvider builtinSandboxFallback() {
    InvoiceVerificationProvider sandbox =
        findVerificationSpi(BuiltinSandboxVerificationProvider.PROVIDER_TYPE)
            .orElseThrow(
                () ->
                    new InvoiceException(
                        InvoiceErrorCode.INVOICE_PROVIDER_NOT_FOUND, "内置沙箱验真通道未注册"));
    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            null,
            "builtin-sandbox",
            BuiltinSandboxVerificationProvider.PROVIDER_TYPE,
            ProviderCategory.VERIFICATION,
            null,
            null,
            null,
            null,
            Map.of(),
            3000);
    return new ResolvedVerificationProvider(sandbox, cfg);
  }

  private Optional<InvoiceProviderConfigEntity> resolveConfig(
      final String tenantId, final ProviderCategory category, final String explicitCode) {
    String cat = category.name();
    if (explicitCode != null && !explicitCode.isBlank()) {
      String code = explicitCode.trim();
      if (tenantId != null && !tenantId.isBlank()) {
        Optional<InvoiceProviderConfigEntity> tenantMatch =
            providerRepository
                .findFirstByScopeTypeAndTenantIdAndCategoryAndCodeAndDeletedAtIsNull(
                    ProviderScope.TENANT.name(), tenantId, cat, code)
                .filter(InvoiceProviderConfigEntity::isEnabled);
        if (tenantMatch.isPresent()) {
          return tenantMatch;
        }
      }
      return providerRepository
          .findFirstByScopeTypeAndCategoryAndCodeAndDeletedAtIsNull(
              ProviderScope.PLATFORM.name(), cat, code)
          .filter(InvoiceProviderConfigEntity::isEnabled);
    }

    if (tenantId != null && !tenantId.isBlank()) {
      Optional<InvoiceProviderConfigEntity> tenantDefault =
          providerRepository
              .findFirstByScopeTypeAndTenantIdAndCategoryAndEnabledTrueAndDefaultProviderTrueAndDeletedAtIsNull(
                  ProviderScope.TENANT.name(), tenantId, cat);
      if (tenantDefault.isPresent()) {
        return tenantDefault;
      }
    }
    return providerRepository
        .findFirstByScopeTypeAndCategoryAndEnabledTrueAndDefaultProviderTrueAndDeletedAtIsNull(
            ProviderScope.PLATFORM.name(), cat);
  }

  private Optional<InvoiceProviderConfigEntity> resolveConfigByType(
      final String tenantId, final ProviderCategory category, final String normalizedType) {
    String cat = category.name();
    if (tenantId != null && !tenantId.isBlank()) {
      Optional<InvoiceProviderConfigEntity> tenantMatch =
          pickEnabledByType(
              providerRepository.findByScopeTypeAndTenantIdAndCategoryAndDeletedAtIsNull(
                  ProviderScope.TENANT.name(), tenantId, cat),
              normalizedType);
      if (tenantMatch.isPresent()) {
        return tenantMatch;
      }
    }
    return pickEnabledByType(
        providerRepository.findByScopeTypeAndCategoryAndDeletedAtIsNull(
            ProviderScope.PLATFORM.name(), cat),
        normalizedType);
  }

  private static Optional<InvoiceProviderConfigEntity> pickEnabledByType(
      final List<InvoiceProviderConfigEntity> candidates, final String normalizedType) {
    if (candidates == null || candidates.isEmpty()) {
      return Optional.empty();
    }
    return candidates.stream()
        .filter(InvoiceProviderConfigEntity::isEnabled)
        .filter(
            e ->
                e.getProviderType() != null
                    && normalizedType.equals(e.getProviderType().trim().toUpperCase(Locale.ROOT)))
        .sorted(
            (a, b) -> {
              int defCmp = Boolean.compare(b.isDefaultProvider(), a.isDefaultProvider());
              if (defCmp != 0) {
                return defCmp;
              }
              if (a.getCreatedAt() == null && b.getCreatedAt() == null) {
                return 0;
              }
              if (a.getCreatedAt() == null) {
                return 1;
              }
              if (b.getCreatedAt() == null) {
                return -1;
              }
              return b.getCreatedAt().compareTo(a.getCreatedAt());
            })
        .findFirst();
  }

  /** Resolved OCR SPI paired with its runtime configuration. */
  public record ResolvedOcrProvider(InvoiceOcrProvider spi, ProviderRuntimeConfig config) {}

  /** Resolved verification SPI paired with its runtime configuration. */
  public record ResolvedVerificationProvider(
      InvoiceVerificationProvider spi, ProviderRuntimeConfig config) {}
}
