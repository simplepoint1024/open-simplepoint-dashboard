package org.simplepoint.plugin.mobile.release.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseService;

class MobileReleaseContractImplTest {

  @Test
  void delegatesCheckUpdateAndLatestPublishedReleasesToDomainService() {
    MobileReleaseService service = mock(MobileReleaseService.class);
    MobileReleaseContractImpl contract = new MobileReleaseContractImpl(service);

    MobileReleaseUpdateCheckView check =
        new MobileReleaseUpdateCheckView(
            true, false, "ANDROID", "1.0.0", 100L, "rel-2", "1.1.0", 200L, null, "notes",
            "/common/mobile-releases/rel-2/download", "app.apk", 1024L, null, null);
    MobileLatestReleasesView latest = new MobileLatestReleasesView(null, null);

    when(service.checkUpdate("ANDROID", 100L, "1.0.0")).thenReturn(check);
    when(service.getLatestPublishedReleases()).thenReturn(latest);

    assertSame(check, contract.checkUpdate("ANDROID", 100L, "1.0.0"));
    assertSame(latest, contract.getLatestPublishedReleases());
    verify(service).checkUpdate("ANDROID", 100L, "1.0.0");
    verify(service).getLatestPublishedReleases();
  }
}
