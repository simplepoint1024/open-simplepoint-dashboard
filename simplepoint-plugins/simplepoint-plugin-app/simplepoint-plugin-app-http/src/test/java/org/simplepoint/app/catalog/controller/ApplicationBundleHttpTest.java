package org.simplepoint.app.catalog.controller;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.app.catalog.service.ApplicationBundleService;
import org.simplepoint.app.form.controller.ApplicationFormExceptionHandler;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Application;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Bundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ExportSource;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Preview;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Verifies MVC binding, error envelopes, and method security on application bundle endpoints. */
class ApplicationBundleHttpTest {

  private ApplicationBundleService bundles;
  private MockMvc mvc;

  @BeforeEach
  void setup() {
    bundles = mock(ApplicationBundleService.class);
    var proxy = new ProxyFactory(new ApplicationBundleController(bundles));
    proxy.setProxyTargetClass(true);
    proxy.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
    mvc =
        MockMvcBuilders.standaloneSetup(proxy.getProxy())
            .setControllerAdvice(new ApplicationFormExceptionHandler())
            .build();
    authenticate(
        ApplicationWorkbenchResources.VIEW,
        ApplicationWorkbenchResources.CREATE_APPLICATION,
        ApplicationWorkbenchResources.CREATE_PAGE,
        ApplicationWorkbenchResources.CREATE_FORM,
        ApplicationWorkbenchResources.EDIT_FORM);
  }

  @AfterEach
  void cleanup() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void bindsExportPreviewAndImportEndpointsAndMapsBundleErrors() throws Exception {
    Bundle bundle =
        new Bundle(
            ApplicationBundle.FORMAT_VERSION,
            ExportSource.PUBLISHED,
            Instant.parse("2026-12-01T00:00:00Z"),
            "a".repeat(64),
            new Application("通用应用", null, null, null, false),
            List.of(),
            null,
            List.of(),
            List.of());
    when(bundles.exportBundle("app-1", ExportSource.PUBLISHED)).thenReturn(bundle);
    when(bundles.previewImport(any()))
        .thenReturn(
            new Preview(
                ApplicationBundle.FORMAT_VERSION,
                ExportSource.DRAFT,
                true,
                "导入应用",
                null,
                1,
                1,
                0,
                List.of("form_a"),
                List.of()));
    when(bundles.importBundle(any()))
        .thenReturn(new ImportResult("app-new", "导入应用", null, "DRAFT", 1, 1, List.of()));

    mvc.perform(get("/applications/app-1/bundle").param("source", "PUBLISHED"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.formatVersion").value(ApplicationBundle.FORMAT_VERSION))
        .andExpect(jsonPath("$.source").value("PUBLISHED"))
        .andExpect(jsonPath("$.rebindItems").isArray());
    verify(bundles).exportBundle("app-1", ExportSource.PUBLISHED);

    mvc.perform(
            post("/applications/bundles/preview")
                .contentType("application/json")
                .content("{\"bundle\":null,\"overrides\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.checksumValid").value(true))
        .andExpect(jsonPath("$.formCount").value(1));

    mvc.perform(
            post("/applications/bundles/import")
                .contentType("application/json")
                .content("{\"bundle\":null,\"overrides\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicationId").value("app-new"))
        .andExpect(jsonPath("$.status").value("DRAFT"));

    when(bundles.exportBundle("app-draft", ExportSource.PUBLISHED))
        .thenThrow(
            new ApplicationFormException(
                ApplicationFormErrorCode.BUNDLE_EXPORT_UNAVAILABLE, "No published forms"));
    mvc.perform(get("/applications/app-draft/bundle").param("source", "PUBLISHED"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BUNDLE_EXPORT_UNAVAILABLE"))
        .andExpect(jsonPath("$.messageKey").value("app.error.BUNDLE_EXPORT_UNAVAILABLE"));

    when(bundles.previewImport(any()))
        .thenThrow(
            new ApplicationFormException(
                ApplicationFormErrorCode.BUNDLE_INVALID, "Checksum mismatch"));
    mvc.perform(
            post("/applications/bundles/preview")
                .contentType("application/json")
                .content("{\"bundle\":null}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BUNDLE_INVALID"))
        .andExpect(jsonPath("$.messageKey").value("app.error.BUNDLE_INVALID"));
  }

  @Test
  void viewerCanExportButCannotPreviewOrImportBundles() throws Exception {
    authenticate(ApplicationWorkbenchResources.VIEW);
    Bundle bundle =
        new Bundle(
            ApplicationBundle.FORMAT_VERSION,
            ExportSource.DRAFT,
            Instant.parse("2026-12-01T00:00:00Z"),
            "b".repeat(64),
            new Application("只读导出", null, null, null, false),
            List.of(),
            null,
            List.of(),
            List.of());
    when(bundles.exportBundle("app-1", ExportSource.DRAFT)).thenReturn(bundle);
    mvc.perform(get("/applications/app-1/bundle")).andExpect(status().isOk());

    assertThatThrownBy(
            () ->
                mvc.perform(
                    post("/applications/bundles/preview")
                        .contentType("application/json")
                        .content("{\"bundle\":null}")))
        .hasRootCauseInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(
            () ->
                mvc.perform(
                    post("/applications/bundles/import")
                        .contentType("application/json")
                        .content("{\"bundle\":null}")))
        .hasRootCauseInstanceOf(AccessDeniedException.class);

    authenticate();
    assertThatThrownBy(() -> mvc.perform(get("/applications/app-1/bundle")))
        .hasRootCauseInstanceOf(AccessDeniedException.class);
  }

  @Test
  void unauthenticatedCallerCannotReachBundleService() {
    authenticate();
    assertThatThrownBy(() -> mvc.perform(get("/applications/app-1/bundle")))
        .hasRootCauseInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(bundles);
  }

  private static void authenticate(final String... authorities) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                "user",
                "unused",
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList()));
  }
}
