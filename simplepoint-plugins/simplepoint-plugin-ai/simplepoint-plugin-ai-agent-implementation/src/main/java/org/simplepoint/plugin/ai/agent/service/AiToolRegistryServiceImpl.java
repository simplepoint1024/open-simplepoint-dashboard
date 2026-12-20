package org.simplepoint.plugin.ai.agent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.entity.AiToolDefinitionEntity;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolPolicyPatchCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolView;
import org.simplepoint.plugin.ai.agent.api.service.AiToolRegistryService;
import org.simplepoint.plugin.ai.agent.repository.AiToolDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchResult;
import org.simplepoint.plugin.ai.mcp.api.entity.AiMcpServerDefinition;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolCallResult;
import org.simplepoint.plugin.ai.mcp.api.service.AiMcpServerDefinitionService;
import org.simplepoint.plugin.ai.mcp.api.service.PlatformMcpService;
import org.simplepoint.plugin.ai.runtime.api.entity.AiRuntimeWorkload;
import org.simplepoint.plugin.ai.runtime.api.model.RuntimeWorkloadSubmitRequest;
import org.simplepoint.plugin.ai.runtime.api.service.AiRuntimeWorkloadService;
import org.simplepoint.plugin.app.form.api.service.AppAiToolPort;
import org.simplepoint.plugin.content.api.service.ContentAiToolPort;
import org.simplepoint.plugin.dna.federation.api.service.DnaAiToolPort;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unified AI Tool Registry aggregating platform cross-service tools (Content, APP, DNA, Workflow,
 * Knowledge, Platform MCP) and custom HTTP, MCP, WORKFLOW, APP_ACTION, and SANDBOX executors with
 * per-tool confirmation policy governance.
 */
@Service
public class AiToolRegistryServiceImpl implements AiToolRegistryService {

  private static final Set<String> SOURCE_TYPES =
      Set.of("PLATFORM_BUILTIN", "MCP", "HTTP", "WORKFLOW", "APP_ACTION", "SANDBOX");
  private static final Set<String> RISK_LEVELS = Set.of("READ", "WRITE", "DESTRUCTIVE");
  private static final Set<String> CONFIRM_POLICIES = Set.of("AUTO", "HITL_CONFIRM", "DENY");
  private static final Set<String> ALLOWED_HTTP_METHODS =
      Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
  private static final int MAX_HTTP_RESPONSE_BYTES = 256 * 1024;
  private static final long DEFAULT_SANDBOX_MEMORY_BYTES = 256L * 1024 * 1024;
  private static final long DEFAULT_SANDBOX_NANO_CPUS = 500_000_000L;
  private static final long DEFAULT_SANDBOX_PIDS_LIMIT = 128L;
  private static final String DEFAULT_SANDBOX_IMAGE = "ghcr.io/simplepoint/sandbox-runner:latest";
  private static final Pattern TEMPLATE_VAR = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");
  private static final Pattern MUTATING_SQL =
      Pattern.compile(
          "\\b(INSERT|UPDATE|DELETE|MERGE|UPSERT|DROP|ALTER|CREATE|TRUNCATE|GRANT|REVOKE|COPY|EXECUTE|CALL)\\b",
          Pattern.CASE_INSENSITIVE);
  private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

  private final AiToolDefinitionRepository repository;
  private final AiAgentActorSupport actorSupport;
  private final ObjectProvider<PlatformMcpService> platformMcpProvider;
  private final ObjectProvider<AiKnowledgeSyncPort> knowledgeSyncProvider;
  private final ObjectProvider<ContentAiToolPort> contentToolProvider;
  private final ObjectProvider<AppAiToolPort> appToolProvider;
  private final ObjectProvider<DnaAiToolPort> dnaToolProvider;
  private final ObjectProvider<WorkflowAiToolPort> workflowToolProvider;
  private final ObjectProvider<AiMcpServerDefinitionService> mcpServerServiceProvider;
  private final ObjectProvider<AiRuntimeWorkloadService> runtimeWorkloadProvider;

  /** Creates the unified AI tool registry service with all cross-domain tool ports. */
  @Autowired
  public AiToolRegistryServiceImpl(
      final AiToolDefinitionRepository repository,
      final AiAgentActorSupport actorSupport,
      final ObjectProvider<PlatformMcpService> platformMcpProvider,
      final ObjectProvider<AiKnowledgeSyncPort> knowledgeSyncProvider,
      final ObjectProvider<ContentAiToolPort> contentToolProvider,
      final ObjectProvider<AppAiToolPort> appToolProvider,
      final ObjectProvider<DnaAiToolPort> dnaToolProvider,
      final ObjectProvider<WorkflowAiToolPort> workflowToolProvider,
      final ObjectProvider<AiMcpServerDefinitionService> mcpServerServiceProvider,
      final ObjectProvider<AiRuntimeWorkloadService> runtimeWorkloadProvider) {
    this.repository = repository;
    this.actorSupport = actorSupport;
    this.platformMcpProvider = platformMcpProvider;
    this.knowledgeSyncProvider = knowledgeSyncProvider;
    this.contentToolProvider = contentToolProvider;
    this.appToolProvider = appToolProvider;
    this.dnaToolProvider = dnaToolProvider;
    this.workflowToolProvider = workflowToolProvider;
    this.mcpServerServiceProvider = mcpServerServiceProvider;
    this.runtimeWorkloadProvider = runtimeWorkloadProvider;
  }

  @Override
  public AiWorkbenchCapabilitiesView capabilities() {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    boolean manage = actor.hasAuthority("ai.workbench.tools.manage");
    return new AiWorkbenchCapabilitiesView(
        actor.scopeType(),
        actor.tenantId(),
        manage,
        manage,
        manage,
        manage,
        actor.hasAuthority("ai.workbench.tools.call") || actor.hasAuthority("ai.assistant.view"));
  }

