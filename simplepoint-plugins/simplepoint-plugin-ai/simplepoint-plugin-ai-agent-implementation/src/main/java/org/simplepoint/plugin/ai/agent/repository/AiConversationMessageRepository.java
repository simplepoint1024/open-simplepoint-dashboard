package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiConversationMessageRepository
    extends JpaRepository<AiConversationMessageEntity, String> {

  List<AiConversationMessageEntity> findByConversationIdOrderByCreatedAtAsc(String conversationId);
}
