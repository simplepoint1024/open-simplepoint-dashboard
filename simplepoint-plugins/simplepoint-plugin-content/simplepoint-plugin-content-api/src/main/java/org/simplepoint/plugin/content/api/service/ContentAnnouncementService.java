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

  ContentCapabilitiesView capabilities();

  ContentPageView<AnnouncementView> page(Map<String, String> query, Pageable pageable);

  AnnouncementView detail(String id);

  AnnouncementView create(AnnouncementSaveCommand command);

  AnnouncementView update(String id, AnnouncementSaveCommand command);

  AnnouncementView publish(String id);

  AnnouncementView archive(String id);

  AnnouncementView acknowledge(String id, AcknowledgeCommand command);

  ContentReceiptSummaryView receipts(String id);

  int remindUnacknowledged(String id);

  void delete(String id);
}
