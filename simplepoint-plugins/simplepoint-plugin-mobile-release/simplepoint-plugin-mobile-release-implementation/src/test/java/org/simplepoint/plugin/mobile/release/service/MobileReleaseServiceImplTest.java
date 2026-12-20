package org.simplepoint.plugin.mobile.release.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.mobile.release.api.MobileReleaseException;
import org.simplepoint.plugin.mobile.release.api.entity.MobileAppReleaseEntity;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobilePackageDownloadPayload;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleasePageView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUploadResult;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpsertRequest;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.simplepoint.plugin.mobile.release.repository.MobileAppReleaseRepository;
import org.simplepoint.plugin.storage.api.entity.ObjectStorageObject;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.model.ObjectStorageUploadRequest;
import org.simplepoint.plugin.storage.api.service.ObjectStorageObjectService;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MultipartFile;

class MobileReleaseServiceImplTest {

  private static final Instant BASE_TIME = Instant.parse("2026-12-16T09:00:00Z");

  private Map<String, MobileAppReleaseEntity> store;
  private MobileAppReleaseRepository repository;
  private ObjectStorageSourceService storageSourceService;
  private ObjectStorageObjectService storageObjectService;
  private ObjectProvider<ObjectStorageObjectService> storageObjectProvider;
  private MobileReleaseServiceImpl service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    store = new LinkedHashMap<>();
    repository = mock(MobileAppReleaseRepository.class);
    storageSourceService = mock(ObjectStorageSourceService.class);
    storageObjectService = mock(ObjectStorageObjectService.class);
    storageObjectProvider = mock(ObjectProvider.class);
    when(storageObjectProvider.getIfAvailable()).thenReturn(storageObjectService);

