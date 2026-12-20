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

  ContentCapabilitiesView capabilities();

  ContentPageView<NewsView> page(Map<String, String> query, Pageable pageable);

  NewsView detail(String id);

  NewsView create(NewsSaveCommand command);

  NewsView update(String id, NewsSaveCommand command);

  NewsView publish(String id);

  NewsView archive(String id);

  NewsView toggleLike(String id);

  List<NewsCommentView> comments(String id);

  NewsCommentView addComment(String id, NewsCommentCommand command);

  void deleteComment(String id, String commentId);

  void delete(String id);
}
