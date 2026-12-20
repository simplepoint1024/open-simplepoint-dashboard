package org.simplepoint.plugin.content.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for unified content read/ack/like receipts ({@code simpoint_content_receipts}). */
public interface ContentReceiptRepository extends JpaRepository<ContentReceiptEntity, String> {

  /** Finds a specific user's receipt for a content item. */
  Optional<ContentReceiptEntity> findByContentTypeAndContentIdAndUserId(
      String contentType, String contentId, String userId);

  /** Lists all receipts for a content item ordered by most recent read timestamp. */
  List<ContentReceiptEntity> findByContentTypeAndContentIdOrderByReadAtDesc(
      String contentType, String contentId);

  /** Finds a user's receipts across a batch of content identifiers of the given type. */
  List<ContentReceiptEntity> findByContentTypeAndContentIdInAndUserId(
      String contentType, Collection<String> contentIds, String userId);

  /** Counts total read receipts recorded for a content item. */
  long countByContentTypeAndContentId(String contentType, String contentId);

  /** Counts receipts where the user has explicitly acknowledged the content item. */
  long countByContentTypeAndContentIdAndAcknowledgedTrue(String contentType, String contentId);

  /** Counts receipts where the user has liked the content item. */
  long countByContentTypeAndContentIdAndLikedTrue(String contentType, String contentId);
}
