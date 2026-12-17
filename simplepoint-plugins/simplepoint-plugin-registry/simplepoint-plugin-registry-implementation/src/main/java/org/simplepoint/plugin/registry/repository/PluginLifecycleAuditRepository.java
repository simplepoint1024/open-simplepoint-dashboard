package org.simplepoint.plugin.registry.repository;

import java.util.List;
import org.simplepoint.plugin.registry.api.entity.PluginLifecycleAuditEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for append-only plugin lifecycle audit logs. */
@Repository
public interface PluginLifecycleAuditRepository
    extends JpaRepository<PluginLifecycleAuditEntity, String>,
        JpaSpecificationExecutor<PluginLifecycleAuditEntity> {

  /** Lists bounded audit entries matching optional pluginId and tenantId filters newest first. */
  @Query("""
      select a from PluginLifecycleAuditEntity a
      where (:pluginId is null or a.pluginId = :pluginId)
        and (:tenantId is null or a.tenantId = :tenantId)
      order by a.createdAt desc, a.id desc
      """)
  Page<PluginLifecycleAuditEntity> findFiltered(
      @Param("pluginId") String pluginId,
      @Param("tenantId") String tenantId,
      Pageable pageable);

  /** Lists audit entries matching optional pluginId and tenantId filters ordered newest first. */
  @Query("""
      select a from PluginLifecycleAuditEntity a
      where (:pluginId is null or a.pluginId = :pluginId)
        and (:tenantId is null or a.tenantId = :tenantId)
      order by a.createdAt desc, a.id desc
      """)
  List<PluginLifecycleAuditEntity> findFiltered(
      @Param("pluginId") String pluginId, @Param("tenantId") String tenantId);
}
