package org.simplepoint.plugin.content.repository;

import java.util.List;
import org.simplepoint.plugin.content.api.entity.ContentPolicyRevisionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for immutable policy version snapshots ({@code simpoint_content_policy_revisions}). */
public interface ContentPolicyRevisionRepository
    extends JpaRepository<ContentPolicyRevisionEntity, String> {

  List<ContentPolicyRevisionEntity> findByPolicySeriesIdOrderByVersionNumberDesc(
      String policySeriesId);
}
