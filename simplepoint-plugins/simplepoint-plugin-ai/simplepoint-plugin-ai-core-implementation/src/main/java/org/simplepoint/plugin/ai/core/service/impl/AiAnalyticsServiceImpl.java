package org.simplepoint.plugin.ai.core.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.entity.AiProviderDefinition;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.repository.AiAnalyticsAggregationRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiAnalyticsAggregationRepository.GroupedMetricsRow;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiProviderDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.service.AiAnalyticsService;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.AiAnalyticsCapabilitiesView;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionGroupBy;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionReport;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionRow;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelCircuitHealthView;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelResilienceUpdateRequest;
import org.simplepoint.plugin.ai.core.service.support.AiModelCircuitBreaker;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy.ScopeAssignment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Scope-isolated AI cost attribution analytics and circuit-breaker governance implementation. */
@Service
public class AiAnalyticsServiceImpl implements AiAnalyticsService {

  private static final int MIN_DAYS = 1;
  private static final int MAX_DAYS = 366;
  private static final int DEFAULT_DAYS = 30;
  private static final String UTF8_BOM = "\uFEFF";

  private final AiAnalyticsAggregationRepository aggregationRepository;
  private final AiModelDefinitionRepository modelRepository;
  private final AiProviderDefinitionRepository providerRepository;
  private final AiScopeAccessPolicy scopeAccessPolicy;
  private final AiModelCircuitBreaker circuitBreaker;
  private final Clock clock;

  /** Creates the analytics service backed by the system UTC clock. */
  @Autowired
  public AiAnalyticsServiceImpl(
      final AiAnalyticsAggregationRepository aggregationRepository,
      final AiModelDefinitionRepository modelRepository,
      final AiProviderDefinitionRepository providerRepository,
      final AiScopeAccessPolicy scopeAccessPolicy,
      final AiModelCircuitBreaker circuitBreaker) {
    this(
        aggregationRepository,
        modelRepository,
        providerRepository,
        scopeAccessPolicy,
        circuitBreaker,
        Clock.systemUTC());
  }

