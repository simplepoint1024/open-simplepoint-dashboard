package org.simplepoint.plugin.mobile.release.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.mobile.release.api.entity.MobileAppReleaseEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data JPA repository owning persistence for {@link MobileAppReleaseEntity}. */
public interface MobileAppReleaseRepository extends JpaRepository<MobileAppReleaseEntity, String> {

  /** Finds a non-deleted release by its identifier. */
  Optional<MobileAppReleaseEntity> findByIdAndDeletedAtIsNull(String id);

  /** Finds the highest buildNumber release matching platform and status among active rows. */
  Optional<MobileAppReleaseEntity>
      findTopByPlatformAndStatusAndDeletedAtIsNullOrderByBuildNumberDesc(
          String platform, String status);

  /** Checks whether an active release already occupies the given platform and buildNumber. */
  boolean existsByPlatformAndBuildNumberAndDeletedAtIsNull(String platform, Long buildNumber);

  /** Checks whether another active release already occupies the given platform and buildNumber. */
  boolean existsByPlatformAndBuildNumberAndIdNotAndDeletedAtIsNull(
      String platform, Long buildNumber, String id);

  /** Lists all active releases ordered by buildNumber descending then createdAt descending. */
  List<MobileAppReleaseEntity> findAllByDeletedAtIsNullOrderByBuildNumberDescCreatedAtDesc();
}
