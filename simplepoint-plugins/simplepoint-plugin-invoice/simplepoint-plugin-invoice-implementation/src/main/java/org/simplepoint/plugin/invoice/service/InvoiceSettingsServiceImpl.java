package org.simplepoint.plugin.invoice.service;

import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.ai.core.api.vo.VisionModelSummary;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceProviderConfigEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceRiskAlertEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AiVisionModelOption;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ComplianceRuleConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceEntityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTaxAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceWalletSummaryView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpdateComplianceRuleConfigRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertInvoiceEntityRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertProviderConfigRequest;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceSettingsService;
import org.simplepoint.plugin.invoice.api.spi.InvoiceOcrProvider;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationProvider;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.repository.InvoiceAccountingEntityRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceComplianceRuleRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceProviderConfigRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRiskAlertRepository;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.simplepoint.plugin.invoice.service.provider.AiVisionOcrProvider;
import org.simplepoint.plugin.invoice.service.provider.HttpWebhookOcrProvider;
import org.simplepoint.plugin.invoice.service.provider.HttpWebhookVerificationProvider;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry;
import org.simplepoint.plugin.invoice.service.provider.WebhookEndpointValidator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Manages tenant accounting entity headers, compliance rules, dual-scope (PLATFORM and TENANT)
 * OCR/verification provider channels, and financial/compliance analytics contracts. All outbound
 * provider connectivity tests and AI vision model RPC lookups run outside database transactions.
 */
@Slf4j
@Service
public class InvoiceSettingsServiceImpl implements InvoiceSettingsService, InvoiceAnalyticsPort {

  private static final Set<String> ENTITY_EXCLUDED_PARAMS = Set.of("page", "size", "sort");
  private static final Set<String> ENTITY_BARE_LIKE_FIELDS = Set.of("entityName", "taxNo");

  private static final Set<String> PROVIDER_EXCLUDED_PARAMS = Set.of("page", "size", "sort");
  private static final Set<String> PROVIDER_BARE_LIKE_FIELDS =
      Set.of("code", "name", "providerType");

  private final InvoiceAccountingEntityRepository entityRepository;
  private final InvoiceComplianceRuleRepository ruleRepository;
  private final InvoiceProviderConfigRepository providerRepository;
  private final InvoiceRepository invoiceRepository;
  private final InvoiceAllocationRepository allocationRepository;
  private final InvoiceRiskAlertRepository riskAlertRepository;
  private final InvoiceTenantDefaults tenantDefaults;
  private final InvoiceCredentialCipher credentialCipher;
  private final InvoiceProviderRegistry providerRegistry;
  private final WebhookEndpointValidator endpointValidator;
  private final InvoiceWalletSummaryQuery walletService;
  private final InvoiceActorAccess actorAccess;
  private final InvoiceViewMapper viewMapper;
  private final InvoiceJsonSupport jsonSupport;
  private final @Nullable ObjectProvider<AiVisionPort> aiVisionPortProvider;
  private final @Nullable AiVisionPort directAiVisionPort;
  private final @Nullable PlatformTransactionManager transactionManager;
  private final Clock clock;

  /** Creates the invoice settings and analytics service with the system UTC clock. */
  @Autowired
  public InvoiceSettingsServiceImpl(
      final InvoiceAccountingEntityRepository entityRepository,
      final InvoiceComplianceRuleRepository ruleRepository,
      final InvoiceProviderConfigRepository providerRepository,
      final InvoiceRepository invoiceRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceCredentialCipher credentialCipher,
      final InvoiceProviderRegistry providerRegistry,
      final WebhookEndpointValidator endpointValidator,
      final InvoiceWalletSummaryQuery walletService,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final ObjectProvider<AiVisionPort> aiVisionPortProvider,
      final ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
    this.entityRepository = entityRepository;
    this.ruleRepository = ruleRepository;
    this.providerRepository = providerRepository;
    this.invoiceRepository = invoiceRepository;
    this.allocationRepository = allocationRepository;
    this.riskAlertRepository = riskAlertRepository;
    this.tenantDefaults = tenantDefaults;
    this.credentialCipher = credentialCipher;
    this.providerRegistry = providerRegistry;
    this.endpointValidator = endpointValidator;
    this.walletService = walletService;
    this.actorAccess = actorAccess;
    this.viewMapper = viewMapper;
    this.jsonSupport = jsonSupport;
    this.aiVisionPortProvider = aiVisionPortProvider;
    this.directAiVisionPort = null;
    this.transactionManager =
        transactionManagerProvider == null ? null : transactionManagerProvider.getIfAvailable();
    this.clock = Clock.systemUTC();
  }

  InvoiceSettingsServiceImpl(
      final InvoiceAccountingEntityRepository entityRepository,
      final InvoiceComplianceRuleRepository ruleRepository,
      final InvoiceProviderConfigRepository providerRepository,
      final InvoiceRepository invoiceRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceCredentialCipher credentialCipher,
      final InvoiceProviderRegistry providerRegistry,
      final WebhookEndpointValidator endpointValidator,
      final InvoiceWalletSummaryQuery walletService,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final Clock clock) {
    this(
        entityRepository,
        ruleRepository,
        providerRepository,
        invoiceRepository,
        allocationRepository,
        riskAlertRepository,
        tenantDefaults,
        credentialCipher,
        providerRegistry,
        endpointValidator,
        walletService,
        actorAccess,
        viewMapper,
        jsonSupport,
        null,
        null,
        clock);
  }

