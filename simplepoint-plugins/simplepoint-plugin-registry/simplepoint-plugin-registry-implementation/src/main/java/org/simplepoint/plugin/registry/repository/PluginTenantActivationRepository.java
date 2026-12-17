package org.simplepoint.plugin.registry.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.registry.api.entity.PluginTenantActivationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for tenant-scoped plugin activation ledgers. */
@Repository
public interface PluginTenantActivationRepository
    extends JpaRepository<PluginTenantActivationEntity, String> {

  /** Finds the activation ledger record for a specific tenant and plugin. */
  Optional<PluginTenantActivationEntity> findByTenantIdAndPluginId(
      String tenantId, String pluginId);

  /** Lists all activation ledger records for a tenant. */
  List<PluginTenantActivationEntity> findByTenantId(String tenantId);

  /** Lists all activation records with a specific status for a tenant. */
  @Query("""
      select a from PluginTenantActivationEntity a
      where a.tenantId = :tenantId
        and a.status = :status
      order by a.pluginId asc, a.id asc
      """)
  List<PluginTenantActivationEntity> findByTenantIdAndStatus(
      @Param("tenantId") String tenantId, @Param("status") String status);

  /** Counts tenants currently holding a specific activation status for a plugin. */
  long countByPluginIdAndStatus(String pluginId, String status);

  /** Batch-counts tenants holding a specific activation status for a set of plugins. */
  @Query("""
      select a.pluginId, count(a) from PluginTenantActivationEntity a
      where a.pluginId in :pluginIds
        and a.status = :status
      group by a.pluginId
      """)
  List<Object[]> countByPluginIdInAndStatus(
      @Param("pluginIds") List<String> pluginIds, @Param("status") String status);

  /** Lists tenant activations for a plugin matching a status (for preflight inspection). */
  @Query("""
      select a from PluginTenantActivationEntity a
      where a.pluginId = :pluginId
        and a.status = :status
      order by a.tenantId asc, a.id asc
      """)
  List<PluginTenantActivationEntity> findByPluginIdAndStatus(
      @Param("pluginId") String pluginId, @Param("status") String status);
}
