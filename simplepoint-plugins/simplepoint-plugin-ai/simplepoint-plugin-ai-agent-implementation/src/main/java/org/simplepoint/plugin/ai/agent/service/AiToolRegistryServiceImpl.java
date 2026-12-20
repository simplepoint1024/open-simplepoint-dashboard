package org.simplepoint.plugin.ai.agent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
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
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchResult;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolCallResult;
import org.simplepoint.plugin.ai.mcp.api.service.PlatformMcpService;
import org.simplepoint.plugin.app.form.api.service.AppAiToolPort;
import org.simplepoint.plugin.content.api.service.ContentAiToolPort;
import org.simplepoint.plugin.dna.federation.api.service.DnaAiToolPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unified AI Tool Registry aggregating platform cross-service tools (Content, APP, DNA, Knowledge,
 * Platform MCP) and custom HTTP/workflow tools with per-tool confirmation policy governance.
 */
@Service
public class AiToolRegistryServiceImpl implements AiToolRegistryService {

  private static final Set<String> SOURCE_TYPES =
      Set.of("PLATFORM_BUILTIN", "MCP", "HTTP", "WORKFLOW", "APP_ACTION", "SANDBOX");
  private static final Set<String> RISK_LEVELS = Set.of("READ", "WRITE", "DESTRUCTIVE");
  private static final Set<String> CONFIRM_POLICIES = Set.of("AUTO", "HITL_CONFIRM", "DENY");
  private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

  private final AiToolDefinitionRepository repository;
  private final AiAgentActorSupport actorSupport;
  private final ObjectProvider<PlatformMcpService> platformMcpProvider;
  private final ObjectProvider<AiKnowledgeSyncPort> knowledgeSyncProvider;
  private final ObjectProvider<ContentAiToolPort> contentToolProvider;
  private final ObjectProvider<AppAiToolPort> appToolProvider;
  private final ObjectProvider<DnaAiToolPort> dnaToolProvider;

  public AiToolRegistryServiceImpl(
      final AiToolDefinitionRepository repository,
      final AiAgentActorSupport actorSupport,
      final ObjectProvider<PlatformMcpService> platformMcpProvider,
      final ObjectProvider<AiKnowledgeSyncPort> knowledgeSyncProvider,
      final ObjectProvider<ContentAiToolPort> contentToolProvider,
      final ObjectProvider<AppAiToolPort> appToolProvider,
      final ObjectProvider<DnaAiToolPort> dnaToolProvider) {
    this.repository = repository;
    this.actorSupport = actorSupport;
    this.platformMcpProvider = platformMcpProvider;
    this.knowledgeSyncProvider = knowledgeSyncProvider;
    this.contentToolProvider = contentToolProvider;
    this.appToolProvider = appToolProvider;
    this.dnaToolProvider = dnaToolProvider;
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
    Instant now = Instant.now();
    AiToolDefinitionEntity entity = new AiToolDefinitionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(actor.scopeType());
    entity.setTenantId(actor.tenantId());
    entity.setCode(code);
    applyFields(entity, command);
    entity.setBuiltin(false);
    entity.setCreatedBy(actor.userId());
    entity.setCreatedByName(actor.displayName());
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
    String lookupCode = cleanKey.startsWith("builtin:") ? cleanKey.substring("builtin:".length()) : cleanKey;

    AiToolDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(cleanKey)
            .or(
                () ->
                    repository.findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
                        actor.scopeType(), actor.tenantId(), lookupCode))
            .orElse(null);

    if (entity == null) {
      ToolView builtin =
          AiBuiltinOrchestrationCatalog.builtInTools().stream()
              .filter(t -> t.code().equals(lookupCode))
              .findFirst()
              .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
      Instant now = Instant.now();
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
      entity.setCreatedAt(now);
      entity.setUpdatedAt(now);
    } else if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      // Clone a tenant-level governance override for a SYSTEM-owned tool.
      Instant now = Instant.now();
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
    if ("HTTP".equalsIgnoreCase(tool.sourceType())) {
      return executeCustomHttpTool(tool, args);
    }
    return executeBuiltInTool(tool.code(), args, actor);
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
        @SuppressWarnings("unchecked")
        List<String> kbIds =
            args.get("knowledgeBaseIds") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : null;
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
        @SuppressWarnings("unchecked")
        Map<String, Object> values =
            args.get("values") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        yield port.submitRecord(
            actor.tenantId(),
            actor.userId(),
            actor.contextId(),
            requireArg(args, "applicationId"),
            requireArg(args, "pageId"),
            values,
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

  private static final Pattern MUTATING_SQL =
      Pattern.compile(
          "\\b(INSERT|UPDATE|DELETE|MERGE|UPSERT|DROP|ALTER|CREATE|TRUNCATE|GRANT|REVOKE|COPY|EXECUTE|CALL)\\b",
          Pattern.CASE_INSENSITIVE);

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

  private Map<String, Object> executeCustomHttpTool(
      final ToolView tool, final Map<String, Object> args) {
    Map<String, Object> config = AiAgentActorSupport.readMap(tool.executionConfigJson());
    String url = str(config.get("url"));
    if (url == null
        || (!url.toLowerCase(Locale.ROOT).startsWith("https://")
            && !url.toLowerCase(Locale.ROOT).startsWith("http://"))) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "自定义 HTTP 工具缺少有效 URL");
    }
    String method = str(config.get("method")) == null ? "POST" : str(config.get("method")).toUpperCase(Locale.ROOT);
    try {
      HttpClient client =
          HttpClient.newBuilder()
              .connectTimeout(Duration.ofSeconds(Math.max(3, Math.min(30, tool.timeoutSeconds()))))
              .build();
      HttpRequest.Builder req =
          HttpRequest.newBuilder()
              .uri(URI.create(url))
              .timeout(Duration.ofSeconds(Math.max(5, Math.min(60, tool.timeoutSeconds()))))
              .header("Content-Type", "application/json");
      if ("GET".equals(method)) {
        req.GET();
      } else {
        req.method(method, HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(args)));
      }
      HttpResponse<String> resp = client.send(req.build(), HttpResponse.BodyHandlers.ofString());
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("statusCode", resp.statusCode());
      String body = resp.body() == null ? "" : resp.body();
      out.put("body", body.length() > 4000 ? body.substring(0, 4000) + "..." : body);
      return out;
    } catch (Exception ex) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "自定义 HTTP 工具调用失败: " + ex.getMessage());
    }
  }

  private List<ToolView> mergeVisibleTools(
      final AiAgentActorSupport.Actor actor, final boolean includeDisabled) {
    Map<String, ToolView> merged = new LinkedHashMap<>();
    for (ToolView builtin : AiBuiltinOrchestrationCatalog.builtInTools()) {
      merged.put(builtin.code(), builtin);
    }
    List<AiToolDefinitionEntity> persisted = repository.findVisibleForScope(actor.tenantId());
    // Apply SYSTEM persisted entries first, then TENANT overrides so tenant policies win in tenant scope.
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

  private static String str(final Object value) {
    return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
  }

  private static int intVal(final Object value, final int fallback) {
    if (value instanceof Number n) return n.intValue();
    if (value instanceof String s) {
      try {
        return Integer.parseInt(s.trim());
      } catch (NumberFormatException ignored) {
        return fallback;
      }
    }
    return fallback;
  }
}
