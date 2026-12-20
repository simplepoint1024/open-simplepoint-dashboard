package org.simplepoint.plugin.content.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.content.api.entity.ContentCommentEntity;
import org.simplepoint.plugin.content.api.entity.ContentNewsEntity;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.service.ContentNewsService;
import org.simplepoint.plugin.content.repository.ContentCommentRepository;
import org.simplepoint.plugin.content.repository.ContentNewsRepository;
import org.simplepoint.plugin.content.repository.ContentReceiptRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Enterprise News & Updates service supporting channels, banner carousel promotion, likes, and comments. */
@Service
public class ContentNewsServiceImpl implements ContentNewsService {

  private static final String TYPE = "NEWS";
  private static final Set<String> CHANNELS =
      Set.of("COMPANY", "PRODUCT", "CULTURE", "HONOR", "EVENT", "INDUSTRY");
  private static final Set<String> LIKE_FIELDS = Set.of("title", "authorName");
  private static final Set<String> EXACT_FIELDS = Set.of("channel", "status");
  private static final Set<String> BOOL_FIELDS = Set.of("headline", "carouselFeatured");
  private static final Set<String> SORTABLE_FIELDS =
      Set.of("title", "channel", "status", "headline", "carouselFeatured", "publishAt", "viewCount", "createdAt");

  private final ContentNewsRepository repository;
  private final ContentReceiptRepository receiptRepository;
  private final ContentCommentRepository commentRepository;
  private final ContentActorAccess actorAccess;

  public ContentNewsServiceImpl(
      final ContentNewsRepository repository,
      final ContentReceiptRepository receiptRepository,
      final ContentCommentRepository commentRepository,
      final ContentActorAccess actorAccess) {
    this.repository = repository;
    this.receiptRepository = receiptRepository;
    this.commentRepository = commentRepository;
    this.actorAccess = actorAccess;
  }

  @Override
  public ContentCapabilitiesView capabilities() {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return new ContentCapabilitiesView(
        actor.scopeType(),
        actor.tenantId(),
        actor.hasAuthority("content.news.create"),
        actor.hasAuthority("content.news.edit"),
        actor.hasAuthority("content.news.publish"),
        actor.hasAuthority("content.news.manage"),
        actor.hasAuthority("content.news.delete"),
        false,
        actor.hasAuthority("content.news.view"));
  }

