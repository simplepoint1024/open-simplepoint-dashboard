package org.simplepoint.plugin.content.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.springframework.data.domain.Pageable;

/** Enterprise News & Updates domain service with carousel promotion, likes, and comments. */
public interface ContentNewsService {

  /** Returns server-derived news capabilities for the current caller. */
  ContentCapabilitiesView capabilities();

  /** Queries a paginated list of news articles matching the supplied filter parameters. */
  ContentPageView<NewsView> page(Map<String, String> query, Pageable pageable);

  /** Retrieves full news article details by identifier and records a view when applicable. */
  NewsView detail(String id);

  /** Creates a new draft news article. */
  NewsView create(NewsSaveCommand command);

  /** Updates an existing news article. */
  NewsView update(String id, NewsSaveCommand command);

  /** Publishes a draft news article. */
  NewsView publish(String id);

  /** Archives a published news article. */
  NewsView archive(String id);

  /** Toggles the current user's like status on the specified news article. */
  NewsView toggleLike(String id);

  /** Lists comments for the specified news article. */
  List<NewsCommentView> comments(String id);

  /** Adds a new comment to the specified news article. */
  NewsCommentView addComment(String id, NewsCommentCommand command);

  /** Deletes a comment from the specified news article. */
  void deleteComment(String id, String commentId);

  /** Deletes the specified news article. */
  void delete(String id);
}
