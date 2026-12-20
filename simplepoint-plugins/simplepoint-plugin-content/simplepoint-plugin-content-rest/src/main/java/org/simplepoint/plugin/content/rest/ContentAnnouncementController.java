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

  public ContentAnnouncementController(
      final ContentAnnouncementService service, final DetailsProviderService detailsProvider) {
    this.service = service;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  @GetMapping("/capabilities")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public ContentCapabilitiesView capabilities() {
    return service.capabilities();
  }

  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public Map<String, Object> schema() {
    ContentCapabilitiesView caps = service.capabilities();
    return ContentTableSchemaSupport.schema(
        schemaProvider,
        AnnouncementView.class,
        button ->
            switch (button.key()) {
              case "add" -> caps.canCreate();
              case "edit" -> caps.canEdit();
              case "publish" -> caps.canPublish();
              case "receipts", "archive" -> caps.canManage();
              case "delete" -> caps.canDelete();
              default -> true;
            });
  }

  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public ContentPageView<AnnouncementView> page(
      @RequestParam final Map<String, String> query, final Pageable pageable) {
    return service.page(query, pageable);
  }

  @GetMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public AnnouncementView detail(@PathVariable("id") final String id) {
    return service.detail(id);
  }

  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.create')")
  public AnnouncementView create(@RequestBody final AnnouncementSaveCommand command) {
    return service.create(command);
  }

  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.edit')")
  public AnnouncementView update(
      @PathVariable("id") final String id, @RequestBody final AnnouncementSaveCommand command) {
    return service.update(id, command);
  }

  @PostMapping("/{id}/publish")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.publish')")
  public AnnouncementView publish(@PathVariable("id") final String id) {
    return service.publish(id);
  }

  @PostMapping("/{id}/archive")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.manage')")
  public AnnouncementView archive(@PathVariable("id") final String id) {
    return service.archive(id);
  }

  @PostMapping("/{id}/ack")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public AnnouncementView acknowledge(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final AcknowledgeCommand command) {
    return service.acknowledge(id, command);
  }

  @GetMapping("/{id}/receipts")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.manage')")
  public ContentReceiptSummaryView receipts(@PathVariable("id") final String id) {
    return service.receipts(id);
  }

  @PostMapping("/{id}/remind")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.manage')")
  public Map<String, Object> remind(@PathVariable("id") final String id) {
    int reminded = service.remindUnacknowledged(id);
    return Map.of("remindedCount", reminded);
  }

  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.delete')")
  public void delete(@PathVariable("id") final String id) {
    service.delete(id);
  }
}
