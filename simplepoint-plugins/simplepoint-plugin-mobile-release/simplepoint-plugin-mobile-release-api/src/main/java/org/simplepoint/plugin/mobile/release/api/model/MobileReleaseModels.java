package org.simplepoint.plugin.mobile.release.api.model;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.springframework.core.annotation.Order;

/** Pure transportable DTO contracts for mobile app release management and client update checks. */
public final class MobileReleaseModels {

  /** Maximum supported mobile installer package size (64 MiB). */
  public static final long MAX_PACKAGE_BYTES = 64L * 1024L * 1024L;

  /** Object storage source service name owned by the mobile release domain. */
  public static final String STORAGE_SOURCE_SERVICE_NAME = "mobile-release";

  private MobileReleaseModels() {}

  /**
   * Release detail projection including whether this record is currently the highest published
   * build for its platform and its resolved effective download URL.
   *
   * @param id release identifier
   * @param platform target platform ({@code ANDROID} or {@code IOS})
   * @param versionName human-readable version string
   * @param buildNumber monotonic build number
   * @param status publication status
   * @param forceUpdate whether this release mandates immediate upgrade
   * @param minSupportedBuildNumber optional minimum build number below which update is forced
   * @param releaseNotes changelog or release notes
   * @param downloadUrl resolved effective download URL
   * @param storageObjectId optional object storage identifier for hosted packages
   * @param fileName package file name
   * @param fileSize package file size in bytes
   * @param sha256 lowercase SHA-256 hex checksum
   * @param latest true if this is the highest published buildNumber for its platform
   * @param publishedAt publication timestamp
   * @param publishedBy actor who published the release
   * @param createdAt creation timestamp
   * @param updatedAt last modification timestamp
   * @param createdBy actor who created the release
   * @param updatedBy actor who last modified the release
   * @param version optimistic locking version
   */
  @Schema(title = "i18n:mobileReleases.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = PublicButtonKeys.ADD_KEY,
        title = PublicButtonKeys.ADD_TITLE,
        icon = Icons.PLUS_CIRCLE,
        authority = "mobile.releases.manage",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = PublicButtonKeys.EDIT_KEY,
        title = PublicButtonKeys.EDIT_TITLE,
        icon = Icons.EDIT,
        color = "orange",
        authority = "mobile.releases.manage",
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "publish",
        title = "i18n:mobileReleases.action.publish",
        icon = "CheckCircleOutlined",
        color = "green",
        authority = "mobile.releases.manage",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = "deprecate",
        title = "i18n:mobileReleases.action.deprecate",
        icon = "StopOutlined",
        color = "orange",
        authority = "mobile.releases.manage",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1),
    @ButtonDeclaration(
        key = PublicButtonKeys.DELETE_KEY,
        title = PublicButtonKeys.DELETE_TITLE,
        icon = Icons.MINUS_CIRCLE,
        color = "danger",
        danger = true,
        authority = "mobile.releases.manage",
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1)
  })
  @TableQuery(
      value = {
        @QueryField("platform"),
        @QueryField("versionName"),
        @QueryField("buildNumber"),
        @QueryField("status"),
        @QueryField("forceUpdate"),
        @QueryField("latest"),
        @QueryField("minSupportedBuildNumber"),
        @QueryField("fileName"),
        @QueryField("publishedAt"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record MobileReleaseView(
      @Order(0)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:mobileReleases.field.platform",
              allowableValues = {"ANDROID", "IOS"},
              requiredMode = Schema.RequiredMode.REQUIRED,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String platform,
      @Order(2)
          @Schema(
              title = "i18n:mobileReleases.field.versionName",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String versionName,
      @Order(3)
          @Schema(
              title = "i18n:mobileReleases.field.buildNumber",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Long buildNumber,
      @Order(4)
          @Schema(
              title = "i18n:mobileReleases.field.status",
              allowableValues = {"DRAFT", "PUBLISHED", "DEPRECATED"},
              requiredMode = Schema.RequiredMode.REQUIRED,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String status,
      @Order(5)
          @Schema(
              title = "i18n:mobileReleases.field.forceUpdate",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean forceUpdate,
      @Order(6)
          @Schema(
              title = "i18n:mobileReleases.field.minSupportedBuildNumber",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long minSupportedBuildNumber,
      @Order(7)
          @Schema(
              title = "i18n:mobileReleases.field.releaseNotes",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String releaseNotes,
      @Order(8)
          @Schema(
              title = "i18n:mobileReleases.field.downloadUrl",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String downloadUrl,
      @Order(9)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String storageObjectId,
      @Order(10)
          @Schema(
              title = "i18n:mobileReleases.field.packageFile",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String fileName,
      @Order(11)
          @Schema(
              title = "i18n:mobileReleases.field.fileSize",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long fileSize,
      @Order(12)
          @Schema(
              title = "i18n:mobileReleases.field.sha256",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String sha256,
      @Order(13)
          @Schema(
              title = "i18n:mobileReleases.badge.latest",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean latest,
      @Order(14)
          @Schema(
              title = "i18n:mobileReleases.field.publishedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant publishedAt,
      @Order(15)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String publishedBy,
      @Order(16)
          @Schema(
              title = "i18n:tenant.resources.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant createdAt,
      @Order(17)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt,
      @Order(18)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String createdBy,
      @Order(19)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String updatedBy,
      @Order(20)
          @Schema(
              hidden = true,
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long version) {}

  /**
   * Paginated release listing view.
   *
   * @param content page items
   * @param page zero-based page index
   * @param size requested page size
   * @param totalElements total matching records
   * @param totalPages total available pages
   */
  public record MobileReleasePageView(
      List<MobileReleaseView> content,
      int page,
      int size,
      long totalElements,
      int totalPages) {

    /** Ensures immutable, non-null page content. */
    public MobileReleasePageView {
      content = content == null ? List.of() : List.copyOf(content);
    }
  }

  /**
   * Create or update command for a mobile app release.
   *
   * @param platform target platform ({@code ANDROID} or {@code IOS})
   * @param versionName human-readable version string
   * @param buildNumber monotonic build number
   * @param forceUpdate whether upgrade is mandatory
   * @param minSupportedBuildNumber optional minimum supported build number
   * @param releaseNotes release notes text
   * @param downloadUrl external or internal download URL
   * @param storageObjectId optional uploaded object storage identifier
   * @param fileName optional uploaded package file name
   * @param fileSize optional uploaded package file size in bytes
   * @param sha256 optional package SHA-256 hex digest
   * @param publishNow whether to publish immediately upon saving
   */
  public record MobileReleaseUpsertRequest(
      String platform,
      String versionName,
      Long buildNumber,
      Boolean forceUpdate,
      Long minSupportedBuildNumber,
      String releaseNotes,
      String downloadUrl,
      String storageObjectId,
      String fileName,
      Long fileSize,
      String sha256,
      Boolean publishNow) {}

  /**
   * Metadata returned after uploading an installer package into object storage.
   *
   * @param storageObjectId persisted storage object ID
   * @param fileName sanitized package file name
   * @param fileSize package size in bytes
   * @param sha256 computed lowercase SHA-256 hex checksum
   * @param contentType normalized MIME content type
   */
  public record MobileReleaseUploadResult(
      String storageObjectId,
      String fileName,
      long fileSize,
      String sha256,
      String contentType) {}

  /**
   * Client update check decision comparing the caller's build or version against the latest
   * published release for the requested platform.
   *
   * @param hasUpdate whether a newer published release is available
   * @param forceUpdate whether the client must upgrade immediately
   * @param platform normalized platform name
   * @param currentVersionName caller's current version name
   * @param currentBuildNumber caller's current build number
   * @param latestReleaseId latest published release identifier
   * @param latestVersionName latest published version name
   * @param latestBuildNumber latest published build number
   * @param minSupportedBuildNumber minimum supported build threshold
   * @param releaseNotes changelog of the latest published release
   * @param downloadUrl resolved effective download URL
   * @param fileName package file name
   * @param fileSize package file size in bytes
   * @param sha256 package SHA-256 checksum
   * @param publishedAt latest release publication timestamp
   */
  public record MobileReleaseUpdateCheckView(
      boolean hasUpdate,
      boolean forceUpdate,
      String platform,
      String currentVersionName,
      Long currentBuildNumber,
      String latestReleaseId,
      String latestVersionName,
      Long latestBuildNumber,
      Long minSupportedBuildNumber,
      String releaseNotes,
      String downloadUrl,
      String fileName,
      Long fileSize,
      String sha256,
      Instant publishedAt) {}

  /**
   * Latest published release summary across supported platforms.
   *
   * @param android latest published Android release, or {@code null} when none published
   * @param ios latest published iOS release, or {@code null} when none published
   */
  public record MobileLatestReleasesView(MobileReleaseView android, MobileReleaseView ios) {}

  /**
   * Binary package download payload streamed to authenticated mobile clients.
   *
   * @param fileName attachment file name
   * @param contentType HTTP MIME content type
   * @param fileSize content byte length
   * @param sha256 lowercase SHA-256 hex checksum
   * @param bytes binary package content
   */
  public record MobilePackageDownloadPayload(
      String fileName,
      String contentType,
      long fileSize,
      String sha256,
      byte[] bytes) {

    /** Ensures non-null package byte array. */
    public MobilePackageDownloadPayload {
      if (bytes == null) {
        bytes = new byte[0];
      }
    }
  }
}
