package org.simplepoint.plugin.content.api.service;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.model.ContentModels.PortalBannerFeedItem;

/** Bounded, audience-filtered feed queries powering Portal widgets and dynamic banner carousels. */
public interface ContentPortalFeedService {

  /** Returns the latest published announcements visible to the current user, optionally filtered by category or receipt status. */
  List<AnnouncementView> latestAnnouncements(@Nullable String category, int limit, boolean unackedOnly);

  /** Returns the latest effective policies visible to the current user, optionally filtered by category or receipt status. */
  List<PolicyView> latestPolicies(@Nullable String category, int limit, boolean unackedOnly);

  /** Returns the latest published news articles visible to the current user, optionally filtered by channel or headline flag. */
  List<NewsView> latestNews(@Nullable String channel, int limit, boolean headlineOnly);

  /** Returns portal banner carousel slides assembled according to the requested source mode. */
  List<PortalBannerFeedItem> bannerSlides(String sourceMode, int limit);
}
