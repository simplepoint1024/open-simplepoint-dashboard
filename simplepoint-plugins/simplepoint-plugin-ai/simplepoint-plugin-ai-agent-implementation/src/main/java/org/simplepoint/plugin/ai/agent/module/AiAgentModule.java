package org.simplepoint.plugin.ai.agent.module;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.ModulePersistence;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.ai.agent.api.initialization.AiAgentDictionaries;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.app.form.api.service.AppAiToolPort;
import org.simplepoint.plugin.content.api.service.ContentAiToolPort;
import org.simplepoint.plugin.dna.federation.api.service.DnaAiToolPort;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;

/**
 * Declares the AI Orchestration module ({@code ai-agent}) providing Unified Tools, Skills (with
 * SKILL.md import/export), Agents (model switch + thinking effort + auto-exec overrides),
 * Multi-turn Conversations, HITL actions, and Global Copilot orchestration.
 */
@ModulePersistence(sameStoreAs = "ai-core")
@ModuleMigrations
@ModuleDictionaries(AiAgentDictionaries.class)
@PlatformModule(
    id = "ai-agent",
    packages = {
      "org.simplepoint.plugin.ai.agent.api",
      "org.simplepoint.plugin.ai.agent.module",
      "org.simplepoint.plugin.ai.agent.repository",
      "org.simplepoint.plugin.ai.agent.service"
    },
    requires = {
      @ModuleDependency(id = "ai-core"),
      @ModuleDependency(id = "ai-knowledge"),
      @ModuleDependency(id = "ai-runtime"),
      @ModuleDependency(id = "ai-mcp")
    },
    initializers = DictionaryModuleInitializer.class,
    consumes = {
      AiKnowledgeSyncPort.class,
      ContentAiToolPort.class,
      AppAiToolPort.class,
      DnaAiToolPort.class,
      WorkflowAiToolPort.class,
      ObjectStorageSourceService.class
    })
public final class AiAgentModule {

  private AiAgentModule() {}
}
