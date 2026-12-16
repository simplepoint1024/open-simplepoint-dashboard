package org.simplepoint.plugin.mobile.release.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.mobile.release.api.MobileReleaseException;
import org.simplepoint.plugin.mobile.release.api.entity.MobileAppReleaseEntity;

class MobileReleaseVersionComparatorTest {

  @Test
  void comparesNumericDotSeparatedSemVerAccurately() {
    assertTrue(MobileReleaseVersionComparator.compareSemVer("1.10.0", "1.2.0") > 0);
    assertTrue(MobileReleaseVersionComparator.compareSemVer("2.0.0", "1.9.9") > 0);
    assertEquals(0, MobileReleaseVersionComparator.compareSemVer("1.2", "1.2.0"));
    assertEquals(0, MobileReleaseVersionComparator.compareSemVer("v1.2.3+45", "V1.2.3+99"));
    assertTrue(MobileReleaseVersionComparator.compareSemVer("1.2.3", "1.2.3-beta.1") > 0);
    assertTrue(MobileReleaseVersionComparator.compareSemVer("1.2.3-beta.1", "1.2.3") < 0);
    assertTrue(MobileReleaseVersionComparator.compareSemVer("1.2.3-rc.1", "1.2.3-beta.1") > 0);
    assertEquals(0, MobileReleaseVersionComparator.compareSemVer(null, "0"));
    assertTrue(MobileReleaseVersionComparator.compareSemVer("1.0.beta", "1.0.alpha") > 0);
    assertEquals(
        0,
        MobileReleaseVersionComparator.compareSemVer(
            "9999999999999999999999999", "9999999999999999999999999"));
  }

