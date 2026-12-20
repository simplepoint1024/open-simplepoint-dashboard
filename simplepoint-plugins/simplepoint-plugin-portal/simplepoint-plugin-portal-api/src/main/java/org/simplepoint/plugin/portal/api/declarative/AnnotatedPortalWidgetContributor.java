package org.simplepoint.plugin.portal.api.declarative;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.simplepoint.plugin.portal.api.PortalWidgetContributor;

/**
 * Base {@link PortalWidgetContributor} that compiles {@link PortalWidget}-annotated widget
 * declarations (listed via {@link ModulePortalWidgets} or constructor arguments) into standardized
 * {@link PortalWidgetDefinition} descriptors backed by the platform's global
 * {@link JsonSchemaGenerator}, and dispatches server-side publish/draft validation to each widget's
 * {@link PortalWidgetSpec}.
 */
public abstract class AnnotatedPortalWidgetContributor implements PortalWidgetContributor {

  private final PortalWidgetSchemaResolver schemaResolver;
  private final List<PortalWidgetDefinition> definitions;
  private final Map<String, RegisteredSpec> specsByType;

  /**
   * Creates a declarative contributor reading {@link ModulePortalWidgets} from this concrete class
   * using the annotation-based fallback schema resolver (suitable for standalone unit tests).
   */
  protected AnnotatedPortalWidgetContributor() {
    this(null, null, null);
  }

  /**
   * Creates a declarative contributor wired to the platform's global {@link JsonSchemaGenerator}
   * and reading {@link ModulePortalWidgets} from this concrete class.
   *
   * @param jsonSchemaGenerator optional platform global JSON Schema generator
   * @param objectMapper optional Jackson object mapper
   */
  protected AnnotatedPortalWidgetContributor(
      final @Nullable JsonSchemaGenerator jsonSchemaGenerator,
      final @Nullable ObjectMapper objectMapper) {
    this(jsonSchemaGenerator, objectMapper, null);
  }

  /**
   * Creates a declarative contributor from an explicit list of {@link PortalWidget}-annotated
   * classes.
   *
   * @param jsonSchemaGenerator optional platform global JSON Schema generator
   * @param objectMapper optional Jackson object mapper
   * @param explicitWidgetClasses optional explicit widget classes (defaults to {@link ModulePortalWidgets})
   */
  protected AnnotatedPortalWidgetContributor(
      final @Nullable JsonSchemaGenerator jsonSchemaGenerator,
      final @Nullable ObjectMapper objectMapper,
      final @Nullable List<Class<?>> explicitWidgetClasses) {
    this.schemaResolver = new PortalWidgetSchemaResolver(jsonSchemaGenerator, objectMapper);
    List<Class<?>> widgetClasses = resolveWidgetClasses(explicitWidgetClasses);
    List<CompiledWidget> compiled = new ArrayList<>(widgetClasses.size());
    for (Class<?> widgetClass : widgetClasses) {
      compiled.add(compileWidget(widgetClass));
    }
    compiled.sort(
        Comparator.comparingInt((CompiledWidget w) -> w.definition().defaultLayout().order())
            .thenComparing(w -> w.definition().widgetType()));

    List<PortalWidgetDefinition> defs = new ArrayList<>(compiled.size());
    Map<String, RegisteredSpec> specMap = new LinkedHashMap<>();
    for (CompiledWidget entry : compiled) {
      defs.add(entry.definition());
      String canonical = stripVersionSuffix(entry.definition().widgetType());
      specMap.put(entry.definition().widgetType(), entry.registeredSpec());
      specMap.put(canonical, entry.registeredSpec());
    }
    this.definitions = List.copyOf(defs);
    this.specsByType = Map.copyOf(specMap);
  }

  @Override
  public List<PortalWidgetDefinition> widgets() {
    return definitions;
  }

  @Override
  public void validateConfig(final PortalWidgetInstance instance) {
    if (instance == null || instance.widgetType() == null) {
      return;
    }
    RegisteredSpec spec = lookupSpec(instance.widgetType());
    if (spec == null || spec.specInstance() == null) {
      return;
    }
    invokeValidateConfig(spec, instance);
  }

