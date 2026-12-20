package org.simplepoint.plugin.common.ui.search;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchHit;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchResult;
import org.simplepoint.plugin.common.ui.search.GlobalSearchModels.GlobalSearchResponse;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.ContactsService;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.service.ContentAnnouncementService;
import org.simplepoint.plugin.content.api.service.ContentNewsService;
import org.simplepoint.plugin.content.api.service.ContentPolicyService;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Unit tests covering auth isolation, category filtering, privacy masking, and partial degradation. */
class GlobalSearchControllerTest {

  private ContentPolicyService policyService;
  private ContentAnnouncementService announcementService;
  private ContentNewsService newsService;
  private ContactsService contactsService;
  private WorkflowAiToolPort workflowPort;
  private AiKnowledgeSyncPort knowledgePort;
  private GlobalSearchController controller;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    policyService = mock(ContentPolicyService.class);
    announcementService = mock(ContentAnnouncementService.class);
    newsService = mock(ContentNewsService.class);
    contactsService = mock(ContactsService.class);
    workflowPort = mock(WorkflowAiToolPort.class);
    knowledgePort = mock(AiKnowledgeSyncPort.class);
    GlobalSearchService service =
        new GlobalSearchService(
            providerOf(policyService),
            providerOf(announcementService),
            providerOf(newsService),
            providerOf(contactsService),
            providerOf(workflowPort),
            providerOf(knowledgePort));
    controller = new GlobalSearchController(service);
    mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
  }

  @Test
  void rejectsUnauthenticatedCallerBeforeTouchingAnyDomainProvider() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();

    assertThrows(AccessDeniedException.class, () -> controller.search("travel", null, 6));
    verifyNoInteractions(
        policyService, announcementService, newsService, contactsService, workflowPort, knowledgePort);
  }

  @Test
  void enforcesPerCategoryAuthorizationAndTenantIsolation() throws Exception {
    AuthorizationContext ctx =
        setActor(
            "user-42",
            AuthorizationScopeType.TENANT,
            "tenant-acme",
            false,
            Set.of("content.policies.view", "contacts.directory.view"));
    Instant now = Instant.parse("2026-12-20T06:00:00Z");
    when(policyService.page(eq(Map.of("title", "报销", "status", "EFFECTIVE")), any(Pageable.class)))
        .thenReturn(new ContentPageView<>(List.of(samplePolicy("pol-1", "差旅报销管理办法", now)), 0, 6, 1, 1));
    when(contactsService.members(eq(null), eq(true), eq("报销"), eq(false), eq(0), eq(6)))
        .thenReturn(
            new PagedResult<>(
                List.of(
                    new ContactMemberView(
                        "u-fin",
                        "林清",
                        "FinLead",
                        null,
                        "org-fin",
                        "财务部",
                        true,
                        "报销审核主管",
                        "E1001",
                        "上海总部",
                        "138****9999",
                        FieldVisibility.MASKED,
                        true,
                        null,
                        FieldVisibility.HIDDEN,
                        false,
                        false,
                        false,
                        "MEMBER")),
                0,
                6,
                1,
                1,
                false));

    mockMvc
        .perform(
            get("/search")
                .param("q", "报销")
                .param("limit", "6")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.query").value("报销"))
        .andExpect(jsonPath("$.limit").value(6))
        .andExpect(jsonPath("$.totalHits").value(2))
        .andExpect(jsonPath("$.items").doesNotExist())
        .andExpect(jsonPath("$.searchedTypes", containsInAnyOrder("POLICY", "CONTACT")))
        .andExpect(jsonPath("$.degradedTypes", hasSize(0)))
        .andExpect(jsonPath("$.categories", hasSize(2)))
        .andExpect(jsonPath("$.categories[0].key").value("policy"))
        .andExpect(jsonPath("$.categories[0].items[0].url").value("/content/policies?id=pol-1"))
        .andExpect(jsonPath("$.categories[0].items[0].updatedAt").value("2026-12-20T06:00:00Z"))
        .andExpect(jsonPath("$.categories[1].key").value("contact"))
        .andExpect(jsonPath("$.categories[1].items[0].url").value("/contacts/directory"))
        .andExpect(jsonPath("$.categories[1].items[0].snippet").value("财务部 · 报销审核主管 · 上海总部"));

    // Unauthorized categories must never invoke downstream services.
    verifyNoInteractions(announcementService, newsService, workflowPort, knowledgePort);
  }

  @Test
  void supportsCategoryFilteringAndLimitClampingAndWorkflowKnowledgeSearch() {
    setActor(
        "user-7",
        AuthorizationScopeType.TENANT,
        "tenant-beta",
        false,
        Set.of(
            "content.announcements.view",
            "content.news.view",
            "personal.todos.view",
            "ai.workbench.knowledge-bases.view"));
    Instant now = Instant.parse("2026-12-20T07:00:00Z");
    when(workflowPort.listMyPendingTasks(eq("tenant-beta"), eq("user-7"), anyInt()))
        .thenReturn(
            List.of(
                Map.of(
                    "taskId", "t-1",
                    "taskName", "财务总监审批",
                    "definitionName", "费用报销审批",
                    "title", "Q4 差旅费用申请",
                    "createdAt", now),
                Map.of(
                    "taskId", "t-2",
                    "taskName", "行政归档",
                    "definitionName", "用印申请",
                    "title", "合同盖章",
                    "createdAt", now)));
    when(knowledgePort.searchScoped(any(ScopedSearchCommand.class)))
        .thenReturn(
            new ScopedSearchResult(
                "差旅",
                List.of(
                    new ScopedSearchHit(
                        "kb-1",
                        "企业制度库",
                        "doc-1",
                        "差旅标准手册.md",
                        0,
                        "一线城市酒店住宿上限为 600 元/晚。",
                        0.92,
                        null))));

    GlobalSearchResponse response =
        controller.search("差旅", "WORKFLOW,KNOWLEDGE", 99).getBody();

    assertEquals(10, response.limit());
    assertEquals(2, response.totalHits());
    assertEquals(List.of("WORKFLOW", "KNOWLEDGE"), response.searchedTypes());
    assertEquals(2, response.categories().size());
    assertEquals("approval", response.categories().get(0).key());
    assertEquals("/workflow/inbox", response.categories().get(0).items().get(0).url());
    assertEquals("t-1", response.categories().get(0).items().get(0).id());
    assertEquals("knowledge", response.categories().get(1).key());
    assertEquals(
        "/ai/workbench/knowledge-bases", response.categories().get(1).items().get(0).url());

    ArgumentCaptor<ScopedSearchCommand> cmdCaptor =
        ArgumentCaptor.forClass(ScopedSearchCommand.class);
    verify(knowledgePort).searchScoped(cmdCaptor.capture());
    assertEquals("tenant-beta", cmdCaptor.getValue().tenantId());
    assertEquals(10, cmdCaptor.getValue().topK());
    verifyNoInteractions(policyService, announcementService, newsService, contactsService);
  }

  @Test
  void gracefullyDegradesPartialFailuresWithoutFailingOverallSearch() {
    setActor(
        "admin-1",
        AuthorizationScopeType.TENANT,
        "tenant-gamma",
        true,
        Set.of("ROLE_Administrator"));
    Instant now = Instant.parse("2026-12-20T08:00:00Z");
    when(policyService.page(any(), any(Pageable.class)))
        .thenThrow(new IllegalStateException("database timeout"));
    when(announcementService.page(eq(Map.of("title", "安全", "status", "PUBLISHED")), any()))
        .thenReturn(
            new ContentPageView<>(
                List.of(sampleAnnouncement("ann-1", "信息安全升级通知", now)), 0, 5, 1, 1));
    when(newsService.page(eq(Map.of("title", "安全", "status", "PUBLISHED")), any()))
        .thenReturn(
            new ContentPageView<>(List.of(sampleNews("news-1", "安全合规月启动", now)), 0, 5, 1, 1));
    when(contactsService.members(any(), anyBoolean(), eq("安全"), anyBoolean(), anyInt(), anyInt()))
        .thenThrow(new AccessDeniedException("directory disabled"));
    when(workflowPort.listMyPendingTasks(eq("tenant-gamma"), eq("admin-1"), anyInt()))
        .thenThrow(new RuntimeException("workflow RPC 503"));
    when(knowledgePort.searchScoped(any())).thenReturn(new ScopedSearchResult("安全", List.of()));

    GlobalSearchResponse response = controller.search("安全", null, 5).getBody();

    assertEquals(2, response.totalHits());
    assertEquals(List.of("POLICY", "WORKFLOW"), response.degradedTypes());
    assertFalse(response.degradedTypes().contains("CONTACT"));
    assertEquals(2, response.categories().size());
    assertEquals("/content/announcements?id=ann-1", response.categories().get(0).items().get(0).url());
    assertEquals("/content/news?id=news-1", response.categories().get(1).items().get(0).url());
  }

  @Test
  void personalScopeSearchesOnlyPersonalExternalContactsAndSkipsBlankQueries() {
    setActor(
        "user-personal",
        AuthorizationScopeType.PERSONAL,
        null,
        false,
        Set.of("contacts.external.view", "content.policies.view", "ai.workbench.knowledge-bases.view"));
    when(contactsService.externalContacts(eq("Acme"), eq(null), eq(null), eq(false), eq(0), eq(1)))
        .thenReturn(
            new PagedResult<>(
                List.of(
                    new ExternalContactView(
                        "ext-1",
                        ExternalContactScope.PERSONAL,
                        "user-personal",
                        "张伟",
                        "Acme Tech",
                        "合作部",
                        "客户经理",
                        "13900001111",
                        "wei@acme.example",
                        "VIP",
                        null,
                        null,
                        false,
                        true,
                        Instant.now(),
                        Instant.now())),
                0,
                1,
                1,
                1,
                false));

    GlobalSearchResponse blank = controller.search("   ", null, 6).getBody();
    assertEquals(0, blank.totalHits());
    assertTrue(blank.categories().isEmpty());

    GlobalSearchResponse personal = controller.search("Acme", null, 0).getBody();
    assertEquals(1, personal.limit());
    assertEquals(List.of("CONTACT"), personal.searchedTypes());
    assertEquals(1, personal.totalHits());
    assertEquals("/contacts/external", personal.categories().get(0).items().get(0).url());
    verifyNoInteractions(policyService, announcementService, newsService, workflowPort, knowledgePort);
  }

  private static AuthorizationContext setActor(
      final String userId,
      final AuthorizationScopeType scopeType,
      final String tenantId,
      final boolean administrator,
      final Set<String> authorities) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(scopeType);
    ctx.setIsAdministrator(administrator);
    ctx.setResources(authorities);
    if (tenantId != null) {
      ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    }
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                userId,
                "N/A",
                authorities.stream().map(SimpleGrantedAuthority::new).toList()));
    return ctx;
  }

  @SuppressWarnings("unchecked")
  private static <T> ObjectProvider<T> providerOf(final T instance) {
    ObjectProvider<T> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(instance);
    return provider;
  }

  private static PolicyView samplePolicy(final String id, final String title, final Instant now) {
    return new PolicyView(
        id,
        "TENANT",
        "tenant-acme",
        id,
        "POL-2026-001",
        title,
        null,
        "FINANCE",
        "v2.0",
        2,
        null,
        "EFFECTIVE",
        "财务部",
        "org-fin",
        "规范差旅住宿与机票报销标准",
        "# 正文",
        null,
        LocalDate.of(2026, 1, 1),
        null,
        null,
        null,
        true,
        "SYNCED",
        true,
        null,
        null,
        now,
        "ALL",
        List.of(),
        List.of(),
        null,
        null,
        "Admin",
        now,
        10,
        5,
        20,
        false,
        null,
        "Admin",
        now,
        now);
  }

  private static AnnouncementView sampleAnnouncement(
      final String id, final String title, final Instant now) {
    return new AnnouncementView(
        id,
        "TENANT",
        "tenant-gamma",
        "ANN-001",
        title,
        null,
        "请于本周五前完成终端安全基线升级",
        "# 正文",
        "IT",
        "HIGH",
        "PUBLISHED",
        "ALL",
        List.of(),
        true,
        false,
        true,
        "10/20",
        List.of(),
        null,
        null,
        "IT Security",
        now,
        null,
        10,
        10,
        10,
        20,
        false,
        false,
        null,
        "IT Security",
        now,
        now);
  }

  private static NewsView sampleNews(final String id, final String title, final Instant now) {
    return new NewsView(
        id,
        "TENANT",
        "tenant-gamma",
        title,
        null,
        "COMPANY",
        List.of("安全"),
        "全员信息安全意识月正式启动",
        "# 正文",
        null,
        List.of(),
        "PUBLISHED",
        true,
        false,
        0,
        true,
        "品牌部",
        "品牌公关部",
        100,
        12,
        2,
        false,
        now,
        "品牌部",
        now,
        now);
  }
}
