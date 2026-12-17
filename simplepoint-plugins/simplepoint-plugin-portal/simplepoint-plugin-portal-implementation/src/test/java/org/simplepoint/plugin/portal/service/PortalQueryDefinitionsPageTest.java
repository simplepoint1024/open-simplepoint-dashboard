package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSummaryView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;

class PortalQueryDefinitionsPageTest {

  private PortalTestHarness harness;

  @BeforeEach
  void setUp() {
    harness = new PortalTestHarness();
  }

  @AfterEach
  void tearDown() {
    harness.close();
  }

  @Test
  void queryDefinitionsPageSupportsFilteringDynamicSortingPaginationAndStableTieBreaker() {
    harness.setOwnerActor();

    // Create three portals with distinct timestamps, statuses, priorities, and widget counts
    harness.setNow(Instant.parse("2026-12-15T10:00:00Z"));
    final PortalDefinitionView p1 =
        harness.createAndPublish(
            "portal_sales",
            "营销中心门户",
            80,
            PortalAudience.all(),
            PortalTestHarness.doc(
                PortalTestHarness.widget("w1", "platform.welcome", true),
                PortalTestHarness.widget("w2", "personal.overview", false)));

    harness.setNow(Instant.parse("2026-12-15T11:00:00Z"));
    final PortalDefinitionView p2 =
        harness
            .service()
            .createDefinition(
                new CreatePortalCommand(
                    "portal_exec",
                    "高管经营门户",
                    null,
                    "经营分析",
                    null,
                    "DashboardOutlined",
                    100,
                    PortalAudience.all(),
                    PortalTestHarness.doc(PortalTestHarness.widget("w1", "platform.welcome", true)),
                    false));

    harness.setNow(Instant.parse("2026-12-15T11:00:00Z"));
    PortalDefinitionView p3 =
        harness.createAndPublish(
            "portal_hr",
            "人事服务门户",
            60,
            PortalAudience.all(),
            PortalTestHarness.doc(
                PortalTestHarness.widget("w1", "platform.welcome", true),
                PortalTestHarness.widget("w2", "personal.overview", false),
                PortalTestHarness.widget("w3", "personal.notifications", false)));
    harness.service().archiveDefinition(p3.id());

    // Default unsorted query: createdAt DESC, tie-broken by priority DESC, code ASC
    Page<PortalSummaryView> defaultPage =
        harness.service().queryDefinitionsPage(Map.of(), PageRequest.of(0, 50));
    assertEquals(3, defaultPage.getTotalElements());
    assertEquals(
        List.of(p2.code(), p3.code(), p1.code()),
        defaultPage.getContent().stream().map(PortalSummaryView::code).toList());

    // Filter by status enum (equals and in)
    Page<PortalSummaryView> publishedOnly =
        harness
            .service()
            .queryDefinitionsPage(Map.of("status", "equals:PUBLISHED"), PageRequest.of(0, 50));
    assertEquals(1, publishedOnly.getTotalElements());
    assertEquals(PortalStatus.PUBLISHED, publishedOnly.getContent().get(0).status());
    assertEquals("portal_sales", publishedOnly.getContent().get(0).code());

    Page<PortalSummaryView> draftOrArchived =
        harness
            .service()
            .queryDefinitionsPage(
                Map.of("status", "in:DRAFT,ARCHIVED"),
                PageRequest.of(0, 50, Sort.by(Sort.Direction.ASC, "code")));
    assertEquals(2, draftOrArchived.getTotalElements());
    assertEquals(
        List.of("portal_exec", "portal_hr"),
        draftOrArchived.getContent().stream().map(PortalSummaryView::code).toList());

    // Filter by text (like), numeric comparison (than:equal:greater), and boolean
    Page<PortalSummaryView> highPriority =
        harness
            .service()
            .queryDefinitionsPage(
                Map.of("priority", "than:equal:greater:80"),
                PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "priority")));
    assertEquals(
        List.of("portal_exec", "portal_sales"),
        highPriority.getContent().stream().map(PortalSummaryView::code).toList());

    Page<PortalSummaryView> byNameAndCustom =
        harness
            .service()
            .queryDefinitionsPage(
                Map.of("name", "like:门户", "allowUserCustomization", "equals:false"),
                PageRequest.of(0, 50));
    assertEquals(1, byNameAndCustom.getTotalElements());
    assertEquals("portal_exec", byNameAndCustom.getContent().get(0).code());

    // Structured JSON query filter + explicit sort + pagination slicing
    Page<PortalSummaryView> page0 =
        harness
            .service()
            .queryDefinitionsPage(
                Map.of(
                    "code", "{\"version\":1,\"where\":{\"field\":\"code\",\"op\":\"like\",\"value\":\"portal_\"}}"),
                PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "widgetCount")));
    assertEquals(3, page0.getTotalElements());
    assertEquals(2, page0.getContent().size());
    assertEquals(
        List.of("portal_hr", "portal_sales"),
        page0.getContent().stream().map(PortalSummaryView::code).toList());

    Page<PortalSummaryView> page1 =
        harness
            .service()
            .queryDefinitionsPage(
                Map.of(), PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "widgetCount")));
    assertEquals(3, page1.getTotalElements());
    assertEquals(1, page1.getContent().size());
    assertEquals("portal_exec", page1.getContent().get(0).code());

    // Null pageable & null filters default to standard page size 50
    Page<PortalSummaryView> nullDefaults = harness.service().queryDefinitionsPage(null, null);
    assertEquals(3, nullDefaults.getTotalElements());
    assertEquals(50, nullDefaults.getSize());
  }

  @Test
  void queryDefinitionsPageEnforcesFailClosedPermissionsAndRejectsInvalidQueries() {
    // Unauthorized tenant member must be denied
    harness.setTenantActor(
        "emp-1", AuthorizationActorRole.TENANT_MEMBER, List.of("Employee"), Set.of(), "org-hq");
    assertThrows(
        AccessDeniedException.class,
        () -> harness.service().queryDefinitionsPage(Map.of(), PageRequest.of(0, 50)));

    // Personal workspace scope must be rejected with 403 scopeUnsupported
    harness.setScopedActor(
        "personal-1",
        AuthorizationScopeType.PERSONAL,
        AuthorizationActorRole.PERSONAL_OWNER,
        false,
        List.of(),
        Set.of("portal.manage.view"));
    PortalException scopeErr =
        assertThrows(
            PortalException.class,
            () -> harness.service().queryDefinitionsPage(Map.of(), PageRequest.of(0, 50)));
    assertEquals(403, scopeErr.httpStatus());
    assertEquals("portal.error.scopeUnsupported", scopeErr.messageKey());

    // Granular portal.manage.view holder can query, but non-declared fields or oversized pages fail
    harness.setTenantActor(
        "viewer-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Auditor"),
        Set.of("portal.manage.view"),
        "org-hq");
    assertEquals(
        0, harness.service().queryDefinitionsPage(Map.of(), PageRequest.of(0, 50)).getTotalElements());

    assertThrows(
        InvalidQueryException.class,
        () ->
            harness
                .service()
                .queryDefinitionsPage(Map.of("audience", "equals:ALL"), PageRequest.of(0, 50)));
    assertThrows(
        InvalidQueryException.class,
        () -> harness.service().queryDefinitionsPage(Map.of(), PageRequest.of(0, 501)));
  }
}
