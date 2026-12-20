package org.simplepoint.plugin.portal.api.declarative;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.api.schema.LocalizedField;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.springframework.core.annotation.Order;

/** Verifies declarative {@link PortalWidget} metadata, schema generation, and validator dispatch. */
class AnnotatedPortalWidgetContributorTest {

  static class SampleConfig {
    @Order(0)
    @Schema(title = "展示条数", minimum = "1", maximum = "20")
    public int limit = 8;

    @Order(1)
    @DictionaryField("sample.status")
    @Schema(title = "过滤状态")
    public String status = "ACTIVE";

    @Order(2)
    @LocalizedField
    @Schema(title = "标题说明")
    public LocalizedText note;
  }

  @PortalWidget(
      type = "sample.monitor",
      version = "2",
      category = WidgetCategory.GOVERNANCE,
      title = "示例监控卡片",
      titleEn = "Sample Monitor Card",
      description = "验证声明式门户控件元数据与 JSON Schema 生成",
      descriptionEn = "Verifies declarative portal widget metadata and JSON Schema generation",
      icon = "RadarChartOutlined",
      order = 5,
      defaultSpan = 12,
      defaultMinHeight = 260,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      defaultRefreshIntervalSeconds = 45,
      scopes = {"SYSTEM", "TENANT"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"sample.a", "sample.b"},
      authorityMatch = AuthorityMatch.ANY,
      pluginId = "com.acme.sample",
      dataEndpoint = "/sample/monitor",
      configClass = SampleConfig.class)
  static class SampleMonitorWidget implements PortalWidgetSpec<SampleConfig> {
    @Override
    public void validateConfig(final PortalWidgetInstance instance, final SampleConfig config) {
      if (config != null && (config.limit < 1 || config.limit > 20)) {
        throw new PortalException(400, "SAMPLE_LIMIT", "sample.limit", "limit out of range");
      }
    }

    @Override
    public void validateDraftSecurity(
        final PortalWidgetInstance instance, final SampleConfig config) {
      if ("FORBIDDEN".equals(instance.config().get("status"))) {
        throw new PortalException(400, "SAMPLE_DRAFT", "sample.draft", "unsafe draft value");
      }
    }
  }

  @ModulePortalWidgets({SampleMonitorWidget.class})
  static class SampleContributor extends AnnotatedPortalWidgetContributor {
    SampleContributor() {
      super();
    }

    SampleContributor(final JsonSchemaGenerator generator, final ObjectMapper mapper) {
      super(generator, mapper);
    }
  }

  @Test
  void compilesFallbackSchemaDefaultsMetadataAndDispatchesValidation() {
    SampleContributor contributor = new SampleContributor();
    assertEquals(1, contributor.widgets().size());

    PortalWidgetDefinition def = contributor.widgets().get(0);
    assertEquals("sample.monitor", def.widgetType());
    assertEquals("2", def.version());
    assertEquals(WidgetCategory.GOVERNANCE, def.category());
    assertEquals("示例监控卡片", def.title());
    assertNotNull(def.titleLocalization());
    assertEquals("Sample Monitor Card", def.titleLocalization().translations().get("en-US"));
    assertEquals(List.of("SYSTEM", "TENANT"), def.supportedScopes());
    assertEquals(List.of(ClientType.WEB), def.supportedClients());
    assertEquals(List.of("sample.a", "sample.b"), def.requiredAuthorities());
    assertEquals(AuthorityMatch.ANY, def.authorityMatch());
    assertEquals("com.acme.sample", def.pluginId());
    assertEquals("/sample/monitor", def.dataEndpoint());
    assertEquals(45, def.defaultRefreshIntervalSeconds());
    assertEquals(8, def.defaultConfig().get("limit"));
    assertEquals("ACTIVE", def.defaultConfig().get("status"));

    assertEquals("object", def.configSchema().get("type"));
    @SuppressWarnings("unchecked")
    Map<String, Object> props = (Map<String, Object>) def.configSchema().get("properties");
    assertNotNull(props);
    assertTrue(props.containsKey("limit"));
    assertTrue(props.containsKey("status"));
    assertTrue(props.containsKey("note"));
    @SuppressWarnings("unchecked")
    Map<String, Object> statusSchema = (Map<String, Object>) props.get("status");
    assertEquals("sample.status", statusSchema.get("x-dictionary-code"));

    PortalWidgetInstance invalidPublish =
        new PortalWidgetInstance(
            "w1",
            "sample.monitor",
            "2",
            "Sample",
            null,
            null,
            null,
            new WidgetLayoutSpec(12, null, 0),
            WidgetMobileSpec.defaults(0),
            false,
            Map.of("limit", 99));
    assertThrows(PortalException.class, () -> contributor.validateConfig(invalidPublish));

    PortalWidgetInstance unsafeDraft =
        new PortalWidgetInstance(
            "w2",
            "sample.monitor",
            "2",
            "Sample",
            null,
            null,
            null,
            new WidgetLayoutSpec(12, null, 0),
            WidgetMobileSpec.defaults(0),
            false,
            Map.of("status", "FORBIDDEN"));
    assertThrows(PortalException.class, () -> contributor.validateDraftSecurity(unsafeDraft));
  }

  @Test
  void delegatesSchemaGenerationToGlobalJsonSchemaGeneratorWhenProvided() {
    ObjectMapper mapper = new ObjectMapper();
    JsonSchemaGenerator customGenerator =
        domainClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          root.put("x-source", "global-generator");
          root.putObject("properties").putObject("limit").put("type", "integer");
          return root;
        };

    SampleContributor contributor = new SampleContributor(customGenerator, mapper);
    PortalWidgetDefinition def = contributor.widgets().get(0);
    assertEquals("global-generator", def.configSchema().get("x-source"));
  }
}
