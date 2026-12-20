package org.simplepoint.plugin.content.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.content.api.entity.ContentPolicyEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for enterprise policies ({@code simpoint_content_policies}). */
public interface ContentPolicyRepository
    extends JpaRepository<ContentPolicyEntity, String>,
        JpaSpecificationExecutor<ContentPolicyEntity> {

  /** Finds a non-deleted policy by its identifier. */
  Optional<ContentPolicyEntity> findByIdAndDeletedAtIsNull(String id);

  /** Lists non-deleted policy records in a series ordered by version number descending. */
  List<ContentPolicyEntity> findByPolicySeriesIdAndDeletedAtIsNullOrderByVersionNumberDesc(
      String policySeriesId);

  /** Finds effective policies visible within the given tenant or platform scope. */
  @Query(
      "select p from ContentPolicyEntity p "
          + "where p.deletedAt is null and p.status = 'EFFECTIVE' "
          + "and ((:tenantId is null and p.scopeType = 'PLATFORM') "
          + "or (:tenantId is not null and ((p.scopeType = 'TENANT' and p.tenantId = :tenantId) or p.scopeType = 'PLATFORM'))) "
          + "order by coalesce(p.effectiveDate, current_date) desc, p.createdAt desc, p.id desc")
  List<ContentPolicyEntity> findEffectiveForScope(
      @Param("tenantId") String tenantId, Pageable pageable);
}
