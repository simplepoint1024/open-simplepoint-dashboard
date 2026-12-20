package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiUserMemoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiUserMemoryRepository extends JpaRepository<AiUserMemoryEntity, String> {

  List<AiUserMemoryEntity> findByTenantIdAndUserIdOrderByUpdatedAtDesc(
      String tenantId, String userId);

  Optional<AiUserMemoryEntity> findByTenantIdAndUserIdAndMemoryKey(
      String tenantId, String userId, String memoryKey);

  Optional<AiUserMemoryEntity> findByIdAndUserId(String id, String userId);
}
