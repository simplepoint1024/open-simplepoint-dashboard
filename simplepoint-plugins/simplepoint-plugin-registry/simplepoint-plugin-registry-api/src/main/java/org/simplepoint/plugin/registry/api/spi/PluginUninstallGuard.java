package org.simplepoint.plugin.registry.api.spi;

import java.util.List;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightItem;

/**
 * SPI allowing plugins or host engines to report active blocking references (such as in-flight
 * reserved invoice allocations or running workflows) prior to tenant or platform plugin uninstall.
 */
public interface PluginUninstallGuard {

  /**
   * Returns the logical plugin identifier guarded by this preflight inspector.
   *
   * @return reverse-DNS plugin ID (e.g. {@code com.simplepoint.invoice})
   */
  String pluginId();

  /**
   * Inspects whether uninstalling the plugin would impact active business references.
   *
   * @param tenantId target tenant identifier, or {@code null} when evaluating a platform-level
   *     uninstall across all tenants
   * @return list of preflight findings; any finding with severity {@code BLOCK} prevents uninstall
   */
  List<PluginPreflightItem> inspectUninstall(String tenantId);
}
