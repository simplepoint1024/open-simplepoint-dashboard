package org.simplepoint.plugin.mobile.release.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.mobile.release.api.entity.MobileAppReleaseEntity;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobilePackageDownloadPayload;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleasePageView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUploadResult;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpsertRequest;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleasePlatform;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseStatus;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseContract;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

class MobileReleaseApiModelsTest {

  @Test
  void exceptionRetainsStatusCodeMessageKeyAndCause() {
    MobileReleaseException simple =
        new MobileReleaseException(404, "NOT_FOUND", "mobileRelease.error.notFound", "missing");
    assertEquals(404, simple.httpStatus());
    assertEquals("NOT_FOUND", simple.code());
    assertEquals("mobileRelease.error.notFound", simple.messageKey());
    assertEquals("missing", simple.getMessage());
    assertNull(simple.getCause());

    IllegalStateException cause = new IllegalStateException("root");
    MobileReleaseException wrapped =
        new MobileReleaseException(
            502, "DOWNLOAD_FAILED", "mobileRelease.error.packageDownloadFailed", "boom", cause);
    assertEquals(502, wrapped.httpStatus());
    assertEquals("DOWNLOAD_FAILED", wrapped.code());
    assertEquals("mobileRelease.error.packageDownloadFailed", wrapped.messageKey());
    assertSame(cause, wrapped.getCause());
  }

  @Test
  void enumsExposeExpectedPlatformsAndStatuses() {
    assertEquals(2, MobileReleasePlatform.values().length);
    assertEquals(MobileReleasePlatform.ANDROID, MobileReleasePlatform.valueOf("ANDROID"));
    assertEquals(MobileReleasePlatform.IOS, MobileReleasePlatform.valueOf("IOS"));

    assertEquals(3, MobileReleaseStatus.values().length);
    assertEquals(MobileReleaseStatus.DRAFT, MobileReleaseStatus.valueOf("DRAFT"));
    assertEquals(MobileReleaseStatus.PUBLISHED, MobileReleaseStatus.valueOf("PUBLISHED"));
    assertEquals(MobileReleaseStatus.DEPRECATED, MobileReleaseStatus.valueOf("DEPRECATED"));
  }

  @Test
  void entityGettersAndSettersRoundTripAllColumns() {
    Instant now = Instant.parse("2026-12-16T09:30:00Z");
    MobileAppReleaseEntity entity = new MobileAppReleaseEntity();
    entity.setId("rel-1");
    entity.setPlatform("ANDROID");
    entity.setVersionName("1.2.3");
    entity.setBuildNumber(612160935L);
    entity.setStatus("PUBLISHED");
    entity.setForceUpdate(true);
    entity.setMinSupportedBuildNumber(612100000L);
    entity.setReleaseNotes("Bug fixes");
    entity.setDownloadUrl("https://cdn.example.com/app.apk");
    entity.setStorageObjectId("obj-1");
    entity.setStorageTenantId("tenant-1");
    entity.setFileName("app-1.2.3.apk");
    entity.setFileSize(123456L);
    entity.setSha256("a".repeat(64));
    entity.setPublishedAt(now);
    entity.setPublishedBy("admin-1");
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setDeletedAt(now);
    entity.setCreatedBy("admin-1");
    entity.setUpdatedBy("admin-2");
    entity.setVersion(3L);

    assertEquals("rel-1", entity.getId());
    assertEquals("ANDROID", entity.getPlatform());
    assertEquals("1.2.3", entity.getVersionName());
    assertEquals(612160935L, entity.getBuildNumber());
    assertEquals("PUBLISHED", entity.getStatus());
    assertTrue(entity.isForceUpdate());
    assertEquals(612100000L, entity.getMinSupportedBuildNumber());
    assertEquals("Bug fixes", entity.getReleaseNotes());
    assertEquals("https://cdn.example.com/app.apk", entity.getDownloadUrl());
    assertEquals("obj-1", entity.getStorageObjectId());
    assertEquals("tenant-1", entity.getStorageTenantId());
    assertEquals("app-1.2.3.apk", entity.getFileName());
    assertEquals(123456L, entity.getFileSize());
    assertEquals("a".repeat(64), entity.getSha256());
    assertEquals(now, entity.getPublishedAt());
    assertEquals("admin-1", entity.getPublishedBy());
    assertEquals(now, entity.getCreatedAt());
    assertEquals(now, entity.getUpdatedAt());
    assertEquals(now, entity.getDeletedAt());
    assertEquals("admin-1", entity.getCreatedBy());
    assertEquals("admin-2", entity.getUpdatedBy());
    assertEquals(3L, entity.getVersion());
  }

