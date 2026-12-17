package org.simplepoint.plugin.mobile.release.api.service;

import java.util.Map;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobilePackageDownloadPayload;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleasePageView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUploadResult;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpsertRequest;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Domain service managing mobile application releases, package uploads, and update checks. */
public interface MobileReleaseService {

  /**
   * Lists active releases with optional filtering and pagination.
   *
   * @param platform optional platform filter
   * @param status optional status filter
   * @param keyword optional search keyword matching version, build number, file name, or notes
   * @param page zero-based page number
   * @param size requested page size
   * @return paginated release views
   */
  MobileReleasePageView list(String platform, String status, String keyword, int page, int size);

  /**
   * Queries active releases using the standard platform table filter, sort, and paging contract.
   *
   * @param filters structured or operator-encoded query parameters
   * @param pageable requested page index, page size, and sort directives
   * @return paginated release views
   */
  Page<MobileReleaseView> queryPage(Map<String, String> filters, Pageable pageable);

  /**
   * Reads a single active release by identifier.
   *
   * @param id release identifier
   * @return release view
   */
  MobileReleaseView getById(String id);

  /**
   * Returns the current highest-build published release for each mobile platform.
   *
   * @return latest published releases for Android and iOS
   */
  MobileLatestReleasesView getLatestPublishedReleases();

  /**
   * Creates a new mobile application release.
   *
   * @param request release attributes
   * @return created release view
   */
  MobileReleaseView create(MobileReleaseUpsertRequest request);

  /**
   * Updates an existing active mobile application release.
   *
   * @param id release identifier
   * @param request updated release attributes
   * @return updated release view
   */
  MobileReleaseView update(String id, MobileReleaseUpsertRequest request);

  /**
   * Publishes an active release so mobile clients can discover and download it.
   *
   * @param id release identifier
   * @return published release view
   */
  MobileReleaseView publish(String id);

  /**
   * Marks an active release as deprecated, removing it from latest update checks.
   *
   * @param id release identifier
   * @return deprecated release view
   */
  MobileReleaseView deprecate(String id);

  /**
   * Soft-deletes an active release.
   *
   * @param id release identifier
   */
  void delete(String id);

  /**
   * Checks whether a newer published release is available for a mobile client.
   *
   * @param platform client platform ({@code ANDROID} or {@code IOS})
   * @param currentBuildNumber caller's current monotonic build number, if available
   * @param currentVersionName caller's current version string, used as fallback when build number
   *     is absent
   * @return update check decision and latest release metadata
   */
  MobileReleaseUpdateCheckView checkUpdate(
      String platform, Long currentBuildNumber, String currentVersionName);

  /**
   * Downloads the hosted installer package for a published release.
   *
   * @param id release identifier
   * @return package bytes and HTTP headers metadata
   */
  MobilePackageDownloadPayload downloadPublishedPackage(String id);

  /**
   * Validates and uploads a mobile installer package ({@code .apk}, {@code .aab}, or {@code .ipa})
   * to object storage and returns its checksum and object reference.
   *
   * @param fileName original file name
   * @param contentType client-declared MIME content type
   * @param bytes raw package bytes
   * @return uploaded package metadata
   */
  MobileReleaseUploadResult uploadPackage(String fileName, String contentType, byte[] bytes);
}
