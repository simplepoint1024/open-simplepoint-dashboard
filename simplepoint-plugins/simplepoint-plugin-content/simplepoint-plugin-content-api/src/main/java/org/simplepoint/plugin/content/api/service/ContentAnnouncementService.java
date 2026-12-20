package org.simplepoint.plugin.content.api.service;

import java.util.Map;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptSummaryView;
import org.springframework.data.domain.Pageable;

/** Enterprise Announcements domain service. */
public interface ContentAnnouncementService {

  /** Returns server-derived announcement capabilities for the current caller. */
  ContentCapabilitiesView capabilities();

  /** Queries a paginated list of announcements matching the supplied filter parameters. */
  ContentPageView<AnnouncementView> page(Map<String, String> query, Pageable pageable);

  /** Retrieves full announcement details by identifier and records a read receipt when applicable. */
  AnnouncementView detail(String id);

  /** Creates a new draft announcement. */
  AnnouncementView create(AnnouncementSaveCommand command);

  /** Updates an existing announcement. */
  AnnouncementView update(String id, AnnouncementSaveCommand command);

  /** Submits a draft or rejected announcement to its configured approval workflow. */
  AnnouncementView submitForApproval(String id);

  /** Publishes a draft announcement and dispatches audience notifications. */
  AnnouncementView publish(String id);

  /** Archives a published announcement. */
  AnnouncementView archive(String id);

  /** Records the current user's acknowledgement for the specified announcement. */
  AnnouncementView acknowledge(String id, AcknowledgeCommand command);

  /** Returns read and acknowledgement receipt statistics for the specified announcement. */
  ContentReceiptSummaryView receipts(String id);

  /** Sends reminder notifications to targeted recipients who have not acknowledged the announcement. */
  int remindUnacknowledged(String id);

  /** Sends reminder notifications to unread/unacknowledged audience members and returns summary counts. */
  Map<String, Object> remindUnread(String id);

  /** Deletes the specified announcement. */
  void delete(String id);
}
