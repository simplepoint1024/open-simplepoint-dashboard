package org.simplepoint.plugin.mobile.release.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.mobile.release.api.MobileReleaseException;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileLatestReleasesView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleasePageView;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUploadResult;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseUpsertRequest;
import org.simplepoint.plugin.mobile.release.api.model.MobileReleaseModels.MobileReleaseView;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * System-administrator REST controller for managing Android and iOS mobile application releases,
 * mounted under {@code /common/system/mobile-releases}.
 */
@RestController
@RequestMapping("/system/mobile-releases")
@PreAuthorize("isAuthenticated()")
@Tag(name = "移动应用版本管理", description = "系统级 Android/iOS 版本发布、安装包上传与强制更新管理")
public class MobileReleaseAdminController {

  private final MobileReleaseService service;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the mobile release admin controller backed by the owning domain service.
   *
   * @param service mobile release domain service
   */
  public MobileReleaseAdminController(final MobileReleaseService service) {
    this(service, null);
  }

  /**
   * Creates the mobile release admin controller with optional schema generation support.
   *
   * @param service mobile release domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public MobileReleaseAdminController(
      final MobileReleaseService service,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Lists active mobile releases with optional platform, status, keyword, and pagination filters. */
  @GetMapping
  @Operation(summary = "分页查询移动应用版本列表")
  public Response<MobileReleasePageView> list(
      @RequestParam(name = "platform", required = false) final String platform,
      @RequestParam(name = "status", required = false) final String status,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(service.list(platform, status, keyword, page, size));
  }

  /** Queries active mobile releases using the standard platform table query contract. */
  @GetMapping("/page")
  @Operation(summary = "按平台表格契约分页查询移动应用版本")
  public Response<Page<MobileReleaseView>> queryPage(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.okay(service.queryPage(filters, pageable));
  }

  /** Returns the platform table schema and permission-filtered buttons for mobile releases. */
  @GetMapping("/page/schema")
  @Operation(summary = "获取移动应用版本表格结构与权限按钮")
  public Response<Map<String, Object>> pageSchema() {
    AuthorizationContext context = requireViewAccess();
    return Response.okay(schemas.schema(MobileReleaseView.class, context));
  }

  /** Returns the current highest-build published release for Android and iOS. */
  @GetMapping("/latest")
  @Operation(summary = "查询 Android 与 iOS 当前最新已发布版本")
  public Response<MobileLatestReleasesView> latest() {
    return Response.okay(service.getLatestPublishedReleases());
  }

  /** Reads details of a single active mobile release. */
  @GetMapping("/{id}")
  @Operation(summary = "查询单个移动应用版本详情")
  public Response<MobileReleaseView> getById(@PathVariable("id") final String id) {
    return Response.okay(service.getById(id));
  }

  /** Creates a new mobile release in DRAFT or PUBLISHED state. */
  @PostMapping
  @Operation(summary = "新建移动应用版本")
  public Response<MobileReleaseView> create(
      @RequestBody final MobileReleaseUpsertRequest request) {
    return Response.okay(service.create(request));
  }

  /** Updates an existing active mobile release. */
  @PutMapping("/{id}")
  @Operation(summary = "更新移动应用版本")
  public Response<MobileReleaseView> update(
      @PathVariable("id") final String id,
      @RequestBody final MobileReleaseUpsertRequest request) {
    return Response.okay(service.update(id, request));
  }

  /** Publishes an active mobile release so clients can discover and download it. */
  @PostMapping("/{id}/publish")
  @Operation(summary = "发布移动应用版本")
  public Response<MobileReleaseView> publish(@PathVariable("id") final String id) {
    return Response.okay(service.publish(id));
  }

  /** Deprecates an active mobile release so it is excluded from latest update checks. */
  @PostMapping("/{id}/deprecate")
  @Operation(summary = "下线废弃移动应用版本")
  public Response<MobileReleaseView> deprecate(@PathVariable("id") final String id) {
    return Response.okay(service.deprecate(id));
  }

  /** Soft-deletes an active mobile release. */
  @DeleteMapping("/{id}")
  @Operation(summary = "删除移动应用版本")
  public Response<Void> delete(@PathVariable("id") final String id) {
    service.delete(id);
    return Response.okay(null);
  }

  /** Uploads a mobile installer package ({@code .apk}, {@code .aab}, or {@code .ipa}) to storage. */
  @PostMapping(value = "/upload-package", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "上传移动客户端安装包")
  public Response<MobileReleaseUploadResult> uploadPackage(
      @RequestParam("file") final MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_EMPTY_FILE",
          "mobileRelease.error.invalidFile",
          "上传的安装包不能为空");
    }
    if (file.getSize() > MobileReleaseModels.MAX_PACKAGE_BYTES) {
      throw new MobileReleaseException(
          413,
          "MOBILE_RELEASE_FILE_TOO_LARGE",
          "mobileRelease.error.fileTooLarge",
          "安装包大小不能超过 64 MiB");
    }
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException ex) {
      throw new MobileReleaseException(
          400,
          "MOBILE_RELEASE_FILE_READ_FAILED",
          "mobileRelease.error.fileReadFailed",
          "读取上传安装包内容失败",
          ex);
    }
    return Response.okay(
        service.uploadPackage(file.getOriginalFilename(), file.getContentType(), bytes));
  }

  private static AuthorizationContext requireViewAccess() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null
        || context.getUserId() == null
        || context.getUserId().isBlank()
        || context.getScopeType() != AuthorizationScopeType.SYSTEM) {
      throw new AccessDeniedException("仅系统工作台允许访问移动端发版管理");
    }
    boolean allowed =
        AuthorizationScopeGuards.isSystemAdministrator(context)
            || context.hasResource("mobile.releases.manage")
            || context.hasResource("mobile.releases.view");
    if (!allowed) {
      throw new AccessDeniedException("缺少移动应用版本查看权限: mobile.releases.view");
    }
    return context;
  }
}
