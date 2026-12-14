package org.simplepoint.plugin.ai.core.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.core.api.entity.AiBillingQuota;
import org.simplepoint.plugin.ai.core.api.model.AiBillingStatus;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaTargetType;
import org.springframework.stereotype.Repository;

/** JPA repository for AI billing quotas and period usage aggregation. */
@Repository
public class JpaAiBillingQuotaRepository {

  private final EntityManager entityManager;

  /** Creates the billing quota repository backed by the ai-core entity manager. */
  public JpaAiBillingQuotaRepository(final EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  /** Lists all non-deleted quotas within the given management scope. */
  public List<AiBillingQuota> findByScope(
      final AiResourceScope scopeType, final String tenantId, final boolean enabledOnly) {
    String jpql =
        """
        select q from AiBillingQuota q
        where q.scopeType = :scopeType
          and ((:tenantId is null and q.tenantId is null) or q.tenantId = :tenantId)
          and q.deletedAt is null
        """
            + (enabledOnly ? " and q.enabled = true" : "")
            + " order by q.updatedAt desc, q.id desc";
    return entityManager
        .createQuery(jpql, AiBillingQuota.class)
        .setParameter("scopeType", scopeType)
        .setParameter("tenantId", tenantId)
        .getResultList();
  }

  /** Finds a non-deleted quota by id within the given management scope. */
  public Optional<AiBillingQuota> findByIdAndScope(
      final String id, final AiResourceScope scopeType, final String tenantId) {
    List<AiBillingQuota> rows =
        entityManager
            .createQuery(
                """
                select q from AiBillingQuota q
                where q.id = :id
                  and q.scopeType = :scopeType
                  and ((:tenantId is null and q.tenantId is null) or q.tenantId = :tenantId)
                  and q.deletedAt is null
                """,
                AiBillingQuota.class)
            .setParameter("id", id)
            .setParameter("scopeType", scopeType)
            .setParameter("tenantId", tenantId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Persists or merges a billing quota entity. */
  public AiBillingQuota save(final AiBillingQuota quota) {
    return entityManager.merge(quota);
  }

  /** Aggregates total tokens consumed within a UTC period for the quota target. */
  public long sumTokens(
      final AiResourceScope scopeType,
      final String tenantId,
      final QuotaTargetType targetType,
      final String targetRef,
      final Instant from,
      final Instant to) {
    StringBuilder jpql =
        new StringBuilder(
            """
            select coalesce(sum(coalesce(r.totalTokens, coalesce(r.inputTokens, 0) + coalesce(r.outputTokens, 0))), 0)
            from AiInvocationRecord r
            where r.scopeType = :scopeType
              and ((:tenantId is null and r.tenantId is null) or r.tenantId = :tenantId)
              and r.startedAt >= :from and r.startedAt < :to
              and r.deletedAt is null
            """);
    appendTargetFilter(jpql, targetType);
    Query q =
        entityManager
            .createQuery(jpql.toString())
            .setParameter("scopeType", scopeType)
            .setParameter("tenantId", tenantId)
            .setParameter("from", from)
            .setParameter("to", to);
    bindTargetParam(q, targetType, targetRef);
    Object result = q.getSingleResult();
    return result instanceof Number n ? n.longValue() : 0L;
  }

  /** Aggregates calculated billing cost in the quota currency within a UTC period. */
  public BigDecimal sumCost(
      final AiResourceScope scopeType,
      final String tenantId,
      final QuotaTargetType targetType,
      final String targetRef,
      final String currency,
      final Instant from,
      final Instant to) {
    StringBuilder jpql =
        new StringBuilder(
            """
            select coalesce(sum(r.totalCost), 0)
            from AiInvocationRecord r
            where r.scopeType = :scopeType
              and ((:tenantId is null and r.tenantId is null) or r.tenantId = :tenantId)
              and r.startedAt >= :from and r.startedAt < :to
              and r.deletedAt is null
              and r.billingStatus = :billingStatus
              and r.billingCurrency = :currency
            """);
    appendTargetFilter(jpql, targetType);
    Query q =
        entityManager
            .createQuery(jpql.toString())
            .setParameter("scopeType", scopeType)
            .setParameter("tenantId", tenantId)
            .setParameter("from", from)
            .setParameter("to", to)
            .setParameter("billingStatus", AiBillingStatus.CALCULATED)
            .setParameter("currency", currency);
    bindTargetParam(q, targetType, targetRef);
    Object result = q.getSingleResult();
    return result instanceof BigDecimal bd ? bd : BigDecimal.ZERO;
  }

  private static void appendTargetFilter(
      final StringBuilder jpql, final QuotaTargetType targetType) {
    if (targetType == QuotaTargetType.API_KEY) {
      jpql.append(" and (r.userId = :apiKeyPrincipal or r.contextId = :apiKeyPrincipal)");
    } else if (targetType == QuotaTargetType.MODEL) {
      jpql.append(" and (r.modelDefinitionId = :targetRef or r.modelId = :targetRef)");
    }
  }

  private static void bindTargetParam(
      final Query query, final QuotaTargetType targetType, final String targetRef) {
    if (targetType == QuotaTargetType.API_KEY) {
      String principal =
          targetRef != null && targetRef.startsWith("api-key:")
              ? targetRef
              : "api-key:" + (targetRef == null ? "" : targetRef);
      query.setParameter("apiKeyPrincipal", principal);
    } else if (targetType == QuotaTargetType.MODEL) {
      query.setParameter("targetRef", targetRef);
    }
  }
}
