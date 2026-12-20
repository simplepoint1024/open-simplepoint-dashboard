package org.simplepoint.plugin.content.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.RemoveDocumentCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentResult;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.content.api.entity.ContentPolicyEntity;
import org.simplepoint.plugin.content.api.entity.ContentPolicyRevisionEntity;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptSummaryView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRepealCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyReviseCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRevisionView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicySaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.service.ContentPolicyService;
import org.simplepoint.plugin.content.repository.ContentPolicyRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRevisionRepository;
import org.simplepoint.plugin.content.repository.ContentReceiptRepository;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Enterprise Policies & Regulations service featuring multi-version revision history, effective/
 * superseded/repealed lifecycle, employee acknowledgement, and automatic AI knowledge-base RAG sync.
 */
@Service
public class ContentPolicyServiceImpl implements ContentPolicyService {

  private static final Logger log = LoggerFactory.getLogger(ContentPolicyServiceImpl.class);
  private static final String TYPE = "POLICY";
  public static final String POLICY_KB_CODE = "enterprise-policies";
  private static final Set<String> CATEGORIES =
      Set.of("HR", "FINANCE", "IT_SECURITY", "COMPLIANCE", "ADMIN", "OPERATIONS");
  private static final Set<String> AUDIENCES = Set.of("ALL", "DEPARTMENT", "ROLE", "USER");
  private static final Set<String> LIKE_FIELDS =
      Set.of("documentNumber", "title", "versionLabel", "issuingDepartmentName");
  private static final Set<String> EXACT_FIELDS =
      Set.of("category", "status", "aiKnowledgeSyncStatus");
  private static final Set<String> SORTABLE_FIELDS =
      Set.of(
          "documentNumber",
          "title",
          "category",
          "versionLabel",
          "status",
          "effectiveDate",
          "createdAt");

  private final ContentPolicyRepository repository;
  private final ContentPolicyRevisionRepository revisionRepository;
  private final ContentReceiptRepository receiptRepository;
  private final ContentActorAccess actorAccess;
  private final NotificationDeliveryService notificationDelivery;
  private final ObjectProvider<AiKnowledgeSyncPort> knowledgeSyncProvider;
  private final @Nullable ObjectProvider<SchedulerControlPort> schedulerControlProvider;
  private final @Nullable ObjectProvider<WorkflowAiToolPort> workflowAiToolProvider;
  private final TransactionTemplate tx;

  /** Creates the policy service without optional scheduler/workflow providers (test convenience). */
  public ContentPolicyServiceImpl(
      final ContentPolicyRepository repository,
      final ContentPolicyRevisionRepository revisionRepository,
      final ContentReceiptRepository receiptRepository,
      final ContentActorAccess actorAccess,
      final NotificationDeliveryService notificationDelivery,
      final ObjectProvider<AiKnowledgeSyncPort> knowledgeSyncProvider,
      final PlatformTransactionManager txManager) {
    this(
        repository,
        revisionRepository,
        receiptRepository,
        actorAccess,
        notificationDelivery,
        knowledgeSyncProvider,
        null,
        null,
        txManager);
  }

  /** Creates the policy service with persistence, notification, AI sync, scheduler, workflow, and transaction dependencies. */
  @Autowired
  public ContentPolicyServiceImpl(
      final ContentPolicyRepository repository,
      final ContentPolicyRevisionRepository revisionRepository,
      final ContentReceiptRepository receiptRepository,
      final ContentActorAccess actorAccess,
      final NotificationDeliveryService notificationDelivery,
      final ObjectProvider<AiKnowledgeSyncPort> knowledgeSyncProvider,
      final @Nullable ObjectProvider<SchedulerControlPort> schedulerControlProvider,
      final @Nullable ObjectProvider<WorkflowAiToolPort> workflowAiToolProvider,
      final PlatformTransactionManager txManager) {
    this.repository = repository;
    this.revisionRepository = revisionRepository;
    this.receiptRepository = receiptRepository;
    this.actorAccess = actorAccess;
    this.notificationDelivery = notificationDelivery;
    this.knowledgeSyncProvider = knowledgeSyncProvider;
    this.schedulerControlProvider = schedulerControlProvider;
    this.workflowAiToolProvider = workflowAiToolProvider;
    this.tx = new TransactionTemplate(txManager);
  }

  @Override
  public ContentCapabilitiesView capabilities() {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return new ContentCapabilitiesView(
        actor.scopeType(),
        actor.tenantId(),
        actor.hasAuthority("content.policies.create"),
        actor.hasAuthority("content.policies.edit"),
        actor.hasAuthority("content.policies.publish"),
        actor.hasAuthority("content.policies.manage"),
        actor.hasAuthority("content.policies.delete"),
        actor.hasAuthority("content.policies.view"),
        false);
  }

