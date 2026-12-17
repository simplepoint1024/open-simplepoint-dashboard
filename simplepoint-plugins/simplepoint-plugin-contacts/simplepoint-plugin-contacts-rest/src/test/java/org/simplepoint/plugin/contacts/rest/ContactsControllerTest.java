package org.simplepoint.plugin.contacts.rest;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactFavoriteItemView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMyProfileView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsCapabilitiesView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.ContactsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ContactsControllerTest {

  private ContactsService service;
  private MockMvc mvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    service = mock(ContactsService.class);
    DetailsProviderService detailsProviderService = mock(DetailsProviderService.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    ObjectMapper mapper = new ObjectMapper();
    JsonSchemaGenerator schemaGenerator =
        modelClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          ObjectNode properties = root.putObject("properties");
          properties.putObject("name").put("type", "string").put("x-order", 1);
          return root;
        };
    when(detailsProviderService.getDialect(JsonSchemaGenerator.class)).thenReturn(schemaGenerator);
    ObjectProvider<DetailsProviderService> detailsProvider = mock(ObjectProvider.class);
    when(detailsProvider.getIfAvailable()).thenReturn(detailsProviderService);
    mvc =
        MockMvcBuilders.standaloneSetup(new ContactsController(service, detailsProvider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new ContactsExceptionHandler())
            .build();
  }

  @Test
  void capabilitiesReturnsStructuredEnvelope() throws Exception {
    when(service.capabilities())
        .thenReturn(
            new ContactsCapabilitiesView(
                "TENANT",
                "t-1",
                "Acme",
                "ORGANIZATION",
                true,
                true,
                true,
                true,
                true,
                "u-1",
                "org-1"));

    mvc.perform(get("/contacts/capabilities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.organizationDirectoryEnabled").value(true))
        .andExpect(jsonPath("$.allowExportToDeviceContacts").value(true));
  }

  @Test
  void updateMyProfileDelegatesPrivacyPreferences() throws Exception {
    when(service.updateMyProfile(any()))
        .thenReturn(
            new ContactMyProfileView(
                "u-1",
                "Alice",
                null,
                null,
                "org-1",
                "研发部",
                "13800001111",
                "alice@acme.com",
                "研发工程师",
                "E001",
                null,
                null,
                "上海",
                FieldVisibility.HIDDEN,
                FieldVisibility.MASKED));

    mvc.perform(
            put("/contacts/me/profile")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "jobTitle": "研发工程师",
                      "employeeNo": "E001",
                      "workLocation": "上海",
                      "phoneVisibility": "HIDDEN",
                      "emailVisibility": "MASKED"
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phoneVisibility").value("HIDDEN"))
        .andExpect(jsonPath("$.emailVisibility").value("MASKED"));
  }

  @Test
  void createExternalAndFavoriteEndpointsWorkAndMapDomainErrors() throws Exception {
    Instant now = Instant.parse("2026-12-14T08:00:00Z");
    when(service.createExternalContact(any()))
        .thenReturn(
            new ExternalContactView(
                "ext-1",
                ExternalContactScope.PERSONAL,
                "u-1",
                "张客户",
                "伙伴公司",
                null,
                "采购经理",
                "13900001111",
                "zhang@partner.com",
                "客户",
                null,
                null,
                false,
                true,
                now,
                now));
    when(service.externalContacts(any(), any(), any(), eq(false), eq(0), eq(50)))
        .thenReturn(new PagedResult<>(List.of(), 0, 50, 0, 0, false));

    mvc.perform(
            post("/contacts/external")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"张客户\",\"company\":\"伙伴公司\",\"phone\":\"13900001111\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("ext-1"));

    mvc.perform(put("/contacts/favorites/EXTERNAL/ext-1")).andExpect(status().isOk());
    verify(service).addFavorite(FavoriteTargetType.EXTERNAL, "ext-1");

    mvc.perform(delete("/contacts/favorites/EXTERNAL/ext-1")).andExpect(status().isOk());
    verify(service).removeFavorite(FavoriteTargetType.EXTERNAL, "ext-1");

    when(service.tree(any(), any(), eq(0), eq(50)))
        .thenThrow(
            new ContactsException(
                403,
                "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
                "contacts.error.orgDirectoryUnavailable",
                "当前个人空间不包含企业组织通讯录"));

    mvc.perform(get("/contacts/tree"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CONTACTS_ORG_DIRECTORY_UNAVAILABLE"))
        .andExpect(jsonPath("$.messageKey").value("contacts.error.orgDirectoryUnavailable"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void pageAndSchemaEndpointsExposeTableContractsFilterButtonsAndMapInvalidQuery() throws Exception {
    // 1-arg constructor remains backwards-compatible
    assertNotNull(new ContactsController(service));

    Instant now = Instant.parse("2026-12-16T08:00:00Z");
    ContactMemberView member =
        new ContactMemberView(
            "u-2",
            "Bob",
            null,
            null,
            "org-1",
            "研发部",
            true,
            "架构师",
            "E002",
            "上海",
            null,
            FieldVisibility.HIDDEN,
            false,
            "b***@acme.com",
            FieldVisibility.MASKED,
            false,
            false,
            true,
            "INTERNAL");
    ExternalContactView external =
        new ExternalContactView(
            "ext-1",
            ExternalContactScope.SHARED,
            "u-1",
            "张客户",
            "伙伴公司",
            "采购部",
            "经理",
            "13900001111",
            "zhang@partner.com",
            "客户",
            "北京",
            "VIP",
            true,
            true,
            now,
            now);
    ContactFavoriteItemView favorite =
        new ContactFavoriteItemView(
            FavoriteTargetType.MEMBER,
            "u-2",
            "Bob",
            "研发部 · 架构师",
            null,
            null,
            false,
            "b***@acme.com",
            false,
            now);

    when(service.queryMembersPage(eq("org-1"), eq(false), any(), any()))
        .thenReturn(new PageImpl<>(List.of(member), PageRequest.of(0, 50), 1));
    when(service.queryExternalPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(external), PageRequest.of(0, 50), 1));
    when(service.queryFavoritesPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(favorite), PageRequest.of(0, 50), 1));

    mvc.perform(
            get("/contacts/members/page")
                .param("orgId", "org-1")
                .param("includeSubOrgs", "false")
                .param("name", "like:Bob")
                .param("page", "0")
                .param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].userId").value("u-2"))
        .andExpect(jsonPath("$.totalElements").value(1));

    ArgumentCaptor<Map<String, String>> filterCaptor = ArgumentCaptor.forClass(Map.class);
    verify(service).queryMembersPage(eq("org-1"), eq(false), filterCaptor.capture(), any());
    assertFalse(filterCaptor.getValue().containsKey("orgId"));
    assertFalse(filterCaptor.getValue().containsKey("includeSubOrgs"));
    assertEquals("like:Bob", filterCaptor.getValue().get("name"));

    mvc.perform(get("/contacts/external/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("ext-1"))
        .andExpect(jsonPath("$.content[0].scopeType").value("SHARED"));

    mvc.perform(get("/contacts/favorites/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("MEMBER:u-2"))
        .andExpect(jsonPath("$.content[0].targetType").value("MEMBER"));

    // Members schema: admin vs ordinary user vs personal workspace
    when(service.capabilities())
        .thenReturn(
            new ContactsCapabilitiesView(
                "TENANT", "t-1", "Acme", "ORGANIZATION", true, true, true, true, true, "u-1", "org-1"));
    mvc.perform(get("/contacts/members/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.name.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.favorite.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(5)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder("myProfile", "export", "detail", "toggleFavorite", "editProfile")));

    when(service.capabilities())
        .thenReturn(
            new ContactsCapabilitiesView(
                "TENANT", "t-1", "Acme", "ORGANIZATION", true, true, true, false, false, "u-1", "org-1"));
    mvc.perform(get("/contacts/members/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(3)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key", containsInAnyOrder("myProfile", "detail", "toggleFavorite")));

    // External schema & favorites schema in organization workspace
    when(service.capabilities())
        .thenReturn(
            new ContactsCapabilitiesView(
                "TENANT", "t-1", "Acme", "ORGANIZATION", true, true, true, false, true, "u-1", "org-1"));
    mvc.perform(get("/contacts/external/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.scopeType.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(5)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder("add", "export", "toggleFavorite", "edit", "delete")));

    mvc.perform(get("/contacts/favorites/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.targetType.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(2)))
        .andExpect(jsonPath("$.buttons[*].key", containsInAnyOrder("detail", "removeFavorite")));

    // Personal workspace: org members schema rejected with 403; favorites omits member detail button
    when(service.capabilities())
        .thenReturn(
            new ContactsCapabilitiesView(
                "PERSONAL", "t-p", "Personal", "PERSONAL", false, true, false, false, true, "u-1", null));
    mvc.perform(get("/contacts/members/page/schema"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CONTACTS_ORG_DIRECTORY_UNAVAILABLE"));
    mvc.perform(get("/contacts/favorites/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("removeFavorite"));

    // InvalidQueryException maps cleanly to HTTP 400
    when(service.queryExternalPage(any(), any()))
        .thenThrow(new InvalidQueryException("不支持的查询字段"));
    mvc.perform(get("/contacts/external/page").param("badField", "equals:x"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CONTACTS_INVALID_QUERY"))
        .andExpect(jsonPath("$.messageKey").value("contacts.error.invalidRequest"));
  }
}
