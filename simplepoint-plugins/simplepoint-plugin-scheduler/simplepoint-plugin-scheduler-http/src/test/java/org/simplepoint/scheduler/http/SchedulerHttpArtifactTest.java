package org.simplepoint.scheduler.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleHttpPlan;

/** Verifies scheduler-http module metadata, HTTP namespace, resource catalog, and i18n parity. */
class SchedulerHttpArtifactTest {

  private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {};

  @Test
  void schedulerHttpModuleDeclaresNamespaceResourcesAndMatchingTranslations() throws Exception {
    var loader = getClass().getClassLoader();
    var catalog = ModuleCatalog.discover(loader);
    var plan = catalog.plan(List.of("scheduler-http"));
    assertThat(plan.modules().stream().map(m -> m.id()).toList())
        .containsExactly("scheduler", "scheduler-http");
    assertThat(ModuleHttpPlan.from(plan).routes().get("scheduler-http"))
        .containsExactly("/scheduler");

    var mapper = new ObjectMapper();
    try (InputStream res =
        loader.getResourceAsStream("META-INF/simplepoint/modules/scheduler-http/resources.json")) {
      assertThat(res).isNotNull();
      var tree = mapper.readTree(res);
      assertThat(tree.get("module").asText()).isEqualTo("scheduler");
      assertThat(tree.get("resources")).hasSize(1);
    }

    Map<String, String> zh;
    Map<String, String> en;
    try (InputStream in =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/scheduler-http/i18n/zh-CN/scheduler.json")) {
      assertThat(in).isNotNull();
      zh = mapper.readValue(in, STRING_MAP);
    }
    try (InputStream in =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/scheduler-http/i18n/en-US/scheduler.json")) {
      assertThat(in).isNotNull();
      en = mapper.readValue(in, STRING_MAP);
    }
    assertThat(zh.keySet()).isEqualTo(en.keySet());
    assertThat(zh).containsKeys("menu.scheduler.center", "menu.scheduler.jobs");
  }
}
