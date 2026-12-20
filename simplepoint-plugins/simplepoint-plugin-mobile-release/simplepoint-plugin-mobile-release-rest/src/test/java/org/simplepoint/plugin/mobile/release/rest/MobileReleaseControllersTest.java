package org.simplepoint.plugin.mobile.release.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.mobile.release.api.MobileReleaseException;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobilePackageDownloadPayload;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleasePageView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUploadResult;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpsertRequest;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseService;
import org.simplepoint.plugin.mobile.release.rest.configuration.MobileReleaseHttpModule;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

class MobileReleaseControllersTest {

  private static final Instant NOW = Instant.parse("2026-12-16T09:30:00Z");

  private MobileReleaseService service;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    service = mock(MobileReleaseService.class);
    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new MobileReleaseAdminController(service),
                new MobileReleaseClientController(service))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new MobileReleaseExceptionHandler())
            .build();
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void adminEndpointsSupportFullLifecycleCrudAndPackageUpload() throws Exception {
    MobileReleaseView view = sampleView("rel-1", "ANDROID", "1.0.0", 612160935L, "PUBLISHED", true);
    when(service.list("ANDROID", "PUBLISHED", "1.0", 0, 50))
        .thenReturn(new MobileReleasePageView(List.of(view), 0, 50, 1L, 1));
    when(service.getLatestPublishedReleases()).thenReturn(new MobileLatestReleasesView(view, null));
    when(service.getById("rel-1")).thenReturn(view);
    when(service.create(any(MobileReleaseUpsertRequest.class))).thenReturn(view);
    when(service.update(eq("rel-1"), any(MobileReleaseUpsertRequest.class))).thenReturn(view);
    when(service.publish("rel-1")).thenReturn(view);
    when(service.deprecate("rel-1"))
        .thenReturn(sampleView("rel-1", "ANDROID", "1.0.0", 612160935L, "DEPRECATED", false));
    doNothing().when(service).delete("rel-1");

    mockMvc
        .perform(
            get("/system/mobile-releases")
                .param("platform", "ANDROID")
                .param("status", "PUBLISHED")
                .param("keyword", "1.0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("rel-1"))
        .andExpect(jsonPath("$.content[0].latest").value(true))
        .andExpect(jsonPath("$.totalElements").value(1));

    mockMvc
        .perform(get("/system/mobile-releases/latest"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.android.buildNumber").value(612160935))
        .andExpect(jsonPath("$.ios").doesNotExist());

    mockMvc
        .perform(get("/system/mobile-releases/rel-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.versionName").value("1.0.0"));

    String upsertJson =
        """
        {
          "platform": "ANDROID",
          "versionName": "1.0.0",
          "buildNumber": 612160935,
          "forceUpdate": false,
          "releaseNotes": "Initial",
          "downloadUrl": "https://cdn.example.com/app.apk",
          "publishNow": true
        }
        """;
    mockMvc
        .perform(
            post("/system/mobile-releases")
                .contentType(MediaType.APPLICATION_JSON)
                .content(upsertJson))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("rel-1"));

    mockMvc
        .perform(
            put("/system/mobile-releases/rel-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(upsertJson))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("rel-1"));

    mockMvc
        .perform(post("/system/mobile-releases/rel-1/publish"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PUBLISHED"));

    mockMvc
        .perform(post("/system/mobile-releases/rel-1/deprecate"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DEPRECATED"));

    mockMvc.perform(delete("/system/mobile-releases/rel-1")).andExpect(status().isOk());
    verify(service).delete("rel-1");

    byte[] apkBytes = "apk-binary".getBytes(StandardCharsets.UTF_8);
    when(service.uploadPackage(eq("app-1.0.0.apk"), eq("application/octet-stream"), eq(apkBytes)))
        .thenReturn(
            new MobileReleaseUploadResult(
                "obj-1",
                "app-1.0.0.apk",
                apkBytes.length,
                "a".repeat(64),
                "application/vnd.android.package-archive"));

    mockMvc
        .perform(
            multipart("/system/mobile-releases/upload-package")
                .file(
                    new MockMultipartFile(
                        "file", "app-1.0.0.apk", "application/octet-stream", apkBytes)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.storageObjectId").value("obj-1"))
        .andExpect(jsonPath("$.sha256").value("a".repeat(64)));

    // Empty upload -> 400
    mockMvc
        .perform(
            multipart("/system/mobile-releases/upload-package")
                .file(new MockMultipartFile("file", "empty.apk", "application/octet-stream", new byte[0])))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MOBILE_RELEASE_EMPTY_FILE"))
        .andExpect(jsonPath("$.messageKey").value("mobileRelease.error.invalidFile"));
  }

  @Test
  void uploadGuardHandlesOversizedAndIoErrorsDirectly() throws Exception {
    MobileReleaseAdminController controller = new MobileReleaseAdminController(service);

    MultipartFile oversized = mock(MultipartFile.class);
    when(oversized.isEmpty()).thenReturn(false);
    when(oversized.getSize()).thenReturn(MobileReleaseModels.MAX_PACKAGE_BYTES + 1L);
    MobileReleaseException sizeEx =
        org.junit.jupiter.api.Assertions.assertThrows(
            MobileReleaseException.class, () -> controller.uploadPackage(oversized));
    assertEquals(413, sizeEx.httpStatus());

    MultipartFile broken = mock(MultipartFile.class);
    when(broken.isEmpty()).thenReturn(false);
    when(broken.getSize()).thenReturn(10L);
    when(broken.getBytes()).thenThrow(new IOException("disk error"));
    MobileReleaseException ioEx =
        org.junit.jupiter.api.Assertions.assertThrows(
            MobileReleaseException.class, () -> controller.uploadPackage(broken));
    assertEquals(400, ioEx.httpStatus());
    assertEquals("MOBILE_RELEASE_FILE_READ_FAILED", ioEx.code());
  }

  @Test
  void clientEndpointsCheckUpdatesAndStreamPackagesWithExpectedHeaders() throws Exception {
    when(service.checkUpdate("ANDROID", 100L, "1.0.0"))
        .thenReturn(
            new MobileReleaseUpdateCheckView(
                true,
                true,
                "ANDROID",
                "1.0.0",
                100L,
                "rel-2",
                "1.1.0",
                200L,
                150L,
                "Security fix",
                "/common/mobile-releases/rel-2/download",
                "app-1.1.0.apk",
                1024L,
                "b".repeat(64),
                NOW));

    mockMvc
        .perform(
            get("/mobile-releases/check")
                .param("platform", "ANDROID")
                .param("buildNumber", "100")
                .param("versionName", "1.0.0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasUpdate").value(true))
        .andExpect(jsonPath("$.forceUpdate").value(true))
        .andExpect(jsonPath("$.latestBuildNumber").value(200))
        .andExpect(jsonPath("$.downloadUrl").value("/common/mobile-releases/rel-2/download"));

    byte[] apkBytes = "apk-stream".getBytes(StandardCharsets.UTF_8);
    when(service.downloadPublishedPackage("rel-2"))
        .thenReturn(
            new MobilePackageDownloadPayload(
                "app-1.1.0.apk",
                "application/vnd.android.package-archive",
                apkBytes.length,
                "b".repeat(64),
                apkBytes));

    mockMvc
        .perform(get("/mobile-releases/rel-2/download"))
        .andExpect(status().isOk())
        .andExpect(
            header()
                .string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    containsString("attachment; filename=\"app-1.1.0.apk\"")))
        .andExpect(
            header()
                .string(HttpHeaders.CONTENT_TYPE, "application/vnd.android.package-archive"))
        .andExpect(header().string("X-Content-SHA256", "b".repeat(64)))
        .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, apkBytes.length))
        .andExpect(content().bytes(apkBytes));

    byte[] ipaBytes = "ipa-stream".getBytes(StandardCharsets.UTF_8);
    when(service.downloadPublishedPackage("rel-3"))
        .thenReturn(
            new MobilePackageDownloadPayload(
                " ", "application/octet-stream", ipaBytes.length, null, ipaBytes));

    mockMvc
        .perform(get("/mobile-releases/rel-3/download"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE))
        .andExpect(
            header()
                .string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    containsString("attachment; filename=\"app-release.bin\"")))
        .andExpect(header().doesNotExist("X-Content-SHA256"))
        .andExpect(content().bytes(ipaBytes));

    when(service.downloadPublishedPackage("rel-4"))
        .thenReturn(
            new MobilePackageDownloadPayload(
                "客户端-1.2.apk",
                "application/vnd.android.package-archive",
                apkBytes.length,
                "c".repeat(64),
                apkBytes));
    mockMvc
        .perform(get("/mobile-releases/rel-4/download"))
        .andExpect(status().isOk())
        .andExpect(
            header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("filename*=UTF-8''")))
        .andExpect(header().string("X-Content-SHA256", "c".repeat(64)));
  }

  @Test
  void exceptionHandlerMapsAllFailureCategoriesToNamespacedEnvelope() throws Exception {
    when(service.getById("missing"))
        .thenThrow(
            new MobileReleaseException(
                404, "MOBILE_RELEASE_NOT_FOUND", "mobileRelease.error.notFound", "not found"));
    mockMvc
        .perform(get("/system/mobile-releases/missing"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("MOBILE_RELEASE_NOT_FOUND"))
        .andExpect(jsonPath("$.messageKey").value("mobileRelease.error.notFound"))
        .andExpect(jsonPath("$.message").value("not found"));

    when(service.getById("bad-arg")).thenThrow(new IllegalArgumentException("bad arg"));
    mockMvc
        .perform(get("/system/mobile-releases/bad-arg"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MOBILE_RELEASE_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("mobileRelease.error.invalidRequest"));

    when(service.getById("optimistic")).thenThrow(new OptimisticLockingFailureException("stale"));
    mockMvc
        .perform(get("/system/mobile-releases/optimistic"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("MOBILE_RELEASE_CONFLICT"))
        .andExpect(jsonPath("$.messageKey").value("mobileRelease.error.conflict"));

    when(service.getById("integrity")).thenThrow(new DataIntegrityViolationException("dup"));
    mockMvc
        .perform(get("/system/mobile-releases/integrity"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("MOBILE_RELEASE_CONFLICT"));

    when(service.getById("too-big")).thenThrow(new MaxUploadSizeExceededException(1024L));
    mockMvc
        .perform(get("/system/mobile-releases/too-big"))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("MOBILE_RELEASE_FILE_TOO_LARGE"))
        .andExpect(jsonPath("$.messageKey").value("mobileRelease.error.fileTooLarge"));
  }

  @Test
  void httpModuleDeclarationAndModulesImportsAreProperlyConfigured() throws Exception {
    PlatformModule pm = MobileReleaseHttpModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(pm);
    assertEquals("mobile-release-http", pm.id());
    assertEquals(1, pm.requires().length);
    assertEquals("mobile-release", pm.requires()[0].id());

    ModuleHttp http = MobileReleaseHttpModule.class.getAnnotation(ModuleHttp.class);
    assertNotNull(http);
    assertEquals("/common", http.namespace());

    ModuleMigrations migrations =
        MobileReleaseHttpModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertFalse(migrations.ownsSchema());

    try (InputStream in =
        getClass().getClassLoader().getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(in);
      String content = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
      assertEquals(MobileReleaseHttpModule.class.getName(), content);
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void pageAndSchemaEndpointsEnforcePermissionsAndExposePlatformTableContract() throws Exception {
    MobileReleaseView view = sampleView("rel-1", "ANDROID", "2.1.0", 612161000L, "PUBLISHED", true);
    when(service.queryPage(anyMap(), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(view), PageRequest.of(0, 50), 1L));

    DetailsProviderService detailsProviderService = mock(DetailsProviderService.class);
    JsonSchemaDetailsService detailsDialect = mock(JsonSchemaDetailsService.class);
    JsonSchemaGenerator generator = mock(JsonSchemaGenerator.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(detailsDialect);
    when(detailsProviderService.getDialect(JsonSchemaGenerator.class)).thenReturn(generator);
    when(generator.generateSchema(MobileReleaseView.class))
        .thenAnswer(
            inv -> {
              ObjectMapper mapper = new ObjectMapper();
              ObjectNode root = mapper.createObjectNode();
              root.put("type", "object");
              root.put("title", "i18n:mobileReleases.title");
              ObjectNode props = root.putObject("properties");
              props.putObject("platform").put("type", "string").put("x-order", 1);
              props.putObject("versionName").put("type", "string").put("x-order", 2);
              return root;
            });
    ObjectProvider<DetailsProviderService> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(detailsProviderService);

    MobileReleaseAdminController controller = new MobileReleaseAdminController(service, provider);
    MockMvc schemaMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new MobileReleaseExceptionHandler())
            .build();

    // GET /system/mobile-releases/page delegates filters & Pageable
    schemaMvc
        .perform(
            get("/system/mobile-releases/page")
                .param("platform", "equals:ANDROID")
                .param("page", "0")
                .param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("rel-1"))
        .andExpect(jsonPath("$.content[0].latest").value(true));

    // Delegated SYSTEM manager receives schema, x-query contract, and all 5 buttons
    AuthorizationContext managerCtx =
        authContext("sys-mgr", AuthorizationScopeType.SYSTEM, false, Set.of("mobile.releases.manage"));
    schemaMvc
        .perform(
            get("/system/mobile-releases/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, managerCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.title").value("i18n:mobileReleases.title"))
        .andExpect(jsonPath("$.schema['x-query'].fields.platform.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(5)));

    // Delegated SYSTEM viewer with ONLY mobile.releases.view receives schema but 0 mutation buttons
    AuthorizationContext viewerCtx =
        authContext("sys-view", AuthorizationScopeType.SYSTEM, false, Set.of("mobile.releases.view"));
    schemaMvc
        .perform(
            get("/system/mobile-releases/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, viewerCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.title").value("i18n:mobileReleases.title"))
        .andExpect(jsonPath("$.buttons", hasSize(0)));

    // SYSTEM super administrator receives all 5 buttons
    AuthorizationContext rootCtx =
        authContext("sys-root", AuthorizationScopeType.SYSTEM, true, Set.of());
    schemaMvc
        .perform(
            get("/system/mobile-releases/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, rootCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(5)));

    // Unauthorized contexts cannot read /page/schema
    setContext("sys-none", AuthorizationScopeType.SYSTEM, false, Set.of("error.logs.view"));
    assertThrows(AccessDeniedException.class, controller::pageSchema);

    setContext("plat-admin", AuthorizationScopeType.PLATFORM, true, Set.of("mobile.releases.view"));
    assertThrows(AccessDeniedException.class, controller::pageSchema);

    setContext("tenant-user", AuthorizationScopeType.TENANT, false, Set.of("mobile.releases.view"));
    assertThrows(AccessDeniedException.class, controller::pageSchema);

    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    assertThrows(AccessDeniedException.class, controller::pageSchema);
  }

  private static AuthorizationContext authContext(
      final String userId,
      final AuthorizationScopeType scope,
      final boolean administrator,
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(scope);
    ctx.setIsAdministrator(administrator);
    ctx.setResources(resources);
    return ctx;
  }

  private static void setContext(
      final String userId,
      final AuthorizationScopeType scope,
      final boolean administrator,
      final Set<String> resources) {
    RequestContextHolder.setContext(
        RequestContextHolder.AUTHORIZATION_CONTEXT_KEY,
        authContext(userId, scope, administrator, resources));
  }

  private static MobileReleaseView sampleView(
      final String id,
      final String platform,
      final String versionName,
      final long buildNumber,
      final String status,
      final boolean latest) {
    return new MobileReleaseView(
        id,
        platform,
        versionName,
        buildNumber,
        status,
        false,
        null,
        "Initial release",
        "/common/mobile-releases/" + id + "/download",
        "obj-1",
        "app-1.0.0.apk",
        1024L,
        "a".repeat(64),
        latest,
        NOW,
        "admin",
        NOW,
        NOW,
        "admin",
        "admin",
        1L);
  }
}
