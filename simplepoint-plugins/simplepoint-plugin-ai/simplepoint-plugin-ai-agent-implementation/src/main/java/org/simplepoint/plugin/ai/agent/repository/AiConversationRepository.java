package org.simplepoint.plugin.ai.agent.repository;

import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AiConversationRepository
    extends JpaRepository<AiConversationEntity, String>,
        JpaSpecificationExecutor<AiConversationEntity> {

  Optional<AiConversationEntity> findByIdAndDeletedAtIsNull(String id);
}