  @Override
  public ContentPageView<PolicyView> page(
      final Map<String, String> query, final Pageable pageable) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    boolean canManage = canManage(actor);
    Pageable normalized =
        ContentSupport.normalizePageable(
            pageable,
            SORTABLE_FIELDS,
            Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    Page<ContentPolicyEntity> page =
        repository.findAll(
            ContentSupport.buildScopeAndFilterSpec(
                actor, canManage, "EFFECTIVE", query, LIKE_FIELDS, EXACT_FIELDS, Set.of()),
            normalized);
    List<String> ids = page.getContent().stream().map(ContentPolicyEntity::getId).toList();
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
  public PolicyView detail(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return tx.execute(
        status -> {
          ContentPolicyEntity entity = requireReadable(id, actor);
          entity.setViewCount(entity.getViewCount() + 1);
          ContentReceiptEntity receipt =
              receiptRepository
                  .findByContentTypeAndContentIdAndUserId(TYPE, entity.getId(), actor.userId())
                  .orElse(null);
          if (receipt == null && "EFFECTIVE".equals(entity.getStatus())) {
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
          }
          return toView(repository.save(entity), receipt);
        });
  }

  @Override
  public PolicyView create(final PolicySaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.create");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "规章制度内容不能为空");
    }
    String resolvedDeptName = resolveDepartmentName(actor, command.issuingDepartmentId(), command.issuingDepartmentName());
    return tx.execute(
        status -> {
          Instant now = Instant.now();
          String id = UUID.randomUUID().toString();
          ContentPolicyEntity entity = new ContentPolicyEntity();
          entity.setId(id);
          entity.setScopeType(actor.scopeType());
          entity.setTenantId(actor.tenantId());
          entity.setPolicySeriesId(id);
          entity.setDocumentNumber(
              ContentSupport.optionalText(command.documentNumber(), 80) != null
                  ? command.documentNumber().trim()
                  : "POL-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
          entity.setVersionNumber(1);
          entity.setVersionLabel(
              ContentSupport.optionalText(command.versionLabel(), 32) != null
                  ? command.versionLabel().trim()
                  : "v1.0");
          applyFields(entity, command, resolvedDeptName);
          entity.setStatus("DRAFT");
          entity.setAiKnowledgeSyncStatus("NOT_SYNCED");
          entity.setCreatedBy(actor.userId());
          entity.setCreatedByName(actor.displayName());
          entity.setUpdatedBy(actor.userId());
          entity.setCreatedAt(now);
          entity.setUpdatedAt(now);
          return toView(repository.save(entity), null);
        });
  }

  @Override
  public PolicyView update(final String id, final PolicySaveCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.edit");
    if (command == null) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "规章制度内容不能为空");
    }
    String resolvedDeptName = resolveDepartmentName(actor, command.issuingDepartmentId(), command.issuingDepartmentName());
    return tx.execute(
        status -> {
          ContentPolicyEntity entity = requireManageable(id, actor);
          if ("SUPERSEDED".equals(entity.getStatus()) || "REPEALED".equals(entity.getStatus())) {
            throw new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "已替代或已废止的制度版本不可编辑，请基于现行版本发起修订");
          }
          if (ContentSupport.optionalText(command.documentNumber(), 80) != null) {
            entity.setDocumentNumber(command.documentNumber().trim());
          }
          if (ContentSupport.optionalText(command.versionLabel(), 32) != null) {
            entity.setVersionLabel(command.versionLabel().trim());
          }
          applyFields(entity, command, resolvedDeptName);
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
  public PolicyView submitForApproval(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    if (!actor.hasAuthority("content.policies.publish")
        && !actor.hasAuthority("content.policies.edit")) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }

    PolicyApprovalPreparation prep =
        tx.execute(
            status -> {
              ContentPolicyEntity entity = requireManageable(id, actor);
              String defKey = ContentSupport.optionalText(entity.getWorkflowDefinitionKey(), 128);
              if (defKey == null) {
                throw new ContentException(
                    ContentErrorCode.CONTENT_INVALID_STATE, "未配置关联审批流程，无法提交审批");
              }
              if (!ContentSchedulerSupport.isSubmittableStatus(entity.getStatus())) {
                throw new ContentException(
                    ContentErrorCode.CONTENT_INVALID_STATE, "仅草稿或已驳回状态的制度可提交审批");
              }
              if (entity.getTenantId() == null || entity.getTenantId().isBlank()) {
                throw new ContentException(
                    ContentErrorCode.CONTENT_INVALID_STATE, "平台级全局制度暂不支持租户审批流，请直接发布");
              }
              final String previousStatus = entity.getStatus();
              entity.setStatus("IN_APPROVAL");
              entity.setUpdatedBy(actor.userId());
              entity.setUpdatedAt(Instant.now());
              ContentPolicyEntity saved = repository.save(entity);
              return new PolicyApprovalPreparation(
                  saved.getId(),
                  saved.getTenantId(),
                  saved.getDocumentNumber(),
                  saved.getTitle(),
                  saved.getCategory(),
                  saved.getVersionLabel(),
                  defKey,
                  previousStatus);
            });

    WorkflowAiToolPort workflowPort =
        workflowAiToolProvider == null ? null : workflowAiToolProvider.getIfAvailable();
    if (workflowPort == null) {
      restoreApprovalStatus(prep.id(), prep.previousStatus(), actor.userId());
      throw new ContentException(
          ContentErrorCode.CONTENT_INVALID_STATE, "审批流服务暂不可用，请稍后重试");
    }

    // Start Flowable process strictly OUTSIDE any database transaction.
    Map<String, Object> variables = new LinkedHashMap<>();
    variables.put("contentType", TYPE);
    variables.put("contentId", prep.id());
    variables.put("documentNumber", prep.documentNumber());
    variables.put("title", prep.title());
    variables.put("category", prep.category());
    variables.put("versionLabel", prep.versionLabel());
    Map<String, Object> started;
    try {
      started =
          workflowPort.startProcessByKey(
              prep.tenantId(),
              actor.userId(),
              prep.workflowDefinitionKey(),
              ContentSchedulerSupport.workflowBusinessKey(TYPE, prep.id()),
              "[制度审批] " + prep.title() + " (" + prep.versionLabel() + ")",
              variables);
    } catch (RuntimeException ex) {
      log.warn("Failed to start policy approval workflow for {}: {}", prep.id(), ex.getMessage());
      restoreApprovalStatus(prep.id(), prep.previousStatus(), actor.userId());
      throw new ContentException(
          ContentErrorCode.CONTENT_INVALID_STATE, "发起制度审批流程失败，请确认审批流已发布");
    }

    String processInstanceId =
        started == null || started.get("processInstanceId") == null
            ? null
            : ContentSupport.optionalText(started.get("processInstanceId").toString(), 64);

    return tx.execute(
        status -> {
          ContentPolicyEntity managed = requireManageable(prep.id(), actor);
          if (processInstanceId != null) {
            managed.setWorkflowInstanceId(processInstanceId);
          }
          managed.setUpdatedBy(actor.userId());
          managed.setUpdatedAt(Instant.now());
          ContentPolicyEntity saved = repository.save(managed);
          ContentReceiptEntity receipt =
              receiptRepository
                  .findByContentTypeAndContentIdAndUserId(TYPE, saved.getId(), actor.userId())
                  .orElse(null);
          return toView(saved, receipt);
        });
  }

