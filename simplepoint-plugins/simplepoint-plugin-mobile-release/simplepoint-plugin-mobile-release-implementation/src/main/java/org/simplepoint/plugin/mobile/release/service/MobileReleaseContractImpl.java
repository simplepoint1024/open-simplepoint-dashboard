package org.simplepoint.plugin.mobile.release.service;

import java.util.Objects;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseContract;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseService;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

/**
 * Sole remote contract provider exposing mobile release update checks and latest published
 * metadata over the platform service router.
 */
@Service
@RemoteProvider
public class MobileReleaseContractImpl implements MobileReleaseContract {

  private final MobileReleaseService mobileReleaseService;

  /**
   * Creates the mobile release remote contract provider backed by the domain service.
   *
   * @param mobileReleaseService owning mobile release service
   */
  public MobileReleaseContractImpl(final MobileReleaseService mobileReleaseService) {
    this.mobileReleaseService =
        Objects.requireNonNull(mobileReleaseService, "mobileReleaseService must not be null");
  }

  @Override
  public MobileReleaseUpdateCheckView checkUpdate(
      final String platform, final Long currentBuildNumber, final String currentVersionName) {
    return mobileReleaseService.checkUpdate(platform, currentBuildNumber, currentVersionName);
  }

  @Override
  public MobileLatestReleasesView getLatestPublishedReleases() {
    return mobileReleaseService.getLatestPublishedReleases();
  }
}
