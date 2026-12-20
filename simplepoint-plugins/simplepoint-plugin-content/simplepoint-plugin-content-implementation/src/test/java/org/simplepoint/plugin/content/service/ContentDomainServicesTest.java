package org.simplepoint.plugin.content.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentResult;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.content.api.entity.ContentAnnouncementEntity;
import org.simplepoint.plugin.content.api.entity.ContentCommentEntity;
import org.simplepoint.plugin.content.api.entity.ContentNewsEntity;
import org.simplepoint.plugin.content.api.entity.ContentPolicyEntity;
import org.simplepoint.plugin.content.api.entity.ContentPolicyRevisionEntity;
import org.simplepoint.plugin.content.api.entity.ContentReceiptEntity;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentAttachmentItem;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRepealCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyReviseCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicySaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.model.ContentModels.PortalBannerFeedItem;
import org.simplepoint.plugin.content.repository.ContentAnnouncementRepository;
import org.simplepoint.plugin.content.repository.ContentCommentRepository;
import org.simplepoint.plugin.content.repository.ContentNewsRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRevisionRepository;
import org.simplepoint.plugin.content.repository.ContentReceiptRepository;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ContentDomainServicesTest {

  private ContentAnnouncementRepository announcementRepository;
  private ContentPolicyRepository policyRepository;
  private ContentPolicyRevisionRepository revisionRepository;
  private ContentNewsRepository newsRepository;
  private ContentReceiptRepository receiptRepository;
  private ContentCommentRepository commentRepository;
  private ContactsDirectory contactsDirectory;
  private NotificationDeliveryService notificationDelivery;
  private AiKnowledgeSyncPort knowledgeSyncPort;
  private ContentActorAccess actorAccess;
  private ContentAnnouncementServiceImpl announcementService;
  private ContentPolicyServiceImpl policyService;
  private ContentNewsServiceImpl newsService;
  private ContentPortalFeedServiceImpl portalFeedService;
  private ContentAiToolPortImpl aiToolPort;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    setTenantContext("user-admin", "tenant-1", true, Set.of(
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

    announcementRepository = mock(ContentAnnouncementRepository.class);
    policyRepository = mock(ContentPolicyRepository.class);
    revisionRepository = mock(ContentPolicyRevisionRepository.class);
    newsRepository = mock(ContentNewsRepository.class);
    receiptRepository = mock(ContentReceiptRepository.class);
    commentRepository = mock(ContentCommentRepository.class);
    knowledgeSyncPort = mock(AiKnowledgeSyncPort.class);
    contactsDirectory = mock(ContactsDirectory.class);
    notificationDelivery = mock(NotificationDeliveryService.class);

    ObjectProvider<AiKnowledgeSyncPort> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(knowledgeSyncPort);
    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());

    when(announcementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(policyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(revisionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(newsRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(receiptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(commentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(receiptRepository.findByContentTypeAndContentIdAndUserId(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(contactsDirectory.findActiveMember(any(), any())).thenReturn(Optional.empty());
    when(contactsDirectory.listActiveMembers(any())).thenReturn(List.of());

    actorAccess = new ContentActorAccess(contactsDirectory);
    announcementService =
        new ContentAnnouncementServiceImpl(
            announcementRepository, receiptRepository, actorAccess, notificationDelivery, txManager);
    policyService =
        new ContentPolicyServiceImpl(
            policyRepository,
            revisionRepository,
            receiptRepository,
            actorAccess,
            notificationDelivery,
            provider,
            txManager);
    newsService =
        new ContentNewsServiceImpl(
            newsRepository, receiptRepository, commentRepository, actorAccess);
    portalFeedService =
        new ContentPortalFeedServiceImpl(
            announcementRepository,
            policyRepository,
            newsRepository,
            receiptRepository,
            actorAccess);
    aiToolPort =
        new ContentAiToolPortImpl(announcementRepository, policyRepository, newsRepository);
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void policyCreatePublishReviseAckRepealSyncAndDeleteWork() {
    assertThat(policyService.capabilities().canPublish()).isTrue();

    when(contactsDirectory.listEnabledOrganizations("tenant-1"))
        .thenReturn(
            List.of(
                new OrganizationNode("dept-fin", "财务部", "FIN", null, "DEPT", null, 1, null, 5L)));

    PolicyView created =
        policyService.create(
            new PolicySaveCommand(
                "SP-FIN-2026-001",
                "差旅与费用报销管理办法",
                Map.of("en-US", "Travel Policy"),
                "FINANCE",
                "dept-fin",
                null,
                "规范员工出差与报销标准",
                "# 差旅标准\n一线城市住宿上限 600 元/晚。",
                "初版发布",
                "v1.0",
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2027, 1, 1),
                true,
                "ALL",
                List.of(),
                List.of(new ContentAttachmentItem("travel.pdf", "/files/travel.pdf", "obj-1", "application/pdf", 1024L)),
                null,
                true));
    assertEquals("DRAFT", created.status());
    assertEquals("v1.0", created.versionLabel());
    assertEquals("财务部", created.issuingDepartmentName());

    final ContentPolicyEntity stored = toPolicyEntity(created);
    ContentPolicyEntity priorSibling = toPolicyEntity(created);
    priorSibling.setId("pol-old");
    priorSibling.setVersionNumber(0);
    priorSibling.setStatus("EFFECTIVE");
    priorSibling.setAiKnowledgeBaseId("kb-old");
    priorSibling.setAiKnowledgeDocumentId("doc-old");

    when(policyRepository.findByIdAndDeletedAtIsNull(created.id())).thenReturn(Optional.of(stored));
    when(policyRepository.findByPolicySeriesIdAndDeletedAtIsNullOrderByVersionNumberDesc(
            created.policySeriesId()))
        .thenReturn(List.of(stored, priorSibling));
    when(knowledgeSyncPort.upsertExternalDocument(any()))
        .thenReturn(new UpsertDocumentResult("kb-1", "doc-1", "READY"));

    PolicyView updated =
        policyService.update(
            created.id(),
            new PolicySaveCommand(
                "SP-FIN-2026-001",
                "差旅与费用报销管理办法（修订）",
                null,
                "FINANCE",
                "dept-fin",
                "财务中心",
                "规范员工出差与报销标准",
                "# 差旅标准\n一线城市住宿上限 650 元/晚。",
                "更新",
                "v1.1",
                LocalDate.of(2026, 1, 1),
                null,
                true,
                "ALL",
                List.of(),
                List.of(),
                null,
                true));
    assertEquals("财务中心", updated.issuingDepartmentName());

    PolicyView published = policyService.publish(created.id());
    assertEquals("EFFECTIVE", published.status());
    assertEquals("SYNCED", published.aiKnowledgeSyncStatus());
    assertEquals("kb-1", published.aiKnowledgeBaseId());
    assertEquals("SUPERSEDED", priorSibling.getStatus());
    verify(knowledgeSyncPort).upsertExternalDocument(any());

    // Page, detail, acknowledge, revisions, receipts, manual sync, repeal, delete.
    when(policyRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(stored)));
    when(receiptRepository.findByContentTypeAndContentIdInAndUserId("POLICY", List.of(stored.getId()), "user-admin"))
        .thenReturn(List.of());
    assertThat(policyService.page(Map.of("category", "FINANCE"), PageRequest.of(0, 50)).content())
        .hasSize(1);

    PolicyView detail = policyService.detail(created.id());
    assertEquals(1L, detail.viewCount());

    when(receiptRepository.countByContentTypeAndContentIdAndAcknowledgedTrue("POLICY", created.id()))
        .thenReturn(1L);
    PolicyView acked = policyService.acknowledge(created.id(), new AcknowledgeCommand("已阅知"));
    assertTrue(acked.currentUserAcknowledged());

    ContentPolicyRevisionEntity revRow = new ContentPolicyRevisionEntity();
    revRow.setId("rev-1");
    revRow.setPolicySeriesId(created.policySeriesId());
    revRow.setPolicyId(created.id());
    revRow.setDocumentNumber(created.documentNumber());
    revRow.setVersionNumber(1);
    revRow.setVersionLabel("v1.1");
    revRow.setTitle(stored.getTitle());
    revRow.setContentMarkdown(stored.getContentMarkdown());
    revRow.setStatus("EFFECTIVE");
    revRow.setCreatedAt(Instant.now());
    when(revisionRepository.findByPolicySeriesIdOrderByVersionNumberDesc(created.policySeriesId()))
        .thenReturn(List.of(revRow));
    assertThat(policyService.revisions(created.id())).hasSize(1);

    ContentReceiptEntity rcpt = new ContentReceiptEntity();
    rcpt.setId("r-1");
    rcpt.setUserId("user-admin");
    rcpt.setUserName("测试管理员");
    rcpt.setReadAt(Instant.now());
    rcpt.setAcknowledged(true);
    when(receiptRepository.findByContentTypeAndContentIdOrderByReadAtDesc("POLICY", created.id()))
        .thenReturn(List.of(rcpt));
    assertThat(policyService.receipts(created.id()).ackCount()).isEqualTo(1L);

    PolicyView resynced = policyService.syncToKnowledgeBase(created.id());
    assertEquals("SYNCED", resynced.aiKnowledgeSyncStatus());

    PolicyView revised =
        policyService.revise(
            created.id(),
            new PolicyReviseCommand(
                "v2.0",
                null,
                null,
                "# 差旅标准\n一线城市住宿上限提升至 700 元/晚。",
                "上调一线城市住宿标准",
                LocalDate.of(2026, 6, 1),
                null));
    assertEquals(2, revised.versionNumber());
    assertEquals("v2.0", revised.versionLabel());
    assertEquals(created.id(), revised.supersedesPolicyId());
    assertNotNull(revised.id());
    assertTrue(!revised.id().equals(created.id()));

    PolicyView repealed = policyService.repeal(created.id(), new PolicyRepealCommand("已被新版本替代"));
    assertEquals("REPEALED", repealed.status());
    verify(knowledgeSyncPort).removeExternalDocument(any());

    policyService.delete(created.id());
    assertNotNull(stored.getDeletedAt());
  }

  @Test
  void announcementCrudPageDetailAckReceiptsArchiveAndDeleteWork() {
    assertThat(announcementService.capabilities().canCreate()).isTrue();
    AnnouncementView created =
        announcementService.create(
            new AnnouncementSaveCommand(
                null,
                "五一放假通知",
                Map.of("en-US", "Holiday Notice"),
                "放假五天",
                "# 放假安排\n5月1日至5月5日。",
                "ADMIN",
                "HIGH",
                true,
                true,
                true,
                "ALL",
                List.of(),
                List.of(),
                null,
                null,
                null));
    assertEquals("DRAFT", created.status());

    ContentAnnouncementEntity entity = toAnnouncementEntity(created);
    when(announcementRepository.findByIdAndDeletedAtIsNull(created.id()))
        .thenReturn(Optional.of(entity));
    when(contactsDirectory.listActiveMembers("tenant-1"))
        .thenReturn(
            List.of(
                new MemberSnapshot("u1", "甲", "甲", null, "a@x.com", null, "d1", "研发部", "MEMBER")));

    AnnouncementView updated =
        announcementService.update(
            created.id(),
            new AnnouncementSaveCommand(
                "ANN-2026-01",
                "五一放假及值班通知",
                null,
                "更新摘要",
                "# 放假与值班",
                "ADMIN",
                "URGENT",
                true,
                false,
                true,
                "ALL",
                List.of(),
                List.of(),
                null,
                null,
                null));
    assertEquals("ANN-2026-01", updated.code());

    AnnouncementView published = announcementService.publish(created.id());
    assertEquals("PUBLISHED", published.status());
    assertEquals(1L, published.targetUserCount());

    when(announcementRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(entity)));
    when(receiptRepository.findByContentTypeAndContentIdInAndUserId("ANNOUNCEMENT", List.of(entity.getId()), "user-admin"))
        .thenReturn(List.of());
    assertThat(announcementService.page(Map.of("title", "like:五一"), PageRequest.of(0, 50)).content())
        .hasSize(1);

    when(receiptRepository.countByContentTypeAndContentId("ANNOUNCEMENT", entity.getId()))
        .thenReturn(1L);
    AnnouncementView detail = announcementService.detail(created.id());
    assertEquals(1L, detail.viewCount());

    when(receiptRepository.countByContentTypeAndContentIdAndAcknowledgedTrue("ANNOUNCEMENT", entity.getId()))
        .thenReturn(1L);
    AnnouncementView acked = announcementService.acknowledge(created.id(), new AcknowledgeCommand("收到"));
    assertTrue(acked.currentUserAcknowledged());

    when(receiptRepository.findByContentTypeAndContentIdOrderByReadAtDesc("ANNOUNCEMENT", entity.getId()))
        .thenReturn(List.of());
    assertThat(announcementService.receipts(created.id()).targetUserCount()).isEqualTo(1L);
    assertThat(announcementService.remindUnacknowledged(created.id())).isEqualTo(1);

    AnnouncementView archived = announcementService.archive(created.id());
    assertEquals("ARCHIVED", archived.status());
    announcementService.delete(created.id());
    assertNotNull(entity.getDeletedAt());
  }

  @Test
  void newsCrudPublishLikeCommentsArchiveAndDeleteWork() {
    assertThat(newsService.capabilities().canComment()).isTrue();
    NewsView created =
        newsService.create(
            new NewsSaveCommand(
                "年度技术峰会圆满举行",
                Map.of("en-US", "Tech Summit"),
                "COMPANY",
                List.of("技术", "峰会", "技术"),
                "峰会亮点回顾",
                "# 峰会详情\n共发布 5 项核心产品升级。",
                "https://cdn.example.com/cover.png",
                List.of(),
                true,
                true,
                10,
                true,
                "市场部",
                "品牌中心",
                null));
    assertEquals("DRAFT", created.status());
    assertThat(created.tags()).containsExactly("技术", "峰会");

    ContentNewsEntity entity = toNewsEntity(created);
    when(newsRepository.findByIdAndDeletedAtIsNull(created.id())).thenReturn(Optional.of(entity));

    NewsView published = newsService.publish(created.id());
    assertEquals("PUBLISHED", published.status());

    when(newsRepository.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(entity)));
    when(receiptRepository.findByContentTypeAndContentIdInAndUserId("NEWS", List.of(entity.getId()), "user-admin"))
        .thenReturn(List.of());
    assertThat(newsService.page(Map.of("headline", "true"), PageRequest.of(0, 50)).content())
        .hasSize(1);

    assertEquals(1L, newsService.detail(created.id()).viewCount());

    when(receiptRepository.countByContentTypeAndContentIdAndLikedTrue("NEWS", entity.getId()))
        .thenReturn(1L);
    NewsView liked = newsService.toggleLike(created.id());
    assertTrue(liked.currentUserLiked());

    when(commentRepository.countByNewsIdAndDeletedAtIsNull(entity.getId())).thenReturn(1L);
    NewsCommentView comment = newsService.addComment(created.id(), new NewsCommentCommand("非常精彩！"));
    assertEquals("非常精彩！", comment.body());

    ContentCommentEntity commentEntity = new ContentCommentEntity();
    commentEntity.setId(comment.id());
    commentEntity.setNewsId(entity.getId());
    commentEntity.setUserId("user-admin");
    commentEntity.setUserName("测试管理员");
    commentEntity.setBody("非常精彩！");
    commentEntity.setStatus("APPROVED");
    commentEntity.setCreatedAt(Instant.now());
    when(commentRepository.findByNewsIdAndDeletedAtIsNullOrderByCreatedAtDesc(entity.getId()))
        .thenReturn(List.of(commentEntity));
    when(commentRepository.findByIdAndNewsIdAndDeletedAtIsNull(comment.id(), entity.getId()))
        .thenReturn(Optional.of(commentEntity));

    assertThat(newsService.comments(created.id())).hasSize(1);
    newsService.deleteComment(created.id(), comment.id());
    assertNotNull(commentEntity.getDeletedAt());

    assertEquals("ARCHIVED", newsService.archive(created.id()).status());
    newsService.delete(created.id());
    assertNotNull(entity.getDeletedAt());
  }

  @Test
  void portalFeedAiToolPortActorAccessAndContentSupportCoverAllHelpers() {
    ContentAnnouncementEntity ann = new ContentAnnouncementEntity();
    ann.setId("a-1");
    ann.setScopeType("TENANT");
    ann.setTenantId("tenant-1");
    ann.setCode("ANN-1");
    ann.setTitle("年度信息安全审计公告");
    ann.setSummary("审计安排");
    ann.setContentMarkdown("各部门请提前准备安全审计材料。");
    ann.setCategory("IT");
    ann.setPriority("URGENT");
    ann.setStatus("PUBLISHED");
    ann.setAudienceType("ALL");
    ann.setRequireAck(true);
    ann.setCreatedAt(Instant.now());
    ann.setUpdatedAt(Instant.now());

    ContentPolicyEntity pol = new ContentPolicyEntity();
    pol.setId("p-1");
    pol.setScopeType("TENANT");
    pol.setTenantId("tenant-1");
    pol.setPolicySeriesId("p-1");
    pol.setDocumentNumber("SP-FIN-01");
    pol.setTitle("差旅与费用报销管理办法");
    pol.setCategory("FINANCE");
    pol.setVersionLabel("v1.0");
    pol.setStatus("EFFECTIVE");
    pol.setSummary("差旅住宿与机票报销规范");
    pol.setContentMarkdown("一线城市住宿上限 600 元，需附合规发票。");
    pol.setAudienceType("ALL");
    pol.setRequireAck(true);
    pol.setCreatedAt(Instant.now());
    pol.setUpdatedAt(Instant.now());

    ContentNewsEntity news = new ContentNewsEntity();
    news.setId("n-1");
    news.setScopeType("TENANT");
    news.setTenantId("tenant-1");
    news.setTitle("新版本上线喜报");
    news.setChannel("PRODUCT");
    news.setSummary("核心性能提升 3 倍");
    news.setContentMarkdown("本次发布带来全新工作流引擎。");
    news.setStatus("PUBLISHED");
    news.setHeadline(true);
    news.setCarouselFeatured(true);
    news.setCreatedAt(Instant.now());
    news.setUpdatedAt(Instant.now());

    when(announcementRepository.findPublishedForScope(eq("tenant-1"), any())).thenReturn(List.of(ann));
    when(policyRepository.findEffectiveForScope(eq("tenant-1"), any())).thenReturn(List.of(pol));
    when(newsRepository.findPublishedForScope(eq("tenant-1"), any())).thenReturn(List.of(news));
    when(newsRepository.findCarouselFeaturedForScope(eq("tenant-1"), any())).thenReturn(List.of(news));

    assertThat(portalFeedService.latestAnnouncements("IT", 5, true)).hasSize(1);
    assertThat(portalFeedService.latestPolicies("FINANCE", 5, true)).hasSize(1);
    assertThat(portalFeedService.latestNews("PRODUCT", 5, true)).hasSize(1);
    List<PortalBannerFeedItem> mixed = portalFeedService.bannerSlides("CONTENT_MIXED", 5);
    assertThat(mixed).hasSize(2);

    // AI tool port: exact, multi-token, and CJK bigram matching.
    assertThat(aiToolPort.searchAnnouncements("tenant-1", "user-admin", "安全 审计", 5)).hasSize(1);
    assertThat(aiToolPort.searchEffectivePolicies("tenant-1", "user-admin", "差旅报销", "FINANCE", 5))
        .hasSize(1);
    assertThat(aiToolPort.searchNews("tenant-1", "上线", "PRODUCT", 5)).hasSize(1);

    // Actor audience checks (USER / DEPARTMENT / ROLE) and target member resolution.
    ContentActorAccess.Actor regular =
        new ContentActorAccess.Actor(
            "u-emp", "员工", "dept-eng", "研发部", "TENANT", "tenant-1", false, Set.of(), Set.of("ROLE_DEV"));
    assertTrue(actorAccess.matchesAudience(regular, "USER", List.of("u-emp")));
    assertTrue(actorAccess.matchesAudience(regular, "DEPARTMENT", List.of("dept-eng")));
    assertTrue(actorAccess.matchesAudience(regular, "ROLE", List.of("ROLE_DEV")));
    assertThat(actorAccess.matchesAudience(regular, "USER", List.of("other"))).isFalse();
    assertThat(regular.canAccessScope("PLATFORM", null)).isTrue();
    assertThat(regular.canManageScope("PLATFORM", null)).isFalse();

    when(contactsDirectory.listActiveMembers("tenant-1"))
        .thenReturn(
            List.of(
                new MemberSnapshot(
                    "u1", "甲", "甲", null, "a@x.com", null, "dept-eng", "研发部", "MEMBER"),
                new MemberSnapshot(
                    "u2", "乙", "乙", null, "b@x.com", null, "dept-hr", "人事部", "MEMBER")));
    assertThat(actorAccess.resolveTargetMembers("tenant-1", "USER", List.of("u1"))).hasSize(1);
    assertThat(actorAccess.resolveTargetMembers("tenant-1", "DEPARTMENT", List.of("dept-hr"))).hasSize(1);

    // ContentSupport validations & filter specifications.
    assertThat(ContentSupport.validateSafeUrl("/assets/a.png")).isEqualTo("/assets/a.png");
    assertThat(ContentSupport.validateSafeUrl("https://example.com/a.png"))
        .isEqualTo("https://example.com/a.png");
    assertThatThrownBy(() -> ContentSupport.validateSafeUrl("javascript:alert(1)"))
        .isInstanceOf(ContentException.class);
    assertThatThrownBy(() -> ContentSupport.normalizeEnum("INVALID", Set.of("A", "B"), "A"))
        .isInstanceOf(ContentException.class);
    assertThat(ContentSupport.stripFilterPrefix("equals:PUBLISHED")).isEqualTo("PUBLISHED");

    Pageable norm =
        ContentSupport.normalizePageable(
            PageRequest.of(0, 20, Sort.by(Sort.Order.asc("title"), Sort.Order.desc("unknown"))),
            Set.of("title"),
            Sort.by(Sort.Order.desc("createdAt")));
    assertThat(norm.getSort().getOrderFor("title")).isNotNull();

    // Exercise buildScopeAndFilterSpec predicates safely.
    @SuppressWarnings("unchecked")
    Root<ContentAnnouncementEntity> root = mock(Root.class);
    @SuppressWarnings("unchecked")
    Path<Object> path = mock(Path.class);
    when(root.get(any(String.class))).thenReturn(path);
    final CriteriaQuery<?> cq = mock(CriteriaQuery.class);
    CriteriaBuilder cb = mock(CriteriaBuilder.class);
    Predicate pred = mock(Predicate.class);
    when(cb.isNull(any())).thenReturn(pred);
    when(cb.equal(any(), any())).thenReturn(pred);
    when(cb.lower(any())).thenReturn(mock(jakarta.persistence.criteria.Expression.class));
    when(cb.like(any(), any(String.class))).thenReturn(pred);
    when(cb.or(any(Predicate.class), any(Predicate.class))).thenReturn(pred);
    when(cb.and(any(Predicate.class), any(Predicate.class))).thenReturn(pred);
    when(cb.and(any(Predicate[].class))).thenReturn(pred);
    assertNotNull(
        ContentSupport.<ContentAnnouncementEntity>buildScopeAndFilterSpec(
                regular,
                false,
                "PUBLISHED",
                Map.of("title", "like:test", "category", "IT", "pinned", "true"),
                Set.of("title"),
                Set.of("category"),
                Set.of("pinned"))
            .toPredicate(root, cq, cb));
  }

  private static void setTenantContext(
      final String userId, final String tenantId, final boolean admin, final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setIsAdministrator(admin);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", "测试管理员"));
    ctx.setResources(resources);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static ContentPolicyEntity toPolicyEntity(final PolicyView view) {
    ContentPolicyEntity stored = new ContentPolicyEntity();
    stored.setId(view.id());
    stored.setScopeType("TENANT");
    stored.setTenantId("tenant-1");
    stored.setPolicySeriesId(view.policySeriesId());
    stored.setDocumentNumber(view.documentNumber());
    stored.setTitle(view.title());
    stored.setCategory(view.category());
    stored.setContentMarkdown(view.contentMarkdown());
    stored.setVersionNumber(view.versionNumber());
    stored.setVersionLabel(view.versionLabel());
    stored.setStatus(view.status());
    stored.setRequireAck(view.requireAck());
    stored.setAudienceType(view.audienceType());
    stored.setAiKnowledgeSyncEnabled(view.aiKnowledgeSyncEnabled());
    stored.setAiKnowledgeSyncStatus(view.aiKnowledgeSyncStatus());
    stored.setCreatedAt(view.createdAt());
    stored.setUpdatedAt(view.updatedAt());
    return stored;
  }

  private static ContentAnnouncementEntity toAnnouncementEntity(final AnnouncementView view) {
    ContentAnnouncementEntity entity = new ContentAnnouncementEntity();
    entity.setId(view.id());
    entity.setScopeType("TENANT");
    entity.setTenantId("tenant-1");
    entity.setCode(view.code());
    entity.setTitle(view.title());
    entity.setSummary(view.summary());
    entity.setContentMarkdown(view.contentMarkdown());
    entity.setCategory(view.category());
    entity.setPriority(view.priority());
    entity.setStatus(view.status());
    entity.setAudienceType(view.audienceType());
    entity.setPinned(view.pinned());
    entity.setRequireAck(view.requireAck());
    entity.setCreatedAt(view.createdAt());
    entity.setUpdatedAt(view.updatedAt());
    return entity;
  }

  private static ContentNewsEntity toNewsEntity(final NewsView view) {
    ContentNewsEntity entity = new ContentNewsEntity();
    entity.setId(view.id());
    entity.setScopeType("TENANT");
    entity.setTenantId("tenant-1");
    entity.setTitle(view.title());
    entity.setChannel(view.channel());
    entity.setSummary(view.summary());
    entity.setContentMarkdown(view.contentMarkdown());
    entity.setStatus(view.status());
    entity.setHeadline(view.headline());
    entity.setCarouselFeatured(view.carouselFeatured());
    entity.setAllowComments(view.allowComments());
    entity.setCreatedAt(view.createdAt());
    entity.setUpdatedAt(view.updatedAt());
    return entity;
  }
}
