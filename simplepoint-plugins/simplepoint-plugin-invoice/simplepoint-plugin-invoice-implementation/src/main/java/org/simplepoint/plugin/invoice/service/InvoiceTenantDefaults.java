package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RuleAction;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.simplepoint.plugin.invoice.repository.InvoiceAccountingEntityRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceComplianceRuleRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Provides both pure read-only in-memory default fallbacks (safe inside {@code readOnly = true}
 * PostgreSQL transactions) and writable lazy-seeding helpers for tenant accounting entities and
 * compliance rule baselines.
 */
@Component
public class InvoiceTenantDefaults {

  /** Default Chinese sensitive commodity keywords pre-seeded for new tenants. */
  public static final List<String> DEFAULT_SENSITIVE_KEYWORDS =
      List.of("烟", "香烟", "白酒", "洋酒", "购物卡", "预付卡", "高档礼品", "高尔夫", "美容", "娱乐");

  private static final String DEFAULT_ENTITY_NAME = "默认核算主体";

  private final InvoiceAccountingEntityRepository entityRepository;
  private final InvoiceComplianceRuleRepository ruleRepository;
  private final InvoiceJsonSupport jsonSupport;
  private final Clock clock;

  /** Creates the tenant default initializer using the system UTC clock. */
  @Autowired
  public InvoiceTenantDefaults(
      final InvoiceAccountingEntityRepository entityRepository,
      final InvoiceComplianceRuleRepository ruleRepository,
      final InvoiceJsonSupport jsonSupport) {
    this(entityRepository, ruleRepository, jsonSupport, Clock.systemUTC());
  }

  InvoiceTenantDefaults(
      final InvoiceAccountingEntityRepository entityRepository,
      final InvoiceComplianceRuleRepository ruleRepository,
      final InvoiceJsonSupport jsonSupport,
      final Clock clock) {
    this.entityRepository = entityRepository;
    this.ruleRepository = ruleRepository;
    this.jsonSupport = jsonSupport;
    this.clock = clock;
  }

  /**
   * Pure read-only lookup of a tenant's compliance rule configuration returning an in-memory
   * default fallback when unseeded. Never executes database {@code INSERT}s.
   *
   * @param tenantId owning tenant id
   * @return persisted compliance rule or transient default baseline
   */
  public InvoiceComplianceRuleEntity readComplianceRuleOrDefault(final String tenantId) {
    return ruleRepository
        .findByTenantId(tenantId)
        .orElseGet(() -> buildDefaultComplianceRule(tenantId, "system", clock.instant()));
  }

  /**
   * Pure read-only lookup of active accounting entities returning a transient default baseline
   * when none have been seeded yet. Never executes database {@code INSERT}s.
   *
   * @param tenantId owning tenant id
   * @return persisted active entities, or a singleton transient fallback entity
   */
  public List<InvoiceAccountingEntity> readEntitiesOrFallback(final String tenantId) {
    List<InvoiceAccountingEntity> existing =
        entityRepository.findByTenantIdAndDeletedAtIsNullOrderByDefaultEntityDescCreatedAtAsc(
            tenantId);
    if (!existing.isEmpty()) {
      return existing;
    }
    return List.of(buildDefaultAccountingEntity(tenantId, "system", clock.instant()));
  }

  /**
   * Pure read-only lookup of the tenant's effective default accounting entity returning an
   * in-memory fallback when unseeded. Never executes database {@code INSERT}s.
   *
   * @param tenantId owning tenant id
   * @return persisted default/enabled entity or transient default baseline
   */
  public InvoiceAccountingEntity readDefaultEntityOrFallback(final String tenantId) {
    return selectEffectiveDefault(readEntitiesOrFallback(tenantId));
  }

