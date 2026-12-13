package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Platform-standard cross-application analytics and executive cockpit contracts. */
public final class ApplicationAnalytics {
  public static final int MAX_WIDGETS = 24;
  public static final int MAX_DISPLAY_FIELDS = 10;
  public static final int MAX_ALERT_LIMIT = 20;
  public static final int MAX_BREAKDOWN_LIMIT = 30;

  private ApplicationAnalytics() {}

  /** Supported analytics widget presentations. */
  public enum WidgetKind {
    KPI,
    BREAKDOWN,
    ALERT_LIST
  }

  /** Supported numeric/record aggregations. */
  public enum Aggregation {
    COUNT,
    SUM,
    AVG,
    MIN,
    MAX
  }

  /** Platform semantic tone for KPI and alert presentation. */
  public enum Tone {
    DEFAULT,
    PRIMARY,
    SUCCESS,
    WARNING,
    DANGER
  }

  /** One widget specification stored inside a tenant analytics dashboard. */
  public record WidgetSpec(
      String widgetId,
      String title,
      WidgetKind kind,
      String applicationId,
      String pageId,
      @JsonInclude(JsonInclude.Include.NON_NULL) Aggregation aggregation,
      @JsonInclude(JsonInclude.Include.NON_NULL) String metricFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String groupByFieldId,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> displayFieldIds,
      @JsonInclude(JsonInclude.Include.NON_NULL) ApplicationFormRecordFilter filter,
      @JsonInclude(JsonInclude.Include.NON_NULL) String sortFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) ApplicationFormRecordSort.Direction sortDirection,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer limit,
      @JsonInclude(JsonInclude.Include.NON_NULL) String unit,
      @JsonInclude(JsonInclude.Include.NON_NULL) Tone tone,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer span) {
    /** Validates and normalizes widget metadata. */
    public WidgetSpec {
      if (widgetId == null || !widgetId.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
        throw new IllegalArgumentException("Invalid widgetId");
      }
      if (title == null || title.isBlank() || title.codePointCount(0, title.length()) > 120) {
        throw new IllegalArgumentException("Widget title must be 1..120 characters");
      }
      title = title.trim();
      Objects.requireNonNull(kind, "kind");
      if (applicationId == null || applicationId.isBlank() || applicationId.length() > 36) {
        throw new IllegalArgumentException("applicationId is required");
      }
      if (pageId == null || pageId.isBlank() || pageId.length() > 36) {
        throw new IllegalArgumentException("pageId is required");
      }
      displayFieldIds = displayFieldIds == null ? List.of() : List.copyOf(displayFieldIds);
      if (displayFieldIds.size() > MAX_DISPLAY_FIELDS) {
        throw new IllegalArgumentException("At most " + MAX_DISPLAY_FIELDS + " display fields");
      }
      aggregation = aggregation == null ? Aggregation.COUNT : aggregation;
      metricFieldId = normalize(metricFieldId);
      groupByFieldId = normalize(groupByFieldId);
      sortFieldId = normalize(sortFieldId);
      sortDirection = sortDirection == null ? ApplicationFormRecordSort.Direction.DESC : sortDirection;
      unit = normalize(unit);
      if (unit != null && unit.codePointCount(0, unit.length()) > 24) {
        throw new IllegalArgumentException("Unit must be at most 24 characters");
      }
      tone = tone == null ? Tone.DEFAULT : tone;
      int defaultSpan =
          switch (kind) {
            case KPI -> 6;
            case BREAKDOWN -> 12;
            case ALERT_LIST -> 24;
          };
      span = span == null ? defaultSpan : span;
      if (span < 4 || span > 24) {
        throw new IllegalArgumentException("Widget span must be between 4 and 24");
      }
      if (kind == WidgetKind.KPI || kind == WidgetKind.BREAKDOWN) {
        if (aggregation != Aggregation.COUNT && metricFieldId == null) {
          throw new IllegalArgumentException(
              "metricFieldId is required for " + aggregation + " aggregation");
        }
      }
      if (kind == WidgetKind.BREAKDOWN && groupByFieldId == null) {
        throw new IllegalArgumentException("groupByFieldId is required for BREAKDOWN widget");
      }
      int maxLimit = kind == WidgetKind.ALERT_LIST ? MAX_ALERT_LIMIT : MAX_BREAKDOWN_LIMIT;
      int defaultLimit = kind == WidgetKind.ALERT_LIST ? 10 : 12;
      limit = limit == null ? defaultLimit : limit;
      if (limit < 1 || limit > maxLimit) {
        throw new IllegalArgumentException("Widget limit must be between 1 and " + maxLimit);
      }
    }
  }

  /** Ordered widget collection stored inside a dashboard definition JSON document. */
  public record DashboardDefinition(List<WidgetSpec> widgets) {
    /** Enforces unique widget IDs and bounded widget counts. */
    public DashboardDefinition {
      widgets = widgets == null ? List.of() : List.copyOf(widgets);
      if (widgets.isEmpty() || widgets.size() > MAX_WIDGETS) {
        throw new IllegalArgumentException(
            "Dashboard must declare between 1 and " + MAX_WIDGETS + " widgets");
      }
      long unique = widgets.stream().map(WidgetSpec::widgetId).distinct().count();
      if (unique != widgets.size()) {
        throw new IllegalArgumentException("Widget IDs inside a dashboard must be unique");
      }
    }
  }

  /** Create/update dashboard command. */
  public record SaveDashboardCommand(
      String code,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) String description,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sortOrder,
      DashboardDefinition definition) {
    /** Validates dashboard metadata before persistence. */
    public SaveDashboardCommand {
      if (code == null || !code.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
        throw new IllegalArgumentException("Invalid dashboard code");
      }
      if (name == null || name.isBlank() || name.codePointCount(0, name.length()) > 120) {
        throw new IllegalArgumentException("Dashboard name must be 1..120 characters");
      }
      name = name.trim();
      description = normalize(description);
      if (description != null && description.codePointCount(0, description.length()) > 500) {
        throw new IllegalArgumentException("Description must be at most 500 characters");
      }
      sortOrder = sortOrder == null ? 0 : sortOrder;
      Objects.requireNonNull(definition, "definition");
    }
  }

  /** Persisted tenant dashboard metadata and definition. */
  public record DashboardView(
      String id,
      String code,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) String description,
      int sortOrder,
      DashboardDefinition definition,
      long version,
      Instant createdAt,
      Instant updatedAt) {}

  /** One aggregated breakdown group bucket. */
  public record BreakdownBucket(
      String key,
      String label,
      long count,
      @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal value,
      @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal share) {}

  /** Column descriptor for an alert-list table widget. */
  public record ColumnMeta(String fieldId, String label, FormFieldType type) {}

  /** Evaluated runtime result of one widget under the caller's live permissions. */
  public record WidgetResult(
      String widgetId,
      String title,
      WidgetKind kind,
      String applicationId,
      String pageId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String applicationName,
      @JsonInclude(JsonInclude.Include.NON_NULL) String pageName,
      @JsonInclude(JsonInclude.Include.NON_NULL) Aggregation aggregation,
      @JsonInclude(JsonInclude.Include.NON_NULL) String unit,
      Tone tone,
      int span,
      boolean accessible,
      @JsonInclude(JsonInclude.Include.NON_NULL) String errorReason,
      long recordCount,
      boolean truncated,
      @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal value,
      List<BreakdownBucket> buckets,
      List<ColumnMeta> columns,
      List<Map<String, Object>> rows) {
    /** Keeps result collections immutable. */
    public WidgetResult {
      buckets = buckets == null ? List.of() : List.copyOf(buckets);
      columns = columns == null ? List.of() : List.copyOf(columns);
      rows = rows == null ? List.of() : List.copyOf(rows);
    }

    /** Builds a fail-closed inaccessible widget result without leaking target data. */
    public static WidgetResult inaccessible(WidgetSpec spec, String reason) {
      return new WidgetResult(
          spec.widgetId(),
          spec.title(),
          spec.kind(),
          spec.applicationId(),
          spec.pageId(),
          null,
          null,
          spec.aggregation(),
          spec.unit(),
          spec.tone(),
          spec.span(),
          false,
          reason,
          0L,
          false,
          null,
          List.of(),
          List.of(),
          List.of());
    }
  }

  /** Complete real-time evaluation output for one dashboard. */
  public record DashboardEvaluationView(
      String dashboardId,
      String code,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) String description,
      Instant evaluatedAt,
      List<WidgetResult> widgets) {
    /** Keeps evaluated widget results immutable. */
    public DashboardEvaluationView {
      widgets = widgets == null ? List.of() : List.copyOf(widgets);
    }
  }

  /** Authorized readable field descriptor exposed to the dashboard designer. */
  public record AnalyticsFieldOption(
      String fieldId,
      String label,
      FormFieldType type,
      boolean numeric,
      boolean groupable,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<FormChoiceOption> choices) {
    /** Keeps choice options immutable. */
    public AnalyticsFieldOption {
      choices = choices == null ? List.of() : List.copyOf(choices);
    }
  }

  /** Authorized published page available as an analytics data source. */
  public record AnalyticsTargetPage(
      String applicationId,
      String applicationName,
      String pageId,
      String pageName,
      String formId,
      String formName,
      List<AnalyticsFieldOption> fields) {
    /** Keeps field metadata immutable. */
    public AnalyticsTargetPage {
      fields = fields == null ? List.of() : List.copyOf(fields);
    }
  }

  private static String normalize(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
