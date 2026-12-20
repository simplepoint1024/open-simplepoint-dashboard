package org.simplepoint.plugin.ai.agent.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.service.AiAgentService;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** AI Agent Workbench endpoints managing model allowlists, thinking effort, skills, tools, and publication. */
@RestController
@RequestMapping("/workbench/agents")
@Tag(name = "AI智能体管理", description = "配置企业 AI 智能体的提示词、可切换模型、思考强度、技能、工具与免确认白名单")
public class AiAgentWorkbenchController {

  private final AiAgentService agentService;
  private final AnnotatedTableSchemaProvider schemaProvider;

  /** Creates the AI agent workbench REST controller. */
  public AiAgentWorkbenchController(
      final AiAgentService agentService, final DetailsProviderService detailsProvider) {
    this.agentService = agentService;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  /** Returns the current caller's agent workbench capabilities. */
  @GetMapping("/capabilities")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.agents.view')"
          + " or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "获取智能体管理操作能力")
  public Response<?> capabilities() {
    return Response.okay(agentService.capabilities());
  }

  /** Returns the platform table schema and authorized action buttons for AI agents. */
  @GetMapping("/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.agents.view')"
          + " or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "获取智能体表格 Schema")
  public Response<?> schema() {
    AiWorkbenchCapabilitiesView caps = agentService.capabilities();
    return Response.okay(
        AiAgentTableSchemaSupport.schema(
            schemaProvider,
            AgentView.class,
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
              return true;
            }));
  }

  /** Queries AI agent definitions with server-side filtering and pagination. */
  @GetMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.agents.view')"
          + " or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "分页查询智能体列表")
  public Response<?> page(
      @RequestParam(required = false) final Map<String, String> query, final Pageable pageable) {
    return Response.okay(agentService.page(query, pageable));
  }

  /** Lists enabled chat models available for binding to AI agents in the current workspace. */
  @GetMapping("/models")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.agents.view')"
          + " or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "查询当前空间可绑定给智能体的对话模型列表")
  public Response<?> models() {
    return Response.okay(agentService.listAvailableChatModels());
  }

  /** Loads detailed configuration for an AI agent by ID or code. */
  @GetMapping("/{idOrCode}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.agents.view')"
          + " or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "查询智能体详情")
  public Response<?> detail(@PathVariable("idOrCode") final String idOrCode) {
    return Response.okay(agentService.detail(idOrCode));
  }

  /** Creates a new custom AI agent definition. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "新建智能体")
  public Response<?> create(@RequestBody final AgentSaveCommand command) {
    return Response.okay(agentService.create(command));
  }

  /** Updates an existing AI agent definition by ID. */
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "更新智能体")
  public Response<?> update(
      @PathVariable("id") final String id, @RequestBody final AgentSaveCommand command) {
    return Response.okay(agentService.update(id, command));
  }

  /** Deletes a custom AI agent definition by ID. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.agents.manage')")
  @Operation(summary = "删除智能体")
  public Response<?> delete(@PathVariable("id") final String id) {
    agentService.delete(id);
    return Response.okay(Map.of("deleted", true));
  }
}
