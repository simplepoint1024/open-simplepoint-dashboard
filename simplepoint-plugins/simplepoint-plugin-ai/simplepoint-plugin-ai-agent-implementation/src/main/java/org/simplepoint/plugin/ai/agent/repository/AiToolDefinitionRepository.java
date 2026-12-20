package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiToolDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA repository for AI tool definition entities. */
public interface AiToolDefinitionRepository
    extends JpaRepository<AiToolDefinitionEntity, String>,
        JpaSpecificationExecutor<AiToolDefinitionEntity> {

  /** Finds an active (non-deleted) tool definition by ID. */
  Optional<AiToolDefinitionEntity> findByIdAndDeletedAtIsNull(String id);

  /** Finds all active tool definitions visible to the given tenant scope (including system ones). */
  @Query(
      "select t from AiToolDefinitionEntity t where t.deletedAt is null "
          + "and ((:tenantId is null and t.scopeType = 'SYSTEM') "
          + "or (:tenantId is not null and ((t.scopeType = 'TENANT' and t.tenantId = :tenantId) or t.scopeType = 'SYSTEM'))) "
          + "order by t.createdAt desc, t.id desc")
  List<AiToolDefinitionEntity> findVisibleForScope(@Param("tenantId") String tenantId);

  /** Finds an active tool definition matching scope, tenant ID, and code. */
  Optional<AiToolDefinitionEntity> findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
      String scopeType, String tenantId, String code);
}