  @Test
  void dtoRecordsEnforceNullSafetyAndImmutability() {
    Instant now = Instant.parse("2026-12-16T09:30:00Z");
    MobileReleaseView view =
        new MobileReleaseView(
            "rel-1",
            "ANDROID",
            "1.0.0",
            100L,
            "PUBLISHED",
            false,
            50L,
            "Initial release",
            "/common/mobile-releases/rel-1/download",
            "obj-1",
            "app.apk",
            1024L,
            "b".repeat(64),
            true,
            now,
            "admin",
            now,
            now,
            "admin",
            "admin",
            1L);
    List<MobileReleaseView> mutable = new ArrayList<>();
    mutable.add(view);
    MobileReleasePageView page = new MobileReleasePageView(mutable, 0, 50, 1L, 1);
    mutable.clear();
    assertEquals(1, page.content().size());
    assertThrows(UnsupportedOperationException.class, () -> page.content().add(view));

    MobileReleasePageView emptyPage = new MobileReleasePageView(null, 0, 50, 0L, 0);
    assertTrue(emptyPage.content().isEmpty());

    MobileReleaseUpsertRequest req =
        new MobileReleaseUpsertRequest(
            "IOS",
            "1.0.0",
            100L,
            Boolean.FALSE,
            null,
            "notes",
            "https://apps.apple.com/app/id123",
            null,
            null,
            null,
            null,
            Boolean.TRUE);
    assertEquals("IOS", req.platform());

    MobileReleaseUploadResult upload =
        new MobileReleaseUploadResult(
            "obj-1", "app.apk", 2048L, "c".repeat(64), "application/vnd.android.package-archive");
    assertEquals(2048L, upload.fileSize());

    MobileReleaseUpdateCheckView check =
        new MobileReleaseUpdateCheckView(
            true,
            false,
            "ANDROID",
            "0.9.0",
            90L,
            "rel-1",
            "1.0.0",
            100L,
            50L,
            "notes",
            "/common/mobile-releases/rel-1/download",
            "app.apk",
            1024L,
            "b".repeat(64),
            now);
    assertTrue(check.hasUpdate());
    assertFalse(check.forceUpdate());

    MobileLatestReleasesView latest = new MobileLatestReleasesView(view, null);
    assertSame(view, latest.android());
    assertNull(latest.ios());

    MobilePackageDownloadPayload emptyPayload =
        new MobilePackageDownloadPayload("app.apk", "application/octet-stream", 0L, null, null);
    assertArrayEquals(new byte[0], emptyPayload.bytes());

    MobilePackageDownloadPayload payload =
        new MobilePackageDownloadPayload(
            "app.apk", "application/vnd.android.package-archive", 3L, "d".repeat(64), new byte[] {1, 2, 3});
    assertArrayEquals(new byte[] {1, 2, 3}, payload.bytes());
    assertEquals(64L * 1024L * 1024L, MobileReleaseModels.MAX_PACKAGE_BYTES);
    assertEquals("mobile-release", MobileReleaseModels.STORAGE_SOURCE_SERVICE_NAME);
  }

  @Test
  void remoteContractDeclaresExpectedMetadataAndIdempotentOperations() throws Exception {
    RemoteContract contract = MobileReleaseContract.class.getAnnotation(RemoteContract.class);
    assertNotNull(contract);
    assertEquals("mobile.release", contract.name());
    assertEquals("1", contract.version());

    Method checkUpdate =
        MobileReleaseContract.class.getMethod("checkUpdate", String.class, Long.class, String.class);
    RemoteOperation checkOp = checkUpdate.getAnnotation(RemoteOperation.class);
    assertNotNull(checkOp);
    assertTrue(checkOp.idempotent());

    Method latest = MobileReleaseContract.class.getMethod("getLatestPublishedReleases");
    RemoteOperation latestOp = latest.getAnnotation(RemoteOperation.class);
    assertNotNull(latestOp);
    assertTrue(latestOp.idempotent());
  }

  @Test
  void mobileReleaseViewDeclaresPlatformTableSchemaButtonsAndQueryContract() throws Exception {
    Schema viewSchema = MobileReleaseView.class.getAnnotation(Schema.class);
    assertNotNull(viewSchema);
    assertEquals("i18n:mobileReleases.title", viewSchema.title());

    ButtonDeclarations declarations =
        MobileReleaseView.class.getAnnotation(ButtonDeclarations.class);
    assertNotNull(declarations);
    List<ButtonDeclaration> buttons = Arrays.asList(declarations.value());
    assertEquals(5, buttons.size());
    assertEquals(
        List.of(
            PublicButtonKeys.ADD_KEY,
            PublicButtonKeys.EDIT_KEY,
            "publish",
            "deprecate",
            PublicButtonKeys.DELETE_KEY),
        buttons.stream().map(ButtonDeclaration::key).toList());
    assertTrue(
        buttons.stream().allMatch(btn -> "mobile.releases.manage".equals(btn.authority())));
    assertTrue(buttons.get(4).danger());

    TableQuery tableQuery = MobileReleaseView.class.getAnnotation(TableQuery.class);
    assertNotNull(tableQuery);
    assertEquals(TablePagination.MAX_PAGE_SIZE, tableQuery.maxPageSize());
    Set<String> queryFields =
        Arrays.stream(tableQuery.value()).map(QueryField::value).collect(Collectors.toSet());
    assertEquals(
        Set.of(
            "platform",
            "versionName",
            "buildNumber",
            "status",
            "forceUpdate",
            "latest",
            "minSupportedBuildNumber",
            "fileName",
            "publishedAt",
            "createdAt",
            "updatedAt"),
        queryFields);

    Field platformField = MobileReleaseView.class.getDeclaredField("platform");
    Schema platformSchema = platformField.getAnnotation(Schema.class);
    assertNotNull(platformSchema);
    assertEquals(List.of("ANDROID", "IOS"), Arrays.asList(platformSchema.allowableValues()));

    Field statusField = MobileReleaseView.class.getDeclaredField("status");
    Schema statusSchema = statusField.getAnnotation(Schema.class);
    assertNotNull(statusSchema);
    assertEquals(
        List.of("DRAFT", "PUBLISHED", "DEPRECATED"), Arrays.asList(statusSchema.allowableValues()));
  }
}