  @Override
  @Transactional(readOnly = true)
  public AiPageView<ToolView> page(final Map<String, String> query, final Pageable pageable) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    List<ToolView> all = mergeVisibleTools(actor, true);
    List<ToolView> filtered = filterTools(all, query);
    return AiAgentActorSupport.slicePage(filtered, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public List<ToolView> listAllAuthorized() {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    return mergeVisibleTools(actor, false).stream()
        .filter(ToolView::enabled)
        .filter(t -> !"DENY".equalsIgnoreCase(t.confirmationPolicy()))
        .filter(t -> actor.hasAuthority(t.requiredAuthority()))
        .toList();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public ToolView create(final ToolSaveCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.tools.manage");
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "工具配置不能为空");
    }
    String code = validateToolCode(command.code());
    repository
        .findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
            actor.scopeType(), actor.tenantId(), code)
        .ifPresent(
            existing -> {
              throw new AiAgentException(
                  AiAgentErrorCode.AI_AGENT_CONFLICT, "工具编码已存在: " + code);
            });
    AiToolDefinitionEntity entity = new AiToolDefinitionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(actor.scopeType());
    entity.setTenantId(actor.tenantId());
    entity.setCode(code);
    applyFields(entity, command);
    entity.setBuiltin(false);
    entity.setCreatedBy(actor.userId());
    entity.setCreatedByName(actor.displayName());
    Instant now = Instant.now();
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    return toView(repository.save(entity));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public ToolView update(final String id, final ToolSaveCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.tools.manage");
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "工具配置不能为空");
    }
    if (id.startsWith("builtin:")) {
      String code = id.substring("builtin:".length());
      return updatePolicy(
          code, new ToolPolicyPatchCommand(command.confirmationPolicy(), command.enabled()));
    }
    AiToolDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
    if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
    }
    applyFields(entity, command);
    entity.setUpdatedAt(Instant.now());
    return toView(repository.save(entity));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public ToolView updatePolicy(final String codeOrId, final ToolPolicyPatchCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.tools.manage");
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "策略更新不能为空");
    }
    String cleanKey = codeOrId == null ? "" : codeOrId.trim();
    String lookupCode =
        cleanKey.startsWith("builtin:") ? cleanKey.substring("builtin:".length()) : cleanKey;

    AiToolDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(cleanKey)
            .or(
                () ->
                    repository.findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
                        actor.scopeType(), actor.tenantId(), lookupCode))
            .orElse(null);

    if (entity == null) {
      final ToolView builtin =
          AiBuiltinOrchestrationCatalog.builtInTools().stream()
              .filter(t -> t.code().equals(lookupCode))
              .findFirst()
              .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
      entity = new AiToolDefinitionEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setScopeType(actor.scopeType());
      entity.setTenantId(actor.tenantId());
      entity.setCode(builtin.code());
      entity.setName(builtin.name());
      entity.setDescription(builtin.description());
      entity.setSourceType(builtin.sourceType());
      entity.setCategory(builtin.category());
      entity.setRiskLevel(builtin.riskLevel());
      entity.setConfirmationPolicy(builtin.confirmationPolicy());
      entity.setInputSchemaJson(builtin.inputSchemaJson());
      entity.setRequiredAuthority(builtin.requiredAuthority());
      entity.setTimeoutSeconds(builtin.timeoutSeconds());
      entity.setEnabled(builtin.enabled());
      entity.setBuiltin(true);
      entity.setCreatedBy(actor.userId());
      entity.setCreatedByName(actor.displayName());
      Instant now = Instant.now();
      entity.setCreatedAt(now);
      entity.setUpdatedAt(now);
    } else if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      // Clone a tenant-level governance override for a SYSTEM-owned tool.
      AiToolDefinitionEntity override = new AiToolDefinitionEntity();
      override.setId(UUID.randomUUID().toString());
      override.setScopeType(actor.scopeType());
      override.setTenantId(actor.tenantId());
      override.setCode(entity.getCode());
      override.setName(entity.getName());
      override.setDescription(entity.getDescription());
      override.setSourceType(entity.getSourceType());
      override.setCategory(entity.getCategory());
      override.setRiskLevel(entity.getRiskLevel());
      override.setConfirmationPolicy(entity.getConfirmationPolicy());
      override.setInputSchemaJson(entity.getInputSchemaJson());
      override.setExecutionConfigJson(entity.getExecutionConfigJson());
      override.setRequiredAuthority(entity.getRequiredAuthority());
      override.setTimeoutSeconds(entity.getTimeoutSeconds());
      override.setEnabled(entity.isEnabled());
      override.setBuiltin(entity.isBuiltin());
      override.setCreatedBy(actor.userId());
      override.setCreatedByName(actor.displayName());
      Instant now = Instant.now();
      override.setCreatedAt(now);
      override.setUpdatedAt(now);
      entity = override;
    }

    if (command.confirmationPolicy() != null && !command.confirmationPolicy().isBlank()) {
      entity.setConfirmationPolicy(
          AiAgentActorSupport.normalizeEnum(
              command.confirmationPolicy(), CONFIRM_POLICIES, entity.getConfirmationPolicy()));
    }
    if (command.enabled() != null) {
      entity.setEnabled(command.enabled());
    }
    entity.setUpdatedAt(Instant.now());
    return toView(repository.save(entity));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void delete(final String id) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.tools.manage");
    AiToolDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
    if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
    }
    if (entity.isBuiltin()) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "平台内置工具不可删除，可通过停用或策略禁止调用");
    }
    entity.setDeletedAt(Instant.now());
    entity.setUpdatedAt(Instant.now());
    repository.save(entity);
  }

  /**
   * Executes an authorized tool across all 6 source types strictly outside {@code @Transactional}
   * so outbound HTTP, MCP JSON-RPC, workflow RPC, APP RPC, and sandbox calls never hold DB locks.
   */
  @Override
  public Map<String, Object> executeTool(
      final String toolCode, final Map<String, Object> arguments) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    ToolView tool =
        mergeVisibleTools(actor, false).stream()
            .filter(t -> t.code().equals(toolCode))
            .findFirst()
            .orElseThrow(
                () ->
                    new AiAgentException(
                        AiAgentErrorCode.AI_AGENT_NOT_FOUND, "工具不存在: " + toolCode));
    if (!tool.enabled() || "DENY".equalsIgnoreCase(tool.confirmationPolicy())) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_TOOL_DENIED, "工具已被策略禁用: " + tool.code());
    }
    if (!actor.hasAuthority(tool.requiredAuthority())) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_TOOL_DENIED, "缺少调用工具所需权限: " + tool.requiredAuthority());
    }

    Map<String, Object> args = arguments == null ? Map.of() : arguments;
    String sourceType =
        tool.sourceType() == null ? "PLATFORM_BUILTIN" : tool.sourceType().toUpperCase(Locale.ROOT);
    return switch (sourceType) {
      case "PLATFORM_BUILTIN" -> executeBuiltInTool(tool.code(), args, actor);
      case "HTTP" -> executeCustomHttpTool(tool, args);
      case "MCP" -> executeMcpTool(tool, args, actor);
      case "WORKFLOW" -> executeWorkflowTool(tool, args, actor);
      case "APP_ACTION" -> executeAppActionTool(tool, args, actor);
      case "SANDBOX" -> executeSandboxTool(tool, args);
      default ->
          throw new AiAgentException(
              AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "不支持的工具来源类型: " + sourceType);
    };
  }

  private Map<String, Object> executeBuiltInTool(
      final String code,
      final Map<String, Object> args,
      final AiAgentActorSupport.Actor actor) {
    return switch (code) {
      case "platform_workspace_context",
          "platform_ai_models_list",
          "platform_ai_billing_summary",
          "platform_ai_quota_status" -> {
        PlatformMcpService mcp = platformMcpProvider.getIfAvailable();
        if (mcp == null) {
          yield Map.of("error", "Platform MCP service unavailable");
        }
        PlatformToolCallResult res = mcp.callTool(code, args);
        yield res.structuredContent() != null ? res.structuredContent() : Map.of("ok", true);
      }
      case "content_search_announcements" -> {
        ContentAiToolPort port = requirePort(contentToolProvider.getIfAvailable(), "企业内容服务");
        List<Map<String, Object>> rows =
            port.searchAnnouncements(
                actor.tenantId(), actor.userId(), str(args.get("keyword")), intVal(args.get("limit"), 8));
        yield Map.of("count", rows.size(), "announcements", rows);
      }
      case "content_search_policies" -> {
        ContentAiToolPort port = requirePort(contentToolProvider.getIfAvailable(), "企业内容服务");
        List<Map<String, Object>> rows =
            port.searchEffectivePolicies(
                actor.tenantId(),
                actor.userId(),
                str(args.get("keyword")),
                str(args.get("category")),
                intVal(args.get("limit"), 8));
        yield Map.of("count", rows.size(), "policies", rows);
      }
      case "content_search_news" -> {
        ContentAiToolPort port = requirePort(contentToolProvider.getIfAvailable(), "企业内容服务");
        List<Map<String, Object>> rows =
            port.searchNews(
                actor.tenantId(),
                str(args.get("keyword")),
                str(args.get("channel")),
                intVal(args.get("limit"), 8));
        yield Map.of("count", rows.size(), "news", rows);
      }
      case "knowledge_search" -> {
        AiKnowledgeSyncPort port = requirePort(knowledgeSyncProvider.getIfAvailable(), "AI 知识库服务");
        String query = str(args.get("query"));
        String kbCode = str(args.get("knowledgeBaseCode"));
        List<String> kbIds = stringList(args.get("knowledgeBaseIds"));
        if ((kbIds == null || kbIds.isEmpty()) && kbCode == null) {
          kbCode = "enterprise-policies";
        }
        ScopedSearchResult res =
            port.searchScoped(
                new ScopedSearchCommand(
                    actor.tenantId(), kbIds, kbCode, query, intVal(args.get("topK"), 6)));
        yield Map.of("query", res.query(), "count", res.hits().size(), "hits", res.hits());
      }
      case "app_list_pages" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        List<Map<String, Object>> rows =
            port.listAuthorizedPages(
                actor.tenantId(),
                actor.userId(),
                actor.contextId(),
                str(args.get("keyword")),
                intVal(args.get("limit"), 20));
        yield Map.of("count", rows.size(), "pages", rows);
      }
      case "app_get_page_schema" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        yield port.getPageFormSchema(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "applicationId"),
            requireArg(args, "pageId"));
      }
      case "app_query_records" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        yield port.queryRecords(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "applicationId"),
            requireArg(args, "pageId"),
            str(args.get("keyword")),
            intVal(args.get("limit"), 20));
      }
      case "app_aggregate_records" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        yield port.aggregateRecords(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "applicationId"),
            requireArg(args, "pageId"),
            str(args.get("groupByField")),
            str(args.get("metricField")));
      }
      case "app_submit_record" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        yield port.submitRecord(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "applicationId"),
            requireArg(args, "pageId"),
            mapArg(args.get("values")),
            Boolean.TRUE.equals(args.get("asDraft")));
      }
      case "app_get_form_designer_summary" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        yield port.getFormDesignerSummary(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "applicationId"),
            requireArg(args, "formId"));
      }
      case "app_list_actions" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        List<Map<String, Object>> rows =
            port.listExternalActions(
                actor.tenantId(),
                actor.userId(),
                actor.contextId(),
                str(args.get("keyword")),
                intVal(args.get("limit"), 20));
        yield Map.of("count", rows.size(), "actions", rows);
      }
      case "app_invoke_action" -> {
        AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
        yield port.invokeExternalAction(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "actionKey"),
            mapArg(args.get("payload")));
      }
      case "workflow_list_definitions" -> {
        WorkflowAiToolPort port = requirePort(workflowToolProvider.getIfAvailable(), "工作流审批服务");
        List<Map<String, Object>> rows =
            port.listStartableDefinitions(
                actor.tenantId(),
                actor.userId(),
                str(args.get("keyword")),
                intVal(args.get("limit"), 20));
        yield Map.of("count", rows.size(), "definitions", rows);
      }
      case "workflow_my_pending_tasks" -> {
        WorkflowAiToolPort port = requirePort(workflowToolProvider.getIfAvailable(), "工作流审批服务");
        List<Map<String, Object>> rows =
            port.listMyPendingTasks(
                actor.tenantId(), actor.userId(), intVal(args.get("limit"), 20));
        yield Map.of("count", rows.size(), "tasks", rows);
      }
      case "workflow_start_process" -> {
        WorkflowAiToolPort port = requirePort(workflowToolProvider.getIfAvailable(), "工作流审批服务");
        yield port.startProcessByKey(
            actor.tenantId(),
            actor.userId(),
            requireArg(args, "definitionKey"),
            str(args.get("businessKey")),
            str(args.get("title")),
            mapArg(args.get("variables")));
      }
      case "workflow_instance_status" -> {
        WorkflowAiToolPort port = requirePort(workflowToolProvider.getIfAvailable(), "工作流审批服务");
        yield port.getProcessInstanceStatus(
            actor.tenantId(), actor.userId(), requireArg(args, "processInstanceId"));
      }
      case "dna_list_catalogs" -> {
        DnaAiToolPort port = requirePort(dnaToolProvider.getIfAvailable(), "DNA 数据平台服务");
        List<Map<String, Object>> rows =
            port.listCatalogs(
                actor.tenantId(), actor.userId(), actor.contextId(), str(args.get("keyword")));
        yield Map.of("count", rows.size(), "catalogs", rows);
      }
      case "dna_list_views" -> {
        DnaAiToolPort port = requirePort(dnaToolProvider.getIfAvailable(), "DNA 数据平台服务");
        List<Map<String, Object>> rows =
            port.listViews(
                actor.tenantId(),
                actor.userId(),
                actor.contextId(),
                str(args.get("keyword")),
                intVal(args.get("limit"), 20));
        yield Map.of("count", rows.size(), "views", rows);
      }
      case "dna_search_assets" -> {
        DnaAiToolPort port = requirePort(dnaToolProvider.getIfAvailable(), "DNA 数据平台服务");
        List<Map<String, Object>> rows =
            port.searchDataAssets(
                actor.tenantId(),
                actor.userId(),
                actor.contextId(),
                str(args.get("keyword")),
                intVal(args.get("limit"), 20));
        yield Map.of("count", rows.size(), "assets", rows);
      }
      case "dna_list_quality_rules" -> {
        DnaAiToolPort port = requirePort(dnaToolProvider.getIfAvailable(), "DNA 数据平台服务");
        List<Map<String, Object>> rows =
            port.listQualityRules(
                actor.tenantId(),
                actor.userId(),
                actor.contextId(),
                str(args.get("keyword")),
                intVal(args.get("limit"), 20));
        yield Map.of("count", rows.size(), "rules", rows);
      }
      case "dna_preview_readonly_sql" -> {
        DnaAiToolPort port = requirePort(dnaToolProvider.getIfAvailable(), "DNA 数据平台服务");
        String sql = validateReadonlySql(requireArg(args, "sql"));
        yield port.previewReadonlySql(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "catalogCode"),
            sql,
            str(args.get("defaultSchema")),
            intVal(args.get("maxRows"), 20));
      }
      case "dna_create_quality_rule_draft" -> {
        DnaAiToolPort port = requirePort(dnaToolProvider.getIfAvailable(), "DNA 数据平台服务");
        yield port.createQualityRuleDraft(
            actor.tenantId(), actor.userId(), actor.contextId(), args);
      }
      default ->
          throw new AiAgentException(
              AiAgentErrorCode.AI_AGENT_NOT_FOUND, "未注册的工具执行器: " + code);
    };
  }

  private Map<String, Object> executeCustomHttpTool(
      final ToolView tool, final Map<String, Object> args) {
    Map<String, Object> config = AiAgentActorSupport.readMap(tool.executionConfigJson());
    String url = str(config.get("url"));
    if (url == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "自定义 HTTP 工具缺少有效 URL");
    }
    boolean allowPrivate = Boolean.TRUE.equals(config.get("allowPrivateNetwork"));
    URI uri = validateOutboundUri(url, allowPrivate, "自定义 HTTP 工具");
    String rawMethod = str(config.get("method"));
    String method = rawMethod == null ? "POST" : rawMethod.toUpperCase(Locale.ROOT);
    if (!ALLOWED_HTTP_METHODS.contains(method)) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "不支持的 HTTP 方法: " + method);
    }
    int timeoutSec = Math.max(3, Math.min(60, tool.timeoutSeconds()));
    try {
      HttpClient client =
          HttpClient.newBuilder()
              .connectTimeout(Duration.ofSeconds(Math.min(15, timeoutSec)))
              .followRedirects(HttpClient.Redirect.NEVER)
              .build();
      HttpRequest.Builder req =
          HttpRequest.newBuilder()
              .uri(uri)
              .timeout(Duration.ofSeconds(timeoutSec))
              .header("Content-Type", "application/json")
              .header("Accept", "application/json, text/plain;q=0.9");
      applyCustomHeaders(req, config.get("headers"));
      if ("GET".equals(method)) {
        req.GET();
      } else {
        req.method(method, HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(args)));
      }
      HttpResponse<InputStream> resp =
          client.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());
      String body = readBoundedBody(resp.body(), MAX_HTTP_RESPONSE_BYTES);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("statusCode", resp.statusCode());
      out.put("body", body.length() > 4000 ? body.substring(0, 4000) + "..." : body);
      return out;
    } catch (AiAgentException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "自定义 HTTP 工具调用被中断");
    } catch (Exception ex) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "自定义 HTTP 工具调用失败: " + ex.getMessage());
    }
  }

  private Map<String, Object> executeMcpTool(
      final ToolView tool,
      final Map<String, Object> args,
      final AiAgentActorSupport.Actor actor) {
    Map<String, Object> config = AiAgentActorSupport.readMap(tool.executionConfigJson());
    String mcpServerId = str(config.get("mcpServerId"));
    if (mcpServerId == null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "MCP 工具配置缺少 mcpServerId");
    }
    String mcpToolName = str(config.get("mcpToolName"));
    if (mcpToolName == null) {
      mcpToolName = tool.code();
    }
    AiMcpServerDefinitionService mcpService =
        requirePort(mcpServerServiceProvider.getIfAvailable(), "MCP 服务注册中心");
    AiMcpServerDefinition server =
        mcpService
            .findActiveById(mcpServerId)
            .orElseThrow(
                () ->
                    new AiAgentException(
                        AiAgentErrorCode.AI_AGENT_NOT_FOUND, "MCP Server 不存在或不可访问: " + mcpServerId));
    if (!Boolean.TRUE.equals(server.getEnabled())) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_TOOL_DENIED, "MCP Server 已停用: " + server.getName());
    }
    if (!isMcpServerVisibleToActor(server, actor)) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_ACCESS_DENIED, "无权访问目标 MCP Server: " + mcpServerId);
    }
    String endpointUrl = str(server.getEndpointUrl());
    if (endpointUrl == null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "MCP Server 缺少 endpointUrl");
    }
    URI uri =
        validateOutboundUri(
            endpointUrl, Boolean.TRUE.equals(server.getAllowPrivateNetwork()), "MCP Server");

    Map<String, Object> rpcParams = new LinkedHashMap<>();
    rpcParams.put("name", mcpToolName);
    rpcParams.put("arguments", args);
    Map<String, Object> rpcBody = new LinkedHashMap<>();
    rpcBody.put("jsonrpc", "2.0");
    rpcBody.put("id", UUID.randomUUID().toString());
    rpcBody.put("method", "tools/call");
    rpcBody.put("params", rpcParams);

    int timeoutSec = Math.max(5, Math.min(60, tool.timeoutSeconds()));
    try {
      HttpClient client =
          HttpClient.newBuilder()
              .connectTimeout(Duration.ofSeconds(Math.min(15, timeoutSec)))
              .followRedirects(HttpClient.Redirect.NEVER)
              .build();
      HttpRequest.Builder req =
          HttpRequest.newBuilder()
              .uri(uri)
              .timeout(Duration.ofSeconds(timeoutSec))
              .header("Content-Type", "application/json")
              .header("Accept", "application/json, text/event-stream")
              .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(rpcBody)));
      applyCustomHeaders(req, config.get("headers"));
      HttpResponse<InputStream> resp =
          client.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());
      final String rawBody = readBoundedBody(resp.body(), MAX_HTTP_RESPONSE_BYTES);
      if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
        throw new AiAgentException(
            AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED,
            "MCP Server 返回 HTTP " + resp.statusCode());
      }
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("mcpServerId", mcpServerId);
      out.put("mcpToolName", mcpToolName);
      out.put("statusCode", resp.statusCode());
      JsonNode root = MAPPER.readTree(rawBody.isBlank() ? "{}" : rawBody);
      if (root.has("error") && !root.get("error").isNull()) {
        JsonNode errNode = root.get("error");
        String errMsg = errNode.path("message").asText("MCP JSON-RPC error");
        throw new AiAgentException(
            AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "MCP 工具调用返回错误: " + errMsg);
      }
      if (root.has("result")) {
        Object parsedResult = MAPPER.convertValue(root.get("result"), Object.class);
        out.put("result", parsedResult);
        out.put("isError", root.path("result").path("isError").asBoolean(false));
      } else {
        out.put("result", rawBody.length() > 4000 ? rawBody.substring(0, 4000) + "..." : rawBody);
        out.put("isError", false);
      }
      return out;
    } catch (AiAgentException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "MCP 工具调用被中断");
    } catch (Exception ex) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "MCP 工具调用失败: " + ex.getMessage());
    }
  }

  private Map<String, Object> executeWorkflowTool(
      final ToolView tool,
      final Map<String, Object> args,
      final AiAgentActorSupport.Actor actor) {
    Map<String, Object> config = AiAgentActorSupport.readMap(tool.executionConfigJson());
    String definitionKey = str(config.get("workflowDefinitionKey"));
    if (definitionKey == null) {
      definitionKey = str(config.get("definitionKey"));
    }
    if (definitionKey == null) {
      definitionKey = str(args.get("definitionKey"));
    }
    if (definitionKey == null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "WORKFLOW 工具配置缺少 workflowDefinitionKey");
    }
    String titleTemplate = str(config.get("titleTemplate"));
    String title =
        titleTemplate != null
            ? renderTemplate(titleTemplate, args)
            : (str(args.get("title")) != null ? str(args.get("title")) : tool.name());
    String businessKey =
        str(args.get("businessKey")) != null
            ? str(args.get("businessKey"))
            : str(config.get("businessKey"));
    Map<String, Object> variables = new LinkedHashMap<>(mapArg(config.get("defaultVariables")));
    Map<String, Object> explicitVars = mapArg(args.get("variables"));
    if (!explicitVars.isEmpty()) {
      variables.putAll(explicitVars);
    } else {
      args.forEach(
          (k, v) -> {
            if (!"definitionKey".equals(k) && !"businessKey".equals(k) && !"title".equals(k)) {
              variables.put(k, v);
            }
          });
    }
    WorkflowAiToolPort port = requirePort(workflowToolProvider.getIfAvailable(), "工作流审批服务");
    return port.startProcessByKey(
        actor.tenantId(), actor.userId(), definitionKey, businessKey, title, variables);
  }

  private Map<String, Object> executeAppActionTool(
      final ToolView tool,
      final Map<String, Object> args,
      final AiAgentActorSupport.Actor actor) {
    Map<String, Object> config = AiAgentActorSupport.readMap(tool.executionConfigJson());
    String actionKey = str(config.get("actionKey"));
    if (actionKey == null) {
      actionKey = str(args.get("actionKey"));
    }
    String applicationId = str(config.get("applicationId"));
    String pageId = str(config.get("pageId"));
    if (actionKey == null && applicationId != null && pageId != null) {
      actionKey = applicationId + ":" + pageId;
    }
    if (actionKey == null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "APP_ACTION 工具配置缺少 actionKey");
    }
    Map<String, Object> payload = new LinkedHashMap<>(mapArg(config.get("defaultPayload")));
    if (applicationId != null) {
      payload.putIfAbsent("applicationId", applicationId);
    }
    if (pageId != null) {
      payload.putIfAbsent("pageId", pageId);
    }
    Map<String, Object> explicitPayload = mapArg(args.get("payload"));
    if (!explicitPayload.isEmpty()) {
      payload.putAll(explicitPayload);
    } else {
      args.forEach(
          (k, v) -> {
            if (!"actionKey".equals(k)) {
              payload.put(k, v);
            }
          });
    }
    AppAiToolPort port = requirePort(appToolProvider.getIfAvailable(), "APP 应用服务");
    return port.invokeExternalAction(
        actor.tenantId(), actor.userId(), actor.contextId(), actionKey, payload);
  }

  private Map<String, Object> executeSandboxTool(
      final ToolView tool, final Map<String, Object> args) {
    Map<String, Object> config = AiAgentActorSupport.readMap(tool.executionConfigJson());
    String poolId = str(config.get("poolId"));
    String serverId = str(config.get("serverId"));
    if (serverId == null) {
      serverId = poolId != null ? poolId : "sandbox-" + tool.code();
    }
    String imageReference = str(config.get("imageReference"));
    if (imageReference == null) {
      imageReference = DEFAULT_SANDBOX_IMAGE;
    }
    String imageDigest = str(config.get("imageDigest"));
    final String command = str(config.get("command"));
    List<String> commandArgs = stringList(config.get("args"));
    if (commandArgs == null) {
      commandArgs = List.of();
    }
    long memoryBytes = longVal(config.get("memoryBytes"), DEFAULT_SANDBOX_MEMORY_BYTES);
    long nanoCpus = longVal(config.get("nanoCpus"), DEFAULT_SANDBOX_NANO_CPUS);
    long pidsLimit = longVal(config.get("pidsLimit"), DEFAULT_SANDBOX_PIDS_LIMIT);
    long timeoutSeconds =
        Math.max(5L, Math.min(600L, longVal(config.get("timeoutSeconds"), tool.timeoutSeconds())));
    String networkMode = str(config.get("networkMode")) == null ? "none" : str(config.get("networkMode"));
    List<String> egressAllowlist = stringList(config.get("egressAllowlist"));
    List<String> secretIds = stringList(config.get("secretIds"));
    String executionId = "tool-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);

    AiRuntimeWorkloadService workloadService =
        requirePort(runtimeWorkloadProvider.getIfAvailable(), "AI 沙箱运行时服务");
    RuntimeWorkloadSubmitRequest request =
        new RuntimeWorkloadSubmitRequest(
            executionId,
            serverId,
            imageReference,
            imageDigest,
            memoryBytes,
            nanoCpus,
            pidsLimit,
            timeoutSeconds,
            networkMode,
            egressAllowlist == null ? List.of() : egressAllowlist,
            secretIds == null ? List.of() : secretIds);
    AiRuntimeWorkload submitted = workloadService.submit(request);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("workloadId", submitted.getId());
    out.put("executionId", submitted.getExecutionId() != null ? submitted.getExecutionId() : executionId);
    out.put("status", submitted.getStatus() == null ? "PENDING" : submitted.getStatus().name());
    out.put("poolId", submitted.getPoolId() != null ? submitted.getPoolId() : poolId);
    out.put("serverId", submitted.getServerId() != null ? submitted.getServerId() : serverId);
    out.put("imageReference", submitted.getImageReference());
    if (command != null) {
      out.put("command", command);
    }
    if (!commandArgs.isEmpty()) {
      out.put("args", commandArgs);
    }
    if (!args.isEmpty()) {
      out.put("inputArguments", args);
    }
    if (submitted.getDeadlineAt() != null) {
      out.put("deadlineAt", submitted.getDeadlineAt().toString());
    }
    return out;
  }

  private static boolean isMcpServerVisibleToActor(
      final AiMcpServerDefinition server, final AiAgentActorSupport.Actor actor) {
    AiResourceScope scope = server.getScopeType();
    if (scope == null || scope == AiResourceScope.SYSTEM) {
      return true;
    }
    return "TENANT".equalsIgnoreCase(actor.scopeType())
        && actor.tenantId() != null
        && Objects.equals(actor.tenantId(), server.getTenantId());
  }

  /** SSRF-hardened URI validation blocking localhost, link-local, RFC1918, CGNAT, and userinfo. */
  static URI validateOutboundUri(
      final String rawUrl, final boolean allowPrivateNetwork, final String label) {
    final URI uri;
    try {
      uri = URI.create(rawUrl.trim());
    } catch (IllegalArgumentException ex) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, label + " URL 格式无效");
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    if ((!"http".equals(scheme) && !"https".equals(scheme))
        || uri.getHost() == null
        || uri.getHost().isBlank()
        || uri.getUserInfo() != null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, label + " 仅支持不含凭证的有效 http/https 地址");
    }
    if (allowPrivateNetwork) {
      return uri;
    }
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    if ("localhost".equals(host) || host.endsWith(".localhost")) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_TOOL_DENIED, label + " 不允许访问本机或内网地址");
    }
    try {
      InetAddress[] addresses = InetAddress.getAllByName(host);
      if (addresses.length == 0) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, label + " 主机无法解析");
      }
      for (InetAddress address : addresses) {
        if (isRestrictedAddress(address)) {
          throw new AiAgentException(
              AiAgentErrorCode.AI_AGENT_TOOL_DENIED,
              label + " 解析到受限内网地址，已被 SSRF 防护拦截");
        }
      }
    } catch (UnknownHostException ex) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, label + " 主机无法解析: " + host);
    }
    return uri;
  }

  private static boolean isRestrictedAddress(final InetAddress address) {
    if (address.isAnyLocalAddress()
        || address.isLoopbackAddress()
        || address.isLinkLocalAddress()
        || address.isSiteLocalAddress()
        || address.isMulticastAddress()) {
      return true;
    }
    byte[] bytes = address.getAddress();
    if (bytes.length == 4) {
      int first = Byte.toUnsignedInt(bytes[0]);
      int second = Byte.toUnsignedInt(bytes[1]);
      return first == 0
          || (first == 100 && second >= 64 && second <= 127)
          || (first == 192 && second == 0)
          || (first == 198 && (second == 18 || second == 19))
          || first >= 240;
    }
    int first = Byte.toUnsignedInt(bytes[0]);
    return (first & 0xfe) == 0xfc;
  }

  private static void applyCustomHeaders(
      final HttpRequest.Builder req, final @Nullable Object rawHeaders) {
    if (!(rawHeaders instanceof Map<?, ?> headerMap)) {
      return;
    }
    for (Map.Entry<?, ?> entry : headerMap.entrySet()) {
      if (entry.getKey() == null || entry.getValue() == null) {
        continue;
      }
      String name = String.valueOf(entry.getKey()).trim();
      String value = String.valueOf(entry.getValue()).trim();
      if (name.isEmpty()
          || name.contains("\r")
          || name.contains("\n")
          || value.contains("\r")
          || value.contains("\n")
          || "host".equalsIgnoreCase(name)
          || "content-length".equalsIgnoreCase(name)) {
        continue;
      }
      req.header(name, value);
    }
  }

  private static String readBoundedBody(final InputStream input, final int maxBytes)
      throws IOException {
    if (input == null) {
      return "";
    }
    try (InputStream stream = input) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[4096];
      int remaining = maxBytes;
      int read;
      while (remaining > 0 && (read = stream.read(buf, 0, Math.min(buf.length, remaining))) != -1) {
        out.write(buf, 0, read);
        remaining -= read;
      }
      return out.toString(StandardCharsets.UTF_8);
    }
  }

  private static String renderTemplate(final String template, final Map<String, Object> args) {
    Matcher matcher = TEMPLATE_VAR.matcher(template);
    StringBuilder sb = new StringBuilder();
    while (matcher.find()) {
      String key = matcher.group(1);
      Object val = args.get(key);
      String replacement = val == null ? "" : String.valueOf(val);
      matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
    }
    matcher.appendTail(sb);
    return sb.toString().trim();
  }

  private static String validateReadonlySql(final String raw) {
    String trimmed = raw == null ? "" : raw.trim();
    while (trimmed.endsWith(";")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
    }
    if (trimmed.isEmpty()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "SQL 语句不能为空");
    }
    if (trimmed.contains(";")) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "AI 只读 SQL 仅允许单条查询语句");
    }
    String upper = trimmed.toUpperCase(Locale.ROOT);
    if (!upper.startsWith("SELECT") && !upper.startsWith("WITH") && !upper.startsWith("EXPLAIN")) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "AI SQL 预览仅允许 SELECT / WITH / EXPLAIN 只读语句");
    }
    if (MUTATING_SQL.matcher(trimmed).find()) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "检测到潜在写操作关键字，AI SQL 预览已强制拦截");
    }
    return trimmed;
  }

  private List<ToolView> mergeVisibleTools(
      final AiAgentActorSupport.Actor actor, final boolean includeDisabled) {
    Map<String, ToolView> merged = new LinkedHashMap<>();
    for (ToolView builtin : AiBuiltinOrchestrationCatalog.builtInTools()) {
      merged.put(builtin.code(), builtin);
    }
    List<AiToolDefinitionEntity> persisted = repository.findVisibleForScope(actor.tenantId());
    persisted.stream()
        .filter(e -> "SYSTEM".equalsIgnoreCase(e.getScopeType()))
        .forEach(e -> merged.put(e.getCode(), toView(e)));
    if (actor.tenantId() != null) {
      persisted.stream()
          .filter(e -> "TENANT".equalsIgnoreCase(e.getScopeType()))
          .forEach(e -> merged.put(e.getCode(), toView(e)));
    }
    List<ToolView> result = new ArrayList<>();
    for (ToolView view : merged.values()) {
      if (includeDisabled || view.enabled()) {
        result.add(view);
      }
    }
    return result;
  }

  private static List<ToolView> filterTools(
      final List<ToolView> all, final Map<String, String> query) {
    if (query == null || query.isEmpty()) {
      return all;
    }
    String codeQ = AiAgentActorSupport.stripFilterPrefix(query.get("code")).toLowerCase(Locale.ROOT);
    String nameQ = AiAgentActorSupport.stripFilterPrefix(query.get("name")).toLowerCase(Locale.ROOT);
    String sourceQ = AiAgentActorSupport.stripFilterPrefix(query.get("sourceType"));
    String categoryQ = AiAgentActorSupport.stripFilterPrefix(query.get("category"));
    String riskQ = AiAgentActorSupport.stripFilterPrefix(query.get("riskLevel"));
    String policyQ = AiAgentActorSupport.stripFilterPrefix(query.get("confirmationPolicy"));
    String enabledQ = AiAgentActorSupport.stripFilterPrefix(query.get("enabled"));
    return all.stream()
        .filter(t -> codeQ.isEmpty() || t.code().toLowerCase(Locale.ROOT).contains(codeQ))
        .filter(t -> nameQ.isEmpty() || t.name().toLowerCase(Locale.ROOT).contains(nameQ))
        .filter(t -> sourceQ.isEmpty() || t.sourceType().equalsIgnoreCase(sourceQ))
        .filter(t -> categoryQ.isEmpty() || t.category().equalsIgnoreCase(categoryQ))
        .filter(t -> riskQ.isEmpty() || t.riskLevel().equalsIgnoreCase(riskQ))
        .filter(t -> policyQ.isEmpty() || t.confirmationPolicy().equalsIgnoreCase(policyQ))
        .filter(t -> enabledQ.isEmpty() || t.enabled() == Boolean.parseBoolean(enabledQ))
        .toList();
  }

  private void applyFields(final AiToolDefinitionEntity entity, final ToolSaveCommand cmd) {
    entity.setName(AiAgentActorSupport.requireText(cmd.name(), "工具名称", 160));
    entity.setDescription(AiAgentActorSupport.optionalText(cmd.description(), 1000));
    entity.setSourceType(AiAgentActorSupport.normalizeEnum(cmd.sourceType(), SOURCE_TYPES, "HTTP"));
    entity.setCategory(
        AiAgentActorSupport.optionalText(cmd.category(), 32) != null
            ? cmd.category().trim().toUpperCase(Locale.ROOT)
            : "CUSTOM");
    entity.setRiskLevel(AiAgentActorSupport.normalizeEnum(cmd.riskLevel(), RISK_LEVELS, "READ"));
    String defaultPolicy = "READ".equals(entity.getRiskLevel()) ? "AUTO" : "HITL_CONFIRM";
    entity.setConfirmationPolicy(
        AiAgentActorSupport.normalizeEnum(cmd.confirmationPolicy(), CONFIRM_POLICIES, defaultPolicy));
    String schema = AiAgentActorSupport.optionalText(cmd.inputSchemaJson(), 20000);
    entity.setInputSchemaJson(
        schema != null ? schema : "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":true}");
    entity.setExecutionConfigJson(AiAgentActorSupport.optionalText(cmd.executionConfigJson(), 10000));
    entity.setRequiredAuthority(AiAgentActorSupport.optionalText(cmd.requiredAuthority(), 128));
    entity.setTimeoutSeconds(
        cmd.timeoutSeconds() == null ? 30 : Math.max(3, Math.min(120, cmd.timeoutSeconds())));
    entity.setEnabled(cmd.enabled() == null || Boolean.TRUE.equals(cmd.enabled()));
  }

  private static String validateToolCode(final String raw) {
    String code = AiAgentActorSupport.requireText(raw, "工具编码", 64);
    if (!code.matches("[A-Za-z0-9_-]{2,64}")) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "工具编码仅支持字母、数字、下划线和连字符（2-64位）");
    }
    return code;
  }

  private static ToolView toView(final AiToolDefinitionEntity e) {
    return new ToolView(
        e.getId(),
        e.getScopeType(),
        e.getTenantId(),
        e.getCode(),
        e.getName(),
        e.getDescription(),
        e.getSourceType(),
        e.getCategory(),
        e.getRiskLevel(),
        e.getConfirmationPolicy(),
        e.getInputSchemaJson() != null
            ? e.getInputSchemaJson()
            : "{\"type\":\"object\",\"properties\":{}}",
        e.getExecutionConfigJson(),
        e.getRequiredAuthority(),
        e.getTimeoutSeconds(),
        e.isEnabled(),
        e.isBuiltin(),
        e.getUpdatedAt());
  }

  private static <T> T requirePort(final T port, final String serviceName) {
    if (port == null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, serviceName + "当前不可用");
    }
    return port;
  }

  private static String requireArg(final Map<String, Object> args, final String key) {
    String val = str(args.get(key));
    if (val == null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "工具缺少必填参数: " + key);
    }
    return val;
  }

  private static @Nullable String str(final @Nullable Object value) {
    return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
  }

  private static Map<String, Object> mapArg(final @Nullable Object value) {
    if (value instanceof Map<?, ?> m) {
      return MAPPER.convertValue(m, new TypeReference<>() {});
    }
    return Map.of();
  }

  private static @Nullable List<String> stringList(final @Nullable Object value) {
    if (value instanceof List<?> list) {
      return list.stream().filter(Objects::nonNull).map(String::valueOf).toList();
    }
    return null;
  }

  private static int intVal(final @Nullable Object value, final int fallback) {
    if (value instanceof Number n) {
      return n.intValue();
    }
    if (value instanceof String s) {
      try {
        return Integer.parseInt(s.trim());
      } catch (NumberFormatException ignored) {
        return fallback;
      }
    }
    return fallback;
  }

  private static long longVal(final @Nullable Object value, final long fallback) {
    if (value instanceof Number n) {
      return n.longValue();
    }
    if (value instanceof String s) {
      try {
        return Long.parseLong(s.trim());
      } catch (NumberFormatException ignored) {
        return fallback;
      }
    }
    return fallback;
  }
}
