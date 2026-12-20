package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiToolDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AiToolDefinitionRepository
    extends JpaRepository<AiToolDefinitionEntity, String>,
        JpaSpecificationExecutor<AiToolDefinitionEntity> {

  Optional<AiToolDefinitionEntity> findByIdAndDeletedAtIsNull(String id);

  @Query(
      "select t from AiToolDefinitionEntity t where t.deletedAt is null "
          + "and ((:tenantId is null and t.scopeType = 'SYSTEM') "
          + "or (:tenantId is not null and ((t.scopeType = 'TENANT' and t.tenantId = :tenantId) or t.scopeType = 'SYSTEM'))) "
          + "order by t.createdAt desc, t.id desc")
  List<AiToolDefinitionEntity> findVisibleForScope(@Param("tenantId") String tenantId);

  Optional<AiToolDefinitionEntity> findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
      String scopeType, String tenantId, String code);
}
