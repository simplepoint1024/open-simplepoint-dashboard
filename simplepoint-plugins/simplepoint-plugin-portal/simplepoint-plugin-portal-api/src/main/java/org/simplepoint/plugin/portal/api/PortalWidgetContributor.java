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
   * widget contributed by this provider is created, updated, or published.
   */
  default void validateConfig(final PortalWidgetInstance instance) {}
}
