package org.simplepoint.plugin.common.ui.openapi;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.common.ui.openapi.OpenApiCatalogModels.OpenApiCatalogView;
import org.simplepoint.plugin.common.ui.openapi.OpenApiCatalogModels.OpenApiServiceContract;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Unit tests for {@link OpenApiCatalogController} in microservice and standalone host modes. */
class OpenApiCatalogControllerTest {

  @Test
  void returnsCanonicalNineServiceCatalogAndLiveHostControllerSummary() throws Exception {
    final RequestMappingHandlerMapping mapping = mock(RequestMappingHandlerMapping.class);
    Map<RequestMappingInfo, HandlerMethod> handlers = new LinkedHashMap<>();
    SampleSearchController sampleSearch = new SampleSearchController();
    SampleWebhookController sampleWebhook = new SampleWebhookController();

    handlers.put(
        RequestMappingInfo.paths("/common/search").methods(RequestMethod.GET).build(),
        new HandlerMethod(sampleSearch, SampleSearchController.class.getMethod("search")));
    handlers.put(
        RequestMappingInfo.paths("/common/notification/webhooks/page")
            .methods(RequestMethod.GET)
            .build(),
        new HandlerMethod(sampleWebhook, SampleWebhookController.class.getMethod("page")));
    handlers.put(
        RequestMappingInfo.paths("/common/notification/webhooks")
            .methods(RequestMethod.POST)
            .build(),
        new HandlerMethod(sampleWebhook, SampleWebhookController.class.getMethod("create")));
    when(mapping.getHandlerMethods()).thenReturn(handlers);

    MockEnvironment env =
        new MockEnvironment()
            .withProperty("spring.application.name", "common")
            .withProperty("springdoc.api-docs.path", "/common/v3/api-docs");
    OpenApiCatalogController controller = new OpenApiCatalogController(providerOf(mapping), env);
    MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

    mockMvc
        .perform(get("/openapi/catalog"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openApiVersion").value("3.1.0"))
        .andExpect(jsonPath("$.activeService").value("common"))
        .andExpect(jsonPath("$.activeSpecPath").value("/common/v3/api-docs"))
        .andExpect(jsonPath("$.swaggerUiPath").value("/swagger-ui.html"))
        .andExpect(jsonPath("$.activeEndpointCount").value(3))
        .andExpect(jsonPath("$.activeControllerCount").value(2))
        .andExpect(jsonPath("$.activeGroups", hasSize(2)))
        .andExpect(jsonPath("$.services", hasSize(9)));

    OpenApiCatalogView catalog = controller.catalog().getBody();
    List<String> serviceNames =
        catalog.services().stream().map(OpenApiServiceContract::service).toList();
    assertEquals(
        List.of(
            "common",
            "ai",
            "app",
            "dna",
            "workflow",
            "scheduler",
            "auditing",
            "authorization",
            "standalone"),
        serviceNames);

    OpenApiServiceContract commonContract = catalog.services().get(0);
    assertTrue(commonContract.activeInCurrentHost());
    assertEquals("/common/v3/api-docs", commonContract.specPath());
    assertEquals(3, commonContract.endpointCount());
    assertTrue(commonContract.tags().contains("全局统一搜索"));
    assertTrue(commonContract.tags().contains("出站 Webhook 订阅中心"));

    OpenApiServiceContract workflowContract =
        catalog.services().stream()
            .filter(item -> "workflow".equals(item.service()))
            .findFirst()
            .orElseThrow();
    assertFalse(workflowContract.activeInCurrentHost());
    assertEquals("/workflow/v3/api-docs", workflowContract.specPath());
    assertEquals(0, workflowContract.endpointCount());
    assertFalse(workflowContract.tags().isEmpty());
  }

  @Test
  void standaloneModeAggregatesLiveCountsAcrossCoHostedPrefixes() throws Exception {
    RequestMappingHandlerMapping mapping = mock(RequestMappingHandlerMapping.class);
    Map<RequestMappingInfo, HandlerMethod> handlers = new LinkedHashMap<>();
    SampleSearchController sampleSearch = new SampleSearchController();
    SampleWorkflowController sampleWorkflow = new SampleWorkflowController();

    handlers.put(
        RequestMappingInfo.paths("/common/search").methods(RequestMethod.GET).build(),
        new HandlerMethod(sampleSearch, SampleSearchController.class.getMethod("search")));
    handlers.put(
        RequestMappingInfo.paths("/workflow/tasks/pending").methods(RequestMethod.GET).build(),
        new HandlerMethod(sampleWorkflow, SampleWorkflowController.class.getMethod("pending")));
    when(mapping.getHandlerMethods()).thenReturn(handlers);

    MockEnvironment env =
        new MockEnvironment().withProperty("spring.application.name", "simplepoint-standalone");
    OpenApiCatalogController controller = new OpenApiCatalogController(providerOf(mapping), env);

    OpenApiCatalogView catalog = controller.catalog().getBody();
    assertEquals("standalone", catalog.activeService());
    assertEquals("/v3/api-docs", catalog.activeSpecPath());
    assertEquals(2, catalog.activeEndpointCount());

    OpenApiServiceContract standalone =
        catalog.services().stream()
            .filter(item -> "standalone".equals(item.service()))
            .findFirst()
            .orElseThrow();
    assertTrue(standalone.activeInCurrentHost());
    assertEquals("/v3/api-docs", standalone.specPath());
    assertEquals(2, standalone.endpointCount());

    OpenApiServiceContract workflow =
        catalog.services().stream()
            .filter(item -> "workflow".equals(item.service()))
            .findFirst()
            .orElseThrow();
    assertTrue(workflow.activeInCurrentHost());
    assertEquals(1, workflow.endpointCount());
    assertEquals(List.of("审批中心"), workflow.tags());
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<RequestMappingHandlerMapping> providerOf(
      final RequestMappingHandlerMapping mapping) {
    ObjectProvider<RequestMappingHandlerMapping> provider = mock(ObjectProvider.class);
    when(provider.orderedStream()).thenAnswer(ignored -> Stream.of(mapping));
    return provider;
  }

  @Tag(name = "全局统一搜索")
  static class SampleSearchController {
    public String search() {
      return "ok";
    }
  }

  @Tag(name = "出站 Webhook 订阅中心")
  static class SampleWebhookController {
    public String page() {
      return "ok";
    }

    public String create() {
      return "ok";
    }
  }

  @Tag(name = "审批中心")
  static class SampleWorkflowController {
    public String pending() {
      return "ok";
    }
  }
}
