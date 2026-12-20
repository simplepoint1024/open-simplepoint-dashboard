package org.simplepoint.plugin.ai.agent.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillImportMarkdownCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillMarkdownExportView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillView;
import org.springframework.data.domain.Pageable;

/** AI Skill Registry with visual design management and standard SKILL.md import/export. */
public interface AiSkillService {

  AiWorkbenchCapabilitiesView capabilities();

  AiPageView<SkillView> page(Map<String, String> query, Pageable pageable);

  List<SkillView> listAvailable();

  SkillView detail(String idOrCode);

  SkillView create(SkillSaveCommand command);

  SkillView update(String id, SkillSaveCommand command);

  SkillView importMarkdown(SkillImportMarkdownCommand command);

  SkillMarkdownExportView exportMarkdown(String idOrCode);

  void delete(String id);
}
