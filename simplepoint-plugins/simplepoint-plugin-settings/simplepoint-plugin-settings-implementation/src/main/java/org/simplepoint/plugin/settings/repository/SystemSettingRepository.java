package org.simplepoint.plugin.settings.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.settings.api.entity.SystemSettingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for module-owned global system setting records. */
@Repository
public interface SystemSettingRepository extends JpaRepository<SystemSettingEntity, String> {

  /** Finds an active (non-deleted) setting by its unique key. */
  Optional<SystemSettingEntity> findBySettingKeyAndDeletedAtIsNull(String settingKey);

  /** Finds a setting by its unique key regardless of soft-delete state. */
  Optional<SystemSettingEntity> findBySettingKey(String settingKey);

  /** Lists all active settings ordered by display sort order then setting key ascending. */
  List<SystemSettingEntity> findAllByDeletedAtIsNullOrderBySortOrderAscSettingKeyAsc();

  /** Lists all active settings explicitly marked as public-readable. */
  List<SystemSettingEntity> findByPublicReadableTrueAndDeletedAtIsNull();
}
