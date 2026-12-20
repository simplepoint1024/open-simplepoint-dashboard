package org.simplepoint.plugin.app.form.api.spi;

import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsTargetPage;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DateRangePreset;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;

/**
 * Extension SPI allowing built-in platform modules or native/remote plugins to contribute
 * standardized cockpit analytics data sources ({@code plugin:<pluginId>}) without coupling the
 * analytics engine to any specific business domain.
 */
public interface AnalyticsDataSourceContributor {

  /** Logical plugin or module identifier (e.g. {@code com.simplepoint.invoice}). */
  String pluginId();

  /** Fallback human-readable display name when registry metadata is unavailable. */
  String displayName();

  /** Authorization scopes where this data source may be listed or evaluated. */
  default Set<String> supportedScopes() {
    return Set.of("TENANT");
  }

  /**
   * Whether this data source requires active tenant-level installation in
   * {@code PluginRegistryPort}. Built-in SYSTEM/PLATFORM infrastructure contributors return
   * {@code false}.
   */
  default boolean requiresTenantPluginActivation() {
    return true;
  }

  /**
   * Lists analytics targets currently authorized for the active authenticated caller.
   *
   * @param tenantId active workspace tenant identifier (or scope sentinel)
   * @param resolvedDisplayName resolved human-readable source display name
   * @return immutable list of authorized analytics target pages
   */
  List<AnalyticsTargetPage> listTargets(String tenantId, String resolvedDisplayName);

  /**
   * Evaluates one cockpit widget bound to this contributor's data source.
   *
   * @param tenantId active workspace tenant identifier (or scope sentinel)
   * @param resolvedDisplayName resolved human-readable source display name
   * @param spec widget specification to evaluate
   * @param dateRange optional date range preset
   * @return evaluated widget result (or Fail-Closed inaccessible result)
   */
  WidgetResult evaluate(
      String tenantId,
      String resolvedDisplayName,
      WidgetSpec spec,
      @Nullable DateRangePreset dateRange);
}