  @Override
  public void validateDraftSecurity(final PortalWidgetInstance instance) {
    if (instance == null || instance.widgetType() == null) {
      return;
    }
    RegisteredSpec spec = lookupSpec(instance.widgetType());
    if (spec == null || spec.specInstance() == null) {
      return;
    }
    invokeValidateDraftSecurity(spec, instance);
  }

  /** Allows subclasses or container widgets (e.g. {@code layout.tabs}) to delegate child validation. */
  protected final void validateChildConfig(
      final String childWidgetType, final Map<String, Object> childConfig) {
    if (childWidgetType == null || childWidgetType.isBlank()) {
      return;
    }
    RegisteredSpec spec = lookupSpec(childWidgetType);
    if (spec == null || spec.specInstance() == null) {
      return;
    }
    PortalWidgetInstance synthetic =
        new PortalWidgetInstance(
            "tab_child",
            childWidgetType,
            "1",
            childWidgetType,
            null,
            null,
            null,
            new WidgetLayoutSpec(12, null, 0),
            WidgetMobileSpec.defaults(0),
            false,
            childConfig == null ? Map.of() : childConfig);
    invokeValidateConfig(spec, synthetic);
  }

  /** Allows subclasses or container widgets to run security-critical draft validation on a child. */
  protected final void validateChildDraftSecurity(
      final String childWidgetType, final Map<String, Object> childConfig) {
    if (childWidgetType == null || childWidgetType.isBlank()) {
      return;
    }
    RegisteredSpec spec = lookupSpec(childWidgetType);
    if (spec == null || spec.specInstance() == null) {
      return;
    }
    PortalWidgetInstance synthetic =
        new PortalWidgetInstance(
            "tab_child",
            childWidgetType,
            "1",
            childWidgetType,
            null,
            null,
            null,
            new WidgetLayoutSpec(12, null, 0),
            WidgetMobileSpec.defaults(0),
            false,
            childConfig == null ? Map.of() : childConfig);
    invokeValidateDraftSecurity(spec, synthetic);
  }

