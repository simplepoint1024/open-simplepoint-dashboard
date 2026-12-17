package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.simplepoint.api.locale.LocalizedText;

/** Platform-standard cross-application analytics and executive cockpit contracts. */
public final class ApplicationAnalytics {
  public static final int MAX_WIDGETS = 24;
  public static final int MAX_DISPLAY_FIELDS = 10;
  public static final int MAX_ALERT_LIMIT = 20;
  public static final int MAX_BREAKDOWN_LIMIT = 30;
  public static final int MAX_TREND_LIMIT = 60;
  public static final int MAX_FILTER_DEPTH = 6;
  public static final int MAX_FILTER_NODES = 50;

  private ApplicationAnalytics() {}

  /** Supported analytics widget presentations. */
  public enum WidgetKind {
    KPI,
    BREAKDOWN,
    TREND,
    GAUGE,
    ALERT_LIST,
    SECTION
  }

  /** Supported chart / visual styles per widget kind. */
  public enum ChartType {
    NUMBER,
    SPARKLINE,
    PROGRESS,
    BAR,
    HORIZONTAL_BAR,
    PIE,
    DONUT,
    FUNNEL,
    RADAR,
    TREEMAP,
    LINE,
    AREA,
    GAUGE,
    RING
  }

  /** Time bucketing granularities for trend and sparkline aggregations. */
  public enum TimeGranularity {
    DAY,
    WEEK,
    MONTH,
    QUARTER,
    YEAR
  }

  /** Optional runtime quick date-range presets applied to temporal widgets. */
  public enum DateRangePreset {
    ALL,
    LAST_7_DAYS,
    LAST_30_DAYS,
    THIS_MONTH,
    THIS_QUARTER,
    THIS_YEAR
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

  /** Optional request body when evaluating a dashboard with quick runtime filters. */
  public record EvaluateDashboardRequest(
      @JsonInclude(JsonInclude.Include.NON_NULL) DateRangePreset dateRange) {
    /** Defaults absent dateRange to ALL. */
    public EvaluateDashboardRequest {
      dateRange = dateRange == null ? DateRangePreset.ALL : dateRange;
    }
  }

