package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for persisted AI assistant conversation messages. */
public interface AiConversationMessageRepository
    extends JpaRepository<AiConversationMessageEntity, String> {

  /** Finds all messages in a conversation ordered chronologically by creation time. */
  List<AiConversationMessageEntity> findByConversationIdOrderByCreatedAtAsc(String conversationId);
}