  /** Creates the analytics service with an explicit clock for deterministic testing. */
  public AiAnalyticsServiceImpl(
      final AiAnalyticsAggregationRepository aggregationRepository,
      final AiModelDefinitionRepository modelRepository,
      final AiProviderDefinitionRepository providerRepository,
      final AiScopeAccessPolicy scopeAccessPolicy,
      final AiModelCircuitBreaker circuitBreaker,
      final Clock clock) {
    this.aggregationRepository = aggregationRepository;
    this.modelRepository = modelRepository;
    this.providerRepository = providerRepository;
    this.scopeAccessPolicy = scopeAccessPolicy;
    this.circuitBreaker = circuitBreaker;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public AiAnalyticsCapabilitiesView capabilities() {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    boolean canView =
        AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "ai.workbench.analytics")
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "ai.workbench.analytics.view")
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "ai.workbench.billing.view");
    boolean canManageResilience =
        scopeAccessPolicy.canConfigureCurrentScope()
            && AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "ai.workbench.models.edit");
    return new AiAnalyticsCapabilitiesView(
        scope.scopeType().name(), scope.tenantId(), canView, canView, canManageResilience);
  }

  @Override
  @Transactional(readOnly = true)
  public CostAttributionReport costAttribution(
      final int days, final @Nullable CostAttributionGroupBy groupBy) {
    int effectiveDays = normalizeDays(days);
    CostAttributionGroupBy effectiveGroupBy =
        groupBy == null ? CostAttributionGroupBy.MODEL : groupBy;
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    Instant to = clock.instant();
    Instant from = to.minus(Duration.ofDays(effectiveDays));

    List<GroupedMetricsRow> rawRows =
        aggregationRepository.aggregate(
            scope.scopeType(), scope.tenantId(), from, to, effectiveGroupBy);

    Map<String, String> providerNames = new HashMap<>();
    long totalCalls = 0;
    long totalSucceeded = 0;
    long totalFailed = 0;
    long totalFallback = 0;
    double weightedLatencySum = 0.0D;
    long totalInput = 0;
    long totalOutput = 0;
    BigDecimal totalCost = BigDecimal.ZERO;
    String primaryCurrency = null;

    List<CostAttributionRow> rows = new ArrayList<>(rawRows.size());
    for (GroupedMetricsRow raw : rawRows) {
      final String label = resolveLabel(effectiveGroupBy, raw, providerNames);
      final long calls = Math.max(0L, raw.calls());
      final long succeeded = Math.max(0L, raw.succeededCalls());
      final long failed = Math.max(0L, raw.failedCalls());
      final long fallbacks = Math.max(0L, raw.fallbackCalls());
      final double successRate = calls == 0 ? 0.0D : round((double) succeeded * 100.0D / calls, 2);
      final double avgLatency = round(Math.max(0.0D, raw.avgLatencyMs()), 2);
      final long input = Math.max(0L, raw.inputTokens());
      final long output = Math.max(0L, raw.outputTokens());
      final BigDecimal cost = raw.estimatedCost() == null ? BigDecimal.ZERO : raw.estimatedCost();
      final String currency =
          raw.currency() != null && !raw.currency().isBlank() ? raw.currency() : "USD";

      if (primaryCurrency == null && raw.currency() != null && !raw.currency().isBlank()) {
        primaryCurrency = raw.currency();
      }
      totalCalls += calls;
      totalSucceeded += succeeded;
      totalFailed += failed;
      totalFallback += fallbacks;
      weightedLatencySum += avgLatency * calls;
      totalInput += input;
      totalOutput += output;
      totalCost = totalCost.add(cost);

      rows.add(
          new CostAttributionRow(
              raw.groupKey(),
              label,
              calls,
              succeeded,
              failed,
              fallbacks,
              successRate,
              avgLatency,
              input,
              output,
              input + output,
              cost.setScale(6, RoundingMode.HALF_UP),
              currency));
    }

    double overallSuccessRate =
        totalCalls == 0 ? 0.0D : round((double) totalSucceeded * 100.0D / totalCalls, 2);
    double overallAvgLatency = totalCalls == 0 ? 0.0D : round(weightedLatencySum / totalCalls, 2);

    return new CostAttributionReport(
        scope.scopeType().name(),
        scope.tenantId(),
        effectiveDays,
        effectiveGroupBy,
        from,
        to,
        totalCalls,
        totalSucceeded,
        totalFailed,
        totalFallback,
        overallSuccessRate,
        overallAvgLatency,
        totalInput,
        totalOutput,
        totalInput + totalOutput,
        totalCost.setScale(6, RoundingMode.HALF_UP),
        primaryCurrency == null ? "USD" : primaryCurrency,
        List.copyOf(rows));
  }

  @Override
  @Transactional(readOnly = true)
  public String exportCostAttributionCsv(
      final int days, final @Nullable CostAttributionGroupBy groupBy) {
    CostAttributionReport report = costAttribution(days, groupBy);
    StringBuilder csv = new StringBuilder(UTF8_BOM);
    csv.append(
        "GroupKey,GroupLabel,Calls,SucceededCalls,FailedCalls,FallbackCalls,SuccessRate(%),"
            + "AvgLatencyMs,InputTokens,OutputTokens,TotalTokens,EstimatedCost,Currency\n");
    for (CostAttributionRow row : report.groups()) {
      csv.append(csvCell(row.groupKey()))
          .append(',')
          .append(csvCell(row.groupLabel()))
          .append(',')
          .append(row.calls())
          .append(',')
          .append(row.succeededCalls())
          .append(',')
          .append(row.failedCalls())
          .append(',')
          .append(row.fallbackCalls())
          .append(',')
          .append(row.successRate())
          .append(',')
          .append(row.avgLatencyMs())
          .append(',')
          .append(row.inputTokens())
          .append(',')
          .append(row.outputTokens())
          .append(',')
          .append(row.totalTokens())
          .append(',')
          .append(row.estimatedCost().toPlainString())
          .append(',')
          .append(csvCell(row.currency()))
          .append('\n');
    }
    return csv.toString();
  }

  @Override
  @Transactional(readOnly = true)
  public List<ModelCircuitHealthView> listCircuitHealth() {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    List<AiModelDefinition> models =
        scope.scopeType() == AiResourceScope.SYSTEM
            ? modelRepository.findAllAvailableSystemModels()
            : modelRepository.findAllAvailableForTenant(scope.tenantId());
    Map<String, String> providerNames = new HashMap<>();
    List<ModelCircuitHealthView> views = new ArrayList<>(models.size());
    for (AiModelDefinition model : models) {
      String providerName = resolveProviderName(model.getProviderId(), providerNames);
      views.add(circuitBreaker.snapshot(model, providerName));
    }
    return List.copyOf(views);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public ModelCircuitHealthView updateModelResilience(
      final String modelDefinitionId, final ModelResilienceUpdateRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("模型容灾配置不能为空");
    }
    AiModelDefinition model =
        modelRepository
            .findActiveById(requireId(modelDefinitionId))
            .orElseThrow(() -> new IllegalArgumentException("AI 模型不存在"));
    scopeAccessPolicy.assertCanWriteResource(model.getScopeType(), model.getTenantId());
    AiModelCircuitBreaker.validateThresholds(
        request.circuitErrorThreshold(),
        request.circuitOpenSeconds(),
        request.latencyThresholdMs());
    String serializedFallbacks =
        AiModelCircuitBreaker.serializeFallbackModelIds(
            request.fallbackModelIds(), model.getId());
    if (serializedFallbacks != null) {
      for (String fallbackId : AiModelCircuitBreaker.parseFallbackModelIds(serializedFallbacks)) {
        AiModelDefinition fallbackModel =
            modelRepository
                .findActiveById(fallbackId)
                .orElseThrow(() -> new IllegalArgumentException("降级模型不存在: " + fallbackId));
        if (!scopeAccessPolicy.canUseResource(
            fallbackModel.getScopeType(), fallbackModel.getTenantId())) {
          throw new IllegalArgumentException("当前作用域无权引用降级模型: " + fallbackId);
        }
      }
    }
    model.setFallbackModelIdsJson(serializedFallbacks);
    model.setCircuitErrorThreshold(request.circuitErrorThreshold());
    model.setCircuitOpenSeconds(request.circuitOpenSeconds());
    model.setLatencyThresholdMs(request.latencyThresholdMs());
    AiModelDefinition saved = modelRepository.save(model);
    String providerName = resolveProviderName(saved.getProviderId(), new HashMap<>());
    return circuitBreaker.snapshot(saved, providerName);
  }

  @Override
  @Transactional(readOnly = true)
  public ModelCircuitHealthView resetCircuit(final String modelDefinitionId) {
    AiModelDefinition model =
        modelRepository
            .findActiveById(requireId(modelDefinitionId))
            .orElseThrow(() -> new IllegalArgumentException("AI 模型不存在"));
    scopeAccessPolicy.assertCanWriteResource(model.getScopeType(), model.getTenantId());
    circuitBreaker.reset(model.getId());
    String providerName = resolveProviderName(model.getProviderId(), new HashMap<>());
    return circuitBreaker.snapshot(model, providerName);
  }

  private String resolveLabel(
      final CostAttributionGroupBy groupBy,
      final GroupedMetricsRow raw,
      final Map<String, String> providerNames) {
    if (groupBy == CostAttributionGroupBy.PROVIDER) {
      return resolveProviderName(raw.groupKey(), providerNames);
    }
    return raw.groupLabel() == null || raw.groupLabel().isBlank()
        ? raw.groupKey()
        : raw.groupLabel();
  }

  private String resolveProviderName(
      final @Nullable String providerId, final Map<String, String> cache) {
    if (providerId == null || providerId.isBlank()) {
      return "UNKNOWN";
    }
    return cache.computeIfAbsent(
        providerId,
        id ->
            providerRepository
                .findActiveById(id)
                .map(AiProviderDefinition::getName)
                .filter(name -> name != null && !name.isBlank())
                .orElse(id));
  }

  private static int normalizeDays(final int days) {
    if (days <= 0) {
      return DEFAULT_DAYS;
    }
    if (days < MIN_DAYS || days > MAX_DAYS) {
      throw new IllegalArgumentException("统计天数必须在 " + MIN_DAYS + " 到 " + MAX_DAYS + " 天之间");
    }
    return days;
  }

  private static String requireId(final @Nullable String id) {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("模型 ID 不能为空");
    }
    return id.trim();
  }

  private static double round(final double value, final int scale) {
    if (!Double.isFinite(value)) {
      return 0.0D;
    }
    return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
  }

  /** Escapes CSV cell content and neutralizes spreadsheet formula injection prefixes. */
  static String csvCell(final @Nullable String raw) {
    if (raw == null) {
      return "\"\"";
    }
    String value = raw;
    if (!value.isEmpty()) {
      char first = value.charAt(0);
      if (first == '=' || first == '+' || first == '-' || first == '@'
          || first == '\t' || first == '\r') {
        value = "'" + value;
      }
    }
    String escaped = value.replace("\"", "\"\"");
    return "\"" + escaped + "\"";
  }
}
