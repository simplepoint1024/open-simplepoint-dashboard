package org.simplepoint.scheduler.http;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.data.json.schema.configuration.JsonSchemaAutoConfiguration;
import org.simplepoint.plugin.scheduler.api.error.SchedulerErrorCode;
import org.simplepoint.plugin.scheduler.api.error.SchedulerException;
import org.simplepoint.plugin.scheduler.api.model.ExecutionStatus;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobExecutionView;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.simplepoint.plugin.scheduler.service.SchedulerJobService;
import org.simplepoint.scheduler.rest.SchedulerExceptionHandler;
import org.simplepoint.scheduler.rest.SchedulerJobController;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** MockMvc contract tests for scheduler table schemas, filtering, pagination, and access control. */
class SchedulerJobControllerMockMvcTest {

  private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

  private SchedulerJobService jobService;
  private MockMvc mockMvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    jobService = mock(SchedulerJobService.class);
    var config = new JsonSchemaAutoConfiguration(new ObjectMapper());
    JsonSchemaGenerator schemaGenerator =
        config.defaultJsonSchemaGenerator(
            config.schemaGenerator(
                Set.of(
                    config.openApiModule(),
                    config.jacksonModule(),
                    config.javaxValidationModule())));
    DetailsProviderService detailsProviderService = mock(DetailsProviderService.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    when(detailsProviderService.getDialect(JsonSchemaGenerator.class)).thenReturn(schemaGenerator);
    ObjectProvider<DetailsProviderService> detailsProvider = mock(ObjectProvider.class);
    when(detailsProvider.getIfAvailable()).thenReturn(detailsProviderService);

    mockMvc =
        MockMvcBuilders.standaloneSetup(new SchedulerJobController(jobService, detailsProvider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new SchedulerExceptionHandler())
            .build();
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void schemaEndpointsExposeTableQueryContractsAndFilterButtonsByAuthority() throws Exception {
    assertNotNull(new SchedulerJobController(jobService));
    doReturn(new SchedulerJobService.WorkspaceScope(SchedulerScope.PLATFORM, null, "admin"))
        .when(jobService)
        .resolveWorkspaceScope();

    // Global administrator receives all 7 declared buttons and full @TableQuery capabilities.
    AuthorizationContext adminCtx = context(AuthorizationScopeType.PLATFORM, true, Set.of());
    mockMvc
        .perform(
            get("/jobs/schema").requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, adminCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.properties.code.title").value("i18n:scheduler.field.code"))
        .andExpect(jsonPath("$.schema.properties.name.title").value("i18n:scheduler.field.name"))
        .andExpect(
            jsonPath(
                "$.schema.properties.scope.enum", containsInAnyOrder("PLATFORM", "TENANT")))
        .andExpect(
            jsonPath(
                "$.schema.properties.status.enum",
                containsInAnyOrder("ACTIVE", "PAUSED", "COMPLETED", "CANCELLED", "CIRCUIT_OPEN")))
        .andExpect(
            jsonPath(
                "$.schema.properties.handlerType.enum",
                containsInAnyOrder(
                    "APP_FORM_CALLBACK",
                    "NOTIFICATION_DISPATCH",
                    "PLATFORM_BUILTIN",
                    "INVOICE_RED_FLUSH_PATROL",
                    "CONTENT_LIFECYCLE")))
        .andExpect(jsonPath("$.schema.properties.nextFireAt.format").value("date-time"))
        .andExpect(jsonPath("$.schema['x-query'].maxPageSize").value(TablePagination.MAX_PAGE_SIZE))
        .andExpect(jsonPath("$.schema['x-query'].fields.code.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.name.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.status.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.handlerType.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.nextFireAt.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(7)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder(
                    "create", "executions", "trigger", "pause", "resume", "edit", "delete")));

    // Execution history schema advertises execution fields, enum values, and bounded maxPageSize.
    mockMvc
        .perform(
            get("/jobs/executions/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, adminCtx))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath(
                "$.schema.properties.status.enum",
                containsInAnyOrder("RUNNING", "SUCCEEDED", "FAILED", "SKIPPED", "RETRYING")))
        .andExpect(
            jsonPath(
                "$.schema.properties.triggerType.enum",
                containsInAnyOrder("SCHEDULED", "MANUAL")))
        .andExpect(jsonPath("$.schema.properties.startedAt.format").value("date-time"))
        .andExpect(jsonPath("$.schema['x-query'].maxPageSize").value(TablePagination.MAX_PAGE_SIZE))
        .andExpect(jsonPath("$.schema['x-query'].fields.status.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.triggerType.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.startedAt.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.durationMs.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.attempt.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.resultSummary.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.executorNode.sortable").value(true));

    // Tenant user with only view + create + executions gets only matching buttons.
    AuthorizationContext limitedCtx =
        context(
            AuthorizationScopeType.TENANT,
            false,
            Set.of("scheduler.jobs.view", "scheduler.jobs.create", "scheduler.executions.view"));
    mockMvc
        .perform(
            get("/jobs/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, limitedCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(2)))
        .andExpect(jsonPath("$.buttons[*].key", containsInAnyOrder("create", "executions")));

    // View-only user receives zero mutating buttons.
    AuthorizationContext viewOnlyCtx =
        context(AuthorizationScopeType.TENANT, false, Set.of("scheduler.jobs.view"));
    mockMvc
        .perform(
            get("/jobs/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, viewOnlyCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));
  }

  @Test
  void listAndExecutionsForwardFiltersSortingAndDefaultPageSize50() throws Exception {
    ScheduledJobView job = sampleJob("job-1");
    ScheduledJobExecutionView execution = sampleExecution("exec-1", "job-1");
    when(jobService.list(any(), any()))
        .thenReturn(new PageImpl<>(List.of(job), PageRequest.of(0, 50), 1));
    when(jobService.executions(eq("job-1"), any(), any()))
        .thenReturn(new PageImpl<>(List.of(execution), PageRequest.of(0, 50), 1));

    mockMvc
        .perform(get("/jobs").param("status", "equals:ACTIVE").param("sort", "name,asc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("daily-sync"));

    ArgumentCaptor<Pageable> jobPageCaptor = ArgumentCaptor.forClass(Pageable.class);
    verify(jobService).list(any(), jobPageCaptor.capture());
    assertEquals(TablePagination.DEFAULT_PAGE_SIZE, jobPageCaptor.getValue().getPageSize());
    assertEquals("name: ASC", jobPageCaptor.getValue().getSort().toString());

    mockMvc
        .perform(
            get("/jobs/job-1/executions")
                .param("triggerType", "equals:MANUAL")
                .param("sort", "durationMs,desc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("exec-1"));

    ArgumentCaptor<Pageable> execPageCaptor = ArgumentCaptor.forClass(Pageable.class);
    verify(jobService).executions(eq("job-1"), any(), execPageCaptor.capture());
    assertEquals(TablePagination.DEFAULT_PAGE_SIZE, execPageCaptor.getValue().getPageSize());
    assertEquals("durationMs: DESC", execPageCaptor.getValue().getSort().toString());
  }

  @Test
  void capabilitiesAndExceptionHandlerSurfaceAccessDeniedAndInvalidQueryCleanly()
      throws Exception {
    // PERSONAL scope throws ACCESS_DENIED -> 403 envelope with stable messageKey.
    doThrow(
            new SchedulerException(
                SchedulerErrorCode.ACCESS_DENIED, "调度中心仅支持系统工作台和组织租户工作空间"))
        .when(jobService)
        .resolveWorkspaceScope();
    mockMvc
        .perform(get("/jobs/capabilities"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
        .andExpect(jsonPath("$.messageKey").value("scheduler.error.accessDenied"));

    // Tenant user without scheduler.jobs.view gets canView=false cleanly.
    doReturn(new SchedulerJobService.WorkspaceScope(SchedulerScope.TENANT, "t-1", "u-1"))
        .when(jobService)
        .resolveWorkspaceScope();
    AuthorizationContext noGrantCtx = context(AuthorizationScopeType.TENANT, false, Set.of());
    mockMvc
        .perform(
            get("/jobs/capabilities")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, noGrantCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.scope").value("TENANT"))
        .andExpect(jsonPath("$.canView").value(false))
        .andExpect(jsonPath("$.canCreate").value(false));

    // InvalidQueryException maps to 400 with stable messageKey.
    when(jobService.list(any(), any())).thenThrow(new InvalidQueryException("此字段或操作未开放查询"));
    mockMvc
        .perform(get("/jobs").param("payload", "equals:x"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_QUERY"))
        .andExpect(jsonPath("$.messageKey").value("scheduler.error.jobInvalid"));
  }

  private static AuthorizationContext context(
      final AuthorizationScopeType scope, final boolean admin, final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("tester");
    ctx.setScopeType(scope);
    ctx.setIsAdministrator(admin);
    ctx.setResources(resources);
    if (scope == AuthorizationScopeType.TENANT) {
      ctx.setAttributes(Map.of("X-Tenant-Id", "t-1"));
    }
    return ctx;
  }

  private static ScheduledJobView sampleJob(final String id) {
    return new ScheduledJobView(
        id,
        SchedulerScope.PLATFORM,
        null,
        "daily-sync",
        "每日同步",
        "desc",
        "scheduler",
        null,
        null,
        ScheduledJobHandlerType.PLATFORM_BUILTIN,
        Map.of("taskKey", "scheduler.heartbeat.ping"),
        new ScheduleRuleSpec(
            ScheduleMode.INTERVAL, null, null, 60, "Asia/Shanghai", null, HolidayPolicy.RUN, null,
            null),
        3,
        30,
        5,
        0,
        ScheduledJobStatus.ACTIVE,
        NOW.plusSeconds(60),
        NOW,
        ExecutionStatus.SUCCEEDED,
        null,
        "admin",
        NOW,
        NOW);
  }

  private static ScheduledJobExecutionView sampleExecution(final String id, final String jobId) {
    return new ScheduledJobExecutionView(
        id,
        jobId,
        SchedulerScope.PLATFORM,
        null,
        "每日同步",
        ScheduledJobHandlerType.PLATFORM_BUILTIN,
        "MANUAL",
        NOW,
        NOW,
        NOW.plusMillis(120),
        120L,
        1,
        ExecutionStatus.SUCCEEDED,
        "ok",
        null,
        "node-1",
        "admin");
  }
}
