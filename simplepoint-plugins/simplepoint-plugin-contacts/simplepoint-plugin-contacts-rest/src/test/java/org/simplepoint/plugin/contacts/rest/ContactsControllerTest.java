package org.simplepoint.plugin.contacts.rest;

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

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMyProfileView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsCapabilitiesView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.ContactsService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ContactsControllerTest {

  private ContactsService service;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    service = mock(ContactsService.class);
    mvc =
        MockMvcBuilders.standaloneSetup(new ContactsController(service))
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
}