  /**
   * Returns the tenant's compliance rule configuration, creating and persisting the standard China
   * enterprise default baseline when none exists yet. Must only be called in writable transactions.
   *
   * @param tenantId owning tenant id
   * @param actorId acting user id
   * @return persisted compliance rule entity
   */
  public InvoiceComplianceRuleEntity ensureComplianceRule(
      final String tenantId, final String actorId) {
    return ruleRepository
        .findByTenantId(tenantId)
        .orElseGet(
            () ->
                ruleRepository.save(
                    buildDefaultComplianceRule(tenantId, actorId, clock.instant())));
  }

  /**
   * Ensures the tenant has at least one active default accounting entity and returns all active
   * entities. Must only be called in writable transactions.
   *
   * @param tenantId owning tenant id
   * @param actorId acting user id
   * @return active accounting entities with default first
   */
  public List<InvoiceAccountingEntity> ensureDefaultEntity(
      final String tenantId, final String actorId) {
    List<InvoiceAccountingEntity> existing =
        entityRepository.findByTenantIdAndDeletedAtIsNullOrderByDefaultEntityDescCreatedAtAsc(
            tenantId);
    if (!existing.isEmpty()) {
      return existing;
    }
    return List.of(
        entityRepository.save(buildDefaultAccountingEntity(tenantId, actorId, clock.instant())));
  }

  /**
   * Returns the effective default accounting entity for the tenant (auto-seeding if needed). Must
   * only be called in writable transactions.
   */
  public InvoiceAccountingEntity resolveDefaultEntity(
      final String tenantId, final String actorId) {
    return selectEffectiveDefault(ensureDefaultEntity(tenantId, actorId));
  }

  private InvoiceComplianceRuleEntity buildDefaultComplianceRule(
      final String tenantId, final String actorId, final Instant now) {
    InvoiceComplianceRuleEntity rule = new InvoiceComplianceRuleEntity();
    rule.setId(UUID.randomUUID().toString());
    rule.setTenantId(tenantId);
    rule.setBuyerMatchAction(RuleAction.BLOCK.name());
    rule.setRequireVerifiedAction(RuleAction.WARN.name());
    rule.setAllowSandboxAsVerified(true);
    rule.setIssueDateMaxDays(180);
    rule.setIssueDateAction(RuleAction.WARN.name());
    rule.setCrossYearAction(RuleAction.WARN.name());
    rule.setSensitiveGoodsAction(RuleAction.WARN.name());
    rule.setSensitiveGoodsKeywordsJson(jsonSupport.toJson(DEFAULT_SENSITIVE_KEYWORDS));
    rule.setRequireOriginalArchiveAction(RuleAction.WARN.name());
    rule.setPrePaymentReverifyEnabled(true);
    rule.setPrePaymentReverifyMinAmount(new BigDecimal("5000.00"));
    rule.setPrePaymentReverifyIntervalDays(7);
    rule.setAllowCrossUserShare(true);
    rule.setDefaultBudgetBasis(BudgetBasis.GROSS.name());
    rule.setCreatedAt(now);
    rule.setUpdatedAt(now);
    rule.setCreatedBy(actorId);
    rule.setUpdatedBy(actorId);
    return rule;
  }

  private static InvoiceAccountingEntity buildDefaultAccountingEntity(
      final String tenantId, final String actorId, final Instant now) {
    InvoiceAccountingEntity entity = new InvoiceAccountingEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setTenantId(tenantId);
    entity.setEntityName(DEFAULT_ENTITY_NAME);
    entity.setTaxNo(null);
    entity.setTaxpayerType(TaxpayerType.GENERAL.name());
    entity.setDefaultBudgetBasis(BudgetBasis.GROSS.name());
    entity.setDefaultEntity(true);
    entity.setEnabled(true);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actorId);
    entity.setUpdatedBy(actorId);
    return entity;
  }

  private static InvoiceAccountingEntity selectEffectiveDefault(
      final List<InvoiceAccountingEntity> entities) {
    for (InvoiceAccountingEntity entity : entities) {
      if (entity.isEnabled() && entity.isDefaultEntity()) {
        return entity;
      }
    }
    for (InvoiceAccountingEntity entity : entities) {
      if (entity.isEnabled()) {
        return entity;
      }
    }
    return entities.get(0);
  }
}
