package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsTargetPage;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DateRangePreset;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.app.form.api.spi.AnalyticsDataSourceContributor;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Evaluates plugin- and module-contributed cockpit analytics data sources ({@code
 * plugin:<pluginId>}) dynamically through registered {@link AnalyticsDataSourceContributor} SPI
 * beans with graceful {@code PLUGIN_UNINSTALLED} degradation and Fail-Closed scope checks.
 */
@Service
public class PluginAnalyticsSourceEvaluator {

  /** Application ID prefix identifying plugin-contributed cockpit data sources. */
  public static final String PLUGIN_APP_PREFIX = "plugin:";

  /** Logical plugin ID for the flagship Invoice Management plugin. */
  public static final String INVOICE_PLUGIN_ID = "com.simplepoint.invoice";

  /** Synthetic applicationId for Invoice Management plugin analytics data sources. */
  public static final String INVOICE_APP_ID = PLUGIN_APP_PREFIX + INVOICE_PLUGIN_ID;

  /** Page/data-source ID for invoice tax and amount summary analytics. */
  public static final String INVOICE_TAX_SUMMARY_SOURCE = "invoice.tax_summary";

  /** Page/data-source ID for invoice compliance, verification, and risk analytics. */
  public static final String INVOICE_COMPLIANCE_SOURCE = "invoice.compliance_metrics";

  /** Required authority for viewing invoice tax summary analytics. */
  public static final String INVOICE_POOL_VIEW_AUTHORITY = "invoice.pool.view";

  /** Management authority that also grants invoice tax summary analytics access. */
  public static final String INVOICE_POOL_MANAGE_AUTHORITY = "invoice.pool.manage";

  /** Required authority for viewing invoice compliance and risk analytics. */
  public static final String INVOICE_RISKS_VIEW_AUTHORITY = "invoice.risks.view";

  /** Management authority that also grants invoice compliance and risk analytics access. */
  public static final String INVOICE_RISKS_MANAGE_AUTHORITY = "invoice.risks.manage";

  /** Full invoice domain administrator authority granting all invoice analytics access. */
  public static final String INVOICE_ADMIN_AUTHORITY = "invoice.admin";

  private static final String PLUGIN_SOURCE_SUFFIX = "（插件数据源）";

  private final @Nullable PluginRegistryPort pluginRegistry;
  private final Map<String, AnalyticsDataSourceContributor> contributorsByPluginId;

  /** Creates the evaluator backed by Spring-discovered {@link AnalyticsDataSourceContributor} beans. */
  @Autowired
  public PluginAnalyticsSourceEvaluator(
      final ObjectProvider<PluginRegistryPort> pluginRegistryProvider,
      @Autowired(required = false) @Nullable
          final List<AnalyticsDataSourceContributor> contributors) {
    this(
        pluginRegistryProvider == null ? null : pluginRegistryProvider.getIfAvailable(),
        contributors,
        true);
  }

  /** Backward-compatible constructor wrapping an optional {@link InvoiceAnalyticsPort}. */
  public PluginAnalyticsSourceEvaluator(
      final @Nullable PluginRegistryPort pluginRegistry,
      final @Nullable InvoiceAnalyticsPort invoiceAnalyticsPort) {
    this(
        pluginRegistry,
        List.of(new InvoiceAnalyticsDataSourceContributor(invoiceAnalyticsPort)),
        true);
  }

  private PluginAnalyticsSourceEvaluator(
      final @Nullable PluginRegistryPort pluginRegistry,
      final @Nullable List<AnalyticsDataSourceContributor> contributors,
      final boolean internal) {
    this.pluginRegistry = pluginRegistry;
    Map<String, AnalyticsDataSourceContributor> index = new LinkedHashMap<>();
    if (contributors != null) {
      for (AnalyticsDataSourceContributor contributor : contributors) {
        if (contributor != null
            && contributor.pluginId() != null
            && !contributor.pluginId().isBlank()) {
          index.put(contributor.pluginId().trim(), contributor);
        }
      }
    }
    this.contributorsByPluginId = Map.copyOf(index);
  }

  /** Creates an evaluator with an explicit registry port and list of contributors. */
  public static PluginAnalyticsSourceEvaluator withContributors(
      final @Nullable PluginRegistryPort pluginRegistry,
      final @Nullable List<AnalyticsDataSourceContributor> contributors) {
    return new PluginAnalyticsSourceEvaluator(pluginRegistry, contributors, true);
  }

