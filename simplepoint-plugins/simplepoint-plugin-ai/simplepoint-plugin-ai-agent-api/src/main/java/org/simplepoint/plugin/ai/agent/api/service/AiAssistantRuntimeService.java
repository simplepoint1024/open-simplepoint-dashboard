package org.simplepoint.plugin.ai.agent.api.service;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantChatCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantStreamEvent;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantTurnResult;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ConversationDetailView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ConversationSummaryView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.PendingActionDecisionCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.UserMemorySaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.UserMemoryView;
import org.springframework.data.domain.Pageable;

/** Multi-step ReAct Agent execution engine, conversation persistence, HITL decision handling, and user memory. */
public interface AiAssistantRuntimeService {

  /** Executes a synchronous agent turn (also backing the OpenAI-compatible Agent API). */
  AssistantTurnResult chat(AssistantChatCommand command);

  /** Streams a multi-step agent turn emitting thinking, tool traces, HITL requests, citations, and text deltas. */
  void chatStream(AssistantChatCommand command, Consumer<AssistantStreamEvent> sink);

  /** Approves or rejects a pending HITL tool action and resumes the agent turn. */
  AssistantTurnResult decidePendingAction(String actionId, PendingActionDecisionCommand command);

  /** Lists conversations belonging to the current user (or audited workspace conversations for admins). */
  AiPageView<ConversationSummaryView> pageConversations(
      Map<String, String> query, Pageable pageable, boolean auditAll);

  /** Loads one conversation and its messages/traces/pending actions. */
  ConversationDetailView conversationDetail(String conversationId, boolean auditMode);

  /** Soft deletes a user's conversation. */
  void deleteConversation(String conversationId);

  /** Lists transparent long-term user memories. */
  List<UserMemoryView> listMemories();

  /** Saves or updates a user memory entry. */
  UserMemoryView saveMemory(UserMemorySaveCommand command);

  /** Deletes a user memory entry. */
  void deleteMemory(String id);
}
