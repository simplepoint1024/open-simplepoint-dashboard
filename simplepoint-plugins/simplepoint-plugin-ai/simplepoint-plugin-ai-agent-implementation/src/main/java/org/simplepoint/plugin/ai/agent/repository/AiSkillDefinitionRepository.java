package org.simplepoint.plugin.ai.agent.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.ai.agent.api.entity.AiSkillDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AiSkillDefinitionRepository
    extends JpaRepository<AiSkillDefinitionEntity, String>,
        JpaSpecificationExecutor<AiSkillDefinitionEntity> {

  Optional<AiSkillDefinitionEntity> findByIdAndDeletedAtIsNull(String id);

  @Query(
      "select s from AiSkillDefinitionEntity s where s.deletedAt is null "
          + "and ((:tenantId is null and s.scopeType = 'SYSTEM') "
          + "or (:tenantId is not null and ((s.scopeType = 'TENANT' and s.tenantId = :tenantId) or s.scopeType = 'SYSTEM'))) "
          + "order by s.createdAt desc, s.id desc")
  List<AiSkillDefinitionEntity> findVisibleForScope(@Param("tenantId") String tenantId);

  Optional<AiSkillDefinitionEntity> findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
      String scopeType, String tenantId, String code);
}
