package org.simplepoint.plugin.registry.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.registry.api.entity.PluginExtensionIndexEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for indexed plugin extension point descriptors. */
@Repository
public interface PluginExtensionIndexRepository
    extends JpaRepository<PluginExtensionIndexEntity, String> {

  /** Lists all extension index records owned by a single plugin. */
  @Query("""
      select e from PluginExtensionIndexEntity e
      where e.pluginId = :pluginId
      order by e.extensionType asc, e.extensionKey asc, e.id asc
      """)
  List<PluginExtensionIndexEntity> findByPluginIdOrdered(@Param("pluginId") String pluginId);

  /** Lists all extension index records for a set of plugins. */
  @Query("""
      select e from PluginExtensionIndexEntity e
      where e.pluginId in :pluginIds
      order by e.extensionType asc, e.pluginId asc, e.extensionKey asc, e.id asc
      """)
  List<PluginExtensionIndexEntity> findByPluginIdInOrdered(
      @Param("pluginIds") List<String> pluginIds);

  /** Lists enabled extension records belonging to active plugins. */
  @Query("""
      select e from PluginExtensionIndexEntity e
      where e.pluginId in :pluginIds
        and e.enabled = true
      order by e.extensionType asc, e.pluginId asc, e.extensionKey asc, e.id asc
      """)
  List<PluginExtensionIndexEntity> findEnabledByPluginIdIn(
      @Param("pluginIds") List<String> pluginIds);

  /** Lists enabled extension records belonging to active plugins filtered by extension type. */
  @Query("""
      select e from PluginExtensionIndexEntity e
      where e.pluginId in :pluginIds
        and e.extensionType = :extensionType
        and e.enabled = true
      order by e.pluginId asc, e.extensionKey asc, e.id asc
      """)
  List<PluginExtensionIndexEntity> findEnabledByPluginIdInAndType(
      @Param("pluginIds") List<String> pluginIds, @Param("extensionType") String extensionType);

  /** Finds an existing extension index record by type and key to detect cross-plugin collisions. */
  Optional<PluginExtensionIndexEntity> findByExtensionTypeAndExtensionKey(
      String extensionType, String extensionKey);

  /** Finds an existing extension index record within a specific owner scope (platform or tenant). */
  Optional<PluginExtensionIndexEntity> findByScopeOwnerKeyAndExtensionTypeAndExtensionKey(
      String scopeOwnerKey, String extensionType, String extensionKey);

  /** Deletes all indexed extensions owned by a plugin prior to re-indexing on upgrade. */
  void deleteByPluginId(String pluginId);
}
