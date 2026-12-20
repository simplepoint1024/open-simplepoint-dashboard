package org.simplepoint.plugin.infra.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEvaluationSummary;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertRuleView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.MetricSnapshotPoint;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.SaveAlertRuleRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Time-series infrastructure metric snapshots and threshold alert governance service operating in
 * {@code SYSTEM} workspace scope.
 */
public interface InfraObservabilityService {

  /**
   * Returns bounded time-series metric snapshots within the last {@code hours} window (clamped to
   * {@code 1..168} hours, maximum 500 chronological points).
   */
  List<MetricSnapshotPoint> history(int hours);

  /**
   * Captures a fresh real-time infrastructure metric snapshot outside database transactions,
   * persists it, evaluates all enabled alert rules, and dispatches outbound notifications.
   */
  AlertEvaluationSummary captureAndEvaluateNow();

  /** DB-bounded paginated query over active (non-deleted) alert rules. */
  Page<AlertRuleView> queryRules(Map<String, String> filters, Pageable pageable);

  /** Creates a new threshold alert rule. */
  AlertRuleView createRule(SaveAlertRuleRequest request);

  /** Updates an existing threshold alert rule by ID. */
  AlertRuleView updateRule(String id, SaveAlertRuleRequest request);

  /** Soft-deletes a threshold alert rule by ID. */
  void deleteRule(String id);

  /** DB-bounded paginated query over emitted alert events. */
  Page<AlertEventView> queryEvents(Map<String, String> filters, Pageable pageable);

  /** Marks an active alert event as acknowledged by the current SYSTEM operator. */
  AlertEventView acknowledgeEvent(String id, @Nullable String note);
}
