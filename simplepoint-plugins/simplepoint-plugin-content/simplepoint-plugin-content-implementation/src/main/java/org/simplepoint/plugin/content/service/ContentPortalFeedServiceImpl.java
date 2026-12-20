package org.simplepoint.plugin.content.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.content.api.entity.ContentAnnouncementEntity;
import org.simplepoint.plugin.content.api.entity.ContentNewsEntity;
import org.simplepoint.plugin.content.api.entity.ContentPolicyEntity;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.model.ContentModels.PortalBannerFeedItem;
import org.simplepoint.plugin.content.api.service.ContentPortalFeedService;
import org.simplepoint.plugin.content.repository.ContentAnnouncementRepository;
import org.simplepoint.plugin.content.repository.ContentNewsRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRepository;
import org.simplepoint.plugin.content.repository.ContentReceiptRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Bounded, audience-filtered Portal widget feed queries for announcements, policies, and news. */
@Service
public class ContentPortalFeedServiceImpl implements ContentPortalFeedService {

  private final ContentAnnouncementRepository announcementRepository;
  private final ContentPolicyRepository policyRepository;
  private final ContentNewsRepository newsRepository;
  private final ContentReceiptRepository receiptRepository;
  private final ContentActorAccess actorAccess;

  /** Creates the portal feed service with content repositories and actor access helper. */
  public ContentPortalFeedServiceImpl(
      final ContentAnnouncementRepository announcementRepository,
      final ContentPolicyRepository policyRepository,
      final ContentNewsRepository newsRepository,
      final ContentReceiptRepository receiptRepository,
      final ContentActorAccess actorAccess) {
    this.announcementRepository = announcementRepository;
    this.policyRepository = policyRepository;
    this.newsRepository = newsRepository;
    this.receiptRepository = receiptRepository;
    this.actorAccess = actorAccess;
  }

