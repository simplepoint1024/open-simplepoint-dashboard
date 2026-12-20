package org.simplepoint.plugin.content.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptSummaryView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsCommentView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsSaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRepealCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyReviseCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicySaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.model.ContentModels.PortalBannerFeedItem;
import org.simplepoint.plugin.content.api.service.ContentAnnouncementService;
import org.simplepoint.plugin.content.api.service.ContentNewsService;
import org.simplepoint.plugin.content.api.service.ContentPolicyService;
import org.simplepoint.plugin.content.api.service.ContentPortalFeedService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

/** Verifies all Enterprise Content REST controllers, schema filtering, and exception envelopes. */
class ContentRestControllersTest {

  private ContentAnnouncementService announcementService;
  private ContentPolicyService policyService;
  private ContentNewsService newsService;
  private ContentPortalFeedService portalFeedService;
  private DetailsProviderService detailsProvider;

  private ContentAnnouncementController announcementController;
  private ContentPolicyController policyController;
  private ContentNewsController newsController;
  private ContentPortalFeedController portalFeedController;
  private ContentExceptionHandler exceptionHandler;

  @BeforeEach
  void setUp() {
    announcementService = mock(ContentAnnouncementService.class);
    policyService = mock(ContentPolicyService.class);
    newsService = mock(ContentNewsService.class);
    portalFeedService = mock(ContentPortalFeedService.class);
    detailsProvider = mock(DetailsProviderService.class);
    JsonSchemaGenerator schemaGenerator = mock(JsonSchemaGenerator.class);
    when(schemaGenerator.generateSchema(any())).thenReturn(new ObjectMapper().createObjectNode());
    when(detailsProvider.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    when(detailsProvider.getDialect(JsonSchemaGenerator.class)).thenReturn(schemaGenerator);

    announcementController = new ContentAnnouncementController(announcementService, detailsProvider);
    policyController = new ContentPolicyController(policyService, detailsProvider);
    newsController = new ContentNewsController(newsService, detailsProvider);
    portalFeedController = new ContentPortalFeedController(portalFeedService);
    exceptionHandler = new ContentExceptionHandler();
  }

  @Test
  void announcementControllerDelegatesAllEndpointsIncludingApprovalAndRemindUnread() {
    ContentCapabilitiesView caps =
        new ContentCapabilitiesView("TENANT", "t1", true, true, true, true, true, true, false);
    when(announcementService.capabilities()).thenReturn(caps);
    AnnouncementView view = sampleAnnouncement("a1");
    when(announcementService.page(any(), any()))
        .thenReturn(new ContentPageView<>(List.of(view), 0, 50, 1, 1));
    when(announcementService.detail("a1")).thenReturn(view);
    when(announcementService.create(any())).thenReturn(view);
    when(announcementService.update(eq("a1"), any())).thenReturn(view);
    when(announcementService.submitForApproval("a1")).thenReturn(view);
    when(announcementService.publish("a1")).thenReturn(view);
    when(announcementService.archive("a1")).thenReturn(view);
    when(announcementService.acknowledge(eq("a1"), any())).thenReturn(view);
    when(announcementService.receipts("a1"))
        .thenReturn(new ContentReceiptSummaryView(5, 3, 2, 3, List.of()));
    when(announcementService.remindUnread("a1"))
        .thenReturn(Map.of("remindedCount", 3, "totalAudience", 5, "alreadyAcknowledgedCount", 2));

    assertThat(announcementController.capabilities()).isEqualTo(caps);
    Map<String, Object> schema = announcementController.schema();
    assertThat(schema).containsKeys("schema", "buttons");
    assertThat(announcementController.page(Map.of(), PageRequest.of(0, 50)).content()).hasSize(1);
    assertThat(announcementController.detail("a1").id()).isEqualTo("a1");
    assertThat(announcementController.create(mock(AnnouncementSaveCommand.class)).id())
        .isEqualTo("a1");
    assertThat(announcementController.update("a1", mock(AnnouncementSaveCommand.class)).id())
        .isEqualTo("a1");
    assertThat(announcementController.submitForApproval("a1").id()).isEqualTo("a1");
    assertThat(announcementController.publish("a1").id()).isEqualTo("a1");
    assertThat(announcementController.archive("a1").id()).isEqualTo("a1");
    assertThat(announcementController.acknowledge("a1", new AcknowledgeCommand("ok")).id())
        .isEqualTo("a1");
    assertThat(announcementController.receipts("a1").unackedCount()).isEqualTo(3L);
    assertThat(announcementController.remind("a1")).containsEntry("remindedCount", 3);
    assertThat(announcementController.remindUnread("a1"))
        .containsEntry("remindedCount", 3)
        .containsEntry("totalAudience", 5)
        .containsEntry("alreadyAcknowledgedCount", 2);
    announcementController.delete("a1");
    verify(announcementService).delete("a1");
  }

  @Test
  void policyControllerDelegatesAllEndpointsIncludingApprovalAndRemindUnread() {
    ContentCapabilitiesView caps =
        new ContentCapabilitiesView("TENANT", "t1", true, true, true, true, true, true, false);
    when(policyService.capabilities()).thenReturn(caps);
    PolicyView view = samplePolicy("p1");
    when(policyService.page(any(), any()))
        .thenReturn(new ContentPageView<>(List.of(view), 0, 50, 1, 1));
    when(policyService.detail("p1")).thenReturn(view);
    when(policyService.create(any())).thenReturn(view);
    when(policyService.update(eq("p1"), any())).thenReturn(view);
    when(policyService.submitForApproval("p1")).thenReturn(view);
    when(policyService.publish("p1")).thenReturn(view);
    when(policyService.revise(eq("p1"), any())).thenReturn(view);
    when(policyService.repeal(eq("p1"), any())).thenReturn(view);
    when(policyService.acknowledge(eq("p1"), any())).thenReturn(view);
    when(policyService.revisions("p1")).thenReturn(List.of());
    when(policyService.receipts("p1"))
        .thenReturn(new ContentReceiptSummaryView(4, 2, 1, 3, List.of()));
    when(policyService.remindUnread("p1"))
        .thenReturn(Map.of("remindedCount", 3, "totalAudience", 4, "alreadyAcknowledgedCount", 1));
    when(policyService.syncToKnowledgeBase("p1")).thenReturn(view);

    assertThat(policyController.capabilities()).isEqualTo(caps);
    assertThat(policyController.schema()).containsKeys("schema", "buttons");
    assertThat(policyController.page(Map.of(), PageRequest.of(0, 50)).content()).hasSize(1);
    assertThat(policyController.detail("p1").id()).isEqualTo("p1");
    assertThat(policyController.create(mock(PolicySaveCommand.class)).id()).isEqualTo("p1");
    assertThat(policyController.update("p1", mock(PolicySaveCommand.class)).id()).isEqualTo("p1");
    assertThat(policyController.submitForApproval("p1").id()).isEqualTo("p1");
    assertThat(policyController.publish("p1").id()).isEqualTo("p1");
    assertThat(policyController.revise("p1", mock(PolicyReviseCommand.class)).id()).isEqualTo("p1");
    assertThat(policyController.repeal("p1", new PolicyRepealCommand("old")).id()).isEqualTo("p1");
    assertThat(policyController.acknowledge("p1", new AcknowledgeCommand("ok")).id())
        .isEqualTo("p1");
    assertThat(policyController.revisions("p1")).isEmpty();
    assertThat(policyController.receipts("p1").unackedCount()).isEqualTo(3L);
    assertThat(policyController.remindUnread("p1"))
        .containsEntry("remindedCount", 3)
        .containsEntry("alreadyAcknowledgedCount", 1);
    assertThat(policyController.syncToKnowledgeBase("p1").id()).isEqualTo("p1");
    policyController.delete("p1");
    verify(policyService).delete("p1");
  }

  @Test
  void newsAndPortalFeedControllersAndExceptionHandlerWork() {
    ContentCapabilitiesView caps =
        new ContentCapabilitiesView("TENANT", "t1", true, true, true, true, true, false, true);
    when(newsService.capabilities()).thenReturn(caps);
    NewsView view = sampleNews("n1");
    when(newsService.page(any(), any()))
        .thenReturn(new ContentPageView<>(List.of(view), 0, 50, 1, 1));
    when(newsService.detail("n1")).thenReturn(view);
    when(newsService.create(any())).thenReturn(view);
    when(newsService.update(eq("n1"), any())).thenReturn(view);
    when(newsService.publish("n1")).thenReturn(view);
    when(newsService.archive("n1")).thenReturn(view);
    when(newsService.toggleLike("n1")).thenReturn(view);
    NewsCommentView comment =
        new NewsCommentView("c1", "n1", "张三", "好评", "APPROVED", true, Instant.now());
    when(newsService.comments("n1")).thenReturn(List.of(comment));
    when(newsService.addComment(eq("n1"), any())).thenReturn(comment);

    assertThat(newsController.capabilities()).isEqualTo(caps);
    assertThat(newsController.schema()).containsKeys("schema", "buttons");
    assertThat(newsController.page(Map.of(), PageRequest.of(0, 50)).content()).hasSize(1);
    assertThat(newsController.detail("n1").id()).isEqualTo("n1");
    assertThat(newsController.create(mock(NewsSaveCommand.class)).id()).isEqualTo("n1");
    assertThat(newsController.update("n1", mock(NewsSaveCommand.class)).id()).isEqualTo("n1");
    assertThat(newsController.publish("n1").id()).isEqualTo("n1");
    assertThat(newsController.archive("n1").id()).isEqualTo("n1");
    assertThat(newsController.toggleLike("n1").id()).isEqualTo("n1");
    assertThat(newsController.comments("n1")).hasSize(1);
    assertThat(newsController.addComment("n1", new NewsCommentCommand("好评")).id()).isEqualTo("c1");
    newsController.deleteComment("n1", "c1");
    newsController.delete("n1");
    verify(newsService).deleteComment("n1", "c1");
    verify(newsService).delete("n1");

    when(portalFeedService.latestAnnouncements("IT", 6, false)).thenReturn(List.of());
    when(portalFeedService.latestPolicies("HR", 6, false)).thenReturn(List.of());
    when(portalFeedService.latestNews("COMPANY", 5, false)).thenReturn(List.of());
    when(portalFeedService.bannerSlides("CONTENT_NEWS", 5))
        .thenReturn(
            List.of(
                new PortalBannerFeedItem(
                    "b1", "NEWS", "标题", "副标题", "/cover.png", "/content/news?id=n1", "PRIMARY", Instant.now())));
    assertThat(portalFeedController.announcements("IT", 6, false)).isEmpty();
    assertThat(portalFeedController.policies("HR", 6, false)).isEmpty();
    assertThat(portalFeedController.news("COMPANY", 5, false)).isEmpty();
    assertThat(portalFeedController.banners("CONTENT_NEWS", 5)).hasSize(1);

    // Exception envelopes preserve namespaced messageKeys and never leak internal prose.
    var domainResp =
        exceptionHandler.domainError(
            new ContentException(ContentErrorCode.CONTENT_INVALID_STATE, "状态不对"));
    assertThat(domainResp.getStatusCode().value()).isEqualTo(400);
    assertThat(domainResp.getBody()).containsEntry("messageKey", "content.error.invalidState");

    assertThat(exceptionHandler.invalidRequest(new IllegalArgumentException("bad")).getStatusCode().value())
        .isEqualTo(400);
    assertThat(exceptionHandler.accessDenied(new AccessDeniedException("denied")).getStatusCode().value())
        .isEqualTo(403);
    assertThat(exceptionHandler.conflict(new DataIntegrityViolationException("dup")).getStatusCode().value())
        .isEqualTo(409);
    assertThat(exceptionHandler.unexpected(new RuntimeException("boom")).getStatusCode().value())
        .isEqualTo(500);
  }

  private static AnnouncementView sampleAnnouncement(final String id) {
    Instant now = Instant.now();
    return new AnnouncementView(
        id, "TENANT", "t1", "ANN-1", "标题", null, "摘要", "正文", "GENERAL", "NORMAL", "DRAFT", "ALL",
        List.of(), false, false, true, "0 / 5", List.of(), "wf-1", null, null, null, null, 0, 0, 0,
        5, false, false, null, "管理员", now, now);
  }

  private static PolicyView samplePolicy(final String id) {
    Instant now = Instant.now();
    return new PolicyView(
        id, "TENANT", "t1", id, "POL-1", "制度", null, "HR", "v1.0", 1, null, "DRAFT", "人事部", null,
        "摘要", "正文", null, null, null, null, null, true, "NOT_SYNCED", true, null, null, null, "ALL",
        List.of(), List.of(), "wf-pol", null, null, null, 0, 0, 4, false, null, "管理员", now, now);
  }

  private static NewsView sampleNews(final String id) {
    Instant now = Instant.now();
    return new NewsView(
        id, "TENANT", "t1", "新闻", null, "COMPANY", List.of(), "摘要", "正文", null, List.of(), "DRAFT",
        false, false, 100, true, "编辑", "市场部", 0, 0, 0, false, null, null, now, now);
  }
}
