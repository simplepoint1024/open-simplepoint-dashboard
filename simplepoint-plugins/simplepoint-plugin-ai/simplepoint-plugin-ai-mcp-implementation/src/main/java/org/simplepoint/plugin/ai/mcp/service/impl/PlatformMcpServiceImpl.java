package org.simplepoint.plugin.ai.mcp.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.service.AiBillingQueryService;
import org.simplepoint.plugin.ai.core.api.service.AiBillingQuotaService;
import org.simplepoint.plugin.ai.core.api.service.AiModelDefinitionService;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.BillingQuotaView;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.BillingSummary;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolCallResult;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.PlatformToolDescriptor;
import org.simplepoint.plugin.ai.mcp.api.model.PlatformMcpModels.ToolContentBlock;
import org.simplepoint.plugin.ai.mcp.api.service.PlatformMcpService;
import org.simplepoint.plugin.ai.mcp.api.service.PlatformMcpTool;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RBAC-governed built-in SimplePoint platform MCP server.
 *
 * <p>Every tool discovery ({@code tools/list}) and tool execution ({@code tools/call}) strictly
 * inherits the authenticated caller's {@link AuthorizationContext}, tenant workspace isolation, and
 * RBAC authorities. No credentials or unauthorized cross-tenant records are ever exposed.
 */
@Service
public class PlatformMcpServiceImpl implements PlatformMcpService {

  private static final String PROTOCOL_VERSION = "2025-03-26";

  private final AiBillingQueryService billingQueryService;
  private final AiBillingQuotaService quotaService;
  private final AiModelDefinitionService modelDefinitionService;
  private final ObjectMapper objectMapper;
  private final Map<String, PlatformMcpTool> toolsByName;

  /** Creates the governed platform MCP server with built-in tools and any contributed SPI tools. */
  public PlatformMcpServiceImpl(
      final AiBillingQueryService billingQueryService,
      final AiBillingQuotaService quotaService,
      final AiModelDefinitionService modelDefinitionService,
      final ObjectMapper objectMapper,
      final List<PlatformMcpTool> contributedTools) {
    this.billingQueryService = billingQueryService;
    this.quotaService = quotaService;
    this.modelDefinitionService = modelDefinitionService;
    this.objectMapper = objectMapper;
    Map<String, PlatformMcpTool> registry = new LinkedHashMap<>();
    for (PlatformMcpTool tool : builtInTools()) {
      registry.put(tool.descriptor().name(), tool);
    }
    if (contributedTools != null) {
      for (PlatformMcpTool tool : contributedTools) {
        if (tool != null && tool.descriptor() != null && tool.descriptor().name() != null) {
          registry.putIfAbsent(tool.descriptor().name(), tool);
        }
      }
    }
    this.toolsByName = Map.copyOf(registry);
  }