  /** One widget specification stored inside a tenant analytics dashboard. */
  public record WidgetSpec(
      String widgetId,
      String title,
      WidgetKind kind,
      @JsonInclude(JsonInclude.Include.NON_NULL) String applicationId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String pageId,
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
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer span,
      @JsonInclude(JsonInclude.Include.NON_NULL) ChartType chartType,
      @JsonInclude(JsonInclude.Include.NON_NULL) String timeFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) TimeGranularity timeGranularity,
      @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal targetValue,
      @JsonInclude(JsonInclude.Include.NON_NULL) String subtitle) {

    /** Legacy 16-argument constructor preserving source compatibility for existing callers. */
    public WidgetSpec(
        String widgetId,
        String title,
        WidgetKind kind,
        String applicationId,
        String pageId,
        Aggregation aggregation,
        String metricFieldId,
        String groupByFieldId,
        List<String> displayFieldIds,
        ApplicationFormRecordFilter filter,
        String sortFieldId,
        ApplicationFormRecordSort.Direction sortDirection,
        Integer limit,
        String unit,
        Tone tone,
        Integer span) {
      this(
          widgetId,
          title,
          kind,
          applicationId,
          pageId,
          aggregation,
          metricFieldId,
          groupByFieldId,
          displayFieldIds,
          filter,
          sortFieldId,
          sortDirection,
          limit,
          unit,
          tone,
          span,
          null,
          null,
          null,
          null,
          null);
    }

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
      applicationId = normalize(applicationId);
      pageId = normalize(pageId);
      subtitle = normalize(subtitle);
      if (subtitle != null && subtitle.codePointCount(0, subtitle.length()) > 240) {
        throw new IllegalArgumentException("Widget subtitle must be at most 240 characters");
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
      timeFieldId = normalize(timeFieldId);
      unit = normalize(unit);
      if (unit != null && unit.codePointCount(0, unit.length()) > 24) {
        throw new IllegalArgumentException("Unit must be at most 24 characters");
      }
      tone = tone == null ? Tone.DEFAULT : tone;
      int defaultSpan =
          switch (kind) {
            case KPI, GAUGE -> 6;
            case BREAKDOWN, TREND -> 12;
            case ALERT_LIST, SECTION -> 24;
          };
      span = span == null ? defaultSpan : span;
      if (span < 4 || span > 24) {
        throw new IllegalArgumentException("Widget span must be between 4 and 24");
      }
      if (targetValue != null && targetValue.signum() <= 0) {
        throw new IllegalArgumentException("targetValue must be greater than zero");
      }
      if (filter != null) {
        validateFilterBounds(filter, 1, new int[] {0});
      }

      if (kind == WidgetKind.SECTION) {
        applicationId = null;
        pageId = null;
        metricFieldId = null;
        groupByFieldId = null;
        displayFieldIds = List.of();
        filter = null;
        sortFieldId = null;
        timeFieldId = null;
        timeGranularity = null;
        targetValue = null;
        chartType = null;
        limit = null;
      } else {
        boolean pluginSource = applicationId != null && applicationId.startsWith("plugin:");
        int maxAppLen = pluginSource ? 96 : 36;
        int maxPageLen = pluginSource ? 64 : 36;
        if (applicationId == null || applicationId.length() > maxAppLen) {
          throw new IllegalArgumentException("applicationId is required");
        }
        if (pageId == null || pageId.length() > maxPageLen) {
          throw new IllegalArgumentException("pageId is required");
        }
        chartType = resolveAndValidateChartType(kind, chartType);
        if (kind == WidgetKind.KPI
            || kind == WidgetKind.BREAKDOWN
            || kind == WidgetKind.TREND
            || kind == WidgetKind.GAUGE) {
          if (aggregation != Aggregation.COUNT && metricFieldId == null) {
            throw new IllegalArgumentException(
                "metricFieldId is required for " + aggregation + " aggregation");
          }
        }
        if (kind == WidgetKind.BREAKDOWN && groupByFieldId == null) {
          throw new IllegalArgumentException("groupByFieldId is required for BREAKDOWN widget");
        }
        if (kind == WidgetKind.TREND) {
          if (timeFieldId == null) {
            throw new IllegalArgumentException("timeFieldId is required for TREND widget");
          }
          timeGranularity = timeGranularity == null ? TimeGranularity.MONTH : timeGranularity;
        } else if (kind == WidgetKind.KPI && chartType == ChartType.SPARKLINE) {
          if (timeFieldId == null) {
            throw new IllegalArgumentException(
                "timeFieldId is required for KPI SPARKLINE widget");
          }
          timeGranularity = timeGranularity == null ? TimeGranularity.DAY : timeGranularity;
        }
        if (kind == WidgetKind.GAUGE && targetValue == null) {
          throw new IllegalArgumentException("targetValue is required for GAUGE widget");
        }
        int maxLimit =
            switch (kind) {
              case ALERT_LIST -> MAX_ALERT_LIMIT;
              case BREAKDOWN -> MAX_BREAKDOWN_LIMIT;
              case TREND, KPI, GAUGE -> MAX_TREND_LIMIT;
              case SECTION -> 1;
            };
        int defaultLimit = kind == WidgetKind.ALERT_LIST ? 10 : 12;
        limit = limit == null ? defaultLimit : limit;
        if (limit < 1 || limit > maxLimit) {
          throw new IllegalArgumentException("Widget limit must be between 1 and " + maxLimit);
        }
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

  /** Lifecycle status of an analytics dashboard managed resource. */
  public enum DashboardStatus {
    DRAFT,
    PUBLISHED,
    ARCHIVED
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
      Instant updatedAt,
      DashboardStatus status,
      @JsonInclude(JsonInclude.Include.NON_NULL) String resourceId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String resourceCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String managedKey,
      long lifecycleGeneration,
      @JsonInclude(JsonInclude.Include.NON_NULL) String navDirectoryId) {
    /** Backward-compatible 9-argument constructor for existing callers and tests. */
    public DashboardView(
        String id,
        String code,
        String name,
        String description,
        int sortOrder,
        DashboardDefinition definition,
        long version,
        Instant createdAt,
        Instant updatedAt) {
      this(
          id,
          code,
          name,
          description,
          sortOrder,
          definition,
          version,
          createdAt,
          updatedAt,
          DashboardStatus.PUBLISHED,
          null,
          null,
          null,
          0L,
          null);
    }
  }

  /** Fine-grained server-derived capabilities for the analytics cockpit console. */
  public record AnalyticsCapabilitiesView(
      boolean canView,
      boolean canManage,
      boolean canCreate,
      boolean canEdit,
      boolean canDelete,
      boolean canPublish,
      boolean canNavigate) {}

  /** Custom directory entry for analytics navigation sync. */
  public record AnalyticsNavDirectoryCommand(
      @JsonInclude(JsonInclude.Include.NON_NULL) String id,
      @JsonInclude(JsonInclude.Include.NON_NULL) String parentId,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText nameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String icon,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sortOrder) {}

  /** Placement of one published dashboard inside a custom directory (null = root). */
  public record AnalyticsNavPlacementCommand(
      String dashboardId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String directoryId,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sortOrder) {}

  /** Command to update root presentation, custom directories, and dashboard placements. */
  public record SaveAnalyticsNavigationCommand(
      String rootName,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText rootNameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String rootIcon,
      @JsonInclude(JsonInclude.Include.NON_NULL) String tenantParentCode,
      List<AnalyticsNavDirectoryCommand> directories,
      List<AnalyticsNavPlacementCommand> placements) {
    /** Copies directory and placement lists defensively. */
    public SaveAnalyticsNavigationCommand {
      directories = directories == null ? List.of() : List.copyOf(directories);
      placements = placements == null ? List.of() : List.copyOf(placements);
    }
  }

  /** Persisted analytics custom navigation directory view. */
  public record AnalyticsNavDirectoryView(
      String id,
      @JsonInclude(JsonInclude.Include.NON_NULL) String parentId,
      String code,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText nameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String icon,
      int sortOrder) {}

  /** Placement summary for one published dashboard. */
  public record AnalyticsNavPlacementView(
      String dashboardId,
      String code,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) String resourceCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String directoryId,
      int sortOrder) {}

  /** Complete custom navigation tree configuration for analytics dashboards. */
  public record AnalyticsNavigationView(
      String rootName,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText rootNameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String rootIcon,
      @JsonInclude(JsonInclude.Include.NON_NULL) String tenantParentCode,
      long navigationRevision,
      List<AnalyticsNavDirectoryView> directories,
      List<AnalyticsNavPlacementView> placements) {
    /** Copies directory and placement lists defensively. */
    public AnalyticsNavigationView {
      directories = directories == null ? List.of() : List.copyOf(directories);
      placements = placements == null ? List.of() : List.copyOf(placements);
    }
  }

  /** Candidate parent directory in tenant navigation where analytics root can be mounted. */
  public record AnalyticsParentDirectoryOptionView(
      String id,
      String code,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText nameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String icon) {}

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
      @JsonInclude(JsonInclude.Include.NON_NULL) String applicationId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String pageId,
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
      List<Map<String, Object>> rows,
      @JsonInclude(JsonInclude.Include.NON_NULL) ChartType chartType,
      @JsonInclude(JsonInclude.Include.NON_NULL) TimeGranularity timeGranularity,
      @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal targetValue,
      @JsonInclude(JsonInclude.Include.NON_NULL) String subtitle) {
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
          List.of(),
          spec.chartType(),
          spec.timeGranularity(),
          spec.targetValue(),
          spec.subtitle());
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
      boolean temporal,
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

  private static ChartType resolveAndValidateChartType(WidgetKind kind, ChartType chartType) {
    return switch (kind) {
      case KPI -> {
        ChartType resolved = chartType == null ? ChartType.NUMBER : chartType;
        if (resolved != ChartType.NUMBER && resolved != ChartType.SPARKLINE) {
          throw new IllegalArgumentException("Unsupported chartType for KPI: " + resolved);
        }
        yield resolved;
      }
      case BREAKDOWN -> {
        ChartType resolved = chartType == null ? ChartType.PROGRESS : chartType;
        if (resolved != ChartType.PROGRESS
            && resolved != ChartType.BAR
            && resolved != ChartType.HORIZONTAL_BAR
            && resolved != ChartType.PIE
            && resolved != ChartType.DONUT
            && resolved != ChartType.FUNNEL
            && resolved != ChartType.RADAR
            && resolved != ChartType.TREEMAP) {
          throw new IllegalArgumentException("Unsupported chartType for BREAKDOWN: " + resolved);
        }
        yield resolved;
      }
      case TREND -> {
        ChartType resolved = chartType == null ? ChartType.LINE : chartType;
        if (resolved != ChartType.LINE && resolved != ChartType.AREA && resolved != ChartType.BAR) {
          throw new IllegalArgumentException("Unsupported chartType for TREND: " + resolved);
        }
        yield resolved;
      }
      case GAUGE -> {
        ChartType resolved = chartType == null ? ChartType.GAUGE : chartType;
        if (resolved != ChartType.GAUGE && resolved != ChartType.RING) {
          throw new IllegalArgumentException("Unsupported chartType for GAUGE: " + resolved);
        }
        yield resolved;
      }
      case ALERT_LIST, SECTION -> null;
    };
  }

  private static void validateFilterBounds(
      ApplicationFormRecordFilter filter, int depth, int[] count) {
    if (depth > MAX_FILTER_DEPTH) {
      throw new IllegalArgumentException(
          "Filter nesting depth cannot exceed " + MAX_FILTER_DEPTH);
    }
    count[0]++;
    if (count[0] > MAX_FILTER_NODES) {
      throw new IllegalArgumentException(
          "Filter node count cannot exceed " + MAX_FILTER_NODES);
    }
    for (ApplicationFormRecordFilter child : filter.children()) {
      validateFilterBounds(child, depth + 1, count);
    }
  }

  private static String normalize(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
