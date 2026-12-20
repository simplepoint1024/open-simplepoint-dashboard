package org.simplepoint.plugin.contacts.rest;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.plugin.contacts.api.ContactsDirectorySyncService;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorCapabilitiesView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorType;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncExecutionView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncLogView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncMode;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** MockMvc tests for {@link ContactsDirectoryConnectorController}. */
class ContactsDirectoryConnectorControllerTest {

  private ContactsDirectorySyncService service;
  private MockMvc mvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    service = mock(ContactsDirectorySyncService.class);
    DetailsProviderService detailsProviderService = mock(DetailsProviderService.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    ObjectMapper mapper = new ObjectMapper();
    JsonSchemaGenerator schemaGenerator =
        modelClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          root.putObject("properties");
          return root;
        };
    when(detailsProviderService.getDialect(JsonSchemaGenerator.class)).thenReturn(schemaGenerator);
    ObjectProvider<DetailsProviderService> detailsProvider = mock(ObjectProvider.class);
    when(detailsProvider.getIfAvailable()).thenReturn(detailsProviderService);

    mvc =
        MockMvcBuilders.standaloneSetup(
                new ContactsDirectoryConnectorController(service, detailsProvider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new ContactsExceptionHandler())
            .build();
  }

  @Test
  void exposesSchemaCrudTestPreviewSyncLogsAndErrorMapping() throws Exception {
    Instant now = Instant.parse("2026-12-20T06:00:00Z");
    when(service.capabilities())
        .thenReturn(
            new DirectoryConnectorCapabilitiesView(
                "TENANT", "t-1", true, true, List.of(DirectoryConnectorType.values())));

    mvc.perform(get("/contacts/connectors/capabilities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canManage").value(true))
        .andExpect(jsonPath("$.supportedTypes", hasSize(4)));

    mvc.perform(get("/contacts/connectors/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.connectorType.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.encryptedSecret").doesNotExist())
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder(
                    "add", "edit", "testConnection", "previewSync", "executeSync", "viewLogs", "delete")));

    DirectoryConnectorView view =
        new DirectoryConnectorView(
            "conn-1",
            "wecom-hq",
            "企业微信",
            DirectoryConnectorType.WECOM,
            "https://qyapi.weixin.qq.com",
            "ww-corp",
            null,
            true,
            "sec****9999",
            null,
            null,
            null,
            null,
            DirectorySyncMode.MERGE_EXTERNAL_CONTACTS,
            true,
            DirectorySyncStatus.SUCCEEDED,
            now,
            "ok",
            now,
            now);
    when(service.createConnector(any())).thenReturn(view);
    when(service.queryConnectorsPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(view), PageRequest.of(0, 50), 1));
    when(service.testConnection("conn-1"))
        .thenReturn(
            new DirectoryConnectionTestResult(
                "conn-1", DirectoryConnectorType.WECOM, true, 15L, 2, 5, "ok", now));
    when(service.previewSync("conn-1"))
        .thenReturn(
            new DirectorySyncExecutionView(
                "log-1",
                "conn-1",
                DirectoryConnectorType.WECOM,
                DirectorySyncMode.DRY_RUN,
                DirectorySyncStatus.SUCCEEDED,
                2,
                5,
                5,
                0,
                0,
                List.of(),
                null,
                now,
                now));
    when(service.executeSync("conn-1"))
        .thenReturn(
            new DirectorySyncExecutionView(
                "log-2",
                "conn-1",
                DirectoryConnectorType.WECOM,
                DirectorySyncMode.MERGE_EXTERNAL_CONTACTS,
                DirectorySyncStatus.SUCCEEDED,
                2,
                5,
                5,
                0,
                0,
                List.of(),
                null,
                now,
                now));
    DirectorySyncLogView logView =
        new DirectorySyncLogView(
            "log-2",
            "conn-1",
            DirectoryConnectorType.WECOM,
            DirectorySyncMode.MERGE_EXTERNAL_CONTACTS,
            DirectorySyncStatus.SUCCEEDED,
            2,
            5,
            5,
            0,
            0,
            "[]",
            null,
            now,
            now,
            "u-admin");
    when(service.querySyncLogsPage(eq("conn-1"), any(), any()))
        .thenReturn(new PageImpl<>(List.of(logView), PageRequest.of(0, 50), 1));

    mvc.perform(
            post("/contacts/connectors")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"wecom-hq\",\"name\":\"企业微信\","
                        + "\"connectorType\":\"WECOM\",\"corpOrTenantId\":\"ww-corp\","
                        + "\"secret\":\"secret-9999\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("conn-1"))
        .andExpect(jsonPath("$.secretPreview").value("sec****9999"));

    mvc.perform(get("/contacts/connectors/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("wecom-hq"));

    mvc.perform(post("/contacts/connectors/conn-1/test"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.reachable").value(true));

    mvc.perform(post("/contacts/connectors/conn-1/preview"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mode").value("DRY_RUN"));

    mvc.perform(post("/contacts/connectors/conn-1/sync"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mode").value("MERGE_EXTERNAL_CONTACTS"));

    mvc.perform(get("/contacts/connectors/conn-1/logs/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("log-2"));

    mvc.perform(delete("/contacts/connectors/conn-1")).andExpect(status().isOk());
    verify(service).deleteConnector("conn-1");

    when(service.getConnector("missing"))
        .thenThrow(
            new ContactsException(
                404, "CONTACTS_CONNECTOR_NOT_FOUND", "contacts.error.connectorNotFound", "不存在"));
    mvc.perform(get("/contacts/connectors/missing"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CONTACTS_CONNECTOR_NOT_FOUND"))
        .andExpect(jsonPath("$.messageKey").value("contacts.error.connectorNotFound"));
  }
}
