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

  AiWorkbenchCapabilitiesView capabilities();

  AiPageView<ToolView> page(Map<String, String> query, Pageable pageable);

  List<ToolView> listAllAuthorized();

  ToolView create(ToolSaveCommand command);

  ToolView update(String id, ToolSaveCommand command);

  ToolView updatePolicy(String codeOrId, ToolPolicyPatchCommand command);

  void delete(String id);

  /** Executes an authorized tool by code with caller context and returns structured JSON payload. */
  Map<String, Object> executeTool(String toolCode, Map<String, Object> arguments);
}