  private @Nullable RegisteredSpec lookupSpec(final String widgetType) {
    RegisteredSpec direct = specsByType.get(widgetType.trim());
    if (direct != null) {
      return direct;
    }
    return specsByType.get(stripVersionSuffix(widgetType));
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private void invokeValidateConfig(
      final RegisteredSpec registered, final PortalWidgetInstance instance) {
    PortalWidgetSpec spec = registered.specInstance();
    if (spec == null) {
      return;
    }
    Object bound = schemaResolver.bindConfig(instance.config(), registered.configClass());
    spec.validateConfig(instance, bound);
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private void invokeValidateDraftSecurity(
      final RegisteredSpec registered, final PortalWidgetInstance instance) {
    PortalWidgetSpec spec = registered.specInstance();
    if (spec == null) {
      return;
    }
    Object bound = schemaResolver.bindConfig(instance.config(), registered.configClass());
    spec.validateDraftSecurity(instance, bound);
  }

  private List<Class<?>> resolveWidgetClasses(final @Nullable List<Class<?>> explicit) {
    if (explicit != null && !explicit.isEmpty()) {
      return List.copyOf(explicit);
    }
    ModulePortalWidgets ann = getClass().getAnnotation(ModulePortalWidgets.class);
    if (ann == null || ann.value().length == 0) {
      return List.of();
    }
    return List.of(ann.value());
  }

  private CompiledWidget compileWidget(final Class<?> widgetClass) {
    PortalWidget ann = widgetClass.getAnnotation(PortalWidget.class);
    if (ann == null) {
      throw new IllegalStateException(
          "Class declared in @ModulePortalWidgets must be annotated with @PortalWidget: "
              + widgetClass.getName());
    }
    String widgetType = ann.type().trim();
    if (widgetType.isEmpty()) {
      throw new IllegalStateException(
          "@PortalWidget.type must not be blank on " + widgetClass.getName());
    }

    PortalWidgetSpec<?> specInstance = instantiateSpecIfApplicable(widgetClass);
    Class<?> configClass = PortalWidgetSchemaResolver.resolveConfigClass(widgetClass, ann);
    Map<String, Object> configSchema = schemaResolver.generateConfigSchema(configClass);
    Map<String, Object> defaultOverride =
        specInstance == null ? Map.of() : specInstance.defaultConfigOverride();
    Map<String, Object> defaultConfig =
        schemaResolver.resolveDefaultConfig(configClass, defaultOverride);

    Integer minHeight = ann.defaultMinHeight() > 0 ? ann.defaultMinHeight() : null;
    Integer refreshSeconds =
        ann.defaultRefreshIntervalSeconds() > 0 ? ann.defaultRefreshIntervalSeconds() : null;
    MobileDisplayMode mobileMode =
        ann.mobileMode() == null ? MobileDisplayMode.FULL : ann.mobileMode();

    PortalWidgetDefinition definition =
        new PortalWidgetDefinition(
            widgetType,
            ann.version(),
            ann.category(),
            ann.title().trim(),
            buildLocalized(ann.title(), ann.titleEn()),
            ann.description().trim(),
            buildLocalized(ann.description(), ann.descriptionEn()),
            ann.icon().trim(),
            new WidgetLayoutSpec(ann.defaultSpan(), minHeight, ann.order()),
            new WidgetMobileSpec(ann.mobileVisible(), ann.order(), mobileMode),
            configSchema,
            defaultConfig,
            List.of(ann.requiredAuthorities()),
            blankToNull(ann.remoteComponent()),
            List.of(ann.clients()),
            List.of(ann.scopes()),
            ann.configurable(),
            ann.allowMultiple(),
            ann.builtin(),
            ann.authorityMatch(),
            blankToNull(ann.pluginId()),
            blankToNull(ann.dataEndpoint()),
            refreshSeconds);

    return new CompiledWidget(definition, new RegisteredSpec(configClass, specInstance));
  }

  private static @Nullable PortalWidgetSpec<?> instantiateSpecIfApplicable(
      final Class<?> widgetClass) {
    if (!PortalWidgetSpec.class.isAssignableFrom(widgetClass)) {
      return null;
    }
    try {
      Constructor<?> ctor = widgetClass.getDeclaredConstructor();
      ctor.setAccessible(true);
      return (PortalWidgetSpec<?>) ctor.newInstance();
    } catch (ReflectiveOperationException ex) {
      throw new IllegalStateException(
          "Failed to instantiate PortalWidgetSpec " + widgetClass.getName(), ex);
    }
  }

  private static @Nullable LocalizedText buildLocalized(final String zh, final String en) {
    String cleanZh = zh == null ? "" : zh.trim();
    String cleanEn = en == null ? "" : en.trim();
    if (cleanZh.isEmpty() && cleanEn.isEmpty()) {
      return null;
    }
    Map<String, String> map = new LinkedHashMap<>();
    if (!cleanZh.isEmpty()) {
      map.put("zh-CN", cleanZh);
    }
    if (!cleanEn.isEmpty()) {
      map.put("en-US", cleanEn);
    }
    String defaultVal = !cleanZh.isEmpty() ? cleanZh : cleanEn;
    String defaultLocale = !cleanZh.isEmpty() ? "zh-CN" : "en-US";
    return new LocalizedText(defaultVal, defaultLocale, map);
  }

  private static @Nullable String blankToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String stripVersionSuffix(final String widgetType) {
    String trimmed = widgetType == null ? "" : widgetType.trim();
    int atIdx = trimmed.lastIndexOf('@');
    return atIdx > 0 ? trimmed.substring(0, atIdx).trim() : trimmed;
  }

  private record RegisteredSpec(
      Class<?> configClass, @Nullable PortalWidgetSpec<?> specInstance) {}

  private record CompiledWidget(
      PortalWidgetDefinition definition, RegisteredSpec registeredSpec) {}
}
