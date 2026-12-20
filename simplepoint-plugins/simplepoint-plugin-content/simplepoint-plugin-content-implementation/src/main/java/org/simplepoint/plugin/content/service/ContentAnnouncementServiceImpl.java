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
import org.simplepoint.plugin.content.api.entity.ContentAnnouncementEntity;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentAttachmentItem;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptSummaryView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptView;
import org.simplepoint.plugin.content.api.service.ContentAnnouncementService;
import org.simplepoint.plugin.content.repository.ContentAnnouncementRepository;
import org.simplepoint.plugin.content.repository.ContentReceiptRepository;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Enterprise Announcements domain service with audience targeting, mandatory ack, and notification delivery. */
@Service
public class ContentAnnouncementServiceImpl implements ContentAnnouncementService {

  private static final Logger log = LoggerFactory.getLogger(ContentAnnouncementServiceImpl.class);
  private static final String TYPE = "ANNOUNCEMENT";
  private static final Set<String> CATEGORIES =
      Set.of("GENERAL", "URGENT", "HR", "FINANCE", "IT", "ADMIN");
  private static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "HIGH", "URGENT");
  private static final Set<String> AUDIENCES = Set.of("ALL", "DEPARTMENT", "ROLE", "USER");
  private static final Set<String> LIKE_FIELDS = Set.of("code", "title");
  private static final Set<String> EXACT_FIELDS =
      Set.of("category", "priority", "status", "audienceType");
  private static final Set<String> BOOL_FIELDS = Set.of("pinned", "requireAck");
  private static final Set<String> SORTABLE_FIELDS =
      Set.of("code", "title", "category", "priority", "status", "pinned", "publishAt", "createdAt");

  private final ContentAnnouncementRepository repository;
  private final ContentReceiptRepository receiptRepository;
  private final ContentActorAccess actorAccess;
  private final NotificationDeliveryService notificationDelivery;
  private final TransactionTemplate tx;

  public ContentAnnouncementServiceImpl(
      final ContentAnnouncementRepository repository,
      final ContentReceiptRepository receiptRepository,
      final ContentActorAccess actorAccess,
      final NotificationDeliveryService notificationDelivery,
      final PlatformTransactionManager txManager) {
    this.repository = repository;
    this.receiptRepository = receiptRepository;
    this.actorAccess = actorAccess;
    this.notificationDelivery = notificationDelivery;
    this.tx = new TransactionTemplate(txManager);
  }

  @Override
  public ContentCapabilitiesView capabilities() {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return new ContentCapabilitiesView(
        actor.scopeType(),
        actor.tenantId(),
        actor.hasAuthority("content.announcements.create"),
        actor.hasAuthority("content.announcements.edit"),
        actor.hasAuthority("content.announcements.publish"),
        actor.hasAuthority("content.announcements.manage"),
        actor.hasAuthority("content.announcements.delete"),
        actor.hasAuthority("content.announcements.view"),
        false);
  }

  @Override
  public ContentPageView<AnnouncementView> page(
      final Map<String, String> query, final Pageable pageable) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    boolean canManage = canManage(actor);
    Pageable normalized =
        ContentSupport.normalizePageable(
            pageable,
            SORTABLE_FIELDS,
            Sort.by(
                Sort.Order.desc("pinned"),
                Sort.Order.desc("createdAt"),
                Sort.Order.desc("id")));
    Page<ContentAnnouncementEntity> page =
        repository.findAll(
            ContentSupport.buildScopeAndFilterSpec(
                actor, canManage, "PUBLISHED", query, LIKE_FIELDS, EXACT_FIELDS, BOOL_FIELDS),
            normalized);
    List<String> ids = page.getContent().stream().map(ContentAnnouncementEntity::getId).toList();
    Map<String, ContentReceiptEntity> myReceipts =
        ids.isEmpty()
            ? Map.of()
            : receiptRepository
                .findByContentTypeAndContentIdInAndUserId(TYPE, ids, actor.userId())
                .stream()
                .collect(Collectors.toMap(ContentReceiptEntity::getContentId, Function.identity(), (a, b) -> a));
    Page<AnnouncementView> views =
        page.map(entity -> toView(entity, myReceipts.get(entity.getId())));
    return ContentSupport.toPageView(views);
  }

  @Override
  public AnnouncementView detail(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return tx.execute(
        status -> {
          ContentAnnouncementEntity entity = requireReadable(id, actor);
          entity.setViewCount(entity.getViewCount() + 1);
          ContentReceiptEntity receipt =
              receiptRepository
                  .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                  .orElse(null);
          if (receipt == null && "PUBLISHED".equals(entity.getStatus())) {
            receipt = new ContentReceiptEntity();
            receipt.setId(UUID.randomUUID().toString());
            receipt.setContentType(TYPE);
            receipt.setContentId(entity.getId());
            receipt.setScopeType(entity.getScopeType());
            receipt.setTenantId(entity.getTenantId());
            receipt.setUserId(actor.userId());
            receipt.setUserName(actor.displayName());
            receipt.setDepartmentName(actor.departmentName());
            receipt.setReadAt(Instant.now());
            receiptRepository.save(receipt);
            entity.setReadCount(receiptRepository.countByContentTypeAndContentId(TYPE, entity.getId()));
          }
          ContentAnnouncementEntity saved = repository.save(entity);
          return toView(saved, receipt);
        });
  }

  @Override
  public AnnouncementView create(final AnnouncementSaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.announcements.create");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "公告内容不能为空");
    }
    return tx.execute(
        status -> {
          Instant now = Instant.now();
          ContentAnnouncementEntity entity = new ContentAnnouncementEntity();
          entity.setId(UUID.randomUUID().toString());
          entity.setScopeType(actor.scopeType());
          entity.setTenantId(actor.tenantId());
          entity.setCode(
              ContentSupport.optionalText(command.code(), 64) != null
                  ? command.code().trim()
                  : "ANN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
          applyFields(entity, command);
          entity.setStatus("DRAFT");
          entity.setCreatedBy(actor.userId());
          entity.setCreatedByName(actor.displayName());
          entity.setUpdatedBy(actor.userId());
          entity.setCreatedAt(now);
          entity.setUpdatedAt(now);
          return toView(repository.save(entity), null);
        });
  }

  @Override
  public AnnouncementView update(final String id, final AnnouncementSaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.announcements.edit");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "公告内容不能为空");
    }
    return tx.execute(
        status -> {
          ContentAnnouncementEntity entity = requireManageable(id, actor);
          if (ContentSupport.optionalText(command.code(), 64) != null) {
            entity.setCode(command.code().trim());
          }
          applyFields(entity, command);
          entity.setUpdatedBy(actor.userId());
          entity.setUpdatedAt(Instant.now());
          ContentReceiptEntity receipt =
              receiptRepository
                  .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                  .orElse(null);
          return toView(repository.save(entity), receipt);
        });
  }

  @Override
  public AnnouncementView publish(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.announcements.publish");

    // Resolve target members outside DB transaction so no lock is held during directory RPC.
    ContentAnnouncementEntity existing =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canManageScope(existing.getScopeType(), existing.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
    List<String> audienceIds = ContentSupport.readStringList(existing.getAudienceIdsJson());
    List<MemberSnapshot> targets =
        actorAccess.resolveTargetMembers(existing.getTenantId(), existing.getAudienceType(), audienceIds);

    AnnouncementView publishedView =
        tx.execute(
            status -> {
              ContentAnnouncementEntity entity = requireManageable(id, actor);
              Instant now = Instant.now();
              entity.setStatus("PUBLISHED");
              if (entity.getPublishAt() == null) {
                entity.setPublishAt(now);
              }
              entity.setPublishedBy(actor.userId());
              entity.setPublishedByName(actor.displayName());
              entity.setTargetUserCount(targets.size());
              entity.setUpdatedBy(actor.userId());
              entity.setUpdatedAt(now);
              ContentAnnouncementEntity saved = repository.save(entity);
              ContentReceiptEntity receipt =
                  receiptRepository
                      .findByContentTypeAndContentIdAndUserId(TYPE, saved.getId(), actor.userId())
                      .orElse(null);
              return toView(saved, receipt);
            });

    // Deliver notifications OUTSIDE database transaction!
    deliverNotifications(publishedView, targets, "publish");
    return publishedView;
  }

  @Override
  public AnnouncementView archive(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.announcements.manage");
    return tx.execute(
        status -> {
          ContentAnnouncementEntity entity = requireManageable(id, actor);
          entity.setStatus("ARCHIVED");
          entity.setUpdatedBy(actor.userId());
          entity.setUpdatedAt(Instant.now());
          ContentReceiptEntity receipt =
              receiptRepository
                  .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                  .orElse(null);
          return toView(repository.save(entity), receipt);
        });
  }

  @Override
  public AnnouncementView acknowledge(final String id, final AcknowledgeCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return tx.execute(
        status -> {
          ContentAnnouncementEntity entity = requireReadable(id, actor);
          if (!"PUBLISHED".equals(entity.getStatus())) {
            throw new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "仅已发布的公告支持签收");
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
                        r.setReadAt(now);
                        return r;
                      });
          receipt.setUserName(actor.displayName());
          receipt.setDepartmentName(actor.departmentName());
          receipt.setAcknowledged(true);
          receipt.setAcknowledgedAt(now);
          receipt.setAckRemark(
              command == null ? null : ContentSupport.optionalText(command.remark(), 300));
          receiptRepository.save(receipt);
          entity.setReadCount(receiptRepository.countByContentTypeAndContentId(TYPE, entity.getId()));
          entity.setAckCount(
              receiptRepository.countByContentTypeAndContentIdAndAcknowledgedTrue(TYPE, entity.getId()));
          return toView(repository.save(entity), receipt);
        });
  }

  @Override
  public ContentReceiptSummaryView receipts(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.announcements.manage");
    ContentAnnouncementEntity entity = requireManageable(id, actor);
    List<ContentReceiptEntity> rows =
        receiptRepository.findByContentTypeAndContentIdOrderByReadAtDesc(TYPE, entity.getId());
    long readCount = rows.size();
    long ackCount = rows.stream().filter(ContentReceiptEntity::isAcknowledged).count();
    long targetCount = Math.max(entity.getTargetUserCount(), readCount);
    long unackedCount = entity.isRequireAck() ? Math.max(0L, targetCount - ackCount) : 0L;
    List<ContentReceiptView> items =
        rows.stream()
            .map(
                r ->
                    new ContentReceiptView(
                        r.getId(),
                        r.getUserName() != null ? r.getUserName() : "成员",
                        r.getDepartmentName(),
                        r.getReadAt(),
                        r.isAcknowledged(),
                        r.getAcknowledgedAt(),
                        r.getAckRemark()))
            .toList();
    return new ContentReceiptSummaryView(targetCount, readCount, ackCount, unackedCount, items);
  }

  @Override
  public int remindUnacknowledged(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.announcements.manage");
    ContentAnnouncementEntity entity = requireManageable(id, actor);
    if (!"PUBLISHED".equals(entity.getStatus()) || !entity.isRequireAck()) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "仅已发布且要求签收的公告可发起催办");
    }
    List<String> audienceIds = ContentSupport.readStringList(entity.getAudienceIdsJson());
    List<MemberSnapshot> targets =
        actorAccess.resolveTargetMembers(entity.getTenantId(), entity.getAudienceType(), audienceIds);
    Set<String> ackedUsers =
        receiptRepository.findByContentTypeAndContentIdOrderByReadAtDesc(TYPE, entity.getId()).stream()
            .filter(ContentReceiptEntity::isAcknowledged)
            .map(ContentReceiptEntity::getUserId)
            .collect(Collectors.toSet());
    List<MemberSnapshot> unacked =
        targets.stream().filter(m -> !ackedUsers.contains(m.userId())).toList();
    deliverNotifications(toView(entity, null), unacked, "remind-" + Instant.now().getEpochSecond());
    return unacked.size();
  }

  @Override
  public void delete(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.announcements.delete");
    tx.executeWithoutResult(
        status -> {
          ContentAnnouncementEntity entity = requireManageable(id, actor);
          entity.setDeletedAt(Instant.now());
          entity.setUpdatedBy(actor.userId());
          entity.setUpdatedAt(Instant.now());
          repository.save(entity);
        });
  }

  private void applyFields(
      final ContentAnnouncementEntity entity, final AnnouncementSaveCommand command) {
    entity.setTitle(ContentSupport.requireText(command.title(), "公告标题", 240));
    entity.setTitleLocalizationJson(ContentSupport.writeJson(command.titleLocalization()));
    entity.setSummary(ContentSupport.optionalText(command.summary(), 500));
    entity.setContentMarkdown(ContentSupport.requireText(command.contentMarkdown(), "公告正文", 50000));
    entity.setCategory(ContentSupport.normalizeEnum(command.category(), CATEGORIES, "GENERAL"));
    entity.setPriority(ContentSupport.normalizeEnum(command.priority(), PRIORITIES, "NORMAL"));
    entity.setPinned(Boolean.TRUE.equals(command.pinned()));
    entity.setPopupOnLogin(Boolean.TRUE.equals(command.popupOnLogin()));
    entity.setRequireAck(Boolean.TRUE.equals(command.requireAck()));
    entity.setAudienceType(ContentSupport.normalizeEnum(command.audienceType(), AUDIENCES, "ALL"));
    entity.setAudienceIdsJson(
        ContentSupport.writeJson(command.audienceIds() == null ? List.of() : command.audienceIds()));
    List<ContentAttachmentItem> attachments = ContentSupport.validateAttachments(command.attachments());
    entity.setAttachmentsJson(ContentSupport.writeJson(attachments));
    entity.setWorkflowDefinitionKey(ContentSupport.optionalText(command.workflowDefinitionKey(), 128));
    entity.setPublishAt(command.publishAt());
    entity.setExpireAt(command.expireAt());
  }

  private void deliverNotifications(
      final AnnouncementView view, final List<MemberSnapshot> targets, final String keyPrefix) {
    if (notificationDelivery == null || targets.isEmpty()) {
      return;
    }
    NotificationPriority priority =
        "URGENT".equals(view.priority()) || "HIGH".equals(view.priority())
            ? NotificationPriority.HIGH
            : NotificationPriority.NORMAL;
    String body =
        view.summary() != null && !view.summary().isBlank()
            ? view.summary()
            : (view.requireAck() ? "请及时阅读并完成公告签收：" + view.title() : view.title());
    String link = "/content/announcements?id=" + view.id();
    for (MemberSnapshot member : targets) {
      if (member == null || member.userId() == null || member.userId().isBlank()) {
        continue;
      }
      try {
        notificationDelivery.deliver(
            new NotificationDeliveryCommand(
                "content.announcement",
                "ann:" + view.id() + ":" + keyPrefix + ":" + member.userId(),
                member.userId(),
                (view.requireAck() ? "【需签收公告】" : "【通知公告】") + view.title(),
                body,
                link,
                priority,
                view.expireAt(),
                view.tenantId()));
      } catch (RuntimeException ex) {
        log.warn("Announcement notification delivery skipped for user {}: {}", member.userId(), ex.getMessage());
      }
    }
  }

  private ContentAnnouncementEntity requireReadable(
      final String id, final ContentActorAccess.Actor actor) {
    ContentAnnouncementEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canAccessScope(entity.getScopeType(), entity.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_NOT_FOUND);
    }
    if (!"PUBLISHED".equals(entity.getStatus()) && !canManage(actor)) {
      throw new ContentException(ContentErrorCode.CONTENT_NOT_FOUND);
    }
    if ("PUBLISHED".equals(entity.getStatus())
        && !canManage(actor)
        && !actorAccess.matchesAudience(
            actor, entity.getAudienceType(), ContentSupport.readStringList(entity.getAudienceIdsJson()))) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
    return entity;
  }

  private ContentAnnouncementEntity requireManageable(
      final String id, final ContentActorAccess.Actor actor) {
    ContentAnnouncementEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canManageScope(entity.getScopeType(), entity.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
    return entity;
  }

  private static boolean canManage(final ContentActorAccess.Actor actor) {
    return actor.hasAuthority("content.announcements.create")
        || actor.hasAuthority("content.announcements.edit")
        || actor.hasAuthority("content.announcements.publish")
        || actor.hasAuthority("content.announcements.manage");
  }

  private static void requireAuthority(final ContentActorAccess.Actor actor, final String authority) {
    if (!actor.hasAuthority(authority)) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
  }

  static AnnouncementView toView(
      final ContentAnnouncementEntity entity, final ContentReceiptEntity myReceipt) {
    String progress =
        entity.isRequireAck()
            ? entity.getAckCount() + " / " + Math.max(entity.getTargetUserCount(), entity.getAckCount())
            : entity.getReadCount() + " 已读";
    return new AnnouncementView(
        entity.getId(),
        entity.getScopeType(),
        entity.getTenantId(),
        entity.getCode(),
        entity.getTitle(),
        ContentSupport.readMap(entity.getTitleLocalizationJson()),
        entity.getSummary(),
        entity.getContentMarkdown(),
        entity.getCategory(),
        entity.getPriority(),
        entity.getStatus(),
        entity.getAudienceType(),
        ContentSupport.readStringList(entity.getAudienceIdsJson()),
        entity.isPinned(),
        entity.isPopupOnLogin(),
        entity.isRequireAck(),
        progress,
        ContentSupport.readAttachments(entity.getAttachmentsJson()),
        entity.getWorkflowDefinitionKey(),
        entity.getWorkflowInstanceId(),
        entity.getPublishedByName(),
        entity.getPublishAt(),
        entity.getExpireAt(),
        entity.getViewCount(),
        entity.getReadCount(),
        entity.getAckCount(),
        entity.getTargetUserCount(),
        myReceipt != null,
        myReceipt != null && myReceipt.isAcknowledged(),
        myReceipt == null ? null : myReceipt.getAcknowledgedAt(),
        entity.getCreatedByName(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }
}
