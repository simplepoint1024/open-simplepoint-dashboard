package org.simplepoint.plugin.content.api.service;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.model.ContentModels.PortalBannerFeedItem;

/** Bounded, audience-filtered feed queries powering Portal widgets and dynamic banner carousels. */
public interface ContentPortalFeedService {

  List<AnnouncementView> latestAnnouncements(@Nullable String category, int limit, boolean unackedOnly);

  List<PolicyView> latestPolicies(@Nullable String category, int limit, boolean unackedOnly);

  List<NewsView> latestNews(@Nullable String channel, int limit, boolean headlineOnly);

  List<PortalBannerFeedItem> bannerSlides(String sourceMode, int limit);
}
