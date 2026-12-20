package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiUserMemoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for persisted per-user AI memory entries. */
public interface AiUserMemoryRepository extends JpaRepository<AiUserMemoryEntity, String> {

  /** Lists a user's memory entries in a tenant ordered by most recently updated first. */
  List<AiUserMemoryEntity> findByTenantIdAndUserIdOrderByUpdatedAtDesc(
      String tenantId, String userId);

  /** Finds a specific user memory entry by tenant, user ID, and memory key. */
  Optional<AiUserMemoryEntity> findByTenantIdAndUserIdAndMemoryKey(
      String tenantId, String userId, String memoryKey);

  /** Finds a user memory entry by ID verifying ownership by the specified user. */
  Optional<AiUserMemoryEntity> findByIdAndUserId(String id, String userId);
}
