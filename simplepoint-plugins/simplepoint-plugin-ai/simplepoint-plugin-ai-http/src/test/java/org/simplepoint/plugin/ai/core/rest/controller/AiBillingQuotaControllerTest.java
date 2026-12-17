package org.simplepoint.plugin.ai.core.rest.controller;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.data.json.schema.configuration.JsonSchemaAutoConfiguration;
import org.simplepoint.plugin.ai.core.api.service.AiBillingQuotaService;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.BillingQuotaView;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaActionMode;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaPeriod;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaTargetType;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AiBillingQuotaControllerTest {

  private AiBillingQuotaService quotaService;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    quotaService = mock(AiBillingQuotaService.class);
    var config = new JsonSchemaAutoConfiguration(new ObjectMapper());
    var generator =
        config.schemaGenerator(
            Set.of(config.openApiModule(), config.jacksonModule(), config.javaxValidationModule()));
    DetailsProviderService detailsProvider = mock(DetailsProviderService.class);
    when(detailsProvider.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    when(detailsProvider.getDialect(JsonSchemaGenerator.class))
        .thenReturn(config.defaultJsonSchemaGenerator(generator));

    AiBillingQuotaController controller = new AiBillingQuotaController(quotaService, detailsProvider);
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setMessageConverters(
                new org.springframework.http.converter.json.JacksonJsonHttpMessageConverter(
                    tools.jackson.databind.json.JsonMapper.builder()
                        .addModule(new org.simplepoint.core.jackson.FieldScopeJackson3Module())
                        .build()))
            .build();
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void pageDelegatesFiltersAndPageable() throws Exception {
    BillingQuotaView view =
        new BillingQuotaView(
            "quota-1",
            "Monthly Limit",
            QuotaTargetType.WORKSPACE,
            null,
            QuotaPeriod.MONTHLY,
            100_000L,
            new BigDecimal("25.00"),
            "USD",
            QuotaActionMode.BLOCK,
            true,
            "Workspace monthly cap",
            12_000L,
            new BigDecimal("3.25"),
            false,
            Instant.parse("2026-10-01T00:00:00Z"),
            Instant.parse("2026-11-01T00:00:00Z"),
            Instant.parse("2026-10-10T00:00:00Z"));
    when(quotaService.queryQuotas(any(), any()))
        .thenReturn(new PageImpl<>(List.of(view), PageRequest.of(0, 50), 1));

    mockMvc
        .perform(
            get("/workbench/billing/quotas/page")
                .param("name", "like:Monthly")
                .param("page", "0")
                .param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].id").value("quota-1"))
        .andExpect(jsonPath("$.content[0].name").value("Monthly Limit"))
        .andExpect(jsonPath("$.content[0].costLimit").value("25.00"))
        .andExpect(jsonPath("$.content[0].currentCost").value("3.25"));

    verify(quotaService)
        .queryQuotas(
            Map.of("name", "like:Monthly", "page", "0", "size", "50"), PageRequest.of(0, 50));
  }

  @Test
  void pageSchemaReturnsTableMetadataAndAuthorityFilteredButtons() throws Exception {
    AuthorizationContext manager = new AuthorizationContext();
    manager.setScopeType(AuthorizationScopeType.TENANT);
    manager.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    manager.setResources(Set.of("ai.workbench.quotas.view", "ai.workbench.quotas.manage"));

    mockMvc
        .perform(
            get("/workbench/billing/quotas/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, manager))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.schema['x-query'].maxPageSize").value(TablePagination.MAX_PAGE_SIZE))
        .andExpect(jsonPath("$.schema.properties.name.title").value("i18n:ai.billing.quota.name"))
        .andExpect(jsonPath("$.schema.properties.name['x-order']").value(0))
        .andExpect(
            jsonPath("$.schema.properties.targetType.title")
                .value("i18n:ai.billing.quota.targetType"))
        .andExpect(
            jsonPath("$.schema.properties.actionMode.title")
                .value("i18n:ai.billing.quota.actionMode"))
        .andExpect(jsonPath("$.buttons", hasSize(3)))
        .andExpect(jsonPath("$.buttons[*].key", containsInAnyOrder("add", "edit", "delete")))
        .andExpect(
            jsonPath(
                "$.buttons[*].authority",
                containsInAnyOrder(
                    "ai.workbench.quotas.manage",
                    "ai.workbench.quotas.manage",
                    "ai.workbench.quotas.manage")));

    AuthorizationContext readOnlyViewer = new AuthorizationContext();
    readOnlyViewer.setScopeType(AuthorizationScopeType.TENANT);
    readOnlyViewer.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    readOnlyViewer.setResources(Set.of("ai.workbench.billing.view", "ai.workbench.quotas.view"));

    mockMvc
        .perform(
            get("/workbench/billing/quotas/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, readOnlyViewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));

    AuthorizationContext withoutAuthority = new AuthorizationContext();
    withoutAuthority.setScopeType(AuthorizationScopeType.TENANT);
    withoutAuthority.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    withoutAuthority.setResources(Set.of());

    mockMvc
        .perform(
            get("/workbench/billing/quotas/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, withoutAuthority))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));
  }

  @Test
  void writeEndpointsRequireQuotasManageAuthorityWhileReadEndpointsAllowViewAuthorities()
      throws Exception {
    var listPre = AiBillingQuotaController.class.getMethod("list").getAnnotation(
        org.springframework.security.access.prepost.PreAuthorize.class);
    var pagePre = AiBillingQuotaController.class.getMethod(
        "page", Map.class, org.springframework.data.domain.Pageable.class).getAnnotation(
        org.springframework.security.access.prepost.PreAuthorize.class);
    var createPre = AiBillingQuotaController.class.getMethod(
        "create",
        org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.SaveBillingQuotaRequest.class)
        .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
    var updatePre = AiBillingQuotaController.class.getMethod(
        "update",
        String.class,
        org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.SaveBillingQuotaRequest.class)
        .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
    var deletePre = AiBillingQuotaController.class.getMethod("delete", String.class).getAnnotation(
        org.springframework.security.access.prepost.PreAuthorize.class);

    org.junit.jupiter.api.Assertions.assertTrue(
        listPre.value().contains("ai.workbench.billing.view")
            && listPre.value().contains("ai.workbench.quotas.view"));
    org.junit.jupiter.api.Assertions.assertTrue(
        pagePre.value().contains("ai.workbench.billing.view")
            && pagePre.value().contains("ai.workbench.quotas.view"));
    org.junit.jupiter.api.Assertions.assertEquals(
        "hasRole('Administrator') or hasAuthority('ai.workbench.quotas.manage')",
        createPre.value());
    org.junit.jupiter.api.Assertions.assertEquals(
        "hasRole('Administrator') or hasAuthority('ai.workbench.quotas.manage')",
        updatePre.value());
    org.junit.jupiter.api.Assertions.assertEquals(
        "hasRole('Administrator') or hasAuthority('ai.workbench.quotas.manage')",
        deletePre.value());
  }
}
