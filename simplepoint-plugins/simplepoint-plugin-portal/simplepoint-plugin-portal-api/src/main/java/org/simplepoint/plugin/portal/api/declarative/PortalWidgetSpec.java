package org.simplepoint.plugin.portal.api.declarative;

import java.util.Map;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;

/**
 * Optional strongly typed specification interface implemented by {@link PortalWidget}-annotated
 * classes that supply default configuration overrides or server-side publish/draft validation.
 *
 * @param <C> strongly typed configuration DTO class (or {@link Void} when unconfigurable)
 */
public interface PortalWidgetSpec<C> {

  /**
   * Optional default configuration map merged on top of the DTO's default field values.
   *
   * @return default config key-value pairs
   */
  default Map<String, Object> defaultConfigOverride() {
    return Map.of();
  }

  /**
   * Strict server-side validation hook invoked when publishing a portal containing this widget.
   *
   * @param instance normalized widget instance
   * @param config deserialized strongly typed configuration DTO (may be {@code null} for {@link Void})
   */
  default void validateConfig(final PortalWidgetInstance instance, final C config) {}

  /**
   * Security-critical server-side validation hook invoked on draft saves and personal overlay
   * configuration overrides (XSS sanitization, safe URLs, allowlists).
   *
   * @param instance normalized widget instance
   * @param config deserialized strongly typed configuration DTO (may be {@code null} for {@link Void})
   */
  default void validateDraftSecurity(final PortalWidgetInstance instance, final C config) {}
}