  InvoiceSettingsServiceImpl(
      final InvoiceAccountingEntityRepository entityRepository,
      final InvoiceComplianceRuleRepository ruleRepository,
      final InvoiceProviderConfigRepository providerRepository,
      final InvoiceRepository invoiceRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceCredentialCipher credentialCipher,
      final InvoiceProviderRegistry providerRegistry,
      final WebhookEndpointValidator endpointValidator,
      final InvoiceWalletSummaryQuery walletService,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final @Nullable AiVisionPort directAiVisionPort,
      final Clock clock) {
    this(
        entityRepository,
        ruleRepository,
        providerRepository,
        invoiceRepository,
        allocationRepository,
        riskAlertRepository,
        tenantDefaults,
        credentialCipher,
        providerRegistry,
        endpointValidator,
        walletService,
        actorAccess,
        viewMapper,
        jsonSupport,
        directAiVisionPort,
        null,
        clock);
  }

  InvoiceSettingsServiceImpl(
      final InvoiceAccountingEntityRepository entityRepository,
      final InvoiceComplianceRuleRepository ruleRepository,
      final InvoiceProviderConfigRepository providerRepository,
      final InvoiceRepository invoiceRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceCredentialCipher credentialCipher,
      final InvoiceProviderRegistry providerRegistry,
      final WebhookEndpointValidator endpointValidator,
      final InvoiceWalletSummaryQuery walletService,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final @Nullable AiVisionPort directAiVisionPort,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this.entityRepository = entityRepository;
    this.ruleRepository = ruleRepository;
    this.providerRepository = providerRepository;
    this.invoiceRepository = invoiceRepository;
    this.allocationRepository = allocationRepository;
    this.riskAlertRepository = riskAlertRepository;
    this.tenantDefaults = tenantDefaults;
    this.credentialCipher = credentialCipher;
    this.providerRegistry = providerRegistry;
    this.endpointValidator = endpointValidator;
    this.walletService = walletService;
    this.actorAccess = actorAccess;
    this.viewMapper = viewMapper;
    this.jsonSupport = jsonSupport;
    this.aiVisionPortProvider = null;
    this.directAiVisionPort = directAiVisionPort;
    this.transactionManager = transactionManager;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public InvoiceCapabilitiesView capabilities() {
    return actorAccess.capabilities();
  }

  @Override
  @Transactional
  public List<InvoiceEntityView> listEntities() {
    ActorScope actor = actorAccess.requireEntityViewer();
    return tenantDefaults.ensureDefaultEntity(actor.tenantId(), actor.userId()).stream()
        .map(viewMapper::toAccountingEntityView)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Page<InvoiceEntityView> queryEntitiesPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = actorAccess.requireEntityViewer();
    Map<String, String> preparedFilters =
        InvoiceTableQuerySupport.prepareFilters(
            filters, ENTITY_EXCLUDED_PARAMS, Map.of(), ENTITY_BARE_LIKE_FIELDS);
    Specification<InvoiceAccountingEntity> baseSpec =
        (root, query, cb) ->
            cb.and(
                cb.equal(root.get("tenantId"), actor.tenantId()),
                cb.isNull(root.get("deletedAt")));
    Page<InvoiceAccountingEntity> entityPage =
        InvoiceTableQuerySupport.executeJpaPage(
            entityRepository,
            InvoiceEntityView.class,
            preparedFilters,
            pageable,
            baseSpec,
            null,
            List.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    return entityPage.map(viewMapper::toAccountingEntityView);
  }

  @Override
  @Transactional
  public InvoiceEntityView createEntity(final UpsertInvoiceEntityRequest request) {
    ActorScope actor = actorAccess.requireEntityManager();
    if (request == null || trimToNull(request.entityName()) == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "核算主体法定抬头名称不能为空");
    }
    Instant now = clock.instant();
    boolean makeDefault = Boolean.TRUE.equals(request.defaultEntity());
    if (makeDefault) {
      clearDefaultEntity(actor.tenantId(), actor.userId(), now);
    }
    InvoiceAccountingEntity entity = new InvoiceAccountingEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setTenantId(actor.tenantId());
    entity.setEntityName(request.entityName().trim());
    entity.setTaxNo(trimToNull(request.taxNo()));
    entity.setTaxpayerType(
        request.taxpayerType() == null
            ? TaxpayerType.GENERAL.name()
            : request.taxpayerType().name());
    entity.setDefaultBudgetBasis(
        request.defaultBudgetBasis() == null
            ? BudgetBasis.GROSS.name()
            : request.defaultBudgetBasis().name());
    entity.setDefaultEntity(makeDefault);
    entity.setEnabled(request.enabled() == null || request.enabled());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actor.userId());
    entity.setUpdatedBy(actor.userId());
    return viewMapper.toAccountingEntityView(entityRepository.save(entity));
  }