  /** Returns whether the given {@code applicationId} targets a plugin-contributed data source. */
  public static boolean isPluginSource(@Nullable final String applicationId) {
    return applicationId != null && applicationId.startsWith(PLUGIN_APP_PREFIX);
  }

  /**
   * Resolves a human-readable display name for a plugin-contributed analytics source ({@code
   * plugin:<pluginId>}) dynamically from {@link PluginRegistryPort} or the owning contributor.
   */
  public String resolvePluginDisplayName(
      final String tenantId, @Nullable final String applicationId) {
    if (!isPluginSource(applicationId)) {
      return applicationId == null ? "" : applicationId;
    }
    String pluginId = applicationId.substring(PLUGIN_APP_PREFIX.length()).trim();
    if (pluginId.isEmpty()) {
      return "插件数据源";
    }
    AnalyticsDataSourceContributor contributor = contributorsByPluginId.get(pluginId);
    if (pluginRegistry != null
        && tenantId != null
        && !tenantId.isBlank()
        && (contributor == null || contributor.requiresTenantPluginActivation())) {
      try {
        List<TenantPluginView> plugins = pluginRegistry.listTenantPlugins(tenantId);
        if (plugins != null) {
          for (TenantPluginView plugin : plugins) {
            if (plugin != null
                && pluginId.equals(plugin.pluginId())
                && plugin.name() != null
                && !plugin.name().isBlank()) {
              return plugin.name() + PLUGIN_SOURCE_SUFFIX;
            }
          }
        }
      } catch (RuntimeException ignored) {
        // Fall back to deterministic contributor label when registry metadata is unavailable.
      }
    }
    if (contributor != null
        && contributor.displayName() != null
        && !contributor.displayName().isBlank()) {
      return contributor.displayName();
    }
    return pluginId + PLUGIN_SOURCE_SUFFIX;
  }

  /** Lists all contributed analytics targets currently active and authorized for the user. */
  public List<AnalyticsTargetPage> listPluginTargets(final String tenantId) {
    String activeScope = resolveActiveScopeName();
    List<AnalyticsTargetPage> targets = new ArrayList<>();
    for (AnalyticsDataSourceContributor contributor : contributorsByPluginId.values()) {
      if (activeScope != null && !contributor.supportedScopes().contains(activeScope)) {
        continue;
      }
      if (contributor.requiresTenantPluginActivation()
          && pluginRegistry != null
          && !isPluginActiveSafe(tenantId, contributor.pluginId())) {
        continue;
      }
      String displayName =
          resolvePluginDisplayName(tenantId, PLUGIN_APP_PREFIX + contributor.pluginId());
      List<AnalyticsTargetPage> contributed = contributor.listTargets(tenantId, displayName);
      if (contributed != null && !contributed.isEmpty()) {
        targets.addAll(contributed);
      }
    }
    return List.copyOf(targets);
  }

  /** Evaluates one widget bound to a contributed analytics data source. */
  public WidgetResult evaluateWidget(
      final String tenantId, final WidgetSpec spec, final DateRangePreset dateRange) {
    if (!isPluginSource(spec.applicationId())) {
      return WidgetResult.inaccessible(spec, "INVALID_PLUGIN_SOURCE");
    }
    String pluginId = spec.applicationId().substring(PLUGIN_APP_PREFIX.length()).trim();
    AnalyticsDataSourceContributor contributor = contributorsByPluginId.get(pluginId);
    if ((contributor == null || contributor.requiresTenantPluginActivation())
        && pluginRegistry != null
        && !isPluginActiveSafe(tenantId, pluginId)) {
      return WidgetResult.inaccessible(spec, "PLUGIN_UNINSTALLED");
    }
    if (contributor == null) {
      return WidgetResult.inaccessible(spec, "PLUGIN_SOURCE_NOT_FOUND");
    }
    String activeScope = resolveActiveScopeName();
    if (activeScope != null && !contributor.supportedScopes().contains(activeScope)) {
      return WidgetResult.inaccessible(spec, "ACCESS_DENIED");
    }
    String displayName = resolvePluginDisplayName(tenantId, spec.applicationId());
    return contributor.evaluate(tenantId, displayName, spec, dateRange);
  }

  private boolean isPluginActiveSafe(final String tenantId, final String pluginId) {
    try {
      return pluginRegistry.isPluginActiveForTenant(tenantId, pluginId);
    } catch (RuntimeException ex) {
      return false;
    }
  }

  private static @Nullable String resolveActiveScopeName() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    return ctx == null || ctx.getScopeType() == null ? null : ctx.getScopeType().name();
  }
}
