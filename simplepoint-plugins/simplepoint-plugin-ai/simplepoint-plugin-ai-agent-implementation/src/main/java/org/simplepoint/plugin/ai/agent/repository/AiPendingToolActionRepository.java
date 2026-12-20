package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiPendingToolActionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiPendingToolActionRepository
    extends JpaRepository<AiPendingToolActionEntity, String> {

  Optional<AiPendingToolActionEntity> findByIdAndUserId(String id, String userId);

  List<AiPendingToolActionEntity> findByConversationIdOrderByCreatedAtDesc(String conversationId);
}
