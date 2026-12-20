package org.simplepoint.plugin.ai.agent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.entity.AiToolDefinitionEntity;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolPolicyPatchCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolSaveCommand;
import org.simplepoint.plugin.ai.agent.repository.AiToolDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchResult;
import org.simplepoint.plugin.ai.mcp.api.entity.AiMcpServerDefinition;
import org.simplepoint.plugin.ai.mcp.api.service.AiMcpServerDefinitionService;
import org.simplepoint.plugin.ai.mcp.api.service.PlatformMcpService;
import org.simplepoint.plugin.ai.runtime.api.entity.AiRuntimeWorkload;
import org.simplepoint.plugin.ai.runtime.api.model.RuntimeWorkloadStatus;
import org.simplepoint.plugin.ai.runtime.api.model.RuntimeWorkloadSubmitRequest;
import org.simplepoint.plugin.ai.runtime.api.service.AiRuntimeWorkloadService;
import org.simplepoint.plugin.app.form.api.service.AppAiToolPort;
import org.simplepoint.plugin.content.api.service.ContentAiToolPort;
import org.simplepoint.plugin.dna.federation.api.service.DnaAiToolPort;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;

/** Tests for all 6 tool executors, SSRF hardening, CRUD, and policy overrides. */
class AiToolRegistryServiceImplTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private AiToolDefinitionRepository repository;
  private AiAgentActorSupport actorSupport;
  private PlatformMcpService platformMcp;
  private AiKnowledgeSyncPort knowledgePort;
  private ContentAiToolPort contentPort;
  private AppAiToolPort appPort;
  private DnaAiToolPort dnaPort;
  private WorkflowAiToolPort workflowPort;
  private AiMcpServerDefinitionService mcpServerService;
  private AiRuntimeWorkloadService workloadService;
  private AiToolRegistryServiceImpl service;
  private HttpServer httpServer;

  @BeforeEach
  void setUp() {
    repository = mock(AiToolDefinitionRepository.class);
    actorSupport = mock(AiAgentActorSupport.class);
    platformMcp = mock(PlatformMcpService.class);
    knowledgePort = mock(AiKnowledgeSyncPort.class);
    contentPort = mock(ContentAiToolPort.class);
    appPort = mock(AppAiToolPort.class);
    dnaPort = mock(DnaAiToolPort.class);
    workflowPort = mock(WorkflowAiToolPort.class);
    mcpServerService = mock(AiMcpServerDefinitionService.class);
    workloadService = mock(AiRuntimeWorkloadService.class);

    AiAgentActorSupport.Actor actor =
        new AiAgentActorSupport.Actor(
            "user-1",
            "Alice",
            "TENANT",
            "tenant-a",
            "ctx-1",
            false,
            Set.of(
                "ai.workbench.tools.manage",
                "ai.workbench.tools.call",
                "ai.assistant.view",
                "content.policies.view",
                "dna.federation.sql-console.execute"));
    when(actorSupport.requireActor()).thenReturn(actor);
    when(repository.findVisibleForScope("tenant-a")).thenReturn(List.of());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    service =
        new AiToolRegistryServiceImpl(
            repository,
            actorSupport,
            providerOf(platformMcp),
            providerOf(knowledgePort),
            providerOf(contentPort),
            providerOf(appPort),
            providerOf(dnaPort),
            providerOf(workflowPort),
            providerOf(mcpServerService),
            providerOf(workloadService));
  }

  @AfterEach
  void tearDown() {
    if (httpServer != null) {
      httpServer.stop(0);
    }
  }

  @Test
  void executesBuiltInWorkflowAppActionKnowledgeAndDnaTools() {
    when(workflowPort.listStartableDefinitions("tenant-a", "user-1", "报销", 10))
        .thenReturn(List.of(Map.of("key", "expense_approval", "name", "费用报销")));
    when(workflowPort.listMyPendingTasks("tenant-a", "user-1", 5))
        .thenReturn(List.of(Map.of("taskId", "t-1", "name", "部门主管审批")));
    when(workflowPort.startProcessByKey(
            eq("tenant-a"), eq("user-1"), eq("expense_approval"), eq("BIZ-1"), eq("差旅报销"), any()))
        .thenReturn(Map.of("processInstanceId", "pi-100", "status", "RUNNING"));
    when(workflowPort.getProcessInstanceStatus("tenant-a", "user-1", "pi-100"))
        .thenReturn(Map.of("processInstanceId", "pi-100", "status", "RUNNING"));

    when(appPort.listExternalActions("tenant-a", "user-1", "ctx-1", "sync", 10))
        .thenReturn(List.of(Map.of("actionKey", "crm.sync_customer", "name", "同步客户")));
    when(appPort.invokeExternalAction(
            eq("tenant-a"), eq("user-1"), eq("ctx-1"), eq("crm.sync_customer"), any()))
        .thenReturn(Map.of("ok", true, "synced", 3));

    when(knowledgePort.searchScoped(any()))
        .thenReturn(new ScopedSearchResult("差旅", List.of()));
    when(dnaPort.previewReadonlySql(
            "tenant-a", "user-1", "ctx-1", "cat-1", "SELECT 1", null, 10))
        .thenReturn(Map.of("rows", List.of(Map.of("c1", 1))));

    Map<String, Object> defs =
        service.executeTool("workflow_list_definitions", Map.of("keyword", "报销", "limit", 10));
    assertEquals(1, defs.get("count"));

    Map<String, Object> tasks =
        service.executeTool("workflow_my_pending_tasks", Map.of("limit", 5));
    assertEquals(1, tasks.get("count"));

    Map<String, Object> started =
        service.executeTool(
            "workflow_start_process",
            Map.of(
                "definitionKey", "expense_approval",
                "businessKey", "BIZ-1",
                "title", "差旅报销",
                "variables", Map.of("amount", 1200)));
    assertEquals("pi-100", started.get("processInstanceId"));

    Map<String, Object> status =
        service.executeTool("workflow_instance_status", Map.of("processInstanceId", "pi-100"));
    assertEquals("RUNNING", status.get("status"));

    Map<String, Object> actions =
        service.executeTool("app_list_actions", Map.of("keyword", "sync", "limit", 10));
    assertEquals(1, actions.get("count"));

    Map<String, Object> invoked =
        service.executeTool(
            "app_invoke_action",
            Map.of("actionKey", "crm.sync_customer", "payload", Map.of("id", "C-1")));
    assertEquals(true, invoked.get("ok"));

    Map<String, Object> kbRes = service.executeTool("knowledge_search", Map.of("query", "差旅"));
    assertEquals(0, kbRes.get("count"));

    Map<String, Object> sqlRes =
        service.executeTool(
            "dna_preview_readonly_sql",
            Map.of("catalogCode", "cat-1", "sql", "SELECT 1;", "maxRows", 10));
    assertTrue(sqlRes.containsKey("rows"));

    // Mutating SQL must be blocked.
    AiAgentException sqlBlocked =
        assertThrows(
            AiAgentException.class,
            () ->
                service.executeTool(
                    "dna_preview_readonly_sql",
                    Map.of("catalogCode", "cat-1", "sql", "DELETE FROM users")));
    assertEquals(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST.name(), sqlBlocked.code());
  }

  @Test
  void executesCustomHttpToolWithLocalServerAndBlocksSsrfByDefault() throws IOException {
    AtomicReference<String> receivedBody = new AtomicReference<>();
    AtomicReference<String> receivedHeader = new AtomicReference<>();
    httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    httpServer.createContext(
        "/hook",
        exchange -> {
          receivedHeader.set(exchange.getRequestHeaders().getFirst("X-Custom-Header"));
          receivedBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          byte[] bytes = "{\"accepted\":true}".getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    httpServer.start();
    String url = "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/hook";

    // Blocked by SSRF when allowPrivateNetwork is omitted/false.
    AiToolDefinitionEntity ssrfTool =
        customTool(
            "http_ssrf",
            "HTTP",
            "{\"url\":\"" + url + "\",\"method\":\"POST\"}");
    when(repository.findVisibleForScope("tenant-a")).thenReturn(List.of(ssrfTool));
    AiAgentException blocked =
        assertThrows(
            AiAgentException.class,
            () -> service.executeTool("http_ssrf", Map.of("k", "v")));
    assertEquals(AiAgentErrorCode.AI_AGENT_TOOL_DENIED.name(), blocked.code());

    // Succeeds when allowPrivateNetwork is explicitly enabled.
    AiToolDefinitionEntity allowedTool =
        customTool(
            "http_ok",
            "HTTP",
            "{\"url\":\""
                + url
                + "\",\"method\":\"POST\",\"allowPrivateNetwork\":true,"
                + "\"headers\":{\"X-Custom-Header\":\"hello\"}}");
    when(repository.findVisibleForScope("tenant-a")).thenReturn(List.of(allowedTool));

    Map<String, Object> result = service.executeTool("http_ok", Map.of("orderId", "ORD-9"));
    assertEquals(200, result.get("statusCode"));
    assertEquals("{\"accepted\":true}", result.get("body"));
    assertEquals("hello", receivedHeader.get());
    assertTrue(receivedBody.get().contains("ORD-9"));
  }

  @Test
  void executesCustomMcpToolViaJsonRpcAndEnforcesSsrfAndTenantScope() throws IOException {
    AtomicReference<String> receivedRpc = new AtomicReference<>();
    httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    httpServer.createContext(
        "/mcp",
        exchange -> {
          receivedRpc.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          byte[] bytes =
              ("{\"jsonrpc\":\"2.0\",\"id\":\"1\",\"result\":"
                      + "{\"content\":[{\"type\":\"text\",\"text\":\"weather: sunny\"}],"
                      + "\"isError\":false}}")
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    httpServer.start();
    String endpoint = "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/mcp";

    AiMcpServerDefinition server = new AiMcpServerDefinition();
    server.setId("mcp-srv-1");
    server.setName("Weather MCP");
    server.setScopeType(AiResourceScope.TENANT);
    server.setTenantId("tenant-a");
    server.setEnabled(true);
    server.setEndpointUrl(endpoint);
    server.setAllowPrivateNetwork(true);
    when(mcpServerService.findActiveById("mcp-srv-1")).thenReturn(Optional.of(server));

    AiToolDefinitionEntity mcpTool =
        customTool(
            "mcp_weather",
            "MCP",
            "{\"mcpServerId\":\"mcp-srv-1\",\"mcpToolName\":\"get_weather\"}");
    when(repository.findVisibleForScope("tenant-a")).thenReturn(List.of(mcpTool));

    Map<String, Object> result = service.executeTool("mcp_weather", Map.of("city", "Beijing"));
    assertEquals("mcp-srv-1", result.get("mcpServerId"));
    assertEquals("get_weather", result.get("mcpToolName"));
    assertEquals(200, result.get("statusCode"));
    assertEquals(false, result.get("isError"));

    JsonNode sentJson = MAPPER.readTree(receivedRpc.get());
    assertEquals("2.0", sentJson.path("jsonrpc").asText());
    assertEquals("tools/call", sentJson.path("method").asText());
    assertEquals("get_weather", sentJson.path("params").path("name").asText());
    assertEquals("Beijing", sentJson.path("params").path("arguments").path("city").asText());

    // Foreign tenant MCP server must be rejected.
    server.setTenantId("tenant-b");
    AiAgentException denied =
        assertThrows(
            AiAgentException.class,
            () -> service.executeTool("mcp_weather", Map.of("city", "Beijing")));
    assertEquals(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED.name(), denied.code());

    // Private network disabled on MCP server -> SSRF rejected.
    server.setTenantId("tenant-a");
    server.setAllowPrivateNetwork(false);
    AiAgentException ssrf =
        assertThrows(
            AiAgentException.class,
            () -> service.executeTool("mcp_weather", Map.of("city", "Beijing")));
    assertEquals(AiAgentErrorCode.AI_AGENT_TOOL_DENIED.name(), ssrf.code());
  }

  @Test
  void executesCustomWorkflowAppActionAndSandboxTools() {
    AiToolDefinitionEntity wfTool =
        customTool(
            "wf_leave",
            "WORKFLOW",
            "{\"workflowDefinitionKey\":\"hr_leave\","
                + "\"titleTemplate\":\"请假申请-{{applicant}}\","
                + "\"defaultVariables\":{\"source\":\"ai\"}}");
    AiToolDefinitionEntity appTool =
        customTool(
            "app_notify",
            "APP_ACTION",
            "{\"actionKey\":\"erp.push_po\",\"defaultPayload\":{\"channel\":\"erp\"}}");
    AiToolDefinitionEntity sandboxTool =
        customTool(
            "sbx_python",
            "SANDBOX",
            "{\"poolId\":\"pool-py-1\",\"imageReference\":\"ghcr.io/simplepoint/py:3.12\","
                + "\"command\":\"python3\",\"args\":[\"-c\",\"print(1)\"],\"networkMode\":\"none\"}");
    when(repository.findVisibleForScope("tenant-a"))
        .thenReturn(List.of(wfTool, appTool, sandboxTool));

    when(workflowPort.startProcessByKey(
            eq("tenant-a"), eq("user-1"), eq("hr_leave"), eq("LEAVE-1"), eq("请假申请-Alice"), any()))
        .thenReturn(Map.of("processInstanceId", "pi-leave-1"));
    Map<String, Object> wfRes =
        service.executeTool(
            "wf_leave", Map.of("applicant", "Alice", "businessKey", "LEAVE-1", "days", 2));
    assertEquals("pi-leave-1", wfRes.get("processInstanceId"));

    when(appPort.invokeExternalAction(
            eq("tenant-a"), eq("user-1"), eq("ctx-1"), eq("erp.push_po"), any()))
        .thenReturn(Map.of("status", "PUSHED"));
    Map<String, Object> appRes = service.executeTool("app_notify", Map.of("poNo", "PO-88"));
    assertEquals("PUSHED", appRes.get("status"));

    AiRuntimeWorkload submitted = new AiRuntimeWorkload();
    submitted.setId("wl-99");
    submitted.setExecutionId("tool-exec-1");
    submitted.setPoolId("pool-py-1");
    submitted.setServerId("pool-py-1");
    submitted.setImageReference("ghcr.io/simplepoint/py:3.12");
    submitted.setStatus(RuntimeWorkloadStatus.PENDING);
    submitted.setDeadlineAt(Instant.parse("2026-12-20T12:00:00Z"));
    when(workloadService.submit(any(RuntimeWorkloadSubmitRequest.class))).thenReturn(submitted);

    Map<String, Object> sbxRes = service.executeTool("sbx_python", Map.of("x", 42));
    assertEquals("wl-99", sbxRes.get("workloadId"));
    assertEquals("PENDING", sbxRes.get("status"));
    assertEquals("pool-py-1", sbxRes.get("poolId"));
    assertEquals("python3", sbxRes.get("command"));

    ArgumentCaptor<RuntimeWorkloadSubmitRequest> reqCaptor =
        ArgumentCaptor.forClass(RuntimeWorkloadSubmitRequest.class);
    verify(workloadService).submit(reqCaptor.capture());
    assertEquals("pool-py-1", reqCaptor.getValue().serverId());
    assertEquals("ghcr.io/simplepoint/py:3.12", reqCaptor.getValue().imageReference());
    assertEquals("none", reqCaptor.getValue().networkMode());
  }

  @Test
  void supportsCrudPolicyOverridesAndFiltering() {
    var caps = service.capabilities();
    assertTrue(caps.canManage());
    assertTrue(caps.canExecute());

    when(repository.findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
            "TENANT", "tenant-a", "custom_wf"))
        .thenReturn(Optional.empty());
    var created =
        service.create(
            new ToolSaveCommand(
                "custom_wf",
                "自定义工作流",
                "触发审批",
                "WORKFLOW",
                "WORKFLOW",
                "WRITE",
                "HITL_CONFIRM",
                null,
                "{\"workflowDefinitionKey\":\"demo\"}",
                null,
                45,
                true));
    assertEquals("custom_wf", created.code());
    assertEquals("WORKFLOW", created.sourceType());
    assertEquals("HITL_CONFIRM", created.confirmationPolicy());

    // Built-in policy override clones into tenant scope.
    when(repository.findByIdAndDeletedAtIsNull("builtin:workflow_start_process"))
        .thenReturn(Optional.empty());
    when(repository.findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
            "TENANT", "tenant-a", "workflow_start_process"))
        .thenReturn(Optional.empty());
    var patched =
        service.updatePolicy(
            "builtin:workflow_start_process", new ToolPolicyPatchCommand("AUTO", true));
    assertEquals("workflow_start_process", patched.code());
    assertEquals("AUTO", patched.confirmationPolicy());

    // Page & filtering work over built-in catalog.
    var page = service.page(Map.of("category", "WORKFLOW"), PageRequest.of(0, 50));
    assertTrue(page.totalElements() >= 4);
    assertTrue(page.content().stream().allMatch(t -> "WORKFLOW".equals(t.category())));

    // DENY blocks execution.
    AiToolDefinitionEntity deniedEntity = customTool("blocked_tool", "HTTP", "{}");
    deniedEntity.setConfirmationPolicy("DENY");
    when(repository.findVisibleForScope("tenant-a")).thenReturn(List.of(deniedEntity));
    assertThrows(
        AiAgentException.class, () -> service.executeTool("blocked_tool", Map.of()));

    // Delete custom tool succeeds; delete builtin fails.
    AiToolDefinitionEntity customEntity = customTool("del_tool", "HTTP", "{}");
    when(repository.findByIdAndDeletedAtIsNull("del-1")).thenReturn(Optional.of(customEntity));
    service.delete("del-1");
    assertFalse(customEntity.getDeletedAt() == null);

    AiToolDefinitionEntity builtinEntity = customTool("workflow_list_definitions", "PLATFORM_BUILTIN", null);
    builtinEntity.setBuiltin(true);
    when(repository.findByIdAndDeletedAtIsNull("bi-1")).thenReturn(Optional.of(builtinEntity));
    assertThrows(AiAgentException.class, () -> service.delete("bi-1"));
  }

  private static AiToolDefinitionEntity customTool(
      final String code, final String sourceType, final String configJson) {
    AiToolDefinitionEntity entity = new AiToolDefinitionEntity();
    entity.setId("tool-" + code);
    entity.setScopeType("TENANT");
    entity.setTenantId("tenant-a");
    entity.setCode(code);
    entity.setName(code);
    entity.setSourceType(sourceType);
    entity.setCategory("CUSTOM");
    entity.setRiskLevel("READ");
    entity.setConfirmationPolicy("AUTO");
    entity.setInputSchemaJson("{\"type\":\"object\",\"properties\":{}}");
    entity.setExecutionConfigJson(configJson);
    entity.setTimeoutSeconds(15);
    entity.setEnabled(true);
    entity.setBuiltin(false);
    entity.setCreatedAt(Instant.now());
    entity.setUpdatedAt(Instant.now());
    return entity;
  }

  private static <T> ObjectProvider<T> providerOf(final T instance) {
    @SuppressWarnings("unchecked")
    ObjectProvider<T> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(instance);
    return provider;
  }
}