  @Override
  @Transactional(readOnly = true)
  public List<AnnouncementView> latestAnnouncements(
      final @Nullable String category, final int limit, final boolean unackedOnly) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    int safeLimit = Math.max(1, Math.min(20, limit));
    Instant now = Instant.now();
    List<ContentAnnouncementEntity> candidates =
        announcementRepository.findPublishedForScope(actor.tenantId(), PageRequest.of(0, safeLimit * 3));
    List<ContentAnnouncementEntity> filtered =
        candidates.stream()
            .filter(a -> a.getExpireAt() == null || a.getExpireAt().isAfter(now))
            .filter(
                a ->
                    category == null
                        || category.isBlank()
                        || "ALL".equalsIgnoreCase(category)
                        || category.equalsIgnoreCase(a.getCategory()))
            .filter(
                a ->
                    actorAccess.matchesAudience(
                        actor, a.getAudienceType(), ContentSupport.readStringList(a.getAudienceIdsJson())))
            .toList();
    List<String> ids = filtered.stream().map(ContentAnnouncementEntity::getId).toList();
    Map<String, ContentReceiptEntity> myReceipts =
        ids.isEmpty()
            ? Map.of()
            : receiptRepository
                .findByContentTypeAndContentIdInAndUserId("ANNOUNCEMENT", ids, actor.userId())
                .stream()
                .collect(Collectors.toMap(ContentReceiptEntity::getContentId, Function.identity(), (a, b) -> a));
    return filtered.stream()
        .map(entity -> ContentAnnouncementServiceImpl.toView(entity, myReceipts.get(entity.getId())))
        .filter(v -> !unackedOnly || (v.requireAck() && !v.currentUserAcknowledged()))
        .limit(safeLimit)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<PolicyView> latestPolicies(
      final @Nullable String category, final int limit, final boolean unackedOnly) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    int safeLimit = Math.max(1, Math.min(20, limit));
    List<ContentPolicyEntity> candidates =
        policyRepository.findEffectiveForScope(actor.tenantId(), PageRequest.of(0, safeLimit * 3));
    List<ContentPolicyEntity> filtered =
        candidates.stream()
            .filter(
                p ->
                    category == null
                        || category.isBlank()
                        || "ALL".equalsIgnoreCase(category)
                        || category.equalsIgnoreCase(p.getCategory()))
            .filter(
                p ->
                    actorAccess.matchesAudience(
                        actor, p.getAudienceType(), ContentSupport.readStringList(p.getAudienceIdsJson())))
            .toList();
    List<String> ids = filtered.stream().map(ContentPolicyEntity::getId).toList();
    Map<String, ContentReceiptEntity> myReceipts =
        ids.isEmpty()
            ? Map.of()
            : receiptRepository
                .findByContentTypeAndContentIdInAndUserId("POLICY", ids, actor.userId())
                .stream()
                .collect(Collectors.toMap(ContentReceiptEntity::getContentId, Function.identity(), (a, b) -> a));
    return filtered.stream()
        .map(entity -> ContentPolicyServiceImpl.toView(entity, myReceipts.get(entity.getId())))
        .filter(v -> !unackedOnly || (v.requireAck() && !v.currentUserAcknowledged()))
        .limit(safeLimit)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<NewsView> latestNews(
      final @Nullable String channel, final int limit, final boolean headlineOnly) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    int safeLimit = Math.max(1, Math.min(20, limit));
    List<ContentNewsEntity> candidates =
        newsRepository.findPublishedForScope(actor.tenantId(), PageRequest.of(0, safeLimit * 3));
    List<ContentNewsEntity> filtered =
        candidates.stream()
            .filter(n -> !headlineOnly || n.isHeadline())
            .filter(
                n ->
                    channel == null
                        || channel.isBlank()
                        || "ALL".equalsIgnoreCase(channel)
                        || channel.equalsIgnoreCase(n.getChannel()))
            .limit(safeLimit)
            .toList();
    List<String> ids = filtered.stream().map(ContentNewsEntity::getId).toList();
    Map<String, ContentReceiptEntity> myReceipts =
        ids.isEmpty()
            ? Map.of()
            : receiptRepository
                .findByContentTypeAndContentIdInAndUserId("NEWS", ids, actor.userId())
                .stream()
                .collect(Collectors.toMap(ContentReceiptEntity::getContentId, Function.identity(), (a, b) -> a));
    return filtered.stream()
        .map(entity -> ContentNewsServiceImpl.toView(entity, myReceipts.get(entity.getId())))
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<PortalBannerFeedItem> bannerSlides(final String sourceMode, final int limit) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    int safeLimit = Math.max(1, Math.min(10, limit));
    String mode = sourceMode == null ? "CONTENT_NEWS" : sourceMode.trim().toUpperCase(Locale.ROOT);
    List<PortalBannerFeedItem> items = new ArrayList<>();

    if ("CONTENT_NEWS".equals(mode) || "CONTENT_MIXED".equals(mode)) {
      List<ContentNewsEntity> featured =
          newsRepository.findCarouselFeaturedForScope(actor.tenantId(), PageRequest.of(0, safeLimit));
      if (featured.isEmpty()) {
        featured = newsRepository.findPublishedForScope(actor.tenantId(), PageRequest.of(0, safeLimit));
      }
      for (ContentNewsEntity news : featured) {
        items.add(
            new PortalBannerFeedItem(
                news.getId(),
                "NEWS",
                news.getTitle(),
                news.getSummary(),
                news.getCoverImageUrl(),
                "/content/news?id=" + news.getId(),
                news.isHeadline() ? "PURPLE" : "PRIMARY",
                news.getPublishAt() != null ? news.getPublishAt() : news.getCreatedAt()));
      }
    }

    if ("CONTENT_MIXED".equals(mode) && items.size() < safeLimit) {
      int remain = safeLimit - items.size();
      List<AnnouncementView> pinned = latestAnnouncements(null, remain, false);
      for (AnnouncementView ann : pinned) {
        items.add(
            new PortalBannerFeedItem(
                ann.id(),
                "ANNOUNCEMENT",
                ann.title(),
                ann.summary(),
                null,
                "/content/announcements?id=" + ann.id(),
                "URGENT".equals(ann.priority()) ? "WARNING" : "SUCCESS",
                ann.publishAt() != null ? ann.publishAt() : ann.createdAt()));
      }
    }

    return items.stream().limit(safeLimit).toList();
  }
}
