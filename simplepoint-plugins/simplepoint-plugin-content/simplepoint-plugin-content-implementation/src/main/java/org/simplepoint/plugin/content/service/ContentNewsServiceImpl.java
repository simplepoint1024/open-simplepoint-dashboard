package org.simplepoint.plugin.content.service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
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
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
  private final @Nullable ObjectProvider<SchedulerControlPort> schedulerControlProvider;
  private final @Nullable TransactionTemplate tx;

  /** Creates the news service without optional scheduler/transaction dependencies (test convenience). */
  public ContentNewsServiceImpl(
      final ContentNewsRepository repository,
      final ContentReceiptRepository receiptRepository,
      final ContentCommentRepository commentRepository,
      final ContentActorAccess actorAccess) {
    this(repository, receiptRepository, commentRepository, actorAccess, null, null);
  }

  /** Creates the news service with persistence, actor access, scheduler, and transaction dependencies. */
  @Autowired
  public ContentNewsServiceImpl(
      final ContentNewsRepository repository,
      final ContentReceiptRepository receiptRepository,
      final ContentCommentRepository commentRepository,
      final ContentActorAccess actorAccess,
      final @Nullable ObjectProvider<SchedulerControlPort> schedulerControlProvider,
      @Autowired(required = false) @Nullable final PlatformTransactionManager txManager) {
    this.repository = repository;
    this.receiptRepository = receiptRepository;
    this.commentRepository = commentRepository;
    this.actorAccess = actorAccess;
    this.schedulerControlProvider = schedulerControlProvider;
    this.tx = txManager == null ? null : new TransactionTemplate(txManager);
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
    return inTx(
        () -> {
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
                      .collect(
                          Collectors.toMap(
                              ContentReceiptEntity::getContentId, Function.identity(), (a, b) -> a));
          return ContentSupport.toPageView(
              page.map(entity -> toView(entity, myReceipts.get(entity.getId()))));
        });
  }

  @Override
  public NewsView detail(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return inTx(
        () -> {
          ContentNewsEntity entity = requireReadable(id, actor);
          entity.setViewCount(entity.getViewCount() + 1);
          ContentReceiptEntity receipt =
              receiptRepository
                  .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                  .orElse(null);
          return toView(repository.save(entity), receipt);
        });
  }

  @Override
  public NewsView create(final NewsSaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.create");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "新闻内容不能为空");
    }
    return inTx(
        () -> {
          ContentNewsEntity entity = new ContentNewsEntity();
          entity.setId(UUID.randomUUID().toString());
          entity.setScopeType(actor.scopeType());
          entity.setTenantId(actor.tenantId());
          applyFields(entity, command, actor);
          entity.setStatus("DRAFT");
          entity.setCreatedBy(actor.userId());
          entity.setCreatedByName(actor.displayName());
          entity.setUpdatedBy(actor.userId());
          Instant now = Instant.now();
          entity.setCreatedAt(now);
          entity.setUpdatedAt(now);
          return toView(repository.save(entity), null);
        });
  }

  @Override
  public NewsView update(final String id, final NewsSaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.edit");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "新闻内容不能为空");
    }
    NewsView updated =
        inTx(
            () -> {
              ContentNewsEntity entity = requireManageable(id, actor);
              applyFields(entity, command, actor);
              entity.setUpdatedBy(actor.userId());
              entity.setUpdatedAt(Instant.now());
              ContentReceiptEntity receipt =
                  receiptRepository
                      .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                      .orElse(null);
              return toView(repository.save(entity), receipt);
            });
    if ("SCHEDULED".equals(updated.status())) {
      if (updated.publishAt() != null && updated.publishAt().isAfter(Instant.now())) {
        ContentSchedulerSupport.upsertOneShotJob(
            schedulerControlProvider,
            updated.tenantId(),
            TYPE,
            updated.id(),
            ContentSchedulerSupport.ACTION_PUBLISH,
            updated.title(),
            updated.publishAt(),
            actor.userId());
      } else {
        ContentSchedulerSupport.cancelJob(
            schedulerControlProvider,
            updated.tenantId(),
            TYPE,
            updated.id(),
            ContentSchedulerSupport.ACTION_PUBLISH,
            actor.userId());
      }
    }
    return updated;
  }

  @Override
  public NewsView publish(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.publish");
    PublishOutcome outcome =
        inTx(
            () -> {
              ContentNewsEntity entity = requireManageable(id, actor);
              Instant now = Instant.now();
              boolean wasScheduled = "SCHEDULED".equals(entity.getStatus());
              if (entity.getPublishAt() != null && entity.getPublishAt().isAfter(now)) {
                entity.setStatus("SCHEDULED");
                entity.setUpdatedBy(actor.userId());
                entity.setUpdatedAt(now);
                ContentReceiptEntity receipt =
                    receiptRepository
                        .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                        .orElse(null);
                return new PublishOutcome(toView(repository.save(entity), receipt), true, wasScheduled);
              }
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
              return new PublishOutcome(toView(repository.save(entity), receipt), false, wasScheduled);
            });

    // Manage scheduled publish jobs strictly OUTSIDE database transaction.
    if (outcome.scheduled()) {
      ContentSchedulerSupport.upsertOneShotJob(
          schedulerControlProvider,
          outcome.view().tenantId(),
          TYPE,
          outcome.view().id(),
          ContentSchedulerSupport.ACTION_PUBLISH,
          outcome.view().title(),
          outcome.view().publishAt(),
          actor.userId());
    } else if (outcome.wasScheduled()) {
      ContentSchedulerSupport.cancelJob(
          schedulerControlProvider,
          outcome.view().tenantId(),
          TYPE,
          outcome.view().id(),
          ContentSchedulerSupport.ACTION_PUBLISH,
          actor.userId());
    }
    return outcome.view();
  }

  @Override
  public NewsView archive(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.manage");
    NewsView archived =
        inTx(
            () -> {
              ContentNewsEntity entity = requireManageable(id, actor);
              entity.setStatus("ARCHIVED");
              entity.setUpdatedBy(actor.userId());
              entity.setUpdatedAt(Instant.now());
              ContentReceiptEntity receipt =
                  receiptRepository
                      .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                      .orElse(null);
              return toView(repository.save(entity), receipt);
            });
    ContentSchedulerSupport.cancelRecordJobs(
        schedulerControlProvider, archived.tenantId(), archived.id(), actor.userId());
    return archived;
  }

  @Override
  public NewsView toggleLike(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return inTx(
        () -> {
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
        });
  }

  @Override
  public List<NewsCommentView> comments(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return inTx(
        () -> {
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
        });
  }

  @Override
  public NewsCommentView addComment(final String id, final NewsCommentCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return inTx(
        () -> {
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
        });
  }

  @Override
  public void deleteComment(final String id, final String commentId) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    inTx(
        () -> {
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
          return null;
        });
  }

  @Override
  public void delete(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.news.delete");
    String tenantId =
        inTx(
            () -> {
              ContentNewsEntity entity = requireManageable(id, actor);
              entity.setDeletedAt(Instant.now());
              entity.setUpdatedBy(actor.userId());
              entity.setUpdatedAt(Instant.now());
              repository.save(entity);
              return entity.getTenantId();
            });
    ContentSchedulerSupport.cancelRecordJobs(
        schedulerControlProvider, tenantId, id, actor.userId());
  }

  /** Executes an idempotent scheduled lifecycle action invoked by {@link ContentLifecycleCallbackPortImpl}. */
  Map<String, Object> executeScheduledAction(
      final @Nullable String tenantId, final String id, final String action) {
    ContentNewsEntity entity = repository.findByIdAndDeletedAtIsNull(id).orElse(null);
    if (entity == null
        || !ContentSchedulerSupport.tenantMatches(
            entity.getScopeType(), entity.getTenantId(), tenantId)) {
      return Map.of("executed", false, "status", "SKIPPED", "reason", "NOT_FOUND");
    }
    String normalized = action == null ? "" : action.trim().toUpperCase(Locale.ROOT);
    return switch (normalized) {
      case ContentSchedulerSupport.ACTION_PUBLISH -> {
        if ("PUBLISHED".equals(entity.getStatus()) || "ARCHIVED".equals(entity.getStatus())) {
          yield Map.of(
              "executed", false,
              "status", entity.getStatus(),
              "reason", "ALREADY_" + entity.getStatus());
        }
        inTx(
            () -> {
              ContentNewsEntity managed = repository.findByIdAndDeletedAtIsNull(id).orElse(null);
              if (managed != null
                  && !"PUBLISHED".equals(managed.getStatus())
                  && !"ARCHIVED".equals(managed.getStatus())) {
                Instant now = Instant.now();
                managed.setStatus("PUBLISHED");
                if (managed.getPublishAt() == null || managed.getPublishAt().isAfter(now)) {
                  managed.setPublishAt(now);
                }
                managed.setPublishedBy(
                    managed.getCreatedBy() != null ? managed.getCreatedBy() : "scheduler");
                managed.setPublishedByName(
                    managed.getCreatedByName() != null ? managed.getCreatedByName() : "定时调度");
                managed.setUpdatedBy("scheduler");
                managed.setUpdatedAt(now);
                repository.save(managed);
              }
              return null;
            });
        yield Map.of(
            "executed", true,
            "status", "PUBLISHED",
            "summary", "新闻已按计划自动发布：" + entity.getTitle());
      }
      case ContentSchedulerSupport.ACTION_EXPIRE -> {
        if ("ARCHIVED".equals(entity.getStatus())) {
          yield Map.of("executed", false, "status", "ARCHIVED", "reason", "ALREADY_ARCHIVED");
        }
        if (!"PUBLISHED".equals(entity.getStatus())) {
          yield Map.of(
              "executed", false, "status", entity.getStatus(), "reason", "NOT_PUBLISHED");
        }
        inTx(
            () -> {
              ContentNewsEntity managed = repository.findByIdAndDeletedAtIsNull(id).orElse(null);
              if (managed != null && "PUBLISHED".equals(managed.getStatus())) {
                managed.setStatus("ARCHIVED");
                managed.setUpdatedBy("scheduler");
                managed.setUpdatedAt(Instant.now());
                repository.save(managed);
              }
              return null;
            });
        yield Map.of(
            "executed", true,
            "status", "ARCHIVED",
            "summary", "新闻已到期自动归档：" + entity.getTitle());
      }
      default ->
          throw new ContentException(
              ContentErrorCode.CONTENT_INVALID_REQUEST, "不支持的新闻定时动作: " + action);
    };
  }

  private <T> T inTx(final Supplier<T> action) {
    if (tx == null) {
      return action.get();
    }
    return tx.execute(status -> action.get());
  }

  private record PublishOutcome(NewsView view, boolean scheduled, boolean wasScheduled) {}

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
