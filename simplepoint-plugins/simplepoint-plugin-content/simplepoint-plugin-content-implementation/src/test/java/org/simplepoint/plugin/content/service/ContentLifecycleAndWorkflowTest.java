package org.simplepoint.plugin.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentResult;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.content.api.entity.ContentAnnouncementEntity;
import org.simplepoint.plugin.content.api.entity.ContentNewsEntity;
import org.simplepoint.plugin.content.api.entity.ContentPolicyEntity;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.repository.ContentAnnouncementRepository;
import org.simplepoint.plugin.content.repository.ContentCommentRepository;
import org.simplepoint.plugin.content.repository.ContentNewsRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRevisionRepository;
import org.simplepoint.plugin.content.repository.ContentReceiptRepository;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Verifies Enterprise Content Center Phase 3 workflow approval submission/callbacks, unified
 * scheduler lifecycle automation, and unread acknowledgement reminders.
 */
class ContentLifecycleAndWorkflowTest {

  private ContentAnnouncementRepository announcementRepo;
  private ContentPolicyRepository policyRepo;
  private ContentPolicyRevisionRepository revisionRepo;
  private ContentNewsRepository newsRepo;
  private ContentReceiptRepository receiptRepo;
  private ContentCommentRepository commentRepo;
  private ContactsDirectory contactsDirectory;
  private NotificationDeliveryService notificationDelivery;
  private AiKnowledgeSyncPort knowledgeSyncPort;
  private SchedulerControlPort schedulerControlPort;
  private WorkflowAiToolPort workflowAiToolPort;
  private ObjectProvider<SchedulerControlPort> schedulerProvider;
  private ObjectProvider<WorkflowAiToolPort> workflowProvider;

  private ContentAnnouncementServiceImpl announcementService;
  private ContentPolicyServiceImpl policyService;
  private ContentNewsServiceImpl newsService;
  private ContentLifecycleCallbackPortImpl callbackPort;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-admin");
    ctx.setIsAdministrator(false);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setAttributes(Map.of("X-Tenant-Id", "tenant-1", "X-User-Name", "内容管理员"));
    ctx.setResources(
        Set.of(
            "content.announcements.view",
            "content.announcements.create",
            "content.announcements.edit",
            "content.announcements.publish",
            "content.announcements.manage",
            "content.announcements.delete",
            "content.policies.view",
            "content.policies.create",
            "content.policies.edit",
            "content.policies.publish",
            "content.policies.manage",
            "content.policies.delete",
            "content.news.view",
            "content.news.create",
            "content.news.edit",
            "content.news.publish",
            "content.news.manage",
            "content.news.delete"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);

    announcementRepo = mock(ContentAnnouncementRepository.class);
    policyRepo = mock(ContentPolicyRepository.class);
    revisionRepo = mock(ContentPolicyRevisionRepository.class);
    newsRepo = mock(ContentNewsRepository.class);
    receiptRepo = mock(ContentReceiptRepository.class);
    commentRepo = mock(ContentCommentRepository.class);
    contactsDirectory = mock(ContactsDirectory.class);
    notificationDelivery = mock(NotificationDeliveryService.class);
    knowledgeSyncPort = mock(AiKnowledgeSyncPort.class);
    schedulerControlPort = mock(SchedulerControlPort.class);
    workflowAiToolPort = mock(WorkflowAiToolPort.class);

    ObjectProvider<AiKnowledgeSyncPort> kbProvider = mock(ObjectProvider.class);
    when(kbProvider.getIfAvailable()).thenReturn(knowledgeSyncPort);
    schedulerProvider = mock(ObjectProvider.class);
    when(schedulerProvider.getIfAvailable()).thenReturn(schedulerControlPort);
    workflowProvider = mock(ObjectProvider.class);
    when(workflowProvider.getIfAvailable()).thenReturn(workflowAiToolPort);

    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());

