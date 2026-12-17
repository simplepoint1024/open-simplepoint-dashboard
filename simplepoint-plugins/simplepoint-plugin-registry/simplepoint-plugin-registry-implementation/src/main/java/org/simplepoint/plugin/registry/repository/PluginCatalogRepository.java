package org.simplepoint.plugin.registry.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for platform plugin catalog master records. */
@Repository
public interface PluginCatalogRepository extends JpaRepository<PluginCatalogEntity, String> {

  /** Finds a plugin catalog entry by exact logical plugin identifier. */
  Optional<PluginCatalogEntity> findByPluginId(String pluginId);

  /** Lists all catalog entries ordered newest first with deterministic ID tie-breaker. */
  @Query("""
      select c from PluginCatalogEntity c
      order by c.createdAt desc, c.pluginId asc, c.id asc
      """)
  List<PluginCatalogEntity> findAllOrdered();

  /** Lists all catalog entries visible to a given tenant (platform-wide or owned by that tenant). */
  @Query("""
      select c from PluginCatalogEntity c
      where c.scopeOwnerTenantId is null
         or c.scopeOwnerTenantId = :tenantId
      order by c.builtIn desc, c.name asc, c.pluginId asc
      """)
  List<PluginCatalogEntity> findVisibleForTenant(@Param("tenantId") String tenantId);

  /** Finds all catalog entries matching the provided plugin identifiers. */
  List<PluginCatalogEntity> findByPluginIdIn(List<String> pluginIds);
}
