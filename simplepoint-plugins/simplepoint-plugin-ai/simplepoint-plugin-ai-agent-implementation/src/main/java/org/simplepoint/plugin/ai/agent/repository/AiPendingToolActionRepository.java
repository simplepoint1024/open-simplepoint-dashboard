package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiPendingToolActionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for human-in-the-loop pending tool confirmation actions. */
public interface AiPendingToolActionRepository
    extends JpaRepository<AiPendingToolActionEntity, String> {

  /** Finds a pending tool action by ID scoped to the owning user. */
  Optional<AiPendingToolActionEntity> findByIdAndUserId(String id, String userId);

  /** Lists pending tool actions in a conversation ordered by newest first. */
  List<AiPendingToolActionEntity> findByConversationIdOrderByCreatedAtDesc(String conversationId);
}
