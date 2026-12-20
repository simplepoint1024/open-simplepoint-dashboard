package org.simplepoint.plugin.ai.agent.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ConversationSummaryView;
import org.simplepoint.plugin.ai.agent.api.service.AiAssistantRuntimeService;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Workspace-scoped AI conversation & tool-execution audit console endpoints. */
@RestController
@RequestMapping("/workbench/conversations")
@Tag(name = "AI对话审计", description = "查看与审计工作空间内的智能体会话、推理过程与工具调用轨迹")
public class AiConversationAuditController {

  private final AiAssistantRuntimeService runtimeService;
  private final AnnotatedTableSchemaProvider schemaProvider;

  /** Creates the workspace AI conversation audit REST controller. */
  public AiConversationAuditController(
      final AiAssistantRuntimeService runtimeService,
      final DetailsProviderService detailsProvider) {
    this.runtimeService = runtimeService;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  /** Returns the platform table schema for conversation audit records. */
  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.conversations.view')")
  @Operation(summary = "获取对话审计表格 Schema")
  public Response<?> schema() {
    return Response.okay(
        AiAgentTableSchemaSupport.schema(
            schemaProvider, ConversationSummaryView.class, button -> false));
  }

  /** Queries all workspace conversation audit records with filtering and pagination. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.conversations.view')")
  @Operation(summary = "分页查询工作空间会话审计记录")
  public Response<?> page(
      @RequestParam(required = false) final Map<String, String> query, final Pageable pageable) {
    return Response.okay(runtimeService.pageConversations(query, pageable, true));
  }

  /** Loads the complete message history and tool execution traces for an audited conversation. */
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.conversations.view')")
  @Operation(summary = "查看会话完整消息与工具轨迹")
  public Response<?> detail(@PathVariable("id") final String id) {
    return Response.okay(runtimeService.conversationDetail(id, true));
  }

  /** Soft-deletes a conversation audit record by ID. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.conversations.view')")
  @Operation(summary = "删除会话记录")
  public Response<?> delete(@PathVariable("id") final String id) {
    runtimeService.deleteConversation(id);
    return Response.okay(Map.of("deleted", true));
  }
}
