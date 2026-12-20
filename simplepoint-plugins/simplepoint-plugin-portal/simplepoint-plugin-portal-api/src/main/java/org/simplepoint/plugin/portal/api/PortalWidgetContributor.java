package org.simplepoint.plugin.portal.api;

import java.util.List;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;

/**
 * Extension SPI allowing platform modules or third-party custom plugins to register declarative
 * or Module-Federation-backed widgets into the Enterprise Portal catalog.
 */
public interface PortalWidgetContributor {

  /** Returns all widget definitions contributed by this provider. */
  List<PortalWidgetDefinition> widgets();

  /**
   * Optional server-side validation hook invoked whenever a portal containing an instance of a
   * widget contributed by this provider is published or validated strictly.
   */
  default void validateConfig(final PortalWidgetInstance instance) {}

  /**
   * Optional security-critical validation hook invoked on draft saves and employee personal
   * configuration overrides (e.g., XSS sanitization, safe URLs, iframe allowlist checks).
   */
  default void validateDraftSecurity(final PortalWidgetInstance instance) {}
}
