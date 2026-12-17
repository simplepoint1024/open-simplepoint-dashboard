package org.simplepoint.plugin.ai.core.service.impl;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.ai.core.api.entity.AiBillingQuota;
import org.simplepoint.plugin.ai.core.api.exception.AiGatewayAccessException;
import org.simplepoint.plugin.ai.core.api.exception.AiGatewayAccessException.FailureType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.service.AiBillingQuotaService;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.BillingQuotaView;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaActionMode;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaPeriod;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaTargetType;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.SaveBillingQuotaRequest;
import org.simplepoint.plugin.ai.core.repository.JpaAiBillingQuotaRepository;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy.ScopeAssignment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages scope-isolated AI token/cost budget quotas and enforces them at the gateway. */
@Slf4j
@Service
public class AiBillingQuotaServiceImpl implements AiBillingQuotaService {

  private final JpaAiBillingQuotaRepository repository;
  private final AiScopeAccessPolicy scopeAccessPolicy;

  /** Creates the AI billing quota service. */
  public AiBillingQuotaServiceImpl(
      final JpaAiBillingQuotaRepository repository,
      final AiScopeAccessPolicy scopeAccessPolicy) {
    this.repository = repository;
    this.scopeAccessPolicy = scopeAccessPolicy;
  }

  @Override
  @Transactional(readOnly = true)
  public List<BillingQuotaView> listQuotas() {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    Instant now = Instant.now();
    return repository.findByScope(scope.scopeType(), scope.tenantId(), false).stream()
        .map(q -> toView(q, now))
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Page<BillingQuotaView> queryQuotas(
      final Map<String, String> filters, final Pageable pageable) {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    Pageable effectivePageable =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    CollectionQuery.Prepared<BillingQuotaView> query =
        CollectionQuery.prepare(
            BillingQuotaView.class,
            filters,
            effectivePageable,
            Comparator.comparing(
                    BillingQuotaView::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(BillingQuotaView::id, Comparator.nullsLast(String::compareTo)));
    Instant now = Instant.now();
    List<BillingQuotaView> allViews =
        repository.findByScope(scope.scopeType(), scope.tenantId(), false).stream()
            .map(q -> toView(q, now))
            .toList();
    return query.page(allViews);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public BillingQuotaView createQuota(final SaveBillingQuotaRequest request) {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    ValidatedQuota v = validate(request);
    Instant now = Instant.now();
    String actor = currentActorId();

    AiBillingQuota entity = new AiBillingQuota();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(scope.scopeType());
    entity.setTenantId(scope.tenantId());
    entity.setName(v.name());
    entity.setTargetType(v.targetType());
    entity.setTargetRef(v.targetRef());
    entity.setPeriod(v.period());
    entity.setTokenLimit(v.tokenLimit());
    entity.setCostLimit(v.costLimit());
    entity.setCurrency(v.currency());
    entity.setActionMode(v.actionMode());
    entity.setEnabled(v.enabled());
    entity.setDescription(v.description());
    entity.setCreatedBy(actor);
    entity.setUpdatedBy(actor);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);

    return toView(repository.save(entity), now);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public BillingQuotaView updateQuota(final String id, final SaveBillingQuotaRequest request) {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    AiBillingQuota entity =
        repository
            .findByIdAndScope(requireText(id, "配额 ID 不能为空", 36), scope.scopeType(), scope.tenantId())
            .orElseThrow(() -> new NoSuchElementException("AI 预算配额不存在"));
    ValidatedQuota v = validate(request);
    Instant now = Instant.now();

    entity.setName(v.name());
    entity.setTargetType(v.targetType());
    entity.setTargetRef(v.targetRef());
    entity.setPeriod(v.period());
    entity.setTokenLimit(v.tokenLimit());
    entity.setCostLimit(v.costLimit());
    entity.setCurrency(v.currency());
    entity.setActionMode(v.actionMode());
    entity.setEnabled(v.enabled());
    entity.setDescription(v.description());
    entity.setUpdatedBy(currentActorId());
    entity.setUpdatedAt(now);

    return toView(repository.save(entity), now);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void deleteQuota(final String id) {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    AiBillingQuota entity =
        repository
            .findByIdAndScope(requireText(id, "配额 ID 不能为空", 36), scope.scopeType(), scope.tenantId())
            .orElseThrow(() -> new NoSuchElementException("AI 预算配额不存在"));
    Instant now = Instant.now();
    entity.setEnabled(false);
    entity.setDeletedAt(now);
    entity.setUpdatedBy(currentActorId());
    entity.setUpdatedAt(now);
    repository.save(entity);
  }

  @Override
  @Transactional(readOnly = true)
  public void enforceGatewayQuotas(
      final AiResourceScope scopeType,
      final String tenantId,
      final String apiKeyId,
      final String modelDefinitionId) {
    if (scopeType == null) {
      return;
    }
    List<AiBillingQuota> activeQuotas = repository.findByScope(scopeType, tenantId, true);
    if (activeQuotas.isEmpty()) {
      return;
    }
    Instant now = Instant.now();
    for (AiBillingQuota quota : activeQuotas) {
      if (!matchesTarget(quota, apiKeyId, modelDefinitionId)) {
        continue;
      }
      PeriodBounds bounds = periodBounds(quota.getPeriod(), now);
      boolean breached = isBreached(quota, bounds);
      if (!breached) {
        continue;
      }
      if (quota.getActionMode() == QuotaActionMode.BLOCK) {
        throw new AiGatewayAccessException(
            FailureType.RATE_LIMIT,
            "AI 预算配额已达上限（" + quota.getName() + "），调用已被阻断");
      }
      log.warn(
          "AI billing quota [{}] breached in WARN mode (scope={}, tenant={}, target={}:{})",
          quota.getName(),
          scopeType,
          tenantId,
          quota.getTargetType(),
          quota.getTargetRef());
    }
  }

  private boolean matchesTarget(
      final AiBillingQuota quota, final String apiKeyId, final String modelDefinitionId) {
    return switch (quota.getTargetType()) {
      case WORKSPACE -> modelDefinitionId == null; // Checked once during authenticate
      case API_KEY ->
          modelDefinitionId == null
              && apiKeyId != null
              && apiKeyId.equals(quota.getTargetRef());
      case MODEL ->
          modelDefinitionId != null
              && modelDefinitionId.equals(quota.getTargetRef());
    };
  }

  private boolean isBreached(final AiBillingQuota quota, final PeriodBounds bounds) {
    if (quota.getTokenLimit() != null) {
      long usedTokens =
          repository.sumTokens(
              quota.getScopeType(),
              quota.getTenantId(),
              quota.getTargetType(),
              quota.getTargetRef(),
              bounds.start(),
              bounds.end());
      if (usedTokens >= quota.getTokenLimit()) {
        return true;
      }
    }
    if (quota.getCostLimit() != null) {
      BigDecimal usedCost =
          repository.sumCost(
              quota.getScopeType(),
              quota.getTenantId(),
              quota.getTargetType(),
              quota.getTargetRef(),
              quota.getCurrency(),
              bounds.start(),
              bounds.end());
      if (usedCost.compareTo(quota.getCostLimit()) >= 0) {
        return true;
      }
    }
    return false;
  }

  private BillingQuotaView toView(final AiBillingQuota quota, final Instant now) {
    PeriodBounds bounds = periodBounds(quota.getPeriod(), now);
    long usedTokens =
        repository.sumTokens(
            quota.getScopeType(),
            quota.getTenantId(),
            quota.getTargetType(),
            quota.getTargetRef(),
            bounds.start(),
            bounds.end());
    BigDecimal usedCost =
        repository.sumCost(
            quota.getScopeType(),
            quota.getTenantId(),
            quota.getTargetType(),
            quota.getTargetRef(),
            quota.getCurrency(),
            bounds.start(),
            bounds.end());
    boolean tokenBreached =
        quota.getTokenLimit() != null && usedTokens >= quota.getTokenLimit();
    boolean costBreached =
        quota.getCostLimit() != null && usedCost.compareTo(quota.getCostLimit()) >= 0;
    return new BillingQuotaView(
        quota.getId(),
        quota.getName(),
        quota.getTargetType(),
        quota.getTargetRef(),
        quota.getPeriod(),
        quota.getTokenLimit(),
        quota.getCostLimit(),
        quota.getCurrency(),
        quota.getActionMode(),
        quota.isEnabled(),
        quota.getDescription(),
        usedTokens,
        usedCost,
        quota.isEnabled() && (tokenBreached || costBreached),
        bounds.start(),
        bounds.end(),
        quota.getUpdatedAt());
  }

  private record PeriodBounds(Instant start, Instant end) {}

  private static PeriodBounds periodBounds(final QuotaPeriod period, final Instant now) {
    ZonedDateTime utc = ZonedDateTime.ofInstant(now, ZoneOffset.UTC);
    if (period == QuotaPeriod.DAILY) {
      Instant start = utc.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant();
      return new PeriodBounds(start, utc.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
    }
    Instant start = utc.withDayOfMonth(1).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant();
    Instant end =
        utc.withDayOfMonth(1)
            .plusMonths(1)
            .toLocalDate()
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant();
    return new PeriodBounds(start, end);
  }

  private record ValidatedQuota(
      String name,
      QuotaTargetType targetType,
      String targetRef,
      QuotaPeriod period,
      Long tokenLimit,
      BigDecimal costLimit,
      String currency,
      QuotaActionMode actionMode,
      boolean enabled,
      String description) {}

  private static ValidatedQuota validate(final SaveBillingQuotaRequest req) {
    if (req == null) {
      throw new IllegalArgumentException("配额配置不能为空");
    }
    final String name = requireText(req.name(), "配额名称不能为空", 128);
    QuotaTargetType targetType =
        req.targetType() == null ? QuotaTargetType.WORKSPACE : req.targetType();
    String targetRef = normalizeOptional(req.targetRef(), 256);
    if (targetType == QuotaTargetType.WORKSPACE) {
      targetRef = null;
    } else if (targetRef == null) {
      throw new IllegalArgumentException("当配额目标为 API Key 或模型时，必须指定目标标识");
    }
    final QuotaPeriod period = req.period() == null ? QuotaPeriod.MONTHLY : req.period();
    if (req.tokenLimit() == null && req.costLimit() == null) {
      throw new IllegalArgumentException("Token 上限与费用上限至少填写一项");
    }
    if (req.tokenLimit() != null && req.tokenLimit() < 0L) {
      throw new IllegalArgumentException("Token 上限不能为负数");
    }
    if (req.costLimit() != null && req.costLimit().signum() < 0) {
      throw new IllegalArgumentException("费用上限不能为负数");
    }
    String currency =
        req.currency() == null || req.currency().isBlank()
            ? "USD"
            : req.currency().trim().toUpperCase(Locale.ROOT);
    if (!currency.matches("[A-Z]{3}")) {
      throw new IllegalArgumentException("币种必须是 3 位 ISO 字母代码（如 USD / CNY）");
    }
    QuotaActionMode actionMode =
        req.actionMode() == null ? QuotaActionMode.BLOCK : req.actionMode();
    boolean enabled = req.enabled() == null || req.enabled();
    String description = normalizeOptional(req.description(), 512);
    return new ValidatedQuota(
        name,
        targetType,
        targetRef,
        period,
        req.tokenLimit(),
        req.costLimit(),
        currency,
        actionMode,
        enabled,
        description);
  }

  private static String requireText(final String value, final String message, final int maxLen) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(message);
    }
    String trimmed = value.trim();
    if (trimmed.length() > maxLen) {
      throw new IllegalArgumentException(message + "（最长 " + maxLen + " 字符）");
    }
    return trimmed;
  }

  private static String normalizeOptional(final String value, final int maxLen) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
  }

  private static String currentActorId() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    return ctx == null ? null : ctx.getUserId();
  }
}
