package org.simplepoint.plugin.ai.knowledge.api.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeBase;
import org.springframework.data.domain.Pageable;

/**
 * Repository contract for knowledge bases.
 */
public interface AiKnowledgeBaseRepository extends BaseRepository<AiKnowledgeBase, String> {

  /** Finds an active knowledge base by id. */
  Optional<AiKnowledgeBase> findActiveById(String id);

  /** Finds an active knowledge base code inside one ownership scope. */
  Optional<AiKnowledgeBase> findActiveByCodeAndScope(
      String code,
      AiResourceScope scopeType,
      String tenantId
  );

  /** Lists active enabled knowledge bases visible to the supplied tenant (including SYSTEM). */
  List<AiKnowledgeBase> findActiveEnabledForScope(String tenantId, Pageable pageable);
}
