package org.simplepoint.plugin.content.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.content.api.entity.ContentAnnouncementEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for enterprise announcements ({@code simpoint_content_announcements}). */
public interface ContentAnnouncementRepository
    extends JpaRepository<ContentAnnouncementEntity, String>,
        JpaSpecificationExecutor<ContentAnnouncementEntity> {

  /** Finds a non-deleted announcement by its identifier. */
  Optional<ContentAnnouncementEntity> findByIdAndDeletedAtIsNull(String id);

  /** Finds published announcements visible within the given tenant or platform scope. */
  @Query(
      "select a from ContentAnnouncementEntity a "
          + "where a.deletedAt is null and a.status = 'PUBLISHED' "
          + "and ((:tenantId is null and a.scopeType = 'PLATFORM') "
          + "or (:tenantId is not null and ((a.scopeType = 'TENANT' and a.tenantId = :tenantId) or a.scopeType = 'PLATFORM'))) "
          + "order by a.pinned desc, coalesce(a.publishAt, a.createdAt) desc, a.id desc")
  List<ContentAnnouncementEntity> findPublishedForScope(
      @Param("tenantId") String tenantId, Pageable pageable);
}
