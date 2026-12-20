package org.simplepoint.app.form.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.simplepoint.plugin.app.form.api.service.FormRecordImportService;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class FormRecordImportControllerTest {
  private static final String BASE = "/runtime/applications/app-1/pages/page-1/records/import";
  private final FormRecordImportService imports = mock(FormRecordImportService.class);
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    var proxy = new ProxyFactory(new FormRecordImportController(imports));
    proxy.setProxyTargetClass(true);
    proxy.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
    mvc =
        MockMvcBuilders.standaloneSetup(proxy.getProxy())
            .setControllerAdvice(new ApplicationFormExceptionHandler())
            .build();
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken("user", "unused", List.of()));
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void downloadsTemplateWorkbookWithAttachmentHeaders() throws Exception {
    byte[] bytes = new byte[] {'P', 'K', 3, 4, 1, 2};
    when(imports.exportTemplateWorkbook("app-1", "page-1"))
        .thenReturn(
            new FormRecordImport.WorkbookTemplate(
                "orders-import-template.xlsx", FormRecordImport.XLSX_CONTENT_TYPE, bytes));

    mvc.perform(get(BASE + "/template.xlsx"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Type", FormRecordImport.XLSX_CONTENT_TYPE))
        .andExpect(
            header()
                .string(
                    "Content-Disposition",
                    Matchers.containsString("orders-import-template.xlsx")))
        .andExpect(content().bytes(bytes));
  }

  @Test
  void previewsAndImportsUploadedMultipartFilesAndRejectsEmptyFiles() throws Exception {
    MockMultipartFile csv =
        new MockMultipartFile(
            "file",
            "orders.csv",
            "text/csv",
            "name,amount\nAcme,10.00\n".getBytes(StandardCharsets.UTF_8));
    when(imports.previewUpload(eq("app-1"), eq("page-1"), eq("orders.csv"), any()))
        .thenReturn(List.of(new FormRecordImport.Result(1, "READY", List.of())));
    when(imports.importUpload(eq("app-1"), eq("page-1"), eq("orders.csv"), any()))
        .thenReturn(List.of(new FormRecordImport.Result(1, "SAVED", List.of())));

    mvc.perform(multipart(BASE + "/upload/preview").file(csv))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].status").value("READY"));
    verify(imports).previewUpload(eq("app-1"), eq("page-1"), eq("orders.csv"), any());

    mvc.perform(multipart(BASE + "/upload").file(csv))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].status").value("SAVED"));
    verify(imports).importUpload(eq("app-1"), eq("page-1"), eq("orders.csv"), any());

    MockMultipartFile empty = new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]);
    mvc.perform(multipart(BASE + "/upload/preview").file(empty))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("RECORD_INVALID"))
        .andExpect(jsonPath("$.messageKey").value("app.error.RECORD_INVALID"));
    verifyNoMoreInteractions(imports);
  }
}
