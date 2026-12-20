package org.simplepoint.plugin.content.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for unified content read/ack/like receipts ({@code simpoint_content_receipts}). */
public interface ContentReceiptRepository extends JpaRepository<ContentReceiptEntity, String> {

  Optional<ContentReceiptEntity> findByContentTypeAndContentIdAndUserId(
      String contentType, String contentId, String userId);

  List<ContentReceiptEntity> findByContentTypeAndContentIdOrderByReadAtDesc(
      String contentType, String contentId);

  List<ContentReceiptEntity> findByContentTypeAndContentIdInAndUserId(
      String contentType, Collection<String> contentIds, String userId);

  long countByContentTypeAndContentId(String contentType, String contentId);

  long countByContentTypeAndContentIdAndAcknowledgedTrue(String contentType, String contentId);

  long countByContentTypeAndContentIdAndLikedTrue(String contentType, String contentId);
}
