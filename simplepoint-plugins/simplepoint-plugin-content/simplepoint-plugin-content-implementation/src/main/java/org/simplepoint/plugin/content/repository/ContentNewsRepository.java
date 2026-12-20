package org.simplepoint.plugin.content.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.content.api.entity.ContentNewsEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for enterprise news articles ({@code simpoint_content_news}). */
public interface ContentNewsRepository
    extends JpaRepository<ContentNewsEntity, String>, JpaSpecificationExecutor<ContentNewsEntity> {

  /** Finds a non-deleted news article by its identifier. */
  Optional<ContentNewsEntity> findByIdAndDeletedAtIsNull(String id);

  /** Finds published news articles visible within the given tenant or platform scope. */
  @Query(
      "select n from ContentNewsEntity n "
          + "where n.deletedAt is null and n.status = 'PUBLISHED' "
          + "and ((:tenantId is null and n.scopeType = 'PLATFORM') "
          + "or (:tenantId is not null and ((n.scopeType = 'TENANT' and n.tenantId = :tenantId) or n.scopeType = 'PLATFORM'))) "
          + "order by n.headline desc, coalesce(n.publishAt, n.createdAt) desc, n.id desc")
  List<ContentNewsEntity> findPublishedForScope(
      @Param("tenantId") String tenantId, Pageable pageable);

  /** Finds carousel-featured published news articles visible within the given tenant or platform scope. */
  @Query(
      "select n from ContentNewsEntity n "
          + "where n.deletedAt is null and n.status = 'PUBLISHED' and n.carouselFeatured = true "
          + "and ((:tenantId is null and n.scopeType = 'PLATFORM') "
          + "or (:tenantId is not null and ((n.scopeType = 'TENANT' and n.tenantId = :tenantId) or n.scopeType = 'PLATFORM'))) "
          + "order by n.carouselOrder asc, coalesce(n.publishAt, n.createdAt) desc, n.id desc")
  List<ContentNewsEntity> findCarouselFeaturedForScope(
      @Param("tenantId") String tenantId, Pageable pageable);
}