  @Override
  @Transactional
  public InvoiceEntityView updateEntity(final String id, final UpsertInvoiceEntityRequest request) {
    ActorScope actor = actorAccess.requireEntityManager();
    if (request == null || trimToNull(request.entityName()) == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "核算主体法定抬头名称不能为空");
    }
    InvoiceAccountingEntity entity =
        entityRepository
            .findByTenantIdAndIdAndDeletedAtIsNull(actor.tenantId(), id)
            .orElseThrow(
                () -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的核算主体档案"));
    Instant now = clock.instant();
    if (Boolean.TRUE.equals(request.defaultEntity()) && !entity.isDefaultEntity()) {
      clearDefaultEntity(actor.tenantId(), actor.userId(), now);
      entity.setDefaultEntity(true);
    } else if (Boolean.FALSE.equals(request.defaultEntity())) {
      entity.setDefaultEntity(false);
    }
    entity.setEntityName(request.entityName().trim());
    entity.setTaxNo(trimToNull(request.taxNo()));
    if (request.taxpayerType() != null) {
      entity.setTaxpayerType(request.taxpayerType().name());
    }
    if (request.defaultBudgetBasis() != null) {
      entity.setDefaultBudgetBasis(request.defaultBudgetBasis().name());
    }
    if (request.enabled() != null) {
      entity.setEnabled(request.enabled());
    }
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    return viewMapper.toAccountingEntityView(entityRepository.save(entity));
  }