  @Override
  @Transactional(readOnly = true)
  public ContentPageView<NewsView> page(
      final Map<String, String> query, final Pageable pageable) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    Pageable normalized =
        ContentSupport.normalizePageable(
            pageable,
            SORTABLE_FIELDS,
            Sort.by(
                Sort.Order.desc("headline"),
                Sort.Order.desc("createdAt"),
                Sort.Order.desc("id")));
    Page<ContentNewsEntity> page =
        repository.findAll(
            ContentSupport.buildScopeAndFilterSpec(
                actor, canManage(actor), "PUBLISHED", query, LIKE_FIELDS, EXACT_FIELDS, BOOL_FIELDS),
            normalized);
    List<String> ids = page.getContent().stream().map(ContentNewsEntity::getId).toList();
    Map<String, ContentReceiptEntity> myReceipts =
        ids.isEmpty()
            ? Map.of()
            : receiptRepository
                .findByContentTypeAndContentIdInAndUserId(TYPE, ids, actor.userId())
                .stream()
                .collect(Collectors.toMap(ContentReceiptEntity::getContentId, Function.identity(), (a, b) -> a));
    return ContentSupport.toPageView(
        page.map(entity -> toView(entity, myReceipts.get(entity.getId()))));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public NewsView detail(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    ContentNewsEntity entity = requireReadable(id, actor);
    entity.setViewCount(entity.getViewCount() + 1);
    ContentReceiptEntity receipt =
        receiptRepository
            .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
            .orElse(null);
    return toView(repository.save(entity), receipt);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public NewsView create(final NewsSaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.create");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "新闻内容不能为空");
    }
    Instant now = Instant.now();
    ContentNewsEntity entity = new ContentNewsEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(actor.scopeType());
    entity.setTenantId(actor.tenantId());
    applyFields(entity, command, actor);
    entity.setStatus("DRAFT");
    entity.setCreatedBy(actor.userId());
    entity.setCreatedByName(actor.displayName());
    entity.setUpdatedBy(actor.userId());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    return toView(repository.save(entity), null);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public NewsView update(final String id, final NewsSaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.edit");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "新闻内容不能为空");
    }
    ContentNewsEntity entity = requireManageable(id, actor);
    applyFields(entity, command, actor);
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedAt(Instant.now());
    ContentReceiptEntity receipt =
        receiptRepository
            .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
            .orElse(null);
    return toView(repository.save(entity), receipt);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public NewsView publish(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.publish");
    ContentNewsEntity entity = requireManageable(id, actor);
    Instant now = Instant.now();
    entity.setStatus("PUBLISHED");
    if (entity.getPublishAt() == null) {
      entity.setPublishAt(now);
    }
    entity.setPublishedBy(actor.userId());
    entity.setPublishedByName(actor.displayName());
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedAt(now);
    ContentReceiptEntity receipt =
        receiptRepository
            .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
            .orElse(null);
    return toView(repository.save(entity), receipt);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public NewsView archive(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.manage");
    ContentNewsEntity entity = requireManageable(id, actor);
    entity.setStatus("ARCHIVED");
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedAt(Instant.now());
    ContentReceiptEntity receipt =
        receiptRepository
            .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
            .orElse(null);
    return toView(repository.save(entity), receipt);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public NewsView toggleLike(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    ContentNewsEntity entity = requireReadable(id, actor);
    if (!"PUBLISHED".equals(entity.getStatus())) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "仅已发布的新闻支持点赞");
    }
    Instant now = Instant.now();
    ContentReceiptEntity receipt =
        receiptRepository
            .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
            .orElseGet(
                () -> {
                  ContentReceiptEntity r = new ContentReceiptEntity();
                  r.setId(UUID.randomUUID().toString());
                  r.setContentType(TYPE);
                  r.setContentId(entity.getId());
                  r.setScopeType(entity.getScopeType());
                  r.setTenantId(entity.getTenantId());
                  r.setUserId(actor.userId());
                  r.setUserName(actor.displayName());
                  r.setDepartmentName(actor.departmentName());
                  r.setReadAt(now);
                  return r;
                });
    boolean nextLiked = !receipt.isLiked();
    receipt.setLiked(nextLiked);
    receipt.setLikedAt(nextLiked ? now : null);
    receiptRepository.save(receipt);
    entity.setLikeCount(
        receiptRepository.countByContentTypeAndContentIdAndLikedTrue(TYPE, entity.getId()));
    return toView(repository.save(entity), receipt);
  }

  @Override
  @Transactional(readOnly = true)
  public List<NewsCommentView> comments(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    ContentNewsEntity entity = requireReadable(id, actor);
    boolean moderator = actor.hasAuthority("content.news.manage");
    return commentRepository
        .findByNewsIdAndDeletedAtIsNullOrderByCreatedAtDesc(entity.getId())
        .stream()
        .filter(c -> moderator || "APPROVED".equals(c.getStatus()))
        .map(
            c ->
                new NewsCommentView(
                    c.getId(),
                    c.getNewsId(),
                    c.getUserName() != null ? c.getUserName() : "成员",
                    c.getBody(),
                    c.getStatus(),
                    moderator || actor.userId().equals(c.getUserId()),
                    c.getCreatedAt()))
        .toList();
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public NewsCommentView addComment(final String id, final NewsCommentCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    ContentNewsEntity entity = requireReadable(id, actor);
    if (!"PUBLISHED".equals(entity.getStatus()) || !entity.isAllowComments()) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "当前新闻未开放评论");
    }
    String body =
        ContentSupport.requireText(command == null ? null : command.body(), "评论内容", 1000);
    Instant now = Instant.now();
    ContentCommentEntity comment = new ContentCommentEntity();
    comment.setId(UUID.randomUUID().toString());
    comment.setNewsId(entity.getId());
    comment.setScopeType(entity.getScopeType());
    comment.setTenantId(entity.getTenantId());
    comment.setUserId(actor.userId());
    comment.setUserName(actor.displayName());
    comment.setBody(body);
    comment.setStatus("APPROVED");
    comment.setCreatedAt(now);
    comment.setUpdatedAt(now);
    ContentCommentEntity saved = commentRepository.save(comment);
    entity.setCommentCount(commentRepository.countByNewsIdAndDeletedAtIsNull(entity.getId()));
    repository.save(entity);
    return new NewsCommentView(
        saved.getId(),
        saved.getNewsId(),
        saved.getUserName(),
        saved.getBody(),
        saved.getStatus(),
        true,
        saved.getCreatedAt());
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void deleteComment(final String id, final String commentId) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    ContentNewsEntity entity = requireReadable(id, actor);
    ContentCommentEntity comment =
        commentRepository
            .findByIdAndNewsIdAndDeletedAtIsNull(commentId, entity.getId())
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    boolean moderator = actor.hasAuthority("content.news.manage");
    if (!moderator && !actor.userId().equals(comment.getUserId())) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
    Instant now = Instant.now();
    comment.setDeletedAt(now);
    comment.setUpdatedAt(now);
    commentRepository.save(comment);
    entity.setCommentCount(commentRepository.countByNewsIdAndDeletedAtIsNull(entity.getId()));
    repository.save(entity);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void delete(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.delete");
    ContentNewsEntity entity = requireManageable(id, actor);
    entity.setDeletedAt(Instant.now());
    entity.setUpdatedBy(actor.userId());
    entity.setUpdatedAt(Instant.now());
    repository.save(entity);
  }

  private void applyFields(
      final ContentNewsEntity entity,
      final NewsSaveCommand command,
      final ContentActorAccess.Actor actor) {
    entity.setTitle(ContentSupport.requireText(command.title(), "新闻标题", 240));
    entity.setTitleLocalizationJson(ContentSupport.writeJson(command.titleLocalization()));
    entity.setChannel(ContentSupport.normalizeEnum(command.channel(), CHANNELS, "COMPANY"));
    List<String> tags =
        command.tags() == null
            ? List.of()
            : command.tags().stream()
                .filter(t -> t != null && !t.isBlank())
                .map(String::trim)
                .distinct()
                .limit(10)
                .toList();
    entity.setTagsJson(ContentSupport.writeJson(tags));
    entity.setSummary(ContentSupport.optionalText(command.summary(), 500));
    entity.setContentMarkdown(ContentSupport.requireText(command.contentMarkdown(), "新闻正文", 80000));
    entity.setCoverImageUrl(ContentSupport.validateSafeUrl(command.coverImageUrl()));
    entity.setAttachmentsJson(
        ContentSupport.writeJson(ContentSupport.validateAttachments(command.attachments())));
    entity.setHeadline(Boolean.TRUE.equals(command.headline()));
    entity.setCarouselFeatured(Boolean.TRUE.equals(command.carouselFeatured()));
    entity.setCarouselOrder(command.carouselOrder() == null ? 100 : Math.max(0, Math.min(9999, command.carouselOrder())));
    entity.setAllowComments(command.allowComments() == null || Boolean.TRUE.equals(command.allowComments()));
    entity.setAuthorName(
        ContentSupport.optionalText(command.authorName(), 160) != null
            ? command.authorName().trim()
            : actor.displayName());
    entity.setSourceDepartmentName(
        ContentSupport.optionalText(command.sourceDepartmentName(), 160) != null
            ? command.sourceDepartmentName().trim()
            : actor.departmentName());
    entity.setPublishAt(command.publishAt());
  }

  private ContentNewsEntity requireReadable(
      final String id, final ContentActorAccess.Actor actor) {
    ContentNewsEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canAccessScope(entity.getScopeType(), entity.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_NOT_FOUND);
    }
    if (!"PUBLISHED".equals(entity.getStatus()) && !canManage(actor)) {
      throw new ContentException(ContentErrorCode.CONTENT_NOT_FOUND);
    }
    return entity;
  }

