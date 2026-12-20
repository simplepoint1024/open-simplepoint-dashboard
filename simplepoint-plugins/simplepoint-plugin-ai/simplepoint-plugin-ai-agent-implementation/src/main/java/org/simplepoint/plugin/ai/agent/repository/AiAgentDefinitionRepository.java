package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiAgentDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA repository for AI agent definition entities. */
public interface AiAgentDefinitionRepository
    extends JpaRepository<AiAgentDefinitionEntity, String>,
        JpaSpecificationExecutor<AiAgentDefinitionEntity> {

  /** Finds an active (non-deleted) agent definition by ID. */
  Optional<AiAgentDefinitionEntity> findByIdAndDeletedAtIsNull(String id);

  /** Finds all active agent definitions visible to the given tenant scope (including system ones). */
  @Query(
      "select a from AiAgentDefinitionEntity a where a.deletedAt is null "
          + "and ((:tenantId is null and a.scopeType = 'SYSTEM') "
          + "or (:tenantId is not null and ((a.scopeType = 'TENANT' and a.tenantId = :tenantId) or a.scopeType = 'SYSTEM'))) "
          + "order by a.createdAt desc, a.id desc")
  List<AiAgentDefinitionEntity> findVisibleForScope(@Param("tenantId") String tenantId);

  /** Finds an active agent definition matching scope, tenant ID, and code. */
  Optional<AiAgentDefinitionEntity> findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
      String scopeType, String tenantId, String code);
}