  @Override
  @Transactional
  public void deleteEntity(final String id) {
    ActorScope actor = actorAccess.requireEntityManager();
    InvoiceAccountingEntity entity =
        entityRepository
            .findByTenantIdAndIdAndDeletedAtIsNull(actor.tenantId(), id)
            .orElseThrow(
                () -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的核算主体档案"));
    Instant now = clock.instant();
    entity.setDeletedAt(now);
    entity.setDefaultEntity(false);
    entity.setEnabled(false);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    entityRepository.save(entity);
  }

  @Override
  @Transactional
  public ComplianceRuleConfigView getComplianceRules() {
    ActorScope actor = actorAccess.requireTenantActor();
    InvoiceComplianceRuleEntity rule =
        tenantDefaults.ensureComplianceRule(actor.tenantId(), actor.userId());
    return viewMapper.toComplianceRuleView(rule);
  }

  @Override
  @Transactional
  public ComplianceRuleConfigView updateComplianceRules(
      final UpdateComplianceRuleConfigRequest request) {
    ActorScope actor = actorAccess.requireTenantSettingsManager();
    if (request == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "合规规则配置不能为空");
    }
    InvoiceComplianceRuleEntity rule =
        tenantDefaults.ensureComplianceRule(actor.tenantId(), actor.userId());
    if (request.buyerMatchAction() != null) {
      rule.setBuyerMatchAction(request.buyerMatchAction().name());
    }
    if (request.requireVerifiedAction() != null) {
      rule.setRequireVerifiedAction(request.requireVerifiedAction().name());
    }
    if (request.allowSandboxAsVerified() != null) {
      rule.setAllowSandboxAsVerified(request.allowSandboxAsVerified());
    }
    if (request.issueDateMaxDays() != null) {
      if (request.issueDateMaxDays() < 0 || request.issueDateMaxDays() > 3650) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_INVALID_REQUEST, "开票有效期天数须在 0 到 3650 天之间");
      }
      rule.setIssueDateMaxDays(request.issueDateMaxDays());
    }
    if (request.issueDateAction() != null) {
      rule.setIssueDateAction(request.issueDateAction().name());
    }
    if (request.crossYearAction() != null) {
      rule.setCrossYearAction(request.crossYearAction().name());
    }
    if (request.sensitiveGoodsAction() != null) {
      rule.setSensitiveGoodsAction(request.sensitiveGoodsAction().name());
    }
    if (request.sensitiveGoodsKeywords() != null) {
      rule.setSensitiveGoodsKeywordsJson(jsonSupport.toJson(request.sensitiveGoodsKeywords()));
    }
    if (request.requireOriginalArchiveAction() != null) {
      rule.setRequireOriginalArchiveAction(request.requireOriginalArchiveAction().name());
    }
    if (request.prePaymentReverifyEnabled() != null) {
      rule.setPrePaymentReverifyEnabled(request.prePaymentReverifyEnabled());
    }
    if (request.prePaymentReverifyMinAmount() != null) {
      rule.setPrePaymentReverifyMinAmount(
          InvoiceAllocationCalculator.scaleMoney(request.prePaymentReverifyMinAmount()));
    }
    if (request.prePaymentReverifyIntervalDays() != null) {
      rule.setPrePaymentReverifyIntervalDays(Math.max(0, request.prePaymentReverifyIntervalDays()));
    }
    if (request.allowCrossUserShare() != null) {
      rule.setAllowCrossUserShare(request.allowCrossUserShare());
    }
    if (request.defaultBudgetBasis() != null) {
      rule.setDefaultBudgetBasis(request.defaultBudgetBasis().name());
    }
    rule.setUpdatedAt(clock.instant());
    rule.setUpdatedBy(actor.userId());
    return viewMapper.toComplianceRuleView(ruleRepository.save(rule));
  }

  @Override
  @Transactional(readOnly = true)
  public List<ProviderConfigView> listProviders(final ProviderCategory category) {
    ActorScope actor = actorAccess.requireProviderAccess(false);
    Sort sort =
        Sort.by(
            Sort.Order.asc("scopeType"),
            Sort.Order.asc("category"),
            Sort.Order.desc("defaultProvider"),
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("id"));
    return providerRepository.findAll(buildProviderVisibilitySpec(actor, category), sort).stream()
        .map(viewMapper::toProviderConfigView)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Page<ProviderConfigView> queryProvidersPage(
      final ProviderCategory category,
      final Map<String, String> filters,
      final Pageable pageable) {
    ActorScope actor = actorAccess.requireProviderAccess(false);
    Map<String, String> preparedFilters =
        InvoiceTableQuerySupport.prepareFilters(
            filters, PROVIDER_EXCLUDED_PARAMS, Map.of(), PROVIDER_BARE_LIKE_FIELDS);
    Page<InvoiceProviderConfigEntity> entityPage =
        InvoiceTableQuerySupport.executeJpaPage(
            providerRepository,
            ProviderConfigView.class,
            preparedFilters,
            pageable,
            buildProviderVisibilitySpec(actor, category),
            null,
            List.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    return entityPage.map(viewMapper::toProviderConfigView);
  }

  @Override
  @Transactional
  public ProviderConfigView createProvider(final UpsertProviderConfigRequest request) {
    ActorScope actor = actorAccess.requireProviderAccess(true);
    validateProviderRequest(request);
    final Map<String, String> sanitizedExtra = validateAndSanitizeExtraConfig(request.extraConfig());
    ProviderScope targetScope = resolveWritableProviderScope(actor, request.scopeType());
    String targetTenantId = targetScope == ProviderScope.TENANT ? actor.tenantId() : null;
    String code = request.code().trim();
    String category = request.category().name();

    if (findDuplicateProviderCode(targetScope, targetTenantId, category, code, null)) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_CONFLICT, "通道编码已存在：" + code);
    }

    String providerType = request.providerType().trim().toUpperCase(Locale.ROOT);
    validateEndpointIfWebhook(providerType, request.endpointUrl());

    Instant now = clock.instant();
    boolean enabled = request.enabled() == null || request.enabled();
    boolean makeDefault = Boolean.TRUE.equals(request.defaultProvider());
    if (makeDefault && !enabled) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "不能将已禁用的通道设为默认通道");
    }
    if (makeDefault) {
      clearDefaultProvider(targetScope, targetTenantId, category, actor.userId(), now);
    }

    InvoiceProviderConfigEntity entity = new InvoiceProviderConfigEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(targetScope.name());
    entity.setTenantId(targetTenantId);
    entity.setCategory(category);
    entity.setCode(code);
    entity.setName(request.name().trim());
    entity.setProviderType(providerType);
    entity.setEndpointUrl(trimToNull(request.endpointUrl()));
    entity.setAppId(trimToNull(request.appId()));
    entity.setAppKey(trimToNull(request.appKey()));
    entity.setEncryptedSecret(credentialCipher.encrypt(request.appSecret()));
    entity.setExtraConfigJson(jsonSupport.toJson(sanitizedExtra));
    entity.setTimeoutMs(
        request.timeoutMs() == null || request.timeoutMs() <= 0 ? 8000 : request.timeoutMs());
    entity.setEnabled(enabled);
    entity.setDefaultProvider(makeDefault);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actor.userId());
    entity.setUpdatedBy(actor.userId());
    return viewMapper.toProviderConfigView(providerRepository.save(entity));
  }

  @Override
  @Transactional
  public ProviderConfigView updateProvider(
      final String id, final UpsertProviderConfigRequest request) {
    ActorScope actor = actorAccess.requireProviderAccess(true);
    validateProviderRequest(request);
    final Map<String, String> sanitizedExtra = validateAndSanitizeExtraConfig(request.extraConfig());
    InvoiceProviderConfigEntity entity = requireManageableProvider(actor, id);
    ProviderScope scope = ProviderScope.valueOf(entity.getScopeType());
    String code = request.code().trim();
    String category = request.category().name();

    if (findDuplicateProviderCode(scope, entity.getTenantId(), category, code, id)) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_CONFLICT, "通道编码已存在：" + code);
    }
    String providerType = request.providerType().trim().toUpperCase(Locale.ROOT);
    validateEndpointIfWebhook(providerType, request.endpointUrl());

    Instant now = clock.instant();
    boolean enabled = request.enabled() == null ? entity.isEnabled() : request.enabled();
    boolean wasDefault = entity.isDefaultProvider();
    String oldCategory = entity.getCategory();
    boolean makeDefault =
        request.defaultProvider() == null ? wasDefault : request.defaultProvider();
    if (makeDefault && !enabled) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "不能将已禁用的通道设为默认通道");
    }
    if (makeDefault && (!wasDefault || !category.equals(oldCategory))) {
      clearDefaultProvider(scope, entity.getTenantId(), category, actor.userId(), now);
    }

    entity.setCategory(category);
    entity.setCode(code);
    entity.setName(request.name().trim());
    entity.setProviderType(providerType);
    entity.setEndpointUrl(trimToNull(request.endpointUrl()));
    entity.setAppId(trimToNull(request.appId()));
    entity.setAppKey(trimToNull(request.appKey()));
    if (Boolean.TRUE.equals(request.clearSecret())) {
      entity.setEncryptedSecret(null);
    } else if (request.appSecret() != null && !request.appSecret().isBlank()) {
      entity.setEncryptedSecret(credentialCipher.encrypt(request.appSecret()));
    }
    entity.setExtraConfigJson(jsonSupport.toJson(sanitizedExtra));
    if (request.timeoutMs() != null && request.timeoutMs() > 0) {
      entity.setTimeoutMs(request.timeoutMs());
    }
    entity.setEnabled(enabled);
    entity.setDefaultProvider(makeDefault);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    return viewMapper.toProviderConfigView(providerRepository.save(entity));
  }

  @Override
  @Transactional
  public void deleteProvider(final String id) {
    ActorScope actor = actorAccess.requireProviderAccess(true);
    InvoiceProviderConfigEntity entity = requireManageableProvider(actor, id);
    Instant now = clock.instant();
    entity.setDeletedAt(now);
    entity.setEnabled(false);
    entity.setDefaultProvider(false);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    providerRepository.save(entity);
  }

  @Override
  public ProviderTestResult testProvider(final String id) {
    ActorScope actor = actorAccess.requireProviderAccess(true);

    // 1. Short read tx: load provider config, decrypt credentials, and resolve SPI.
    ProviderTestPlan plan =
        inReadTx(
            () -> {
              InvoiceProviderConfigEntity entity = requireManageableProvider(actor, id);
              String testTenantId =
                  ProviderScope.TENANT.name().equals(entity.getScopeType())
                      ? entity.getTenantId()
                      : null;
              ProviderRuntimeConfig runtimeConfig =
                  InvoiceProviderRegistry.withTenantId(
                      providerRegistry.toRuntimeConfig(entity), testTenantId);
              if (ProviderCategory.OCR.name().equals(entity.getCategory())) {
                InvoiceOcrProvider spi =
                    providerRegistry
                        .findOcrSpi(entity.getProviderType())
                        .orElseThrow(
                            () ->
                                new InvoiceException(
                                    InvoiceErrorCode.INVOICE_PROVIDER_NOT_FOUND,
                                    "未找到 OCR 驱动实现：" + entity.getProviderType()));
                return new ProviderTestPlan(runtimeConfig, spi, null);
              }
              InvoiceVerificationProvider spi =
                  providerRegistry
                      .findVerificationSpi(entity.getProviderType())
                      .orElseThrow(
                          () ->
                              new InvoiceException(
                                  InvoiceErrorCode.INVOICE_PROVIDER_NOT_FOUND,
                                  "未找到验真驱动实现：" + entity.getProviderType()));
              return new ProviderTestPlan(runtimeConfig, null, spi);
            });

    // 2. Execute external connectivity check outside any DB transaction.
    ProviderTestResult result =
        plan.ocrSpi() != null
            ? plan.ocrSpi().testConnection(plan.runtimeConfig())
            : plan.verificationSpi().testConnection(plan.runtimeConfig());

    // 3. Short write tx: persist test telemetry on the provider record.
    inWriteTx(
        () -> {
          providerRepository
              .findByIdAndDeletedAtIsNull(id)
              .ifPresent(
                  entity -> {
                    Instant now = clock.instant();
                    entity.setLastTestStatus(result.success() ? "SUCCESS" : "FAILED");
                    entity.setLastTestMessage(result.message());
                    entity.setLastTestedAt(now);
                    entity.setUpdatedAt(now);
                    entity.setUpdatedBy(actor.userId());
                    providerRepository.save(entity);
                  });
          return null;
        });
    return result;
  }

  @Override
  @Transactional
  public ProviderConfigView setDefaultProvider(final String id) {
    ActorScope actor = actorAccess.requireProviderAccess(true);
    InvoiceProviderConfigEntity entity = requireManageableProvider(actor, id);
    if (!entity.isEnabled()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "不能将已禁用的通道设为默认通道");
    }
    Instant now = clock.instant();
    ProviderScope scope = ProviderScope.valueOf(entity.getScopeType());
    clearDefaultProvider(scope, entity.getTenantId(), entity.getCategory(), actor.userId(), now);
    entity.setDefaultProvider(true);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    return viewMapper.toProviderConfigView(providerRepository.save(entity));
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceTaxAnalyticsView taxSummary(final String dateRange) {
    ActorScope actor = actorAccess.requirePoolViewer();
    return evaluateTaxSummary(actor.tenantId(), dateRange);
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceComplianceAnalyticsView complianceMetrics(final String dateRange) {
    ActorScope actor = actorAccess.requireRisksViewer();
    return evaluateComplianceMetrics(actor.tenantId(), dateRange);
  }

  @Override
  public List<AiVisionModelOption> listAvailableAiVisionModels() {
    ActorScope actor = actorAccess.requireProviderAccess(false);
    AiVisionPort visionPort =
        directAiVisionPort != null
            ? directAiVisionPort
            : (aiVisionPortProvider == null ? null : aiVisionPortProvider.getIfAvailable());
    if (visionPort == null) {
      return List.of();
    }
    String tenantId =
        actor.scopeType() == AuthorizationScopeType.TENANT ? actor.tenantId() : null;
    try {
      List<VisionModelSummary> models = visionPort.listVisionModels(tenantId);
      if (models == null || models.isEmpty()) {
        return List.of();
      }
      return models.stream()
          .map(
              m ->
                  new AiVisionModelOption(
                      m.modelDefinitionId(),
                      m.modelId(),
                      m.displayName(),
                      m.providerId(),
                      m.providerName(),
                      m.modelType(),
                      m.scopeType(),
                      m.multimodal()))
          .toList();
    } catch (RuntimeException ex) {
      log.warn(
          "Unable to query available AI vision models for tenant {}: {}",
          tenantId,
          ex.getMessage());
      return List.of();
    }
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceTaxAnalyticsView evaluateTaxSummary(
      final String tenantId, final String dateRange) {
    String normalizedRange = normalizeDateRange(dateRange);
    LocalDate startDate = resolveStartDate(normalizedRange);

    List<InvoiceEntity> invoices =
        invoiceRepository
            .findByTenantIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(tenantId)
            .stream()
            .filter(i -> isWithinRange(i, startDate))
            .toList();
    Set<String> invoiceIds =
        invoices.stream().map(InvoiceEntity::getId).collect(Collectors.toSet());

    BigDecimal totalGross = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal totalNet = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal totalTax = InvoiceAllocationCalculator.ZERO_MONEY;
    Map<String, BigDecimal> grossByCategory = new LinkedHashMap<>();
    Map<String, BigDecimal> taxByCategory = new LinkedHashMap<>();

    for (InvoiceEntity inv : invoices) {
      BigDecimal g = InvoiceAllocationCalculator.scaleMoney(inv.getTotalAmount());
      BigDecimal n = InvoiceAllocationCalculator.scaleMoney(inv.getAmountExclTax());
      BigDecimal t = InvoiceAllocationCalculator.scaleMoney(inv.getTaxAmount());
      totalGross = totalGross.add(g);
      totalNet = totalNet.add(n);
      totalTax = totalTax.add(t);
      String cat = inv.getInvoiceCategory();
      grossByCategory.merge(cat, g, BigDecimal::add);
      taxByCategory.merge(cat, t, BigDecimal::add);
    }

    BigDecimal verifiedDeductibleTax = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal nonDeductibleTax = InvoiceAllocationCalculator.ZERO_MONEY;
    Map<String, InvoiceEntity> invoiceMap =
        invoices.stream().collect(Collectors.toMap(InvoiceEntity::getId, i -> i));

    for (InvoiceAllocationEntity alloc : allocationRepository.findByTenantId(tenantId)) {
      if (!invoiceIds.contains(alloc.getInvoiceId())) {
        continue;
      }
      if (AllocationStatus.RELEASED.name().equals(alloc.getAllocationStatus())) {
        continue;
      }
      InvoiceEntity inv = invoiceMap.get(alloc.getInvoiceId());
      boolean verified =
          inv != null
              && (InvoiceVerifyStatus.VERIFIED.name().equals(inv.getVerifyStatus())
                  || InvoiceVerifyStatus.SANDBOX_VERIFIED.name().equals(inv.getVerifyStatus()));
      BigDecimal allocTax = InvoiceAllocationCalculator.scaleMoney(alloc.getAllocatedTax());
      BigDecimal dedTax = InvoiceAllocationCalculator.scaleMoney(alloc.getDeductibleTaxAmount());
      if (verified && alloc.isTaxDeductible()) {
        verifiedDeductibleTax = verifiedDeductibleTax.add(dedTax);
      } else {
        nonDeductibleTax = nonDeductibleTax.add(allocTax);
      }
    }

    return new InvoiceTaxAnalyticsView(
        tenantId,
        normalizedRange,
        invoices.size(),
        totalGross,
        totalNet,
        totalTax,
        verifiedDeductibleTax,
        nonDeductibleTax,
        grossByCategory,
        taxByCategory);
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceComplianceAnalyticsView evaluateComplianceMetrics(
      final String tenantId, final String dateRange) {
    String normalizedRange = normalizeDateRange(dateRange);
    LocalDate startDate = resolveStartDate(normalizedRange);
    List<InvoiceEntity> invoices =
        invoiceRepository
            .findByTenantIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(tenantId)
            .stream()
            .filter(i -> isWithinRange(i, startDate))
            .toList();
    Set<String> invoiceIds =
        invoices.stream().map(InvoiceEntity::getId).collect(Collectors.toSet());

    long verifiedCount = 0;
    long invalidCount = 0;
    for (InvoiceEntity inv : invoices) {
      String status = inv.getVerifyStatus();
      if (InvoiceVerifyStatus.VERIFIED.name().equals(status)
          || InvoiceVerifyStatus.SANDBOX_VERIFIED.name().equals(status)) {
        verifiedCount++;
      } else if (InvoiceVerifyStatus.RED_FLUSHED.name().equals(status)
          || InvoiceVerifyStatus.PARTIAL_RED_FLUSHED.name().equals(status)
          || InvoiceVerifyStatus.VOIDED.name().equals(status)) {
        invalidCount++;
      }
    }

    BigDecimal verificationRate =
        invoices.isEmpty()
            ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)
            : BigDecimal.valueOf(verifiedCount)
                .divide(BigDecimal.valueOf(invoices.size()), 4, RoundingMode.HALF_UP);

    List<InvoiceAllocationEntity> rangedAllocations =
        allocationRepository.findByTenantId(tenantId).stream()
            .filter(
                a ->
                    startDate == null
                        || (invoiceIds.contains(a.getInvoiceId())
                            && isInstantWithinRange(a.getCreatedAt(), startDate)))
            .toList();
    Map<String, Long> activeCountByInvoice =
        rangedAllocations.stream()
            .filter(a -> !AllocationStatus.RELEASED.name().equals(a.getAllocationStatus()))
            .collect(
                Collectors.groupingBy(
                    InvoiceAllocationEntity::getInvoiceId, Collectors.counting()));
    long multiClaimCount =
        activeCountByInvoice.values().stream().filter(count -> count >= 2L).count();
    long activeReservations =
        rangedAllocations.stream()
            .filter(a -> AllocationStatus.RESERVED.name().equals(a.getAllocationStatus()))
            .count();

    List<InvoiceRiskAlertEntity> openAlerts =
        riskAlertRepository.findByTenantIdOrderByCreatedAtDescIdDesc(tenantId).stream()
            .filter(a -> RiskAlertStatus.OPEN.name().equals(a.getStatus()))
            .filter(a -> startDate == null || isInstantWithinRange(a.getCreatedAt(), startDate))
            .toList();
    Map<String, Long> alertsByType = new LinkedHashMap<>();
    for (InvoiceRiskAlertEntity alert : openAlerts) {
      alertsByType.merge(alert.getAlertType(), 1L, Long::sum);
    }

    return new InvoiceComplianceAnalyticsView(
        tenantId,
        normalizedRange,
        invoices.size(),
        verifiedCount,
        verificationRate,
        invalidCount,
        multiClaimCount,
        activeReservations,
        openAlerts.size(),
        alertsByType);
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceWalletSummaryView walletSummary(final String tenantId, final String userId) {
    ActorScope actor = actorAccess.forRemoteCall(tenantId, userId);
    return walletService.computeWalletSummary(tenantId, actor);
  }

  private void clearDefaultEntity(
      final String tenantId, final String actorId, final Instant now) {
    List<InvoiceAccountingEntity> entities =
        entityRepository.findByTenantIdAndDeletedAtIsNullOrderByDefaultEntityDescCreatedAtAsc(
            tenantId);
    for (InvoiceAccountingEntity existing : entities) {
      if (existing.isDefaultEntity()) {
        existing.setDefaultEntity(false);
        existing.setUpdatedAt(now);
        existing.setUpdatedBy(actorId);
        entityRepository.save(existing);
      }
    }
  }

  private void clearDefaultProvider(
      final ProviderScope scope,
      final String tenantId,
      final String category,
      final String actorId,
      final Instant now) {
    List<InvoiceProviderConfigEntity> existing =
        scope == ProviderScope.TENANT
            ? providerRepository.findByScopeTypeAndTenantIdAndCategoryAndDeletedAtIsNull(
                ProviderScope.TENANT.name(), tenantId, category)
            : providerRepository.findByScopeTypeAndCategoryAndDeletedAtIsNull(
                ProviderScope.PLATFORM.name(), category);
    for (InvoiceProviderConfigEntity item : existing) {
      if (item.isDefaultProvider()) {
        item.setDefaultProvider(false);
        item.setUpdatedAt(now);
        item.setUpdatedBy(actorId);
        providerRepository.save(item);
      }
    }
  }

  private boolean findDuplicateProviderCode(
      final ProviderScope scope,
      final String tenantId,
      final String category,
      final String code,
      final String excludeId) {
    var found =
        scope == ProviderScope.TENANT
            ? providerRepository
                .findFirstByScopeTypeAndTenantIdAndCategoryAndCodeAndDeletedAtIsNull(
                    ProviderScope.TENANT.name(), tenantId, category, code)
            : providerRepository.findFirstByScopeTypeAndCategoryAndCodeAndDeletedAtIsNull(
                ProviderScope.PLATFORM.name(), category, code);
    return found.isPresent() && (excludeId == null || !excludeId.equals(found.get().getId()));
  }

  private static Specification<InvoiceProviderConfigEntity> buildProviderVisibilitySpec(
      final ActorScope actor, final @Nullable ProviderCategory category) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      predicates.add(cb.isNull(root.get("deletedAt")));
      if (category != null) {
        predicates.add(cb.equal(root.get("category"), category.name()));
      }
      Predicate platformShared =
          cb.and(
              cb.equal(root.get("scopeType"), ProviderScope.PLATFORM.name()),
              cb.isNull(root.get("tenantId")));
      if (actor.scopeType() == AuthorizationScopeType.TENANT && actor.tenantId() != null) {
        Predicate tenantOwned =
            cb.and(
                cb.equal(root.get("scopeType"), ProviderScope.TENANT.name()),
                cb.equal(root.get("tenantId"), actor.tenantId()));
        predicates.add(cb.or(platformShared, tenantOwned));
      } else {
        predicates.add(platformShared);
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  private InvoiceProviderConfigEntity requireManageableProvider(
      final ActorScope actor, final String id) {
    InvoiceProviderConfigEntity entity =
        providerRepository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(
                () ->
                    new InvoiceException(
                        InvoiceErrorCode.INVOICE_PROVIDER_NOT_FOUND, "未找到指定的通道配置"));
    if (ProviderScope.PLATFORM.name().equals(entity.getScopeType())) {
      if (actor.scopeType() != AuthorizationScopeType.PLATFORM
          && actor.scopeType() != AuthorizationScopeType.SYSTEM) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_ACCESS_DENIED, "仅平台或系统管理员可修改平台级公共通道");
      }
      return entity;
    }
    if (actor.scopeType() != AuthorizationScopeType.TENANT
        || !actor.tenantId().equals(entity.getTenantId())) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权操作其他租户的通道配置");
    }
    return entity;
  }

  private static ProviderScope resolveWritableProviderScope(
      final ActorScope actor, final ProviderScope requested) {
    if (actor.scopeType() == AuthorizationScopeType.PLATFORM
        || actor.scopeType() == AuthorizationScopeType.SYSTEM) {
      if (requested == ProviderScope.TENANT) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_SCOPE_UNSUPPORTED, "平台工作空间仅可创建平台级公共通道");
      }
      return ProviderScope.PLATFORM;
    }
    if (requested == ProviderScope.PLATFORM) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "租户管理员不可创建平台级公共通道");
    }
    return ProviderScope.TENANT;
  }

  private void validateEndpointIfWebhook(final String providerType, final String endpointUrl) {
    if (HttpWebhookVerificationProvider.PROVIDER_TYPE.equals(providerType)
        || HttpWebhookOcrProvider.PROVIDER_TYPE.equals(providerType)) {
      endpointValidator.validate(endpointUrl);
    }
  }

  private static void validateProviderRequest(final UpsertProviderConfigRequest request) {
    if (request == null
        || request.category() == null
        || trimToNull(request.code()) == null
        || trimToNull(request.name()) == null
        || trimToNull(request.providerType()) == null) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "通道类别、编码、名称与驱动类型均为必填项");
    }
  }

  private static Map<String, String> validateAndSanitizeExtraConfig(
      final Map<String, String> rawExtraConfig) {
    if (rawExtraConfig == null || rawExtraConfig.isEmpty()) {
      return Map.of();
    }
    Map<String, String> sanitized = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : rawExtraConfig.entrySet()) {
      if (entry.getKey() == null) {
        continue;
      }
      String key = entry.getKey().trim();
      if (key.isEmpty()) {
        continue;
      }
      if (AiVisionOcrProvider.CONFIG_TENANT_ID.equalsIgnoreCase(key)) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_INVALID_REQUEST, "通道扩展配置禁止传入系统保留键 tenantId");
      }
      String value = entry.getValue();
      if (AiVisionOcrProvider.CONFIG_PROMPT_OVERRIDE.equals(key)
          && value != null
          && value.codePointCount(0, value.length())
              > AiVisionOcrProvider.MAX_PROMPT_OVERRIDE_LENGTH) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_INVALID_REQUEST,
            "自定义识别提示词长度不能超过 " + AiVisionOcrProvider.MAX_PROMPT_OVERRIDE_LENGTH + " 个字符");
      }
      sanitized.put(key, value);
    }
    return sanitized;
  }

  private <T> T inReadTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(true);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private <T> T inWriteTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(false);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private static String normalizeDateRange(final String raw) {
    return raw == null || raw.isBlank() ? "ALL" : raw.trim().toUpperCase(Locale.ROOT);
  }

  private LocalDate resolveStartDate(final String range) {
    LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    return switch (range) {
      case "TODAY" -> today;
      case "LAST_7_DAYS" -> today.minusDays(7);
      case "LAST_30_DAYS" -> today.minusDays(30);
      case "THIS_MONTH" -> today.withDayOfMonth(1);
      case "THIS_QUARTER" ->
          today.withMonth(((today.getMonthValue() - 1) / 3) * 3 + 1).withDayOfMonth(1);
      case "THIS_YEAR" -> today.withDayOfYear(1);
      default -> null;
    };
  }

  private static boolean isWithinRange(final InvoiceEntity invoice, final LocalDate startDate) {
    if (startDate == null) {
      return true;
    }
    LocalDate date =
        invoice.getIssueDate() != null
            ? invoice.getIssueDate()
            : LocalDate.ofInstant(invoice.getCreatedAt(), ZoneOffset.UTC);
    return !date.isBefore(startDate);
  }

  private static boolean isInstantWithinRange(
      final @Nullable Instant timestamp, final LocalDate startDate) {
    if (startDate == null) {
      return true;
    }
    if (timestamp == null) {
      return false;
    }
    return !LocalDate.ofInstant(timestamp, ZoneOffset.UTC).isBefore(startDate);
  }

  private static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private record ProviderTestPlan(
      ProviderRuntimeConfig runtimeConfig,
      @Nullable InvoiceOcrProvider ocrSpi,
      @Nullable InvoiceVerificationProvider verificationSpi) {}
}
