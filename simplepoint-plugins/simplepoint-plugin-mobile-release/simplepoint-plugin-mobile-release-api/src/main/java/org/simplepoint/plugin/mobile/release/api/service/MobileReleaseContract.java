package org.simplepoint.plugin.mobile.release.api.service;

import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract exposing mobile app update checks and latest published release
 * discovery across modules and services.
 */
@RemoteContract(name = "mobile.release", version = "1")
public interface MobileReleaseContract {

  /**
   * Checks whether a newer published release exists for the specified platform and client version.
   *
   * @param platform target mobile platform ({@code ANDROID} or {@code IOS})
   * @param currentBuildNumber caller's current monotonic build number, if present
   * @param currentVersionName caller's current version string
   * @return update check decision
   */
  @RemoteOperation(idempotent = true)
  MobileReleaseUpdateCheckView checkUpdate(
      String platform, Long currentBuildNumber, String currentVersionName);

  /**
   * Returns the highest-build published release for each supported mobile platform.
   *
   * @return latest published releases for Android and iOS
   */
  @RemoteOperation(idempotent = true)
  MobileLatestReleasesView getLatestPublishedReleases();
}
