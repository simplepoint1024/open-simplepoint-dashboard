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

  /** Returns the current caller's skill workbench capabilities. */
  AiWorkbenchCapabilitiesView capabilities();

  /** Queries skills with server-side filtering, sorting, and pagination. */
  AiPageView<SkillView> page(Map<String, String> query, Pageable pageable);

  /** Lists all enabled skills visible to the current caller. */
  List<SkillView> listAvailable();

  /** Loads detailed metadata and markdown instructions for a skill by ID or code. */
  SkillView detail(String idOrCode);

  /** Creates a new custom skill definition. */
  SkillView create(SkillSaveCommand command);

  /** Updates an existing custom skill definition by ID. */
  SkillView update(String id, SkillSaveCommand command);

  /** Imports a skill definition from a standard {@code SKILL.md} document. */
  SkillView importMarkdown(SkillImportMarkdownCommand command);

  /** Exports a skill definition as a standard {@code SKILL.md} document. */
  SkillMarkdownExportView exportMarkdown(String idOrCode);

  /** Deletes a custom skill definition by ID. */
  void delete(String id);
}
