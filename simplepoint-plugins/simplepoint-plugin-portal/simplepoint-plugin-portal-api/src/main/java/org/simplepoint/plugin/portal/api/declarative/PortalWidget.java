package org.simplepoint.plugin.portal.api.declarative;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;

/**
 * Declares an enterprise portal widget declaratively, binding its metadata, supported workspace
 * scopes, client surfaces, Fail-Closed authority requirements, optional owning plugin identifier,
 * and strongly typed configuration DTO (compiled into standard JSON Schema via the platform
 * {@code JsonSchemaGenerator}).
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface PortalWidget {

  /** Stable globally unique widget type identifier (e.g. {@code scheduler.job-summary}). */
  String type();

  /** Contract version of this widget declaration. */
  String version() default "1";

  /** Palette category grouping. */
  WidgetCategory category() default WidgetCategory.EXTENSION;

  /** Default Chinese / primary display title. */
  String title();

  /** Optional English display title used to populate {@code LocalizedText}. */
  String titleEn() default "";

  /** Optional i18n message key for the title. */
  String titleKey() default "";

  /** Default Chinese / primary description shown in palette tooltips. */
  String description() default "";

  /** Optional English description used to populate {@code LocalizedText}. */
  String descriptionEn() default "";

  /** Optional i18n message key for the description. */
  String descriptionKey() default "";

  /** Ant Design icon identifier displayed in palette cards and widget frames. */
  String icon() default "AppstoreOutlined";

  /** Default display order in the widget palette and layout. */
  int order() default 100;

  /** Default desktop grid span on the 24-column portal grid (clamped to [4, 24]). */
  int defaultSpan() default 12;

  /** Optional default minimum height in pixels (values {@code <= 0} mean unset). */
  int defaultMinHeight() default 0;

  /** Whether this widget is visible on mobile clients by default. */
  boolean mobileVisible() default true;

  /** Default mobile density mode. */
  MobileDisplayMode mobileMode() default MobileDisplayMode.FULL;

  /** Whether this widget exposes designer configuration controls. */
  boolean configurable() default true;

  /** Whether multiple instances of this widget may coexist in a single portal document. */
  boolean allowMultiple() default true;

  /** Whether this widget ships with the platform core rather than an optional tenant plugin. */
  boolean builtin() default true;

  /** Optional default auto-refresh interval in seconds ({@code <= 0} disables auto-refresh). */
  int defaultRefreshIntervalSeconds() default 0;

  /** Authorized workspace scopes where this widget may be designed or rendered. */
  String[] scopes() default {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"};

  /** Supported client surfaces. */
  ClientType[] clients() default {ClientType.WEB, ClientType.MOBILE};

  /** Authority codes required to view or use this widget (Fail-Closed). */
  String[] requiredAuthorities() default {};

  /** Matching semantics when multiple {@link #requiredAuthorities()} are declared. */
  AuthorityMatch authorityMatch() default AuthorityMatch.ALL;

  /** Optional owning logical plugin ID (e.g. {@code com.simplepoint.invoice}) for plugin gating. */
  String pluginId() default "";

  /** Optional Module Federation remote component coordinate (e.g. {@code app/PortalWidgets/MetricCard}). */
  String remoteComponent() default "";

  /** Optional canonical backend data endpoint consumed by this widget. */
  String dataEndpoint() default "";

  /**
   * Optional strongly typed Config DTO class annotated with {@code @Schema},
   * {@code @DictionaryField}, {@code @LocalizedField}, {@code @Order}, and Jakarta Validation.
   * When omitted ({@code Void.class}), {@link AnnotatedPortalWidgetContributor} also infers the
   * config type from {@link PortalWidgetSpec}'s generic type argument.
   */
  Class<?> configClass() default Void.class;
}