    when(announcementRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(policyRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(revisionRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(newsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(receiptRepo.findByContentTypeAndContentIdAndUserId(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(contactsDirectory.findActiveMember(any(), any())).thenReturn(Optional.empty());

    ContentActorAccess actorAccess = new ContentActorAccess(contactsDirectory);
    announcementService =
        new ContentAnnouncementServiceImpl(
            announcementRepo,
            receiptRepo,
            actorAccess,
            notificationDelivery,
            schedulerProvider,
            workflowProvider,
            txManager);
    policyService =
        new ContentPolicyServiceImpl(
            policyRepo,
            revisionRepo,
            receiptRepo,
            actorAccess,
            notificationDelivery,
            kbProvider,
            schedulerProvider,
            workflowProvider,
            txManager);
    newsService =
        new ContentNewsServiceImpl(
            newsRepo, receiptRepo, commentRepo, actorAccess, schedulerProvider, txManager);
    callbackPort =
        new ContentLifecycleCallbackPortImpl(announcementService, policyService, newsService);
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void announcementSubmitForApprovalAndWorkflowDecisionsWorkEndToEnd() {
    ContentAnnouncementEntity entity = draftAnnouncement("ann-wf-1", "content-approval-flow");
    entity.setExpireAt(Instant.now().plusSeconds(7200));
    when(announcementRepo.findByIdAndDeletedAtIsNull("ann-wf-1")).thenReturn(Optional.of(entity));
    when(contactsDirectory.listActiveMembers("tenant-1"))
        .thenReturn(List.of(member("u1", "张三"), member("u2", "李四")));

    AtomicBoolean txActiveDuringRpc = new AtomicBoolean(true);
    when(workflowAiToolPort.startProcessByKey(
            eq("tenant-1"),
            eq("user-admin"),
            eq("content-approval-flow"),
            eq("content:ANNOUNCEMENT:ann-wf-1"),
            any(),
            anyMap()))
        .thenAnswer(
            inv -> {
              txActiveDuringRpc.set(TransactionSynchronizationManager.isActualTransactionActive());
              return Map.of("processInstanceId", "proc-ann-1", "status", "RUNNING");
            });

    // Publishing an announcement with workflowDefinitionKey delegates to submitForApproval.
    AnnouncementView submitted = announcementService.publish("ann-wf-1");
    assertThat(txActiveDuringRpc.get()).isFalse();
    assertThat(submitted.status()).isEqualTo("IN_APPROVAL");
    assertThat(submitted.workflowInstanceId()).isEqualTo("proc-ann-1");

    // Stale processInstanceId is fenced.
    Map<String, Object> stale =
        callbackPort.onWorkflowDecision(
            "tenant-1", "ANNOUNCEMENT", "ann-wf-1", "proc-other", "APPROVED", null);
    assertThat(stale).containsEntry("applied", false).containsEntry("reason", "STALE_WORKFLOW_INSTANCE");
    assertThat(entity.getStatus()).isEqualTo("IN_APPROVAL");

    // Rejection transitions back to DRAFT.
    Map<String, Object> rejected =
        callbackPort.onWorkflowDecision(
            "tenant-1", "ANNOUNCEMENT", "ann-wf-1", "proc-ann-1", "REJECTED", "需补充时间说明");
    assertThat(rejected)
        .containsEntry("applied", true)
        .containsEntry("status", "DRAFT")
        .containsEntry("decision", "REJECTED")
        .containsEntry("comment", "需补充时间说明");
    assertThat(entity.getStatus()).isEqualTo("DRAFT");

    // Re-submit and approve -> PUBLISHED + notifications + EXPIRE job registered.
    when(workflowAiToolPort.startProcessByKey(
            eq("tenant-1"),
            eq("user-admin"),
            eq("content-approval-flow"),
            eq("content:ANNOUNCEMENT:ann-wf-1"),
            any(),
            anyMap()))
        .thenReturn(Map.of("processInstanceId", "proc-ann-2", "status", "RUNNING"));
    AnnouncementView resubmitted = announcementService.submitForApproval("ann-wf-1");
    assertThat(resubmitted.status()).isEqualTo("IN_APPROVAL");
    assertThat(resubmitted.workflowInstanceId()).isEqualTo("proc-ann-2");

    Map<String, Object> approved =
        callbackPort.onWorkflowDecision(
            "tenant-1", "ANNOUNCEMENT", "ann-wf-1", "proc-ann-2", "APPROVED", "同意发布");
    assertThat(approved).containsEntry("applied", true).containsEntry("status", "PUBLISHED");
    assertThat(entity.getStatus()).isEqualTo("PUBLISHED");
    verify(notificationDelivery, times(2)).deliver(any(NotificationDeliveryCommand.class));

    ArgumentCaptor<ScheduledJobUpsertRequest> expireJobCaptor =
        ArgumentCaptor.forClass(ScheduledJobUpsertRequest.class);
    verify(schedulerControlPort).upsertManagedJob(expireJobCaptor.capture());
    assertThat(expireJobCaptor.getValue().handlerType())
        .isEqualTo(ScheduledJobHandlerType.CONTENT_LIFECYCLE);
    assertThat(expireJobCaptor.getValue().businessKey())
        .isEqualTo("content:ANNOUNCEMENT:ann-wf-1:EXPIRE");
    assertThat(expireJobCaptor.getValue().payload())
        .containsEntry("contentType", "ANNOUNCEMENT")
        .containsEntry("contentId", "ann-wf-1")
        .containsEntry("action", "EXPIRE");

    // Duplicate callback is idempotent no-op.
    Map<String, Object> dup =
        callbackPort.onWorkflowDecision(
            "tenant-1", "ANNOUNCEMENT", "ann-wf-1", "proc-ann-2", "APPROVED", null);
    assertThat(dup).containsEntry("applied", false).containsEntry("reason", "ALREADY_PUBLISHED");
  }

  @Test
  void announcementSubmitApprovalCompensatesWhenWorkflowFailsOrUnavailable() {
    ContentAnnouncementEntity entity = draftAnnouncement("ann-fail-1", "missing-flow");
    when(announcementRepo.findByIdAndDeletedAtIsNull("ann-fail-1")).thenReturn(Optional.of(entity));
    when(workflowAiToolPort.startProcessByKey(any(), any(), any(), any(), any(), any()))
        .thenThrow(new IllegalStateException("flow not published"));

    assertThatThrownBy(() -> announcementService.submitForApproval("ann-fail-1"))
        .isInstanceOf(ContentException.class)
        .extracting(ex -> ((ContentException) ex).code())
        .isEqualTo(ContentErrorCode.CONTENT_INVALID_STATE.code());
    assertThat(entity.getStatus()).isEqualTo("DRAFT");

    when(workflowProvider.getIfAvailable()).thenReturn(null);
    assertThatThrownBy(() -> announcementService.submitForApproval("ann-fail-1"))
        .isInstanceOf(ContentException.class);
    assertThat(entity.getStatus()).isEqualTo("DRAFT");
  }

  @Test
  void announcementApprovedWithFuturePublishAtSchedulesPublishJobInsteadOfImmediatePublish() {
    ContentAnnouncementEntity entity = draftAnnouncement("ann-sched-wf", "ann-flow");
    entity.setStatus("IN_APPROVAL");
    entity.setWorkflowInstanceId("proc-future");
    Instant futurePublish = Instant.now().plusSeconds(3600);
    entity.setPublishAt(futurePublish);
    when(announcementRepo.findByIdAndDeletedAtIsNull("ann-sched-wf"))
        .thenReturn(Optional.of(entity));

    Map<String, Object> approved =
        callbackPort.onWorkflowDecision(
            "tenant-1", "ANNOUNCEMENT", "ann-sched-wf", "proc-future", "APPROVED", null);
    assertThat(approved).containsEntry("applied", true).containsEntry("status", "SCHEDULED");
    assertThat(entity.getStatus()).isEqualTo("SCHEDULED");
    verify(schedulerControlPort)
        .upsertManagedJob(
            argThat(
                req ->
                    "content:ANNOUNCEMENT:ann-sched-wf:PUBLISH".equals(req.businessKey())
                        && req.schedule().mode() == ScheduleMode.ONCE
                        && futurePublish.equals(req.schedule().fireAt())));
  }

  @Test
  void policySubmitForApprovalAndWorkflowApprovalSyncsAiKnowledgeBaseAndNotifies() {
    ContentPolicyEntity entity = draftPolicy("pol-wf-1", "policy-approval-flow");
    entity.setRequireAck(true);
    when(policyRepo.findByIdAndDeletedAtIsNull("pol-wf-1")).thenReturn(Optional.of(entity));
    when(policyRepo.findByPolicySeriesIdAndDeletedAtIsNullOrderByVersionNumberDesc("pol-wf-1"))
        .thenReturn(List.of(entity));
    when(contactsDirectory.listActiveMembers("tenant-1"))
        .thenReturn(List.of(member("u1", "王五"), member("u2", "赵六")));
    when(workflowAiToolPort.startProcessByKey(
            eq("tenant-1"),
            eq("user-admin"),
            eq("policy-approval-flow"),
            eq("content:POLICY:pol-wf-1"),
            any(),
            anyMap()))
        .thenReturn(Map.of("processInstanceId", "proc-pol-1", "status", "RUNNING"));
    when(knowledgeSyncPort.upsertExternalDocument(any()))
        .thenReturn(new UpsertDocumentResult("kb-pol", "doc-pol-1", "READY"));

    PolicyView submitted = policyService.publish("pol-wf-1");
    assertThat(submitted.status()).isEqualTo("IN_APPROVAL");
    assertThat(submitted.workflowInstanceId()).isEqualTo("proc-pol-1");

    Map<String, Object> approved =
        callbackPort.onWorkflowDecision(
            "tenant-1", "POLICY", "pol-wf-1", "proc-pol-1", "APPROVED", null);
    assertThat(approved)
        .containsEntry("applied", true)
        .containsEntry("status", "EFFECTIVE")
        .containsEntry("aiKnowledgeSyncStatus", "SYNCED");
    assertThat(entity.getStatus()).isEqualTo("EFFECTIVE");
    verify(knowledgeSyncPort).upsertExternalDocument(any());
    verify(notificationDelivery, times(2)).deliver(any(NotificationDeliveryCommand.class));

    // Cancelled decision on another policy returns it to DRAFT.
    ContentPolicyEntity entity2 = draftPolicy("pol-wf-2", "policy-approval-flow");
    entity2.setStatus("IN_APPROVAL");
    entity2.setWorkflowInstanceId("proc-pol-2");
    when(policyRepo.findByIdAndDeletedAtIsNull("pol-wf-2")).thenReturn(Optional.of(entity2));
    Map<String, Object> cancelled =
        callbackPort.onWorkflowDecision(
            "tenant-1", "POLICY", "pol-wf-2", "proc-pol-2", "CANCELLED", "撤回修改");
    assertThat(cancelled)
        .containsEntry("applied", true)
        .containsEntry("status", "DRAFT")
        .containsEntry("decision", "CANCELLED");
    assertThat(entity2.getStatus()).isEqualTo("DRAFT");
  }

  @Test
  void scheduledPublishExpireAndRemindUnreadLifecycleAutomationWorksAcrossAllContentTypes() {
    // 1. Announcement future publishAt -> SCHEDULED + upsert PUBLISH job -> callback PUBLISH -> callback EXPIRE.
    ContentAnnouncementEntity ann = draftAnnouncement("ann-sched-1", null);
    Instant futurePublish = Instant.now().plusSeconds(1800);
    Instant futureExpire = Instant.now().plusSeconds(7200);
    ann.setPublishAt(futurePublish);
    ann.setExpireAt(futureExpire);
    ann.setRequireAck(true);
    when(announcementRepo.findByIdAndDeletedAtIsNull("ann-sched-1")).thenReturn(Optional.of(ann));
    when(contactsDirectory.listActiveMembers("tenant-1"))
        .thenReturn(List.of(member("u1", "甲"), member("u2", "乙"), member("u3", "丙")));

    AnnouncementView scheduled = announcementService.publish("ann-sched-1");
    assertThat(scheduled.status()).isEqualTo("SCHEDULED");
    verify(schedulerControlPort)
        .upsertManagedJob(
            argThat(
                req ->
                    "content".equals(req.sourceModule())
                        && "content:ANNOUNCEMENT:ann-sched-1:PUBLISH".equals(req.businessKey())
                        && req.handlerType() == ScheduledJobHandlerType.CONTENT_LIFECYCLE));

    // Update while SCHEDULED re-syncs PUBLISH job.
    announcementService.update(
        "ann-sched-1",
        new AnnouncementSaveCommand(
            ann.getCode(),
            "更新后的定时公告",
            null,
            "摘要",
            "正文",
            "GENERAL",
            "HIGH",
            false,
            false,
            true,
            "ALL",
            List.of(),
            List.of(),
            null,
            futurePublish.plusSeconds(600),
            futureExpire));
    verify(schedulerControlPort, times(2))
        .upsertManagedJob(
            argThat(req -> "content:ANNOUNCEMENT:ann-sched-1:PUBLISH".equals(req.businessKey())));

    // Execute scheduled PUBLISH callback.
    Map<String, Object> pubResult =
        callbackPort.executeScheduledLifecycle("tenant-1", "ANNOUNCEMENT", "ann-sched-1", "PUBLISH");
    assertThat(pubResult).containsEntry("executed", true).containsEntry("status", "PUBLISHED");
    assertThat(ann.getStatus()).isEqualTo("PUBLISHED");
    verify(schedulerControlPort)
        .upsertManagedJob(
            argThat(req -> "content:ANNOUNCEMENT:ann-sched-1:EXPIRE".equals(req.businessKey())));

    // Duplicate PUBLISH callback is idempotent.
    Map<String, Object> pubAgain =
        callbackPort.executeScheduledLifecycle("tenant-1", "ANNOUNCEMENT", "ann-sched-1", "PUBLISH");
    assertThat(pubAgain).containsEntry("executed", false).containsEntry("reason", "ALREADY_PUBLISHED");

    // u1 already acknowledged; u2 only read (not acked); u3 unread -> remindUnread notifies ONLY u2 & u3!
    ContentReceiptEntity ackedU1 = receipt("ANNOUNCEMENT", "ann-sched-1", "u1", true);
    ContentReceiptEntity readOnlyU2 = receipt("ANNOUNCEMENT", "ann-sched-1", "u2", false);
    when(receiptRepo.findByContentTypeAndContentIdOrderByReadAtDesc("ANNOUNCEMENT", "ann-sched-1"))
        .thenReturn(List.of(ackedU1, readOnlyU2));

    List<String> remindedRecipients = new ArrayList<>();
    org.mockito.Mockito.doAnswer(
            inv -> {
              NotificationDeliveryCommand cmd = inv.getArgument(0);
              if (cmd.externalKey().contains(":remind-")) {
                remindedRecipients.add(cmd.targetUserId());
              }
              return null;
            })
        .when(notificationDelivery)
        .deliver(any());

    Map<String, Object> remindResult = announcementService.remindUnread("ann-sched-1");
    assertThat(remindResult)
        .containsEntry("remindedCount", 2)
        .containsEntry("totalAudience", 3)
        .containsEntry("alreadyAcknowledgedCount", 1);
    assertThat(remindedRecipients).containsExactlyInAnyOrder("u2", "u3");

    // Scheduled REMIND_UNREAD callback works identically.
    Map<String, Object> scheduledRemind =
        callbackPort.executeScheduledLifecycle(
            "tenant-1", "ANNOUNCEMENT", "ann-sched-1", "REMIND_UNREAD");
    assertThat(scheduledRemind)
        .containsEntry("executed", true)
        .containsEntry("remindedCount", 2)
        .containsEntry("totalAudience", 3)
        .containsEntry("alreadyAcknowledgedCount", 1);

    // Execute scheduled EXPIRE callback -> ARCHIVED.
    Map<String, Object> expResult =
        callbackPort.executeScheduledLifecycle("tenant-1", "ANNOUNCEMENT", "ann-sched-1", "EXPIRE");
    assertThat(expResult).containsEntry("executed", true).containsEntry("status", "ARCHIVED");
    assertThat(ann.getStatus()).isEqualTo("ARCHIVED");

    // Wrong tenant is skipped safely.
    Map<String, Object> wrongTenant =
        callbackPort.executeScheduledLifecycle("tenant-other", "ANNOUNCEMENT", "ann-sched-1", "EXPIRE");
    assertThat(wrongTenant).containsEntry("executed", false).containsEntry("reason", "NOT_FOUND");

    // 2. Policy remindUnread & scheduled PUBLISH / EXPIRE.
    ContentPolicyEntity pol = draftPolicy("pol-sched-1", null);
    pol.setRequireAck(true);
    when(policyRepo.findByIdAndDeletedAtIsNull("pol-sched-1")).thenReturn(Optional.of(pol));
    when(policyRepo.findByPolicySeriesIdAndDeletedAtIsNullOrderByVersionNumberDesc("pol-sched-1"))
        .thenReturn(List.of(pol));
    when(knowledgeSyncPort.upsertExternalDocument(any()))
        .thenReturn(new UpsertDocumentResult("kb-1", "doc-sched-1", "READY"));

    Map<String, Object> polPub =
        callbackPort.executeScheduledLifecycle("tenant-1", "POLICY", "pol-sched-1", "PUBLISH");
    assertThat(polPub).containsEntry("executed", true).containsEntry("status", "EFFECTIVE");

    when(receiptRepo.findByContentTypeAndContentIdOrderByReadAtDesc("POLICY", "pol-sched-1"))
        .thenReturn(List.of(receipt("POLICY", "pol-sched-1", "u1", true)));
    Map<String, Object> polRemind = policyService.remindUnread("pol-sched-1");
    assertThat(polRemind)
        .containsEntry("remindedCount", 2)
        .containsEntry("totalAudience", 3)
        .containsEntry("alreadyAcknowledgedCount", 1);

    Map<String, Object> polExpire =
        callbackPort.executeScheduledLifecycle("tenant-1", "POLICY", "pol-sched-1", "EXPIRE");
    assertThat(polExpire).containsEntry("executed", true).containsEntry("status", "REPEALED");
    verify(knowledgeSyncPort).removeExternalDocument(any());

    // 3. News scheduled publishAt -> SCHEDULED -> callback PUBLISH -> callback EXPIRE.
    ContentNewsEntity news = new ContentNewsEntity();
    news.setId("news-sched-1");
    news.setScopeType("TENANT");
    news.setTenantId("tenant-1");
    news.setTitle("季度发布会预告");
    news.setChannel("COMPANY");
    news.setContentMarkdown("正文内容");
    news.setStatus("DRAFT");
    news.setPublishAt(futurePublish);
    news.setCreatedBy("user-admin");
    news.setCreatedByName("管理员");
    news.setCreatedAt(Instant.now());
    news.setUpdatedAt(Instant.now());
    when(newsRepo.findByIdAndDeletedAtIsNull("news-sched-1")).thenReturn(Optional.of(news));

    NewsView scheduledNews = newsService.publish("news-sched-1");
    assertThat(scheduledNews.status()).isEqualTo("SCHEDULED");
    verify(schedulerControlPort)
        .upsertManagedJob(
            argThat(req -> "content:NEWS:news-sched-1:PUBLISH".equals(req.businessKey())));

    newsService.update(
        "news-sched-1",
        new NewsSaveCommand(
            "更新后的发布会预告",
            null,
            "COMPANY",
            List.of("发布"),
            "摘要",
            "正文",
            "/assets/cover.png",
            List.of(),
            true,
            true,
            1,
            true,
            "编辑部",
            "市场部",
            futurePublish.plusSeconds(300)));
    verify(schedulerControlPort, times(2))
        .upsertManagedJob(
            argThat(req -> "content:NEWS:news-sched-1:PUBLISH".equals(req.businessKey())));

    Map<String, Object> newsPub =
        callbackPort.executeScheduledLifecycle("tenant-1", "NEWS", "news-sched-1", "PUBLISH");
    assertThat(newsPub).containsEntry("executed", true).containsEntry("status", "PUBLISHED");
    assertThat(news.getStatus()).isEqualTo("PUBLISHED");

    Map<String, Object> newsExp =
        callbackPort.executeScheduledLifecycle("tenant-1", "NEWS", "news-sched-1", "EXPIRE");
    assertThat(newsExp).containsEntry("executed", true).containsEntry("status", "ARCHIVED");
    assertThat(news.getStatus()).isEqualTo("ARCHIVED");

    // Unknown contentType or action rejected cleanly.
    assertThatThrownBy(
            () -> callbackPort.executeScheduledLifecycle("tenant-1", "UNKNOWN", "id-1", "PUBLISH"))
        .isInstanceOf(ContentException.class);
    assertThatThrownBy(
            () -> callbackPort.onWorkflowDecision("tenant-1", "NEWS", "id-1", "p1", "APPROVED", null))
        .isInstanceOf(ContentException.class);
    verify(schedulerControlPort, never()).cancelManagedJob(any(), eq("other"), any(), any());
  }

  private static ContentAnnouncementEntity draftAnnouncement(
      final String id, final String workflowKey) {
    ContentAnnouncementEntity entity = new ContentAnnouncementEntity();
    entity.setId(id);
    entity.setScopeType("TENANT");
    entity.setTenantId("tenant-1");
    entity.setCode("ANN-001");
    entity.setTitle("关于信息安全升级的通知");
    entity.setSummary("请全员配合升级");
    entity.setContentMarkdown("# 通知正文\n请于本周五前完成终端补丁安装。");
    entity.setCategory("IT");
    entity.setPriority("HIGH");
    entity.setStatus("DRAFT");
    entity.setAudienceType("ALL");
    entity.setWorkflowDefinitionKey(workflowKey);
    entity.setCreatedBy("user-admin");
    entity.setCreatedByName("内容管理员");
    entity.setCreatedAt(Instant.now());
    entity.setUpdatedAt(Instant.now());
    return entity;
  }

  private static ContentPolicyEntity draftPolicy(final String id, final String workflowKey) {
    ContentPolicyEntity entity = new ContentPolicyEntity();
    entity.setId(id);
    entity.setScopeType("TENANT");
    entity.setTenantId("tenant-1");
    entity.setPolicySeriesId(id);
    entity.setDocumentNumber("SP-IT-2026-001");
    entity.setTitle("信息安全合规管理办法");
    entity.setCategory("IT_SECURITY");
    entity.setSummary("规范研发与数据安全操作");
    entity.setContentMarkdown("# 安全规范\n严禁明文存储凭据。");
    entity.setVersionNumber(1);
    entity.setVersionLabel("v1.0");
    entity.setStatus("DRAFT");
    entity.setEffectiveDate(LocalDate.of(2026, 1, 1));
    entity.setAudienceType("ALL");
    entity.setWorkflowDefinitionKey(workflowKey);
    entity.setAiKnowledgeSyncEnabled(true);
    entity.setAiKnowledgeSyncStatus("NOT_SYNCED");
    entity.setCreatedBy("user-admin");
    entity.setCreatedByName("内容管理员");
    entity.setCreatedAt(Instant.now());
    entity.setUpdatedAt(Instant.now());
    return entity;
  }

  private static ContentReceiptEntity receipt(
      final String type, final String contentId, final String userId, final boolean acked) {
    ContentReceiptEntity r = new ContentReceiptEntity();
    r.setId("rcpt-" + userId);
    r.setContentType(type);
    r.setContentId(contentId);
    r.setScopeType("TENANT");
    r.setTenantId("tenant-1");
    r.setUserId(userId);
    r.setUserName("成员-" + userId);
    r.setReadAt(Instant.now());
    r.setAcknowledged(acked);
    r.setAcknowledgedAt(acked ? Instant.now() : null);
    return r;
  }

  private static MemberSnapshot member(final String userId, final String name) {
    return new MemberSnapshot(
        userId, name, name, null, userId + "@example.com", null, "dept-1", "研发部", "MEMBER");
  }
}
