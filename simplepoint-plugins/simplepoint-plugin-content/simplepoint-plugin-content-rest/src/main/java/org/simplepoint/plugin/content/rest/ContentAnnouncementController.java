package org.simplepoint.plugin.content.rest;

import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptSummaryView;
import org.simplepoint.plugin.content.api.service.ContentAnnouncementService;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for Enterprise Announcements ({@code /common/content/announcements}). */
@RestController
@RequestMapping("/content/announcements")
public class ContentAnnouncementController {

  private final ContentAnnouncementService service;
  private final AnnotatedTableSchemaProvider schemaProvider;

  /** Creates the announcement REST controller with the announcement domain service and schema details provider. */
  public ContentAnnouncementController(
      final ContentAnnouncementService service, final DetailsProviderService detailsProvider) {
    this.service = service;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  /** Returns server-derived announcement management capabilities for the current caller. */
  @GetMapping("/capabilities")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public ContentCapabilitiesView capabilities() {
    return service.capabilities();
  }

  /** Returns the capability-filtered table schema and toolbar button metadata for announcements. */
  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public Map<String, Object> schema() {
    ContentCapabilitiesView caps = service.capabilities();
    return ContentTableSchemaSupport.schema(
        schemaProvider, AnnouncementView.class, button -> isButtonAllowed(button.key(), caps));
  }

  /** Queries a paginated list of announcements matching the supplied filter parameters. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public ContentPageView<AnnouncementView> page(
      @RequestParam final Map<String, String> query, final Pageable pageable) {
    return service.page(query, pageable);
  }

  /** Retrieves full details for a single announcement by identifier. */
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public AnnouncementView detail(@PathVariable("id") final String id) {
    return service.detail(id);
  }

  /** Creates a new draft announcement. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.create')")
  public AnnouncementView create(@RequestBody final AnnouncementSaveCommand command) {
    return service.create(command);
  }

  /** Updates an existing announcement. */
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.edit')")
  public AnnouncementView update(
      @PathVariable("id") final String id, @RequestBody final AnnouncementSaveCommand command) {
    return service.update(id, command);
  }

  /** Submits a draft or rejected announcement to its configured approval workflow. */
  @PostMapping("/{id}/submit-approval")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('content.announcements.publish','content.announcements.edit')")
  public AnnouncementView submitForApproval(@PathVariable("id") final String id) {
    return service.submitForApproval(id);
  }

  /** Publishes a draft announcement and dispatches audience notifications. */
  @PostMapping("/{id}/publish")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.publish')")
  public AnnouncementView publish(@PathVariable("id") final String id) {
    return service.publish(id);
  }

  /** Archives a published announcement. */
  @PostMapping("/{id}/archive")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.manage')")
  public AnnouncementView archive(@PathVariable("id") final String id) {
    return service.archive(id);
  }

  /** Records the current user's acknowledgement for the specified announcement. */
  @PostMapping("/{id}/ack")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public AnnouncementView acknowledge(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final AcknowledgeCommand command) {
    return service.acknowledge(id, command);
  }

  /** Returns read and acknowledgement receipt statistics for the specified announcement. */
  @GetMapping("/{id}/receipts")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.manage')")
  public ContentReceiptSummaryView receipts(@PathVariable("id") final String id) {
    return service.receipts(id);
  }

  /** Sends reminder notifications to unacknowledged recipients and returns reminder summary counts. */
  @PostMapping("/{id}/remind")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.manage')")
  public Map<String, Object> remind(@PathVariable("id") final String id) {
    return service.remindUnread(id);
  }

  /** Sends reminder notifications to unread/unacknowledged audience members and returns summary counts. */
  @PostMapping("/{id}/remind-unread")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.manage')")
  public Map<String, Object> remindUnread(@PathVariable("id") final String id) {
    return service.remindUnread(id);
  }

  /** Deletes the specified announcement. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.delete')")
  public void delete(@PathVariable("id") final String id) {
    service.delete(id);
  }

  private static boolean isButtonAllowed(
      final String buttonKey, final ContentCapabilitiesView caps) {
    return switch (buttonKey) {
      case "add" -> caps.canCreate();
      case "edit" -> caps.canEdit();
      case "publish" -> caps.canPublish();
      case "receipts", "archive" -> caps.canManage();
      case "delete" -> caps.canDelete();
      default -> true;
    };
  }
}