  @Test
  void validatesPlatformAndStatusCaseInsensitively() {
    assertEquals("ANDROID", MobileReleaseVersionComparator.normalizePlatform(" android "));
    assertEquals("IOS", MobileReleaseVersionComparator.normalizePlatform("iOs"));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.normalizePlatform("   "));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.normalizePlatform("HARMONY"));

    assertEquals("DRAFT", MobileReleaseVersionComparator.normalizeStatus("draft"));
    assertEquals("PUBLISHED", MobileReleaseVersionComparator.normalizeStatus("PUBLISHED"));
    assertEquals("DEPRECATED", MobileReleaseVersionComparator.normalizeStatus(" deprecated "));
    assertThrows(
        MobileReleaseException.class, () -> MobileReleaseVersionComparator.normalizeStatus(""));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.normalizeStatus("ARCHIVED"));
  }

  @Test
  void enforcesDownloadUrlSchemeAndPathSafety() {
    assertNull(MobileReleaseVersionComparator.validateDownloadUrl("   "));
    assertEquals(
        "https://apps.apple.com/cn/app/id123456",
        MobileReleaseVersionComparator.validateDownloadUrl(
            " https://apps.apple.com/cn/app/id123456 "));
    assertEquals(
        "http://dl.example.com/simplepoint.apk",
        MobileReleaseVersionComparator.validateDownloadUrl("http://dl.example.com/simplepoint.apk"));
    assertEquals(
        "/common/mobile-releases/rel-1/download",
        MobileReleaseVersionComparator.validateDownloadUrl("/common/mobile-releases/rel-1/download"));

    for (String unsafe :
        new String[] {
          "javascript:alert(1)",
          "JAVASCRIPT:void(0)",
          "data:text/html,<script>alert(1)</script>",
          "file:///etc/passwd",
          "ftp://files.example.com/app.apk",
          "https:///missing-host",
          "https://bad host/app.apk",
          "https://bad\n.example.com/app.apk",
          "not a uri :::",
          "/other/path/download",
          "/common/mobile-releases/../secret/download",
          "/common/mobile-releases//evil/download",
          "/common/mobile-releases/rel\\evil/download",
          "https://example.com/" + "a".repeat(1024)
        }) {
      MobileReleaseException ex =
          assertThrows(
              MobileReleaseException.class,
              () -> MobileReleaseVersionComparator.validateDownloadUrl(unsafe),
              "Expected rejection for URL: " + unsafe);
      assertEquals(400, ex.httpStatus());
      assertEquals("MOBILE_RELEASE_INVALID_DOWNLOAD_URL", ex.code());
    }
  }

  @Test
  void sanitizesPackageFileNamesAndComputesSha256() {
    assertEquals(
        "simplepoint-1.0.0.apk",
        MobileReleaseVersionComparator.sanitizePackageFileName("/tmp/build/simplepoint-1.0.0.apk"));
    assertEquals(
        "simplepoint-1.0.0.IPA",
        MobileReleaseVersionComparator.sanitizePackageFileName("C:\\dist\\simplepoint-1.0.0.IPA"));
    assertEquals(
        "simplepoint.aab",
        MobileReleaseVersionComparator.sanitizePackageFileName("simplepoint.aab"));

    assertEquals(
        MobileReleaseVersionComparator.APK_MEDIA_TYPE,
        MobileReleaseVersionComparator.contentTypeForFileName("app.APK"));
    assertEquals(
        MobileReleaseVersionComparator.OCTET_STREAM_MEDIA_TYPE,
        MobileReleaseVersionComparator.contentTypeForFileName("app.ipa"));
    assertEquals(
        MobileReleaseVersionComparator.OCTET_STREAM_MEDIA_TYPE,
        MobileReleaseVersionComparator.contentTypeForFileName(null));

    for (String invalid :
        new String[] {
          null,
          "   ",
          "bad\nname.apk",
          ".apk",
          "noextension",
          "malware.exe",
          "archive.zip",
          "..evil.apk",
          "a".repeat(252) + ".apk"
        }) {
      assertThrows(
          MobileReleaseException.class,
          () -> MobileReleaseVersionComparator.sanitizePackageFileName(invalid),
          "Expected rejection for file name: " + invalid);
    }

    String sha =
        MobileReleaseVersionComparator.sha256Hex("hello-apk".getBytes(StandardCharsets.UTF_8));
    assertEquals(64, sha.length());
    assertEquals(sha, MobileReleaseVersionComparator.normalizeOptionalSha256(sha.toUpperCase()));
    assertNull(MobileReleaseVersionComparator.normalizeOptionalSha256("  "));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.normalizeOptionalSha256("not-a-sha"));
  }

  @Test
  void validatesScalarFieldsAndEffectiveDownloadUrl() {
    assertEquals("1.0.0", MobileReleaseVersionComparator.validateVersionName(" 1.0.0 "));
    assertThrows(
        MobileReleaseException.class, () -> MobileReleaseVersionComparator.validateVersionName(""));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateVersionName("1.0\n0"));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateVersionName("1".repeat(65)));

    assertEquals(10L, MobileReleaseVersionComparator.validateBuildNumber(10L));
    assertThrows(
        MobileReleaseException.class, () -> MobileReleaseVersionComparator.validateBuildNumber(null));
    assertThrows(
        MobileReleaseException.class, () -> MobileReleaseVersionComparator.validateBuildNumber(0L));

    assertNull(MobileReleaseVersionComparator.validateMinSupportedBuildNumber(null, 10L));
    assertEquals(5L, MobileReleaseVersionComparator.validateMinSupportedBuildNumber(5L, 10L));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateMinSupportedBuildNumber(0L, 10L));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateMinSupportedBuildNumber(11L, 10L));

    assertNull(MobileReleaseVersionComparator.validateReleaseNotes("   "));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateReleaseNotes("x".repeat(16_001)));

    assertNull(MobileReleaseVersionComparator.validateStorageObjectId(" "));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateStorageObjectId("x".repeat(65)));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateStorageObjectId("obj\u0000id"));

    assertNull(MobileReleaseVersionComparator.sanitizeOptionalFileName(" "));
    assertEquals("app.apk", MobileReleaseVersionComparator.sanitizeOptionalFileName(" app.apk "));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.sanitizeOptionalFileName("../app.apk"));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.sanitizeOptionalFileName("sub/app.apk"));

    assertNull(MobileReleaseVersionComparator.validateOptionalFileSize(null));
    assertEquals(0L, MobileReleaseVersionComparator.validateOptionalFileSize(0L));
    assertThrows(
        MobileReleaseException.class,
        () -> MobileReleaseVersionComparator.validateOptionalFileSize(-1L));

    MobileAppReleaseEntity entity = new MobileAppReleaseEntity();
    entity.setId("rel-9");
    assertNull(MobileReleaseVersionComparator.resolveEffectiveDownloadUrl(entity));
    entity.setStorageObjectId("obj-9");
    assertEquals(
        "/common/mobile-releases/rel-9/download",
        MobileReleaseVersionComparator.resolveEffectiveDownloadUrl(entity));
    entity.setDownloadUrl("https://cdn.example.com/rel-9.apk");
    assertEquals(
        "https://cdn.example.com/rel-9.apk",
        MobileReleaseVersionComparator.resolveEffectiveDownloadUrl(entity));
  }
}