  @Override
  public PolicyView publish(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.publish");

    ContentPolicyEntity preCheck =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canManageScope(preCheck.getScopeType(), preCheck.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
    if (ContentSupport.optionalText(preCheck.getWorkflowDefinitionKey(), 128) != null
        && ContentSchedulerSupport.isSubmittableStatus(preCheck.getStatus())) {
      return submitForApproval(id);
    }
    return publishNowInternal(preCheck, actor.userId(), actor.displayName(), actor.userId());
  }

  @Override
  public PolicyView revise(final String id, final PolicyReviseCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.edit");
    return tx.execute(
        status -> {
          ContentPolicyEntity base = requireManageable(id, actor);
          List<ContentPolicyEntity> series =
              repository.findByPolicySeriesIdAndDeletedAtIsNullOrderByVersionNumberDesc(
                  base.getPolicySeriesId());
          int nextVersion =
              series.stream().mapToInt(ContentPolicyEntity::getVersionNumber).max().orElse(base.getVersionNumber())
                  + 1;
          String versionLabel =
              command != null && ContentSupport.optionalText(command.versionLabel(), 32) != null
                  ? command.versionLabel().trim()
                  : "v" + nextVersion + ".0";
          Instant now = Instant.now();
          ContentPolicyEntity revised = new ContentPolicyEntity();
          revised.setId(UUID.randomUUID().toString());
          revised.setScopeType(base.getScopeType());
          revised.setTenantId(base.getTenantId());
          revised.setPolicySeriesId(base.getPolicySeriesId());
          revised.setDocumentNumber(base.getDocumentNumber());
          revised.setTitle(
              command != null && ContentSupport.optionalText(command.title(), 240) != null
                  ? command.title().trim()
                  : base.getTitle());
          revised.setTitleLocalizationJson(base.getTitleLocalizationJson());
          revised.setCategory(base.getCategory());
          revised.setIssuingDepartmentId(base.getIssuingDepartmentId());
          revised.setIssuingDepartmentName(base.getIssuingDepartmentName());
          revised.setSummary(
              command != null && command.summary() != null
                  ? ContentSupport.optionalText(command.summary(), 500)
                  : base.getSummary());
          revised.setContentMarkdown(
              command != null && ContentSupport.optionalText(command.contentMarkdown(), 50000) != null
                  ? command.contentMarkdown().trim()
                  : base.getContentMarkdown());
          revised.setChangeNotes(
              command == null ? null : ContentSupport.optionalText(command.changeNotes(), 1000));
          revised.setVersionNumber(nextVersion);
          revised.setVersionLabel(versionLabel);
          revised.setSupersedesPolicyId(base.getId());
          revised.setStatus("DRAFT");
          revised.setEffectiveDate(command != null && command.effectiveDate() != null ? command.effectiveDate() : LocalDate.now());
          revised.setReviewDate(command != null && command.reviewDate() != null ? command.reviewDate() : base.getReviewDate());
          revised.setRequireAck(base.isRequireAck());
          revised.setAudienceType(base.getAudienceType());
          revised.setAudienceIdsJson(base.getAudienceIdsJson());
          revised.setAttachmentsJson(base.getAttachmentsJson());
          revised.setWorkflowDefinitionKey(base.getWorkflowDefinitionKey());
          revised.setAiKnowledgeSyncEnabled(base.isAiKnowledgeSyncEnabled());
          revised.setAiKnowledgeSyncStatus("NOT_SYNCED");
          revised.setCreatedBy(actor.userId());
          revised.setCreatedByName(actor.displayName());
          revised.setUpdatedBy(actor.userId());
          revised.setCreatedAt(now);
          revised.setUpdatedAt(now);
          return toView(repository.save(revised), null);
        });
  }

  @Override
  public PolicyView repeal(final String id, final PolicyRepealCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.manage");

    ContentPolicyEntity updated =
        tx.execute(
            status -> {
              ContentPolicyEntity entity = requireManageable(id, actor);
              Instant now = Instant.now();
              entity.setStatus("REPEALED");
              entity.setRepealedAt(now);
              entity.setRepealReason(
                  command == null ? null : ContentSupport.optionalText(command.reason(), 500));
              entity.setAiKnowledgeSyncStatus("REMOVED");
              entity.setUpdatedBy(actor.userId());
              entity.setUpdatedAt(now);
              ContentPolicyEntity saved = repository.save(entity);
              recordRevisionSnapshot(saved);
              return saved;
            });

    removeKnowledgeOutsideTransaction(updated);
    ContentSchedulerSupport.cancelRecordJobs(
        schedulerControlProvider, updated.getTenantId(), updated.getId(), actor.userId());
    ContentReceiptEntity receipt =
        receiptRepository
            .findByContentTypeAndContentIdAndUserId(TYPE, updated.getId(), actor.userId())
            .orElse(null);
    return toView(updated, receipt);
  }

  @Override
  public PolicyView acknowledge(final String id, final AcknowledgeCommand command) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    return tx.execute(
        status -> {
          ContentPolicyEntity entity = requireReadable(id, actor);
          if (!"EFFECTIVE".equals(entity.getStatus())) {
            throw new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "仅现行有效的制度支持员工签收");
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
          entity.setAckCount(
              receiptRepository.countByContentTypeAndContentIdAndAcknowledgedTrue(TYPE, entity.getId()));
          return toView(repository.save(entity), receipt);
        });
  }

