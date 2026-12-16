package org.simplepoint.plugin.notification.api.service;

import org.simplepoint.plugin.notification.api.vo.NotificationModels.AudienceContext;
import org.simplepoint.plugin.notification.api.vo.NotificationModels.InboxItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Authenticated user's durable notification inbox. */
public interface NotificationInboxService {

  /** Resolves the current user and workspace for inbox and stream operations. */
  AudienceContext currentAudience();

  /** Pages effective notifications visible in the active workspace. */
  Page<InboxItem> inbox(Pageable pageable);

  /** Pages effective notifications visible in the active workspace with optional unread filter. */
  default Page<InboxItem> inbox(Pageable pageable, boolean unreadOnly) {
    return inbox(pageable);
  }

  /** Returns one effective notification visible in the active workspace. */
  default InboxItem item(String notificationId) {
    throw new java.util.NoSuchElementException("通知不存在或当前用户不可见");
  }

  /** Counts effective unread notifications. */
  long unreadCount();

  /** Marks one visible notification as read idempotently. */
  void markRead(String notificationId);

  /** Marks all currently visible notifications as read idempotently. */
  void markAllRead();
}
