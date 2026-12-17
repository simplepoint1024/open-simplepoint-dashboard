package org.simplepoint.plugin.registry.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.registry.api.entity.PluginVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for immutable plugin version records. */
@Repository
public interface PluginVersionRepository extends JpaRepository<PluginVersionEntity, String> {

  /** Finds a specific plugin version record. */
  Optional<PluginVersionEntity> findByPluginIdAndPluginVersion(
      String pluginId, String pluginVersion);

  /** Lists all version records for a plugin ordered newest first. */
  @Query("""
      select v from PluginVersionEntity v
      where v.pluginId = :pluginId
      order by v.createdAt desc, v.id desc
      """)
  List<PluginVersionEntity> findByPluginIdOrdered(@Param("pluginId") String pluginId);

  /** Lists all version records across multiple plugins ordered newest first. */
  @Query("""
      select v from PluginVersionEntity v
      where v.pluginId in :pluginIds
      order by v.createdAt desc, v.id desc
      """)
  List<PluginVersionEntity> findByPluginIdInOrdered(@Param("pluginIds") List<String> pluginIds);

  /** Lists active version rows for a plugin so upgrades can atomically deactivate prior ones. */
  List<PluginVersionEntity> findByPluginIdAndActiveTrue(String pluginId);

  /** Lists active version rows across multiple plugins for runtime manifest discovery. */
  List<PluginVersionEntity> findByPluginIdInAndActiveTrue(List<String> pluginIds);
}
