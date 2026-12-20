package org.simplepoint.plugin.content.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.content.api.entity.ContentCommentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for moderated news comments ({@code simpoint_content_comments}). */
public interface ContentCommentRepository extends JpaRepository<ContentCommentEntity, String> {

  /** Lists active comments for a news article ordered newest first. */
  List<ContentCommentEntity> findByNewsIdAndDeletedAtIsNullOrderByCreatedAtDesc(String newsId);

  /** Finds a non-deleted comment belonging to the specified news article. */
  Optional<ContentCommentEntity> findByIdAndNewsIdAndDeletedAtIsNull(String id, String newsId);

  /** Counts active comments on the specified news article. */
  long countByNewsIdAndDeletedAtIsNull(String newsId);
}