  @Override
  @Transactional(readOnly = true)
  public List<PlatformToolDescriptor> listAuthorizedTools() {
    AuthorizationContext ctx = requireAuthenticatedContext();
    return toolsByName.values().stream()
        .filter(tool -> isAuthorized(ctx, tool))
        .map(PlatformMcpTool::descriptor)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public PlatformToolCallResult callTool(final String name, final Map<String, Object> arguments) {
    AuthorizationContext ctx = requireAuthenticatedContext();
    PlatformMcpTool tool = name == null ? null : toolsByName.get(name.trim());
    if (tool == null) {
      throw new NoSuchElementException("内置平台 MCP 工具不存在: " + name);
    }
    if (!isAuthorized(ctx, tool)) {
      throw new AccessDeniedException("当前用户缺少调用工具 " + tool.descriptor().name() + " 的权限");
    }
    Map<String, Object> safeArgs = arguments == null ? Map.of() : arguments;
    Map<String, Object> payload = tool.execute(safeArgs, ctx);
    String jsonText = toPrettyJson(payload);
    return new PlatformToolCallResult(
        List.of(new ToolContentBlock("text", jsonText)), payload, false);
  }

  @Override
  @Transactional(readOnly = true)
  @SuppressWarnings("unchecked")
  public Map<String, Object> handleJsonRpc(final Map<String, Object> request) {
    Object id = request == null ? null : request.get("id");
    String method =
        request != null && request.get("method") instanceof String m ? m.trim() : null;
    if (method == null || method.isEmpty()) {
      return rpcError(id, -32600, "Invalid Request: missing method");
    }
    try {
      return switch (method) {
        case "initialize" ->
            rpcResult(
                id,
                Map.of(
                    "protocolVersion",
                    PROTOCOL_VERSION,
                    "capabilities",
                    Map.of("tools", Map.of("listChanged", false)),
                    "serverInfo",
                    Map.of("name", "simplepoint-platform-mcp", "version", "1.0.0")));
        case "notifications/initialized", "ping" -> rpcResult(id, Map.of());
        case "tools/list" -> {
          List<Map<String, Object>> mcpTools = new ArrayList<>();
          for (PlatformToolDescriptor d : listAuthorizedTools()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", d.name());
            item.put("description", d.description());
            item.put("inputSchema", d.inputSchema());
            item.put("annotations", Map.of("title", d.title(), "readOnlyHint", d.readOnly()));
            mcpTools.add(item);
          }
          yield rpcResult(id, Map.of("tools", mcpTools));
        }
        case "tools/call" -> {
          Object paramsObj = request.get("params");
          if (!(paramsObj instanceof Map<?, ?> params)) {
            yield rpcError(id, -32602, "Invalid params: expected object with name and arguments");
          }
          String toolName = params.get("name") instanceof String s ? s : null;
          if (toolName == null || toolName.isBlank()) {
            yield rpcError(id, -32602, "Invalid params: missing tool name");
          }
          Map<String, Object> args =
              params.get("arguments") instanceof Map<?, ?> m
                  ? (Map<String, Object>) m
                  : Map.of();
          PlatformToolCallResult res = callTool(toolName, args);
          yield rpcResult(
              id,
              Map.of(
                  "content",
                  res.content().stream()
                      .map(c -> Map.of("type", c.type(), "text", c.text()))
                      .toList(),
                  "structuredContent",
                  res.structuredContent(),
                  "isError",
                  res.isError()));
        }
        default -> rpcError(id, -32601, "Method not found: " + method);
      };
    } catch (AccessDeniedException ex) {
      return rpcError(id, -32003, ex.getMessage());
    } catch (NoSuchElementException ex) {
      return rpcError(id, -32602, ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return rpcError(id, -32602, ex.getMessage());
    }
  }

  private List<PlatformMcpTool> builtInTools() {
    List<PlatformMcpTool> list = new ArrayList<>();
    list.add(
        new PlatformMcpTool() {
          private final PlatformToolDescriptor descriptor =
              new PlatformToolDescriptor(
                  "platform_workspace_context",
                  "当前工作空间上下文",
                  "读取当前认证用户的安全工作空间上下文（作用域、租户标识及授权工具列表），绝不返回任何凭证或令牌",
                  Map.of("type", "object", "properties", Map.of(), "additionalProperties", false),
                  List.of("ai.workbench.tools.view", "ai.workbench.mcp-servers.view"),
                  true);

          @Override
          public PlatformToolDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public Map<String, Object> execute(
              final Map<String, Object> arguments, final AuthorizationContext context) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("scopeType", context.getScopeType() == null ? null : context.getScopeType().name());
            out.put("tenantId", context.getAttribute("X-Tenant-Id"));
            out.put("userId", context.getUserId());
            out.put("isAdministrator", Boolean.TRUE.equals(context.getIsAdministrator()));
            out.put(
                "authorizedTools",
                toolsByName.values().stream()
                    .filter(t -> isAuthorized(context, t))
                    .map(t -> t.descriptor().name())
                    .toList());
            return out;
          }
        });

    list.add(
        new PlatformMcpTool() {
          private final PlatformToolDescriptor descriptor =
              new PlatformToolDescriptor(
                  "platform_ai_billing_summary",
                  "AI 模型计费汇总",
                  "按当前工作空间隔离范围查询指定天数（默认当月）内的 AI 模型调用次数、Token 消耗与多币种费用汇总",
                  Map.of(
                      "type",
                      "object",
                      "properties",
                      Map.of(
                          "days",
                          Map.of(
                              "type",
                              "integer",
                              "description",
                              "可选，查询最近 N 天（1-365），留空默认当前 UTC 自然月",
                              "minimum",
                              1,
                              "maximum",
                              365)),
                      "additionalProperties",
                      false),
                  List.of("ai.workbench.billing.view"),
                  true);

          @Override
          public PlatformToolDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public Map<String, Object> execute(
              final Map<String, Object> arguments, final AuthorizationContext context) {
            Instant to = null;
            Instant from = null;
            Object daysVal = arguments.get("days");
            if (daysVal instanceof Number n) {
              int days = Math.max(1, Math.min(365, n.intValue()));
              to = Instant.now();
              from = to.minus(days, ChronoUnit.DAYS);
            }
            BillingSummary summary = billingQueryService.summarize(from, to);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("from", summary.from());
            out.put("to", summary.to());
            out.put("invocationCount", summary.invocationCount());
            out.put("pricedInvocationCount", summary.pricedInvocationCount());
            out.put("unpricedInvocationCount", summary.unpricedInvocationCount());
            out.put("currencies", summary.currencies());
            out.put("models", summary.models());
            return out;
          }
        });

    list.add(
        new PlatformMcpTool() {
          private final PlatformToolDescriptor descriptor =
              new PlatformToolDescriptor(
                  "platform_ai_quota_status",
                  "AI 预算配额状态",
                  "查询当前工作空间已配置的每日/月度 Token 与费用配额及其当前周期实时消耗与超限状态",
                  Map.of("type", "object", "properties", Map.of(), "additionalProperties", false),
                  List.of("ai.workbench.billing.view"),
                  true);

          @Override
          public PlatformToolDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public Map<String, Object> execute(
              final Map<String, Object> arguments, final AuthorizationContext context) {
            List<BillingQuotaView> quotas = quotaService.listQuotas();
            long breachedCount = quotas.stream().filter(BillingQuotaView::breached).count();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("totalQuotas", quotas.size());
            out.put("breachedCount", breachedCount);
            out.put("quotas", quotas);
            return out;
          }
        });

    list.add(
        new PlatformMcpTool() {
          private final PlatformToolDescriptor descriptor =
              new PlatformToolDescriptor(
                  "platform_ai_models_list",
                  "可用 AI 模型清单",
                  "列出当前工作空间内已启用且可用的 AI 模型清单（模型标识、名称与类型，不含任何供应商密钥）",
                  Map.of("type", "object", "properties", Map.of(), "additionalProperties", false),
                  List.of("ai.workbench.models.view"),
                  true);

          @Override
          public PlatformToolDescriptor descriptor() {
            return descriptor;
          }

          @Override
          public Map<String, Object> execute(
              final Map<String, Object> arguments, final AuthorizationContext context) {
            List<AiModelDefinition> models = modelDefinitionService.listAvailableModels();
            List<Map<String, Object>> items =
                models.stream()
                    .map(
                        m -> {
                          Map<String, Object> row = new LinkedHashMap<>();
                          row.put("id", m.getId());
                          row.put("modelId", m.getModelId());
                          row.put("displayName", m.getDisplayName());
                          row.put(
                              "modelType",
                              m.getModelType() == null ? null : m.getModelType().name());
                          row.put("billingEnabled", Boolean.TRUE.equals(m.getBillingEnabled()));
                          row.put("billingCurrency", m.getBillingCurrency());
                          return row;
                        })
                    .toList();
            return Map.of("count", items.size(), "models", items);
          }
        });

    return list;
  }

  private static AuthorizationContext requireAuthenticatedContext() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
      throw new AccessDeniedException("未检测到有效的认证上下文");
    }
    return ctx;
  }

  private static boolean isAuthorized(
      final AuthorizationContext ctx, final PlatformMcpTool tool) {
    if (Boolean.TRUE.equals(ctx.getIsAdministrator())
        || AuthorizationScopeGuards.isPlatformAdministrator(ctx)) {
      return true;
    }
    List<String> required = tool.requiredAuthorities();
    if (required == null || required.isEmpty()) {
      return true;
    }
    for (String auth : required) {
      if (AuthorizationScopeGuards.hasEffectiveAuthority(ctx, auth)) {
        return true;
      }
    }
    return false;
  }

  private String toPrettyJson(final Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      return String.valueOf(value);
    }
  }

  private static Map<String, Object> rpcResult(final Object id, final Object result) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("jsonrpc", "2.0");
    if (id != null) {
      body.put("id", id);
    }
    body.put("result", result);
    return body;
  }

  private static Map<String, Object> rpcError(
      final Object id, final int code, final String message) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("jsonrpc", "2.0");
    if (id != null) {
      body.put("id", id);
    }
    body.put("error", Map.of("code", code, "message", message == null ? "Error" : message));
    return body;
  }
}
