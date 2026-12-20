package org.simplepoint.plugin.content.rest;

import java.util.List;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.model.ContentModels.PortalBannerFeedItem;
import org.simplepoint.plugin.content.api.service.ContentPortalFeedService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bounded Portal widget feed endpoints for Announcements, Policies, News, and Banner Carousels. */
@RestController
@RequestMapping("/content/portal-feed")
public class ContentPortalFeedController {

  private final ContentPortalFeedService service;

  /** Creates the portal feed REST controller backed by the feed service. */
  public ContentPortalFeedController(final ContentPortalFeedService service) {
    this.service = service;
  }

  /** Returns the latest visible announcements for the portal widget feed. */
  @GetMapping("/announcements")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.announcements.view')")
  public List<AnnouncementView> announcements(
      @RequestParam(value = "category", required = false) final String category,
      @RequestParam(value = "limit", defaultValue = "6") final int limit,
      @RequestParam(value = "unackedOnly", defaultValue = "false") final boolean unackedOnly) {
    return service.latestAnnouncements(category, limit, unackedOnly);
  }

  /** Returns the latest visible effective policies for the portal widget feed. */
  @GetMapping("/policies")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.view')")
  public List<PolicyView> policies(
      @RequestParam(value = "category", required = false) final String category,
      @RequestParam(value = "limit", defaultValue = "6") final int limit,
      @RequestParam(value = "unackedOnly", defaultValue = "false") final boolean unackedOnly) {
    return service.latestPolicies(category, limit, unackedOnly);
  }

  /** Returns the latest visible news articles for the portal widget feed. */
  @GetMapping("/news")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.news.view')")
  public List<NewsView> news(
      @RequestParam(value = "channel", required = false) final String channel,
      @RequestParam(value = "limit", defaultValue = "5") final int limit,
      @RequestParam(value = "headlineOnly", defaultValue = "false") final boolean headlineOnly) {
    return service.latestNews(channel, limit, headlineOnly);
  }

  /** Returns portal banner carousel slides according to the requested source mode. */
  @GetMapping("/banners")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('content.news.view','content.announcements.view','portal.runtime.view')")
  public List<PortalBannerFeedItem> banners(
      @RequestParam(value = "sourceMode", defaultValue = "CONTENT_NEWS") final String sourceMode,
      @RequestParam(value = "limit", defaultValue = "5") final int limit) {
    return service.bannerSlides(sourceMode, limit);
  }
}
