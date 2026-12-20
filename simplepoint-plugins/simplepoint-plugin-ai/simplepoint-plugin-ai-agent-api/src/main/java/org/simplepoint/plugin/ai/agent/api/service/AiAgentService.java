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

  AiWorkbenchCapabilitiesView capabilities();

  AiPageView<AgentView> page(Map<String, String> query, Pageable pageable);

  List<AgentView> listPublishedForSurface(String surface);

  List<AgentModelOption> listAvailableChatModels();

  AgentView detail(String idOrCode);

  AgentView create(AgentSaveCommand command);

  AgentView update(String id, AgentSaveCommand command);

  void delete(String id);
}
