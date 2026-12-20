package org.simplepoint.plugin.ai.agent.repository;

import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** JPA repository for persisted AI assistant conversation headers. */
public interface AiConversationRepository
    extends JpaRepository<AiConversationEntity, String>,
        JpaSpecificationExecutor<AiConversationEntity> {

  /** Finds an active (non-deleted) conversation by ID. */
  Optional<AiConversationEntity> findByIdAndDeletedAtIsNull(String id);
}
