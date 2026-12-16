package org.simplepoint.plugin.notification.api.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.notification.api.vo.NotificationModels.AudienceContext;
import org.simplepoint.plugin.notification.api.vo.NotificationModels.InboxItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Optimized audience-aware inbox queries. */
public interface NotificationInboxRepository {

  /** Pages currently effective notifications visible to an audience. */
  Page<InboxItem> findVisible(
      AudienceContext audience,
      Instant now,
      Pageable pageable
  );

  /** Pages currently effective notifications visible to an audience with optional unread filter. */
  default Page<InboxItem> findVisible(
      AudienceContext audience,
      Instant now,
      boolean unreadOnly,
      Pageable pageable
  ) {
    return findVisible(audience, now, pageable);
  }

  /** Finds a single currently effective visible notification by ID. */
  default Optional<InboxItem> findVisibleById(
      String notificationId,
      AudienceContext audience,
      Instant now
  ) {
    return Optional.empty();
  }

  /** Counts currently effective unread notifications. */
  long countUnread(AudienceContext audience, Instant now);

  /** Checks visibility before a user-state mutation. */
  boolean isVisible(String notificationId, AudienceContext audience, Instant now);

  /** Lists all currently effective notification identifiers for mark-all-read. */
  List<String> findVisibleIds(AudienceContext audience, Instant now);
}
