package org.simplepoint.plugin.mobile.release.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobilePackageDownloadPayload;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpdateCheckView;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated mobile client REST controller for checking app updates and downloading published
 * installer packages, mounted under {@code /common/mobile-releases}.
 */
@RestController
@RequestMapping("/mobile-releases")
@Tag(name = "移动客户端更新检查", description = "移动应用检查最新版本更新及下载已发布安装包")
public class MobileReleaseClientController {

  private static final MediaType APK_MEDIA_TYPE =
      MediaType.parseMediaType("application/vnd.android.package-archive");

  private final MobileReleaseService service;

  /**
   * Creates the mobile release client controller backed by the owning domain service.
   *
   * @param service mobile release domain service
   */
  public MobileReleaseClientController(final MobileReleaseService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  /** Checks whether a newer published mobile release is available for the caller. */
  @GetMapping("/check")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "检查移动应用是否有可用更新")
  public Response<MobileReleaseUpdateCheckView> checkUpdate(
      @RequestParam("platform") final String platform,
      @RequestParam(name = "buildNumber", required = false) final Long buildNumber,
      @RequestParam(name = "versionName", required = false) final String versionName) {
    return Response.okay(service.checkUpdate(platform, buildNumber, versionName));
  }

  /** Streams a hosted installer package for a published mobile release. */
  @GetMapping("/{id}/download")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "下载已发布移动应用安装包")
  public ResponseEntity<byte[]> download(@PathVariable("id") final String id) {
    MobilePackageDownloadPayload payload = service.downloadPublishedPackage(id);
    byte[] bytes = payload.bytes();
    String fileName =
        payload.fileName() == null || payload.fileName().isBlank()
            ? "app-release.bin"
            : payload.fileName();
    MediaType mediaType =
        fileName.toLowerCase(Locale.ROOT).endsWith(".apk")
            ? APK_MEDIA_TYPE
            : MediaType.APPLICATION_OCTET_STREAM;
    ContentDisposition disposition =
        isPrintableAscii(fileName)
            ? ContentDisposition.attachment().filename(fileName).build()
            : ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build();
    ResponseEntity.BodyBuilder builder =
        ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header("X-Content-Type-Options", "nosniff")
            .contentType(mediaType)
            .contentLength(bytes.length);
    if (payload.sha256() != null && !payload.sha256().isBlank()) {
      builder.header("X-Content-SHA256", payload.sha256());
    }
    return builder.body(bytes);
  }

  private static boolean isPrintableAscii(final String value) {
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch < 0x20 || ch > 0x7E || ch == '"' || ch == '\\') {
        return false;
      }
    }
    return true;
  }
}