  @Override
  public List<PolicyRevisionView> revisions(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    ContentPolicyEntity entity = requireReadable(id, actor);
    return revisionRepository
        .findByPolicySeriesIdOrderByVersionNumberDesc(entity.getPolicySeriesId())
        .stream()
        .map(
            rev ->
                new PolicyRevisionView(
                    rev.getId(),
                    rev.getPolicySeriesId(),
                    rev.getPolicyId(),
                    rev.getDocumentNumber(),
                    rev.getVersionNumber(),
                    rev.getVersionLabel(),
                    rev.getTitle(),
                    rev.getSummary(),
                    rev.getContentMarkdown(),
                    rev.getChangeNotes(),
                    rev.getEffectiveDate(),
                    rev.getStatus(),
                    rev.getPublishedByName(),
                    rev.getCreatedAt()))
        .toList();
  }

  @Override
  public ContentReceiptSummaryView receipts(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.manage");
    ContentPolicyEntity entity = requireManageable(id, actor);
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
  public Map<String, Object> remindUnread(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.manage");
    ContentPolicyEntity entity = requireManageable(id, actor);
    if (!"EFFECTIVE".equals(entity.getStatus()) || !entity.isRequireAck()) {
      throw new ContentException(
          ContentErrorCode.CONTENT_INVALID_STATE, "仅现行有效且要求签收的制度可发起催办");
    }
    return remindUnreadInternal(entity);
  }

  @Override
  public PolicyView syncToKnowledgeBase(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.manage");
    ContentPolicyEntity entity = requireManageable(id, actor);
    if (!"EFFECTIVE".equals(entity.getStatus())) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "仅现行有效的规章制度可同步至 AI 知识库");
    }
    ContentPolicyEntity updated = syncKnowledgeOutsideTransaction(entity, entity.getAiKnowledgeDocumentId());
    ContentReceiptEntity receipt =
        receiptRepository
            .findByContentTypeAndContentIdAndUserId(TYPE, updated.getId(), actor.userId())
            .orElse(null);
    return toView(updated, receipt);
  }

  @Override
  public void delete(final String id) {
    ContentActorAccess.Actor actor = actorAccess.requireActor();
    requireAuthority(actor, "content.policies.delete");
    ContentPolicyEntity deleted =
        tx.execute(
            status -> {
              ContentPolicyEntity entity = requireManageable(id, actor);
              entity.setDeletedAt(Instant.now());
              entity.setUpdatedBy(actor.userId());
              entity.setUpdatedAt(Instant.now());
              return repository.save(entity);
            });
    removeKnowledgeOutsideTransaction(deleted);
    ContentSchedulerSupport.cancelRecordJobs(
        schedulerControlProvider, deleted.getTenantId(), deleted.getId(), actor.userId());
  }

  /** Executes an idempotent scheduled lifecycle action invoked by {@link ContentLifecycleCallbackPortImpl}. */
  Map<String, Object> executeScheduledAction(
      final @Nullable String tenantId, final String id, final String action) {
    ContentPolicyEntity entity = repository.findByIdAndDeletedAtIsNull(id).orElse(null);
    if (entity == null
        || !ContentSchedulerSupport.tenantMatches(
            entity.getScopeType(), entity.getTenantId(), tenantId)) {
      return Map.of("executed", false, "status", "SKIPPED", "reason", "NOT_FOUND");
    }
    String normalized = action == null ? "" : action.trim().toUpperCase(Locale.ROOT);
    return switch (normalized) {
      case ContentSchedulerSupport.ACTION_PUBLISH -> {
        if ("EFFECTIVE".equals(entity.getStatus())
            || "REPEALED".equals(entity.getStatus())
            || "SUPERSEDED".equals(entity.getStatus())) {
          yield Map.of(
              "executed", false,
              "status", entity.getStatus(),
              "reason", "ALREADY_" + entity.getStatus());
        }
        PolicyView published =
            publishNowInternal(
                entity,
                entity.getCreatedBy() != null ? entity.getCreatedBy() : "scheduler",
                entity.getCreatedByName() != null ? entity.getCreatedByName() : "定时调度",
                null);
        yield Map.of(
            "executed", true,
            "status", published.status(),
            "aiKnowledgeSyncStatus", published.aiKnowledgeSyncStatus(),
            "summary", "制度已按计划自动发布生效：" + published.title());
      }
      case ContentSchedulerSupport.ACTION_EXPIRE -> {
        if ("REPEALED".equals(entity.getStatus())) {
          yield Map.of("executed", false, "status", "REPEALED", "reason", "ALREADY_REPEALED");
        }
        if (!"EFFECTIVE".equals(entity.getStatus())) {
          yield Map.of(
              "executed", false, "status", entity.getStatus(), "reason", "NOT_EFFECTIVE");
        }
        ContentPolicyEntity repealed =
            tx.execute(
                status -> {
                  ContentPolicyEntity managed =
                      repository.findByIdAndDeletedAtIsNull(id).orElse(null);
                  if (managed == null || !"EFFECTIVE".equals(managed.getStatus())) {
                    return null;
                  }
                  Instant now = Instant.now();
                  managed.setStatus("REPEALED");
                  managed.setRepealedAt(now);
                  managed.setRepealReason("定时到期自动废止");
                  managed.setAiKnowledgeSyncStatus("REMOVED");
                  managed.setUpdatedBy("scheduler");
                  managed.setUpdatedAt(now);
                  ContentPolicyEntity saved = repository.save(managed);
                  recordRevisionSnapshot(saved);
                  return saved;
                });
        if (repealed != null) {
          removeKnowledgeOutsideTransaction(repealed);
        }
        yield Map.of(
            "executed", true,
            "status", "REPEALED",
            "summary", "制度已到期自动废止：" + entity.getTitle());
      }
      case ContentSchedulerSupport.ACTION_REMIND_UNREAD -> {
        if (!"EFFECTIVE".equals(entity.getStatus()) || !entity.isRequireAck()) {
          yield Map.of(
              "executed", false, "status", entity.getStatus(), "reason", "NOT_ELIGIBLE");
        }
        Map<String, Object> counts = new LinkedHashMap<>(remindUnreadInternal(entity));
        counts.put("executed", true);
        counts.put("status", entity.getStatus());
        counts.put(
            "summary",
            "已向 " + counts.get("remindedCount") + " 位未签收成员发送制度提醒：" + entity.getTitle());
        yield counts;
      }
      default ->
          throw new ContentException(
              ContentErrorCode.CONTENT_INVALID_REQUEST, "不支持的制度定时动作: " + action);
    };
  }

  /** Applies an idempotent workflow decision callback invoked by {@link ContentLifecycleCallbackPortImpl}. */
  Map<String, Object> applyWorkflowDecision(
      final @Nullable String tenantId,
      final String id,
      final String processInstanceId,
      final String decision,
      final @Nullable String comment) {
    ContentPolicyEntity entity = repository.findByIdAndDeletedAtIsNull(id).orElse(null);
    if (entity == null
        || !ContentSchedulerSupport.tenantMatches(
            entity.getScopeType(), entity.getTenantId(), tenantId)) {
      return Map.of("applied", false, "status", "NOT_FOUND");
    }
    if (entity.getWorkflowInstanceId() != null
        && !entity.getWorkflowInstanceId().isBlank()
        && processInstanceId != null
        && !processInstanceId.isBlank()
        && !entity.getWorkflowInstanceId().equals(processInstanceId)) {
      return Map.of(
          "applied", false, "status", entity.getStatus(), "reason", "STALE_WORKFLOW_INSTANCE");
    }
    String normalized = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
    if (!ContentSchedulerSupport.isPendingApproval(entity.getStatus())) {
      return Map.of(
          "applied", false, "status", entity.getStatus(), "reason", "ALREADY_" + entity.getStatus());
    }
    return switch (normalized) {
      case "APPROVED" -> {
        PolicyView published =
            publishNowInternal(
                entity,
                entity.getCreatedBy() != null ? entity.getCreatedBy() : "workflow",
                entity.getCreatedByName() != null ? entity.getCreatedByName() : "审批流自动发布",
                null);
        yield Map.of(
            "applied", true,
            "status", published.status(),
            "aiKnowledgeSyncStatus", published.aiKnowledgeSyncStatus(),
            "decision", "APPROVED");
      }
      case "REJECTED", "CANCELLED", "CANCELED", "WITHDRAWN" -> {
        tx.executeWithoutResult(
            status -> {
              ContentPolicyEntity managed = repository.findByIdAndDeletedAtIsNull(id).orElse(null);
              if (managed != null && ContentSchedulerSupport.isPendingApproval(managed.getStatus())) {
                managed.setStatus("DRAFT");
                managed.setUpdatedBy("workflow");
                managed.setUpdatedAt(Instant.now());
                repository.save(managed);
              }
            });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applied", true);
        result.put("status", "DRAFT");
        result.put("decision", "REJECTED".equals(normalized) ? "REJECTED" : "CANCELLED");
        if (comment != null && !comment.isBlank()) {
          result.put("comment", comment.trim());
        }
        yield result;
      }
      default ->
          throw new ContentException(
              ContentErrorCode.CONTENT_INVALID_REQUEST, "不支持的审批决策类型: " + decision);
    };
  }

  private PolicyView publishNowInternal(
      final ContentPolicyEntity snapshot,
      final @Nullable String publisherId,
      final @Nullable String publisherName,
      final @Nullable String receiptViewerUserId) {
    // Resolve target members strictly OUTSIDE DB transaction.
    List<MemberSnapshot> targets =
        actorAccess.resolveTargetMembers(
            snapshot.getTenantId(),
            snapshot.getAudienceType(),
            ContentSupport.readStringList(snapshot.getAudienceIdsJson()));

    // Commit DB state transition & supersede any prior effective version in the same series.
    PublishTransition transition =
        tx.execute(
            status -> {
              ContentPolicyEntity entity =
                  repository
                      .findByIdAndDeletedAtIsNull(snapshot.getId())
                      .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
              if ("REPEALED".equals(entity.getStatus())
                  || "SUPERSEDED".equals(entity.getStatus())) {
                throw new ContentException(
                    ContentErrorCode.CONTENT_INVALID_STATE, "该版本已替代或废止，无法再次发布");
              }
              Instant now = Instant.now();
              String priorDocId = entity.getAiKnowledgeDocumentId();
              String priorKbId = entity.getAiKnowledgeBaseId();

              List<ContentPolicyEntity> siblings =
                  repository.findByPolicySeriesIdAndDeletedAtIsNullOrderByVersionNumberDesc(
                      entity.getPolicySeriesId());
              for (ContentPolicyEntity sibling : siblings) {
                if (!sibling.getId().equals(entity.getId())
                    && "EFFECTIVE".equals(sibling.getStatus())) {
                  sibling.setStatus("SUPERSEDED");
                  sibling.setAiKnowledgeSyncStatus("REMOVED");
                  sibling.setUpdatedAt(now);
                  if (priorDocId == null && sibling.getAiKnowledgeDocumentId() != null) {
                    priorDocId = sibling.getAiKnowledgeDocumentId();
                    priorKbId = sibling.getAiKnowledgeBaseId();
                  }
                  repository.save(sibling);
                }
              }

              entity.setStatus("EFFECTIVE");
              if (entity.getEffectiveDate() == null) {
                entity.setEffectiveDate(LocalDate.now());
              }
              entity.setPublishedBy(publisherId);
              entity.setPublishedByName(publisherName);
              entity.setPublishedAt(now);
              entity.setTargetUserCount(targets.size());
              entity.setUpdatedBy(publisherId);
              entity.setUpdatedAt(now);
              ContentPolicyEntity saved = repository.save(entity);
              recordRevisionSnapshot(saved);
              return new PublishTransition(saved, priorKbId, priorDocId);
            });

    // Execute outbound AI Knowledge Base sync & notification delivery OUTSIDE DB transaction!
    ContentPolicyEntity finalEntity =
        syncKnowledgeOutsideTransaction(transition.entity(), transition.priorDocumentId());
    if (finalEntity.isRequireAck()) {
      deliverPolicyNotifications(finalEntity, targets, "publish");
    }
    ContentReceiptEntity receipt =
        receiptViewerUserId == null
            ? null
            : receiptRepository
                .findByContentTypeAndContentIdAndUserId(
                    TYPE, finalEntity.getId(), receiptViewerUserId)
                .orElse(null);
    return toView(finalEntity, receipt);
  }

  private Map<String, Object> remindUnreadInternal(final ContentPolicyEntity entity) {
    List<MemberSnapshot> targets =
        actorAccess.resolveTargetMembers(
            entity.getTenantId(),
            entity.getAudienceType(),
            ContentSupport.readStringList(entity.getAudienceIdsJson()));
    Set<String> ackedUsers =
        receiptRepository.findByContentTypeAndContentIdOrderByReadAtDesc(TYPE, entity.getId()).stream()
            .filter(ContentReceiptEntity::isAcknowledged)
            .map(ContentReceiptEntity::getUserId)
            .collect(Collectors.toSet());
    List<MemberSnapshot> unacked =
        targets.stream().filter(m -> !ackedUsers.contains(m.userId())).toList();
    deliverPolicyNotifications(entity, unacked, "remind-" + Instant.now().getEpochSecond());
    return ContentSchedulerSupport.buildRemindResult(
        unacked.size(), targets.size(), ackedUsers.size());
  }

  private void restoreApprovalStatus(
      final String id, final String previousStatus, final String actorId) {
    tx.executeWithoutResult(
        status -> {
          ContentPolicyEntity managed = repository.findByIdAndDeletedAtIsNull(id).orElse(null);
          if (managed != null && ContentSchedulerSupport.isPendingApproval(managed.getStatus())) {
            managed.setStatus(previousStatus);
            managed.setUpdatedBy(actorId);
            managed.setUpdatedAt(Instant.now());
            repository.save(managed);
          }
        });
  }

  private ContentPolicyEntity syncKnowledgeOutsideTransaction(
      final ContentPolicyEntity entity, final String previousDocumentId) {
    if (!entity.isAiKnowledgeSyncEnabled()) {
      return entity;
    }
    AiKnowledgeSyncPort syncPort = knowledgeSyncProvider.getIfAvailable();
    if (syncPort == null) {
      return entity;
    }
    try {
      Map<String, Object> metadata = new LinkedHashMap<>();
      metadata.put("source", "content.policy");
      metadata.put("policyId", entity.getId());
      metadata.put("documentNumber", entity.getDocumentNumber());
      metadata.put("versionLabel", entity.getVersionLabel());
      metadata.put("category", entity.getCategory());
      if (entity.getIssuingDepartmentName() != null) {
        metadata.put("issuingDepartment", entity.getIssuingDepartmentName());
      }
      if (entity.getEffectiveDate() != null) {
        metadata.put("effectiveDate", entity.getEffectiveDate().toString());
      }
      String formatted =
          "# "
              + entity.getTitle()
              + "\n\n"
              + "- 制度编号："
              + entity.getDocumentNumber()
              + "\n- 版本："
              + entity.getVersionLabel()
              + "\n- 分类："
              + entity.getCategory()
              + (entity.getIssuingDepartmentName() != null
                  ? "\n- 发布部门：" + entity.getIssuingDepartmentName()
                  : "")
              + (entity.getEffectiveDate() != null
                  ? "\n- 生效日期：" + entity.getEffectiveDate()
                  : "")
              + "\n\n"
              + (entity.getSummary() != null ? "## 摘要\n" + entity.getSummary() + "\n\n" : "")
              + "## 正文条款\n"
              + entity.getContentMarkdown();

      UpsertDocumentResult result =
          syncPort.upsertExternalDocument(
              new UpsertDocumentCommand(
                  entity.getTenantId(),
                  POLICY_KB_CODE,
                  "企业规章制度库",
                  "由企业规章制度中心自动同步的现行有效制度条款知识库，支持 AI 助手带条款引用问答",
                  previousDocumentId,
                  "[" + entity.getDocumentNumber() + "] " + entity.getTitle() + " (" + entity.getVersionLabel() + ")",
                  formatted,
                  ContentSupport.writeJson(metadata)));

      return tx.execute(
          status -> {
            ContentPolicyEntity managed =
                repository.findByIdAndDeletedAtIsNull(entity.getId()).orElse(entity);
            managed.setAiKnowledgeBaseId(result.knowledgeBaseId());
            managed.setAiKnowledgeDocumentId(result.documentId());
            managed.setAiKnowledgeSyncStatus("SYNCED");
            managed.setAiKnowledgeSyncedAt(Instant.now());
            return repository.save(managed);
          });
    } catch (RuntimeException ex) {
      log.warn("Failed syncing policy {} to AI knowledge base: {}", entity.getId(), ex.getMessage());
      return tx.execute(
          status -> {
            ContentPolicyEntity managed =
                repository.findByIdAndDeletedAtIsNull(entity.getId()).orElse(entity);
            managed.setAiKnowledgeSyncStatus("FAILED");
            return repository.save(managed);
          });
    }
  }

  private void removeKnowledgeOutsideTransaction(final ContentPolicyEntity entity) {
    if (entity.getAiKnowledgeDocumentId() == null) {
      return;
    }
    AiKnowledgeSyncPort syncPort = knowledgeSyncProvider.getIfAvailable();
    if (syncPort == null) {
      return;
    }
    try {
      syncPort.removeExternalDocument(
          new RemoveDocumentCommand(
              entity.getTenantId(), entity.getAiKnowledgeBaseId(), entity.getAiKnowledgeDocumentId()));
    } catch (RuntimeException ex) {
      log.warn("Failed removing policy {} from AI knowledge base: {}", entity.getId(), ex.getMessage());
    }
  }

  private void deliverPolicyNotifications(
      final ContentPolicyEntity entity, final List<MemberSnapshot> targets, final String keyPrefix) {
    if (notificationDelivery == null || targets.isEmpty()) {
      return;
    }
    for (MemberSnapshot member : targets) {
      if (member == null || member.userId() == null || member.userId().isBlank()) {
        continue;
      }
      try {
        notificationDelivery.deliver(
            new NotificationDeliveryCommand(
                "content.policy",
                "pol:" + entity.getId() + ":" + keyPrefix + ":" + member.userId(),
                member.userId(),
                "【规章制度签收】" + entity.getTitle() + " (" + entity.getVersionLabel() + ")",
                entity.getSummary() != null ? entity.getSummary() : "新制度已生效，请阅读并完成合规签收。",
                "/content/policies?id=" + entity.getId(),
                NotificationPriority.HIGH,
                null,
                entity.getTenantId()));
      } catch (RuntimeException ex) {
        log.warn("Policy notification delivery skipped for user {}: {}", member.userId(), ex.getMessage());
      }
    }
  }

  private void recordRevisionSnapshot(final ContentPolicyEntity entity) {
    ContentPolicyRevisionEntity rev = new ContentPolicyRevisionEntity();
    rev.setId(UUID.randomUUID().toString());
    rev.setPolicySeriesId(entity.getPolicySeriesId());
    rev.setPolicyId(entity.getId());
    rev.setDocumentNumber(entity.getDocumentNumber());
    rev.setVersionNumber(entity.getVersionNumber());
    rev.setVersionLabel(entity.getVersionLabel());
    rev.setTitle(entity.getTitle());
    rev.setSummary(entity.getSummary());
    rev.setContentMarkdown(entity.getContentMarkdown());
    rev.setChangeNotes(entity.getChangeNotes());
    rev.setEffectiveDate(entity.getEffectiveDate());
    rev.setStatus(entity.getStatus());
    rev.setPublishedBy(entity.getPublishedBy());
    rev.setPublishedByName(entity.getPublishedByName());
    rev.setCreatedAt(Instant.now());
    revisionRepository.save(rev);
  }

  private void applyFields(
      final ContentPolicyEntity entity,
      final PolicySaveCommand command,
      final String resolvedDeptName) {
    entity.setTitle(ContentSupport.requireText(command.title(), "制度名称", 240));
    entity.setTitleLocalizationJson(ContentSupport.writeJson(command.titleLocalization()));
    entity.setCategory(ContentSupport.normalizeEnum(command.category(), CATEGORIES, "HR"));
    entity.setIssuingDepartmentId(ContentSupport.optionalText(command.issuingDepartmentId(), 64));
    entity.setIssuingDepartmentName(resolvedDeptName);
    entity.setSummary(ContentSupport.optionalText(command.summary(), 500));
    entity.setContentMarkdown(ContentSupport.requireText(command.contentMarkdown(), "制度正文", 80000));
    entity.setChangeNotes(ContentSupport.optionalText(command.changeNotes(), 1000));
    entity.setEffectiveDate(command.effectiveDate());
    entity.setReviewDate(command.reviewDate());
    entity.setRequireAck(Boolean.TRUE.equals(command.requireAck()));
    entity.setAudienceType(ContentSupport.normalizeEnum(command.audienceType(), AUDIENCES, "ALL"));
    entity.setAudienceIdsJson(
        ContentSupport.writeJson(command.audienceIds() == null ? List.of() : command.audienceIds()));
    entity.setAttachmentsJson(
        ContentSupport.writeJson(ContentSupport.validateAttachments(command.attachments())));
    entity.setWorkflowDefinitionKey(ContentSupport.optionalText(command.workflowDefinitionKey(), 128));
    entity.setAiKnowledgeSyncEnabled(
        command.aiKnowledgeSyncEnabled() == null || Boolean.TRUE.equals(command.aiKnowledgeSyncEnabled()));
  }

  private String resolveDepartmentName(
      final ContentActorAccess.Actor actor,
      final String departmentId,
      final String explicitName) {
    String clean = ContentSupport.optionalText(explicitName, 160);
    if (clean != null) {
      return clean;
    }
    String lookedUp = actorAccess.resolveDepartmentName(actor.tenantId(), departmentId);
    return lookedUp != null ? lookedUp : actor.departmentName();
  }

  private ContentPolicyEntity requireReadable(
      final String id, final ContentActorAccess.Actor actor) {
    ContentPolicyEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canAccessScope(entity.getScopeType(), entity.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_NOT_FOUND);
    }
    if (!"EFFECTIVE".equals(entity.getStatus()) && !canManage(actor)) {
      throw new ContentException(ContentErrorCode.CONTENT_NOT_FOUND);
    }
    return entity;
  }

  private ContentPolicyEntity requireManageable(
      final String id, final ContentActorAccess.Actor actor) {
    ContentPolicyEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new ContentException(ContentErrorCode.CONTENT_NOT_FOUND));
    if (!actor.canManageScope(entity.getScopeType(), entity.getTenantId())) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
    return entity;
  }

  private static boolean canManage(final ContentActorAccess.Actor actor) {
    return actor.hasAuthority("content.policies.create")
        || actor.hasAuthority("content.policies.edit")
        || actor.hasAuthority("content.policies.publish")
        || actor.hasAuthority("content.policies.manage");
  }

  private static void requireAuthority(final ContentActorAccess.Actor actor, final String authority) {
    if (!actor.hasAuthority(authority)) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED);
    }
  }

  static PolicyView toView(final ContentPolicyEntity entity, final ContentReceiptEntity myReceipt) {
    return new PolicyView(
        entity.getId(),
        entity.getScopeType(),
        entity.getTenantId(),
        entity.getPolicySeriesId(),
        entity.getDocumentNumber(),
        entity.getTitle(),
        ContentSupport.readMap(entity.getTitleLocalizationJson()),
        entity.getCategory(),
        entity.getVersionLabel(),
        entity.getVersionNumber(),
        entity.getSupersedesPolicyId(),
        entity.getStatus(),
        entity.getIssuingDepartmentName(),
        entity.getIssuingDepartmentId(),
        entity.getSummary(),
        entity.getContentMarkdown(),
        entity.getChangeNotes(),
        entity.getEffectiveDate(),
        entity.getReviewDate(),
        entity.getRepealedAt(),
        entity.getRepealReason(),
        entity.isRequireAck(),
        entity.getAiKnowledgeSyncStatus(),
        entity.isAiKnowledgeSyncEnabled(),
        entity.getAiKnowledgeBaseId(),
        entity.getAiKnowledgeDocumentId(),
        entity.getAiKnowledgeSyncedAt(),
        entity.getAudienceType(),
        ContentSupport.readStringList(entity.getAudienceIdsJson()),
        ContentSupport.readAttachments(entity.getAttachmentsJson()),
        entity.getWorkflowDefinitionKey(),
        entity.getWorkflowInstanceId(),
        entity.getPublishedByName(),
        entity.getPublishedAt(),
        entity.getViewCount(),
        entity.getAckCount(),
        entity.getTargetUserCount(),
        myReceipt != null && myReceipt.isAcknowledged(),
        myReceipt == null ? null : myReceipt.getAcknowledgedAt(),
        entity.getCreatedByName(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private record PublishTransition(
      ContentPolicyEntity entity, String priorKbId, String priorDocumentId) {}

  private record PolicyApprovalPreparation(
      String id,
      String tenantId,
      String documentNumber,
      String title,
      String category,
      String versionLabel,
      String workflowDefinitionKey,
      String previousStatus) {}
}
