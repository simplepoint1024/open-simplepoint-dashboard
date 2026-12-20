package org.simplepoint.plugin.ai.agent.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolPolicyPatchCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolView;
import org.springframework.data.domain.Pageable;

/** Unified AI Tool Registry aggregating platform built-ins, MCP capabilities, and custom HTTP/workflow tools. */
public interface AiToolRegistryService {

  /** Returns the current caller's tool workbench capabilities. */
  AiWorkbenchCapabilitiesView capabilities();

  /** Queries registered tools with server-side filtering, sorting, and pagination. */
  AiPageView<ToolView> page(Map<String, String> query, Pageable pageable);

  /** Lists all tools the current caller is authorized to view or invoke. */
  List<ToolView> listAllAuthorized();

  /** Creates a new custom tool definition. */
  ToolView create(ToolSaveCommand command);

  /** Updates an existing custom tool definition by ID. */
  ToolView update(String id, ToolSaveCommand command);

  /** Applies an auto-execution or enablement policy patch to a tool by code or ID. */
  ToolView updatePolicy(String codeOrId, ToolPolicyPatchCommand command);

  /** Deletes a custom tool definition by ID. */
  void delete(String id);

  /** Executes an authorized tool by code with caller context and returns structured JSON payload. */
  Map<String, Object> executeTool(String toolCode, Map<String, Object> arguments);
}
