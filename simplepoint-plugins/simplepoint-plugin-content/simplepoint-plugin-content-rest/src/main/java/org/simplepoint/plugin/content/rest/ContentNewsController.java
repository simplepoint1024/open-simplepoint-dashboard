package org.simplepoint.plugin.content.rest;

import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.service.ContentNewsService;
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

/** REST controller for Enterprise News & Updates ({@code /common/content/news}). */
@RestController
@RequestMapping("/content/news")
public class ContentNewsController {

  private final ContentNewsService service;
  private final AnnotatedTableSchemaProvider schemaProvider;

  /** Creates the news REST controller with the news domain service and schema details provider. */
  public ContentNewsController(
      final ContentNewsService service, final DetailsProviderService detailsProvider) {
    this.service = service;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  /** Returns server-derived news management capabilities for the current caller. */
  @GetMapping("/capabilities")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public ContentCapabilitiesView capabilities() {
    return service.capabilities();
  }

  /** Returns the capability-filtered table schema and toolbar button metadata for news articles. */
  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public Map<String, Object> schema() {
    ContentCapabilitiesView caps = service.capabilities();
    return ContentTableSchemaSupport.schema(
        schemaProvider, NewsView.class, button -> isButtonAllowed(button.key(), caps));
  }

  /** Queries a paginated list of news articles matching the supplied filter parameters. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public ContentPageView<NewsView> page(
      @RequestParam final Map<String, String> query, final Pageable pageable) {
    return service.page(query, pageable);
  }

  /** Retrieves full details for a single news article by identifier. */
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public NewsView detail(@PathVariable("id") final String id) {
    return service.detail(id);
  }

  /** Creates a new draft news article. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.create')")
  public NewsView create(@RequestBody final NewsSaveCommand command) {
    return service.create(command);
  }

  /** Updates an existing news article. */
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.edit')")
  public NewsView update(
      @PathVariable("id") final String id, @RequestBody final NewsSaveCommand command) {
    return service.update(id, command);
  }

  /** Publishes a draft news article. */
  @PostMapping("/{id}/publish")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.publish')")
  public NewsView publish(@PathVariable("id") final String id) {
    return service.publish(id);
  }

  /** Archives a published news article. */
  @PostMapping("/{id}/archive")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.manage')")
  public NewsView archive(@PathVariable("id") final String id) {
    return service.archive(id);
  }

  /** Toggles the current user's like status on the specified news article. */
  @PostMapping("/{id}/like")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public NewsView toggleLike(@PathVariable("id") final String id) {
    return service.toggleLike(id);
  }

  /** Lists comments for the specified news article. */
  @GetMapping("/{id}/comments")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public List<NewsCommentView> comments(@PathVariable("id") final String id) {
    return service.comments(id);
  }

  /** Adds a new comment to the specified news article. */
  @PostMapping("/{id}/comments")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public NewsCommentView addComment(
      @PathVariable("id") final String id, @RequestBody final NewsCommentCommand command) {
    return service.addComment(id, command);
  }

  /** Deletes a comment from the specified news article. */
  @DeleteMapping("/{id}/comments/{commentId}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public void deleteComment(@PathVariable("id") final String id, @PathVariable("commentId") final String commentId) {
    service.deleteComment(id, commentId);
  }

  /** Deletes the specified news article. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.delete')")
  public void delete(@PathVariable("id") final String id) {
    service.delete(id);
  }

  private static boolean isButtonAllowed(
      final String buttonKey, final ContentCapabilitiesView caps) {
    return switch (buttonKey) {
      case "add" -> caps.canCreate();
      case "edit" -> caps.canEdit();
      case "publish" -> caps.canPublish();
      case "archive" -> caps.canManage();
      case "delete" -> caps.canDelete();
      default -> true;
    };
  }
}
