package org.simplepoint.plugin.ai.agent.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentModelOption;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.springframework.data.domain.Pageable;

/** AI Agent Registry supporting switchable model allowlists, thinking effort policies, and auto-exec overrides. */
public interface AiAgentService {

  /** Returns the current caller's agent workbench capabilities. */
  AiWorkbenchCapabilitiesView capabilities();

  /** Queries agent definitions with server-side filtering, sorting, and pagination. */
  AiPageView<AgentView> page(Map<String, String> query, Pageable pageable);

  /** Lists published agents available on the requested UI surface. */
  List<AgentView> listPublishedForSurface(String surface);

  /** Lists enabled chat models available for agent configuration and model switching. */
  List<AgentModelOption> listAvailableChatModels();

  /** Loads detailed configuration for an agent by ID or code. */
  AgentView detail(String idOrCode);

  /** Creates a new custom agent definition. */
  AgentView create(AgentSaveCommand command);

  /** Updates an existing agent definition by ID. */
  AgentView update(String id, AgentSaveCommand command);

  /** Deletes a custom agent definition by ID. */
  void delete(String id);
}