    wireInMemoryRepository();
    service =
        new MobileReleaseServiceImpl(
            repository,
            storageSourceService,
            storageObjectProvider,
            Clock.fixed(BASE_TIME, ZoneOffset.UTC));
    setSystemAdminContext("sys-admin-1", "tenant-sys");
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void highestBuildNumberDeterminesLatestAcrossAndroidAndIosIndependently() {
    final MobileReleaseView androidOld =
        service.create(
            new MobileReleaseUpsertRequest(
                "android",
                "1.0.0",
                612100001L,
                false,
                null,
                "Old Android",
                "https://cdn.example.com/android-1.0.0.apk",
                null,
                null,
                null,
                null,
                true));
    MobileReleaseView androidHigh =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.1.0",
                612160935L,
                false,
                612100001L,
                "Latest Android",
                null,
                "obj-apk-high",
                "app-1.1.0.apk",
                2048L,
                "a".repeat(64),
                true));
    // Higher buildNumber in DRAFT must NOT supersede latest PUBLISHED
    MobileReleaseView androidDraft =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.2.0",
                612170000L,
                false,
                null,
                "Next draft",
                null,
                null,
                null,
                null,
                null,
                false));
    final MobileReleaseView iosPublished =
        service.create(
            new MobileReleaseUpsertRequest(
                "ios",
                "1.1.0",
                612160900L,
                false,
                null,
                "Latest iOS",
                "https://apps.apple.com/app/id999",
                null,
                null,
                null,
                null,
                true));

    assertTrue(androidHigh.latest());
    assertEquals(
        "/common/mobile-releases/" + androidHigh.id() + "/download", androidHigh.downloadUrl());
    assertFalse(androidDraft.latest());
    assertTrue(iosPublished.latest());

    MobileLatestReleasesView latest = service.getLatestPublishedReleases();
    assertNotNull(latest.android());
    assertNotNull(latest.ios());
    assertEquals(androidHigh.id(), latest.android().id());
    assertEquals(612160935L, latest.android().buildNumber());
    assertTrue(latest.android().latest());
    assertEquals(iosPublished.id(), latest.ios().id());
    assertEquals(612160900L, latest.ios().buildNumber());

    // Confirm old android is no longer latest via getById
    MobileReleaseView refreshedOld = service.getById(androidOld.id());
    assertFalse(refreshedOld.latest());

    // Deprecating the highest Android release promotes the previous highest published release
    MobileReleaseView deprecated = service.deprecate(androidHigh.id());
    assertEquals("DEPRECATED", deprecated.status());
    assertFalse(deprecated.latest());

    MobileLatestReleasesView afterDeprecate = service.getLatestPublishedReleases();
    assertEquals(androidOld.id(), afterDeprecate.android().id());
    assertEquals(iosPublished.id(), afterDeprecate.ios().id());
  }

  @Test
  void duplicatePlatformAndBuildNumberIsRejectedUntilSoftDeleted() {
    final MobileReleaseView first =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                612160935L,
                false,
                null,
                "First",
                "https://cdn.example.com/1.apk",
                null,
                null,
                null,
                null,
                false));

    MobileReleaseException createDup =
        assertThrows(
            MobileReleaseException.class,
            () ->
                service.create(
                    new MobileReleaseUpsertRequest(
                        "ANDROID",
                        "1.0.1",
                        612160935L,
                        false,
                        null,
                        "Dup",
                        "https://cdn.example.com/2.apk",
                        null,
                        null,
                        null,
                        null,
                        false)));
    assertEquals(409, createDup.httpStatus());
    assertEquals("MOBILE_RELEASE_DUPLICATE_BUILD_NUMBER", createDup.code());

    // Same buildNumber on IOS is allowed
    MobileReleaseView iosSameBuild =
        service.create(
            new MobileReleaseUpsertRequest(
                "IOS",
                "1.0.0",
                612160935L,
                false,
                null,
                "iOS build",
                "https://apps.apple.com/app/id1",
                null,
                null,
                null,
                null,
                false));
    assertEquals("IOS", iosSameBuild.platform());

    // Updating second record to conflict with first ANDROID record is rejected
    MobileReleaseView secondAndroid =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.1.0",
                612160936L,
                false,
                null,
                "Second",
                "https://cdn.example.com/2.apk",
                null,
                null,
                null,
                null,
                false));
    MobileReleaseException updateDup =
        assertThrows(
            MobileReleaseException.class,
            () ->
                service.update(
                    secondAndroid.id(),
                    new MobileReleaseUpsertRequest(
                        "ANDROID",
                        "1.1.0",
                        612160935L,
                        false,
                        null,
                        "Conflict",
                        "https://cdn.example.com/2.apk",
                        null,
                        null,
                        null,
                        null,
                        false)));
    assertEquals(409, updateDup.httpStatus());

    // Updating first record with its own buildNumber succeeds
    MobileReleaseView updatedFirst =
        service.update(
            first.id(),
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0-r2",
                612160935L,
                true,
                null,
                "Updated",
                "https://cdn.example.com/1-r2.apk",
                null,
                null,
                null,
                null,
                true));
    assertEquals("PUBLISHED", updatedFirst.status());
    assertTrue(updatedFirst.forceUpdate());

    // Soft-deleting frees (ANDROID, 612160935)
    service.delete(first.id());
    assertThrows(MobileReleaseException.class, () -> service.getById(first.id()));

    MobileReleaseView recreated =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                612160935L,
                false,
                null,
                "Recreated",
                "https://cdn.example.com/recreated.apk",
                null,
                null,
                null,
                null,
                false));
    assertEquals(612160935L, recreated.buildNumber());
  }

  @Test
  void checkUpdateEvaluatesBuildNumberMinSupportedForceUpdateAndSemVerFallback() {
    // No published releases yet
    MobileReleaseUpdateCheckView none = service.checkUpdate("ANDROID", 100L, "1.0.0");
    assertFalse(none.hasUpdate());
    assertFalse(none.forceUpdate());
    assertNull(none.latestReleaseId());

    final MobileReleaseView published =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.10.0",
                300L,
                false,
                200L,
                "Security update",
                null,
                "obj-300",
                "app-1.10.0.apk",
                4096L,
                "b".repeat(64),
                true));

    // Switch to ordinary tenant user (non-SYSTEM) to confirm mobile clients can check updates
    setTenantUserContext("mobile-user-1", "tenant-1");

    // Below minSupportedBuildNumber -> forceUpdate becomes true even though release.forceUpdate=false
    MobileReleaseUpdateCheckView forcedByMin = service.checkUpdate("ANDROID", 150L, "1.2.0");
    assertTrue(forcedByMin.hasUpdate());
    assertTrue(forcedByMin.forceUpdate());
    assertEquals(published.id(), forcedByMin.latestReleaseId());
    assertEquals(
        "/common/mobile-releases/" + published.id() + "/download", forcedByMin.downloadUrl());

    // Between minSupportedBuildNumber and latest -> optional update
    MobileReleaseUpdateCheckView optionalUpdate = service.checkUpdate("ANDROID", 200L, "1.5.0");
    assertTrue(optionalUpdate.hasUpdate());
    assertFalse(optionalUpdate.forceUpdate());

    // Already on latest -> no update, no force
    MobileReleaseUpdateCheckView upToDate = service.checkUpdate("ANDROID", 300L, "1.10.0");
    assertFalse(upToDate.hasUpdate());
    assertFalse(upToDate.forceUpdate());

    // SemVer fallback when buildNumber is null or <= 0
    MobileReleaseUpdateCheckView semVerOlder = service.checkUpdate("ANDROID", null, "1.2.0");
    assertTrue(semVerOlder.hasUpdate());
    assertFalse(semVerOlder.forceUpdate());

    MobileReleaseUpdateCheckView semVerEqual = service.checkUpdate("ANDROID", 0L, "1.10.0");
    assertFalse(semVerEqual.hasUpdate());

    MobileReleaseUpdateCheckView semVerNewer = service.checkUpdate("ANDROID", null, "2.0.0");
    assertFalse(semVerNewer.hasUpdate());

    MobileReleaseUpdateCheckView blankBoth = service.checkUpdate("ANDROID", null, "  ");
    assertTrue(blankBoth.hasUpdate());

    // Force-update flag true on release forces update for older clients, not for up-to-date ones
    setSystemAdminContext("sys-admin-1", "tenant-sys");
    service.create(
        new MobileReleaseUpsertRequest(
            "IOS",
            "2.0.0",
            500L,
            true,
            null,
            "Breaking API upgrade",
            "https://apps.apple.com/app/id123",
            null,
            null,
            null,
            null,
            true));
    setTenantUserContext("mobile-user-1", "tenant-1");

    MobileReleaseUpdateCheckView iosForced = service.checkUpdate("IOS", 499L, "1.9.0");
    assertTrue(iosForced.hasUpdate());
    assertTrue(iosForced.forceUpdate());

    MobileReleaseUpdateCheckView iosUpToDate = service.checkUpdate("IOS", 500L, "2.0.0");
    assertFalse(iosUpToDate.hasUpdate());
    assertFalse(iosUpToDate.forceUpdate());
  }

  @Test
  void publishRequiresDownloadUrlOrStorageObjectIdAndIsIdempotent() {
    MobileReleaseView draft =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                100L,
                false,
                null,
                "Draft without artifact",
                null,
                null,
                null,
                null,
                null,
                false));

    MobileReleaseException publishMissing =
        assertThrows(MobileReleaseException.class, () -> service.publish(draft.id()));
    assertEquals(400, publishMissing.httpStatus());
    assertEquals("MOBILE_RELEASE_MISSING_PACKAGE_OR_URL", publishMissing.code());

    // Creating with publishNow=true without package or url is also rejected
    assertThrows(
        MobileReleaseException.class,
        () ->
            service.create(
                new MobileReleaseUpsertRequest(
                    "ANDROID",
                    "1.0.1",
                    101L,
                    false,
                    null,
                    "Missing",
                    null,
                    null,
                    null,
                    null,
                    null,
                    true)));

    // Attach URL and publish
    service.update(
        draft.id(),
        new MobileReleaseUpsertRequest(
            "ANDROID",
            "1.0.0",
            100L,
            false,
            null,
            "Ready",
            "https://cdn.example.com/1.0.0.apk",
            null,
            null,
            null,
            null,
            false));
    MobileReleaseView published = service.publish(draft.id());
    assertEquals("PUBLISHED", published.status());
    assertEquals(BASE_TIME, published.publishedAt());
    assertEquals("sys-admin-1", published.publishedBy());

    // Calling publish again is idempotent
    MobileReleaseView republished = service.publish(draft.id());
    assertEquals("PUBLISHED", republished.status());
    assertEquals(BASE_TIME, republished.publishedAt());

    // Cannot strip download source from an already PUBLISHED release
    assertThrows(
        MobileReleaseException.class,
        () ->
            service.update(
                draft.id(),
                new MobileReleaseUpsertRequest(
                    "ANDROID",
                    "1.0.0",
                    100L,
                    false,
                    null,
                    "Stripped",
                    null,
                    null,
                    null,
                    null,
                    null,
                    false)));
  }

  @Test
  void uploadPackageValidatesSizeExtensionComputesSha256AndBindsStorageTenant() {
    byte[] apkBytes = "PK\u0003\u0004dummy-apk-payload".getBytes(StandardCharsets.UTF_8);
    ObjectStorageObject stored = new ObjectStorageObject();
    stored.setId("obj-apk-1");
    stored.setTenantId("tenant-personal-77");
    stored.setOriginalFileName("simplepoint-1.0.0.apk");
    stored.setContentLength((long) apkBytes.length);
    stored.setSourceServiceName(MobileReleaseModels.STORAGE_SOURCE_SERVICE_NAME);

    when(storageObjectService.upload(any(MultipartFile.class), any(ObjectStorageUploadRequest.class)))
        .thenReturn(stored);
    when(storageObjectService.findActiveById("obj-apk-1")).thenReturn(Optional.of(stored));

    MobileReleaseUploadResult result =
        service.uploadPackage(
            "/builds/simplepoint-1.0.0.apk", "application/octet-stream", apkBytes);
    assertEquals("obj-apk-1", result.storageObjectId());
    assertEquals("simplepoint-1.0.0.apk", result.fileName());
    assertEquals(apkBytes.length, result.fileSize());
    assertEquals(MobileReleaseVersionComparator.sha256Hex(apkBytes), result.sha256());
    assertEquals(MobileReleaseVersionComparator.APK_MEDIA_TYPE, result.contentType());

    ArgumentCaptor<ObjectStorageUploadRequest> reqCaptor =
        ArgumentCaptor.forClass(ObjectStorageUploadRequest.class);
    verify(storageObjectService).upload(any(MultipartFile.class), reqCaptor.capture());
    assertEquals("mobile-release", reqCaptor.getValue().getSourceServiceName());
    assertEquals("mobile-releases", reqCaptor.getValue().getDirectory());

    // Creating release with storageObjectId captures storageTenantId from ObjectStorageObject
    MobileReleaseView created =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                100L,
                false,
                null,
                "Uploaded APK",
                null,
                "obj-apk-1",
                null,
                null,
                result.sha256(),
                true));
    assertEquals("simplepoint-1.0.0.apk", created.fileName());
    assertEquals((long) apkBytes.length, created.fileSize());
    assertEquals("tenant-personal-77", store.get(created.id()).getStorageTenantId());

    // Download uses the persisted storageTenantId via routed ObjectStorageSourceService
    when(storageSourceService.downloadSource(
            eq("obj-apk-1"),
            eq("tenant-personal-77"),
            eq("mobile-release"),
            eq(MobileReleaseModels.MAX_PACKAGE_BYTES)))
        .thenReturn(
            new ObjectStorageSourceContent(
                apkBytes,
                "simplepoint-1.0.0.apk",
                MobileReleaseVersionComparator.APK_MEDIA_TYPE,
                apkBytes.length));

    setTenantUserContext("mobile-user-9", "tenant-other");
    MobilePackageDownloadPayload download = service.downloadPublishedPackage(created.id());
    assertEquals("simplepoint-1.0.0.apk", download.fileName());
    assertEquals(MobileReleaseVersionComparator.APK_MEDIA_TYPE, download.contentType());
    assertEquals(apkBytes.length, download.fileSize());
    assertEquals(result.sha256(), download.sha256());
    assertArrayEquals(apkBytes, download.bytes());
  }

  @Test
  void uploadAndDownloadErrorPathsReturnExpectedTypedExceptions() {
    // Empty file -> 400
    MobileReleaseException emptyEx =
        assertThrows(
            MobileReleaseException.class,
            () -> service.uploadPackage("app.apk", null, new byte[0]));
    assertEquals(400, emptyEx.httpStatus());

    // Oversized file -> 413
    byte[] tooBig = new byte[(int) MobileReleaseModels.MAX_PACKAGE_BYTES + 1];
    MobileReleaseException bigEx =
        assertThrows(
            MobileReleaseException.class, () -> service.uploadPackage("app.apk", null, tooBig));
    assertEquals(413, bigEx.httpStatus());

    // Wrong extension -> 400
    assertThrows(
        MobileReleaseException.class,
        () -> service.uploadPackage("malware.exe", null, new byte[] {1, 2}));

    // Storage unavailable -> 503
    when(storageObjectProvider.getIfAvailable()).thenReturn(null);
    MobileReleaseException unavailable =
        assertThrows(
            MobileReleaseException.class,
            () -> service.uploadPackage("app.apk", null, new byte[] {1, 2}));
    assertEquals(503, unavailable.httpStatus());

    // Storage throws IllegalStateException -> 400
    when(storageObjectProvider.getIfAvailable()).thenReturn(storageObjectService);
    doThrow(new IllegalStateException("quota")).when(storageObjectService).upload(any(), any());
    MobileReleaseException quotaEx =
        assertThrows(
            MobileReleaseException.class,
            () -> service.uploadPackage("app.apk", null, new byte[] {1, 2}));
    assertEquals(400, quotaEx.httpStatus());

    // Storage returns object without id -> 502
    doReturn(new ObjectStorageObject()).when(storageObjectService).upload(any(), any());
    MobileReleaseException badIdEx =
        assertThrows(
            MobileReleaseException.class,
            () -> service.uploadPackage("app.apk", null, new byte[] {1, 2}));
    assertEquals(502, badIdEx.httpStatus());

    // Wrong sourceServiceName on referenced object -> 400
    ObjectStorageObject foreignObj = new ObjectStorageObject();
    foreignObj.setId("obj-foreign");
    foreignObj.setTenantId("t1");
    foreignObj.setSourceServiceName("other-service");
    when(storageObjectService.findActiveById("obj-foreign")).thenReturn(Optional.of(foreignObj));
    MobileReleaseException foreignEx =
        assertThrows(
            MobileReleaseException.class,
            () ->
                service.create(
                    new MobileReleaseUpsertRequest(
                        "ANDROID",
                        "1.0.0",
                        10L,
                        false,
                        null,
                        null,
                        null,
                        "obj-foreign",
                        null,
                        null,
                        null,
                        false)));
    assertEquals(400, foreignEx.httpStatus());
    assertEquals("MOBILE_RELEASE_INVALID_STORAGE_OBJECT", foreignEx.code());

    // Download draft -> 404
    MobileReleaseView draft =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                11L,
                false,
                null,
                null,
                null,
                "obj-draft",
                null,
                null,
                null,
                false));
    MobileReleaseException draftDownload =
        assertThrows(
            MobileReleaseException.class, () -> service.downloadPublishedPackage(draft.id()));
    assertEquals(404, draftDownload.httpStatus());
    assertEquals("MOBILE_RELEASE_NOT_PUBLISHED", draftDownload.code());

    // Download external-URL-only release -> 404
    MobileReleaseView externalOnly =
        service.create(
            new MobileReleaseUpsertRequest(
                "IOS",
                "1.0.0",
                12L,
                false,
                null,
                null,
                "https://apps.apple.com/app/id1",
                null,
                null,
                null,
                null,
                true));
    MobileReleaseException noPkg =
        assertThrows(
            MobileReleaseException.class,
            () -> service.downloadPublishedPackage(externalOnly.id()));
    assertEquals(404, noPkg.httpStatus());
    assertEquals("MOBILE_RELEASE_PACKAGE_NOT_AVAILABLE", noPkg.code());

    // Storage download failures: NoSuchElement -> 404, IllegalState -> 502, null content -> 502
    when(storageObjectService.findActiveById("obj-13")).thenThrow(new IllegalArgumentException("no tenant"));
    MobileReleaseView hosted =
        service.create(
            new MobileReleaseUpsertRequest(
                "IOS", "1.0.1", 13L, false, null, null, null, "obj-13", null, null, null, true));
    doThrow(new NoSuchElementException("gone"))
        .when(storageSourceService)
        .downloadSource(anyString(), anyString(), anyString(), anyLong());
    assertEquals(
        404,
        assertThrows(
                MobileReleaseException.class, () -> service.downloadPublishedPackage(hosted.id()))
            .httpStatus());

    doThrow(new IllegalStateException("io error"))
        .when(storageSourceService)
        .downloadSource(anyString(), anyString(), anyString(), anyLong());
    assertEquals(
        502,
        assertThrows(
                MobileReleaseException.class, () -> service.downloadPublishedPackage(hosted.id()))
            .httpStatus());

    doReturn(null)
        .when(storageSourceService)
        .downloadSource(anyString(), anyString(), anyString(), anyLong());
    assertEquals(
        502,
        assertThrows(
                MobileReleaseException.class, () -> service.downloadPublishedPackage(hosted.id()))
            .httpStatus());

    // Fallback fileName & SHA-256 computation on download when entity has nulls
    byte[] ipaBytes = "ipa-content".getBytes(StandardCharsets.UTF_8);
    store.get(hosted.id()).setStorageTenantId(null);
    doReturn(new ObjectStorageSourceContent(ipaBytes, null, null, ipaBytes.length))
        .when(storageSourceService)
        .downloadSource(eq("obj-13"), eq("__system__"), eq("mobile-release"), anyLong());
    MobilePackageDownloadPayload fallbackPayload = service.downloadPublishedPackage(hosted.id());
    assertEquals("app-1.0.1.ipa", fallbackPayload.fileName());
    assertEquals(MobileReleaseVersionComparator.OCTET_STREAM_MEDIA_TYPE, fallbackPayload.contentType());
    assertEquals(MobileReleaseVersionComparator.sha256Hex(ipaBytes), fallbackPayload.sha256());
  }

  @Test
  void listSupportsFilteringKeywordSearchPaginationAndAccurateLatestBadge() {
    service.create(
        new MobileReleaseUpsertRequest(
            "ANDROID",
            "1.0.0",
            100L,
            false,
            null,
            "Initial alpha",
            "https://cdn.example.com/100.apk",
            null,
            "app-100.apk",
            100L,
            null,
            true));
    final MobileReleaseView latestAndroid =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.1.0",
                200L,
                false,
                null,
                "Hotfix camera crash",
                "https://cdn.example.com/200.apk",
                null,
                "app-200.apk",
                200L,
                null,
                true));
    service.create(
        new MobileReleaseUpsertRequest(
            "IOS",
            "1.0.0",
            150L,
            false,
            null,
            "iOS draft",
            "https://apps.apple.com/app/id1",
            null,
            null,
            null,
            null,
            false));

    MobileReleasePageView all = service.list(null, null, null, -1, 0);
    assertEquals(0, all.page());
    assertEquals(50, all.size());
    assertEquals(3L, all.totalElements());
    assertEquals(1, all.totalPages());
    assertEquals(200L, all.content().get(0).buildNumber());
    assertTrue(all.content().get(0).latest());

    MobileReleasePageView androidOnly = service.list("ANDROID", "PUBLISHED", "camera", 0, 1000);
    assertEquals(500, androidOnly.size());
    assertEquals(1L, androidOnly.totalElements());
    assertEquals(latestAndroid.id(), androidOnly.content().get(0).id());
    assertTrue(androidOnly.content().get(0).latest());

    MobileReleasePageView byBuildNumber = service.list(null, null, "150", 0, 1);
    assertEquals(1L, byBuildNumber.totalElements());
    assertEquals("IOS", byBuildNumber.content().get(0).platform());

    MobileReleasePageView emptyPage = service.list(null, null, "no-such-match", 0, 10);
    assertEquals(0, emptyPage.totalPages());
    assertTrue(emptyPage.content().isEmpty());
  }

  @Test
  void enforcesSystemAdministratorScopeForAllManagementOperations() {
    MobileReleaseView created =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                100L,
                false,
                null,
                "Public",
                "https://cdn.example.com/1.apk",
                null,
                null,
                null,
                null,
                true));

    // Tenant user cannot invoke any management operation
    setTenantUserContext("tenant-user", "tenant-1");
    assertThrows(AccessDeniedException.class, () -> service.list(null, null, null, 0, 50));
    assertThrows(AccessDeniedException.class, () -> service.getById(created.id()));
    assertThrows(
        AccessDeniedException.class,
        () ->
            service.create(
                new MobileReleaseUpsertRequest(
                    "ANDROID", "2.0.0", 200L, false, null, null, "https://a.com/a.apk", null, null,
                    null, null, false)));
    assertThrows(
        AccessDeniedException.class,
        () ->
            service.update(
                created.id(),
                new MobileReleaseUpsertRequest(
                    "ANDROID", "1.0.0", 100L, false, null, null, "https://a.com/a.apk", null, null,
                    null, null, false)));
    assertThrows(AccessDeniedException.class, () -> service.publish(created.id()));
    assertThrows(AccessDeniedException.class, () -> service.deprecate(created.id()));
    assertThrows(AccessDeniedException.class, () -> service.delete(created.id()));
    assertThrows(
        AccessDeniedException.class,
        () -> service.uploadPackage("app.apk", null, new byte[] {1, 2}));

    // Platform admin (not SYSTEM scope) is also rejected
    AuthorizationContext platformAdmin = new AuthorizationContext();
    platformAdmin.setUserId("plat-admin");
    platformAdmin.setIsAdministrator(Boolean.TRUE);
    platformAdmin.setScopeType(AuthorizationScopeType.PLATFORM);
    RequestContextHolder.setContext(
        RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, platformAdmin);
    assertThrows(AccessDeniedException.class, () -> service.list(null, null, null, 0, 50));

    // Null context is also rejected for management, while checkUpdate & getLatest work
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    assertThrows(AccessDeniedException.class, () -> service.list(null, null, null, 0, 50));
    assertTrue(service.checkUpdate("ANDROID", 50L, "0.9.0").hasUpdate());
    assertNotNull(service.getLatestPublishedReleases().android());

    // Blank id / null request validation under system admin
    setSystemAdminContext("sys-admin-1", null);
    assertThrows(MobileReleaseException.class, () -> service.create(null));
    assertThrows(MobileReleaseException.class, () -> service.getById("   "));
  }

  @Test
  void queryPageSupportsFilteringSortingPaginationDefaultOrderAndRejectsDisallowedFields() {
    MobileReleaseView androidOld =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                100L,
                false,
                null,
                "Old",
                "https://cdn.example.com/100.apk",
                null,
                "app-100.apk",
                100L,
                null,
                true));
    store.get(androidOld.id()).setCreatedAt(BASE_TIME.minusSeconds(120));

    MobileReleaseView androidLatest =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.1.0",
                200L,
                true,
                100L,
                "Latest Android",
                "https://cdn.example.com/200.apk",
                null,
                "app-200.apk",
                200L,
                null,
                true));
    store.get(androidLatest.id()).setCreatedAt(BASE_TIME.minusSeconds(60));

    MobileReleaseView iosDraft =
        service.create(
            new MobileReleaseUpsertRequest(
                "IOS",
                "2.0.0",
                150L,
                false,
                null,
                "iOS draft",
                "https://apps.apple.com/app/id1",
                null,
                null,
                null,
                null,
                false));
    store.get(iosDraft.id()).setCreatedAt(BASE_TIME);

    // Default unsorted query orders by createdAt DESC and computes latest per platform
    Page<MobileReleaseView> defaultPage = service.queryPage(Map.of(), PageRequest.of(0, 2));
    assertEquals(3L, defaultPage.getTotalElements());
    assertEquals(2, defaultPage.getContent().size());
    assertEquals(iosDraft.id(), defaultPage.getContent().get(0).id());
    assertEquals(androidLatest.id(), defaultPage.getContent().get(1).id());
    assertTrue(defaultPage.getContent().get(1).latest());

    Page<MobileReleaseView> secondPage = service.queryPage(Map.of(), PageRequest.of(1, 2));
    assertEquals(1, secondPage.getContent().size());
    assertEquals(androidOld.id(), secondPage.getContent().get(0).id());
    assertFalse(secondPage.getContent().get(0).latest());

    // Null pageable defaults cleanly
    Page<MobileReleaseView> nullPageable = service.queryPage(null, null);
    assertEquals(3L, nullPageable.getTotalElements());
    assertEquals(50, nullPageable.getSize());

    // Column filtering + explicit ascending buildNumber sort
    Page<MobileReleaseView> filtered =
        service.queryPage(
            Map.of(
                "platform", "equals:ANDROID",
                "status", "in:PUBLISHED,DRAFT",
                "buildNumber", "than:equal:greater:100"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.asc("buildNumber"))));
    assertEquals(2L, filtered.getTotalElements());
    assertEquals(100L, filtered.getContent().get(0).buildNumber());
    assertEquals(200L, filtered.getContent().get(1).buildNumber());

    // Latest boolean filter
    Page<MobileReleaseView> latestOnly =
        service.queryPage(Map.of("latest", "equals:true"), PageRequest.of(0, 50));
    assertEquals(1L, latestOnly.getTotalElements());
    assertEquals(androidLatest.id(), latestOnly.getContent().get(0).id());

    // Disallowed non-TableQuery field is rejected before loading
    assertThrows(
        InvalidQueryException.class,
        () -> service.queryPage(Map.of("sha256", "equals:abc"), PageRequest.of(0, 50)));
  }

  @Test
  void delegatedSystemViewAndManagePermissionsAreEnforcedIndependently() {
    MobileReleaseView existing =
        service.create(
            new MobileReleaseUpsertRequest(
                "ANDROID",
                "1.0.0",
                100L,
                false,
                null,
                "Initial",
                "https://cdn.example.com/100.apk",
                null,
                null,
                null,
                null,
                false));

    // Delegated SYSTEM user with ONLY mobile.releases.view can read but cannot mutate
    setSystemOperatorContext("sys-viewer", Set.of("mobile.releases.view"));
    Page<MobileReleaseView> viewed = service.queryPage(Map.of(), PageRequest.of(0, 50));
    assertEquals(1L, viewed.getTotalElements());
    assertEquals(existing.id(), service.getById(existing.id()).id());
    assertEquals(1L, service.list(null, null, null, 0, 50).totalElements());

    assertThrows(
        AccessDeniedException.class,
        () ->
            service.create(
                new MobileReleaseUpsertRequest(
                    "IOS", "1.0.0", 101L, false, null, null, "https://a.com/a", null, null, null,
                    null, false)));
    assertThrows(AccessDeniedException.class, () -> service.publish(existing.id()));
    assertThrows(AccessDeniedException.class, () -> service.deprecate(existing.id()));
    assertThrows(AccessDeniedException.class, () -> service.delete(existing.id()));
    assertThrows(
        AccessDeniedException.class,
        () -> service.uploadPackage("app.apk", null, new byte[] {1, 2}));

    // Delegated SYSTEM user without either permission is denied even for queryPage
    setSystemOperatorContext("sys-unrelated", Set.of("error.logs.view"));
    assertThrows(
        AccessDeniedException.class, () -> service.queryPage(Map.of(), PageRequest.of(0, 50)));

    // Delegated SYSTEM user with mobile.releases.manage can both read and mutate
    setSystemOperatorContext("sys-manager", Set.of("mobile.releases.manage"));
    assertEquals(1L, service.queryPage(Map.of(), PageRequest.of(0, 50)).getTotalElements());
    MobileReleaseView published = service.publish(existing.id());
    assertEquals("PUBLISHED", published.status());
    MobileReleaseView deprecated = service.deprecate(existing.id());
    assertEquals("DEPRECATED", deprecated.status());
    service.delete(existing.id());
    assertEquals(0L, service.queryPage(Map.of(), PageRequest.of(0, 50)).getTotalElements());
  }

  private void wireInMemoryRepository() {
    when(repository.save(any(MobileAppReleaseEntity.class)))
        .thenAnswer(
            inv -> {
              MobileAppReleaseEntity entity = inv.getArgument(0);
              store.put(entity.getId(), entity);
              return entity;
            });
    when(repository.findByIdAndDeletedAtIsNull(anyString()))
        .thenAnswer(
            inv -> {
              String id = inv.getArgument(0);
              MobileAppReleaseEntity entity = store.get(id);
              return entity == null || entity.getDeletedAt() != null
                  ? Optional.empty()
                  : Optional.of(entity);
            });
    when(repository.findTopByPlatformAndStatusAndDeletedAtIsNullOrderByBuildNumberDesc(
            anyString(), anyString()))
        .thenAnswer(
            inv -> {
              String platform = inv.getArgument(0);
              String status = inv.getArgument(1);
              return store.values().stream()
                  .filter(e -> e.getDeletedAt() == null)
                  .filter(e -> platform.equals(e.getPlatform()))
                  .filter(e -> status.equals(e.getStatus()))
                  .max(Comparator.comparingLong(MobileAppReleaseEntity::getBuildNumber));
            });
    when(repository.existsByPlatformAndBuildNumberAndDeletedAtIsNull(anyString(), anyLong()))
        .thenAnswer(
            inv -> {
              String platform = inv.getArgument(0);
              Long build = inv.getArgument(1);
              return store.values().stream()
                  .anyMatch(
                      e ->
                          e.getDeletedAt() == null
                              && platform.equals(e.getPlatform())
                              && build.equals(e.getBuildNumber()));
            });
    when(repository.existsByPlatformAndBuildNumberAndIdNotAndDeletedAtIsNull(
            anyString(), anyLong(), anyString()))
        .thenAnswer(
            inv -> {
              String platform = inv.getArgument(0);
              Long build = inv.getArgument(1);
              String id = inv.getArgument(2);
              return store.values().stream()
                  .anyMatch(
                      e ->
                          e.getDeletedAt() == null
                              && platform.equals(e.getPlatform())
                              && build.equals(e.getBuildNumber())
                              && !id.equals(e.getId()));
            });
    when(repository.findAllByDeletedAtIsNullOrderByBuildNumberDescCreatedAtDesc())
        .thenAnswer(
            inv ->
                store.values().stream()
                    .filter(e -> e.getDeletedAt() == null)
                    .sorted(
                        Comparator.comparingLong(MobileAppReleaseEntity::getBuildNumber)
                            .reversed()
                            .thenComparing(
                                MobileAppReleaseEntity::getCreatedAt, Comparator.reverseOrder()))
                    .toList());
  }

  private static void setSystemAdminContext(final String userId, final String tenantHeader) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setIsAdministrator(Boolean.TRUE);
    ctx.setScopeType(AuthorizationScopeType.SYSTEM);
    if (tenantHeader != null) {
      ctx.setAttributes(Map.of("X-Tenant-Id", tenantHeader));
    }
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void setSystemOperatorContext(final String userId, final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setIsAdministrator(Boolean.FALSE);
    ctx.setScopeType(AuthorizationScopeType.SYSTEM);
    ctx.setResources(resources);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void setTenantUserContext(final String userId, final String tenantId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setIsAdministrator(Boolean.FALSE);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
