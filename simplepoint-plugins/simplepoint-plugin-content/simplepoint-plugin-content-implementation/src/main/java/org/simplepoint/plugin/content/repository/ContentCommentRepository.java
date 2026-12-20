package org.simplepoint.plugin.content.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.content.api.entity.ContentCommentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for moderated news comments ({@code simpoint_content_comments}). */
public interface ContentCommentRepository extends JpaRepository<ContentCommentEntity, String> {

  List<ContentCommentEntity> findByNewsIdAndDeletedAtIsNullOrderByCreatedAtDesc(String newsId);

  Optional<ContentCommentEntity> findByIdAndNewsIdAndDeletedAtIsNull(String id, String newsId);

  long countByNewsIdAndDeletedAtIsNull(String newsId);
}
