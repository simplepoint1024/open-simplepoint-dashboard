package org.simplepoint.plugin.ai.agent.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolPolicyPatchCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolView;
import org.simplepoint.plugin.ai.agent.api.service.AiToolRegistryService;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Unified AI Tool Registry endpoints with admin confirmation-policy controls (AUTO / HITL_CONFIRM / DENY). */
@RestController
@RequestMapping("/workbench/tools")
@Tag(name = "AI统一工具中心", description = "管理平台内置工具、MCP 能力与自定义 HTTP 工具及免确认策略")
public class AiToolWorkbenchController {

  private final AiToolRegistryService toolService;
  private final AnnotatedTableSchemaProvider schemaProvider;

  public AiToolWorkbenchController(
      final AiToolRegistryService toolService, final DetailsProviderService detailsProvider) {
    this.toolService = toolService;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  @GetMapping("/capabilities")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.tool-center.view')"
          + " or hasAuthority('ai.workbench.tools.manage')")
  @Operation(summary = "获取统一工具中心操作能力")
  public Response<?> capabilities() {
    return Response.okay(toolService.capabilities());
  }

  @GetMapping("/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.tool-center.view')"
          + " or hasAuthority('ai.workbench.tools.manage')")
  @Operation(summary = "获取统一工具表格 Schema")
  public Response<?> schema() {
    AiWorkbenchCapabilitiesView caps = toolService.capabilities();
    return Response.okay(
        AiAgentTableSchemaSupport.schema(
            schemaProvider,
            ToolView.class,
            button -> {
              String key = button.key();
              if ("add".equals(key)) {
                return caps.canCreate();
              }
              if ("edit".equals(key)) {
                return caps.canEdit();
              }
              if ("delete".equals(key)) {
                return caps.canDelete();
              }
              return caps.canManage();
            }));
  }

  @GetMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.tool-center.view')"
          + " or hasAuthority('ai.workbench.tools.manage')"
          + " or hasAuthority('ai.workbench.agents.view')"
          + " or hasAuthority('ai.workbench.skills.view')")
  @Operation(summary = "分页查询统一工具列表")
  public Response<?> page(
      @RequestParam(required = false) final Map<String, String> query, final Pageable pageable) {
    return Response.okay(toolService.page(query, pageable));
  }

  @GetMapping("/authorized")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查询当前用户有权使用的全部工具")
  public Response<?> authorized() {
    return Response.okay(toolService.listAllAuthorized());
  }

  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.tools.manage')")
  @Operation(summary = "新增自定义工具")
  public Response<?> create(@RequestBody final ToolSaveCommand command) {
    return Response.okay(toolService.create(command));
  }

  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.tools.manage')")
  @Operation(summary = "更新工具配置")
  public Response<?> update(
      @PathVariable("id") final String id, @RequestBody final ToolSaveCommand command) {
    return Response.okay(toolService.update(id, command));
  }

  @PatchMapping("/{codeOrId}/policy")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.tools.manage')")
  @Operation(summary = "切换工具执行确认策略（AUTO 免确认 / HITL_CONFIRM 人工确认 / DENY 禁止）或启停状态")
  public Response<?> updatePolicy(
      @PathVariable("codeOrId") final String codeOrId,
      @RequestBody final ToolPolicyPatchCommand command) {
    return Response.okay(toolService.updatePolicy(codeOrId, command));
  }

  @PostMapping("/{code}/test")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.tools.manage')")
  @Operation(summary = "调试执行指定工具")
  public Response<?> testTool(
      @PathVariable("code") final String code,
      @RequestBody(required = false) final Map<String, Object> arguments) {
    return Response.okay(toolService.executeTool(code, arguments == null ? Map.of() : arguments));
  }

  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.tools.manage')")
  @Operation(summary = "删除自定义工具")
  public Response<?> delete(@PathVariable("id") final String id) {
    toolService.delete(id);
    return Response.okay(Map.of("deleted", true));
  }
}