  private ContentNewsEntity requireManageable(
      final String id, final ContentActorAccess.Actor actor) {
    ContentNewsEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canManageScope(entity.getScopeType(), entity.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
    return entity;
  }

  private static boolean canManage(final ContentActorAccess.Actor actor) {
    return actor.hasAuthority("content.news.create")
        || actor.hasAuthority("content.news.edit")
        || actor.hasAuthority("content.news.publish")
        || actor.hasAuthority("content.news.manage");
  }

  private static void requireAuthority(final ContentActorAccess.Actor actor, final String authority) {
    if (!actor.hasAuthority(authority)) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
  }

  static NewsView toView(final ContentNewsEntity entity, final ContentReceiptEntity myReceipt) {
    return new NewsView(
        entity.getId(),
        entity.getScopeType(),
        entity.getTenantId(),
        entity.getTitle(),
        ContentSupport.readMap(entity.getTitleLocalizationJson()),
        entity.getChannel(),
        ContentSupport.readStringList(entity.getTagsJson()),
        entity.getSummary(),
        entity.getContentMarkdown(),
        entity.getCoverImageUrl(),
        ContentSupport.readAttachments(entity.getAttachmentsJson()),
        entity.getStatus(),
        entity.isHeadline(),
        entity.isCarouselFeatured(),
        entity.getCarouselOrder(),
        entity.isAllowComments(),
        entity.getAuthorName(),
        entity.getSourceDepartmentName(),
        entity.getViewCount(),
        entity.getLikeCount(),
        entity.getCommentCount(),
        myReceipt != null && myReceipt.isLiked(),
        entity.getPublishAt(),
        entity.getPublishedByName(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }
}
