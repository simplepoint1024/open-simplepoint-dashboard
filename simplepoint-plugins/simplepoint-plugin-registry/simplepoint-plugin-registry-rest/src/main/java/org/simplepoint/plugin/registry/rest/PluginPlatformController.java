package org.simplepoint.plugin.registry.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodePackageBuildRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCatalogView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginHealthResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginLifecycleAuditView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterRemotePluginRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginActionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UpgradePluginRequest;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Platform-level governance REST endpoints for uploading {@code .sppkg} archives, registering
 * Tier 2 remote plugins and Tier 3 low-code packs, enabling/disabling/uninstalling plugins,
 * checking remote health, and inspecting lifecycle audit trails.
 */
@RestController
@RequestMapping("/plugins/platform")
@PreAuthorize("isAuthenticated()")
@Tag(name = "平台插件治理中心", description = "平台级插件包校验安装、启停、升级、远程健康探针与审计治理")
public class PluginPlatformController {

  private final PluginManagementService managementService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the platform governance controller without a schema provider (test helper).
   *
   * @param managementService owning plugin management service
   */
  public PluginPlatformController(final PluginManagementService managementService) {
    this(managementService, null);
  }

  /**
   * Creates the platform governance controller backed by the plugin management domain service and
   * optional platform table schema provider.
   *
   * @param managementService owning plugin management service
   * @param detailsProvider optional platform table schema generator provider
   */
  @Autowired
  public PluginPlatformController(
      final PluginManagementService managementService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.managementService = managementService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Lists all plugins registered in the platform catalog with optional filters. */
  @GetMapping("/catalog")
  @Operation(summary = "查询平台插件目录")
  public Response<List<PluginCatalogView>> listCatalog(
      @RequestParam(value = "tier", required = false) final PluginTier tier,
      @RequestParam(value = "status", required = false) final PlatformPluginStatus status,
      @RequestParam(value = "keyword", required = false) final String keyword) {
    return Response.okay(managementService.listCatalog(tier, status, keyword));
  }

  /** Queries platform plugins using the platform table pagination, filtering, and sort contract. */
  @GetMapping("/catalog/page")
  @Operation(summary = "按平台表格契约分页查询平台插件目录")
  public Response<Page<PluginCatalogView>> catalogPage(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        managementService.queryCatalogPage(filters, pageable), PluginCatalogView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for the platform catalog. */
  @GetMapping({"/catalog/schema", "/catalog/page/schema"})
  @Operation(summary = "查询平台插件目录表格结构与操作权限")
  public Response<Map<String, Object>> catalogSchema() {
    PluginCapabilitiesView caps = managementService.capabilities();
    if (!caps.canViewPlatform()) {
      throw new AccessDeniedException("缺少平台级插件治理查看权限");
    }
    return Response.okay(
        PluginTableSchemaSupport.schema(
            schemas, PluginCatalogView.class, button -> caps.canManagePlatform()));
  }

  /** Retrieves complete platform metadata, release history, and indexed extensions for one plugin. */
  @GetMapping("/catalog/{pluginId}")
  @Operation(summary = "查询插件详情与扩展点索引")
  public Response<PluginCatalogView> getCatalogDetail(
      @PathVariable("pluginId") final String pluginId) {
    return Response.okay(managementService.getCatalogDetail(pluginId));
  }

  /** Uploads, verifies, and installs or upgrades a plugin from a {@code .sppkg} ZIP package. */
  @PostMapping(value = "/packages/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "上传并校验 .sppkg 插件包")
  public Response<PluginCatalogView> uploadPackage(
      @RequestParam("file") final MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new PluginRegistryException(
          400, "PLUGIN_PACKAGE_EMPTY", "plugin.error.packageEmpty", "上传的插件包文件不能为空");
    }
    try {
      return Response.okay(
          managementService.uploadPackage(file.getOriginalFilename(), file.getBytes()));
    } catch (IOException ex) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_PACKAGE_READ_FAILED",
          "plugin.error.packageReadFailed",
          "读取上传的插件包内容失败",
          ex);
    }
  }

  /** Registers a Tier 2 remote extension service with SSRF endpoint enforcement. */
  @PostMapping("/remote")
  @Operation(summary = "注册 Tier 2 远程进程外插件")
  public Response<PluginCatalogView> registerRemotePlugin(
      @RequestBody final RegisterRemotePluginRequest request) {
    return Response.okay(managementService.registerRemotePlugin(request));
  }

  /** Registers a platform-wide Tier 3 declarative low-code extension pack. */
  @PostMapping("/lowcode")
  @Operation(summary = "注册平台级 Tier 3 低代码扩展包")
  public Response<PluginCatalogView> registerLowCodeExtension(
      @RequestBody final RegisterLowCodeExtensionRequest request) {
    return Response.okay(managementService.registerLowCodeExtension(request));
  }

  /** Previews and validates a platform-scoped Tier 3 low-code {@code .sppkg} manifest in real time. */
  @PostMapping("/lowcode/preview-manifest")
  @Operation(summary = "实时预览并校验平台级 Tier 3 低代码插件清单")
  public Response<LowCodeManifestPreviewResponse> previewPlatformLowCodePackage(
      @RequestBody final LowCodePackageBuildRequest request) {
    return Response.okay(managementService.previewPlatformLowCodePackage(request));
  }

  /** Builds, self-verifies, and downloads a deterministic platform-scoped {@code .sppkg} archive. */
  @PostMapping("/lowcode/package")
  @Operation(summary = "在线打包下载平台级 Tier 3 .sppkg 插件包")
  public ResponseEntity<byte[]> buildPlatformLowCodePackage(
      @RequestBody final LowCodePackageBuildRequest request) {
    BuiltPluginPackage built = managementService.buildPlatformLowCodePackage(request);
    ContentDisposition disposition =
        ContentDisposition.attachment().filename(built.filename()).build();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType("application/zip"))
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .header("X-Plugin-Package-Sha256", built.sha256())
        .body(built.content());
  }

  /** Rolls an existing plugin forward to a newer semantic version. */
  @PostMapping("/{pluginId}/upgrade")
  @Operation(summary = "升级插件版本")
  public Response<PluginCatalogView> upgradePlugin(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody final UpgradePluginRequest request) {
    return Response.okay(managementService.upgradePlugin(pluginId, request));
  }

  /** Enables a plugin at platform scope so eligible tenants can install it. */
  @PostMapping("/{pluginId}/enable")
  @Operation(summary = "平台级启用插件")
  public Response<PluginCatalogView> enablePlatformPlugin(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody(required = false) final TenantPluginActionRequest request) {
    return Response.okay(
        managementService.enablePlatformPlugin(
            pluginId, request == null ? null : request.reason()));
  }

  /** Disables a plugin at platform scope, blocking new activations and extension discovery. */
  @PostMapping("/{pluginId}/disable")
  @Operation(summary = "平台级停用插件")
  public Response<PluginCatalogView> disablePlatformPlugin(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody(required = false) final TenantPluginActionRequest request) {
    return Response.okay(
        managementService.disablePlatformPlugin(
            pluginId, request == null ? null : request.reason()));
  }

  /** Evaluates active tenant usages and blocking guards before platform-level uninstall. */
  @GetMapping("/{pluginId}/uninstall-preflight")
  @Operation(summary = "平台级卸载影响面预检")
  public Response<PluginPreflightResult> preflightUninstallPlatformPlugin(
      @PathVariable("pluginId") final String pluginId) {
    return Response.okay(managementService.preflightUninstallPlatformPlugin(pluginId));
  }

  /** Soft-uninstalls a disabled or installed plugin at platform scope. */
  @PostMapping("/{pluginId}/uninstall")
  @Operation(summary = "平台级软卸载插件")
  public Response<PluginCatalogView> uninstallPlatformPlugin(
      @PathVariable("pluginId") final String pluginId,
      @RequestBody(required = false) final TenantPluginActionRequest request) {
    return Response.okay(
        managementService.uninstallPlatformPlugin(
            pluginId, request == null ? null : request.reason()));
  }

  /** Runs a bounded health probe against a Tier 2 remote plugin or inspects local runtime status. */
  @GetMapping("/{pluginId}/health")
  @Operation(summary = "探测插件运行健康状态")
  public Response<PluginHealthResult> checkRemoteHealth(
      @PathVariable("pluginId") final String pluginId) {
    return Response.okay(managementService.checkRemoteHealth(pluginId));
  }

  /** Lists immutable lifecycle audit logs optionally filtered by plugin ID or tenant ID. */
  @GetMapping("/audits")
  @Operation(summary = "查询插件全生命周期审计日志")
  public Response<List<PluginLifecycleAuditView>> listAudits(
      @RequestParam(value = "pluginId", required = false) final String pluginId,
      @RequestParam(value = "tenantId", required = false) final String tenantId) {
    return Response.okay(managementService.listAudits(pluginId, tenantId));
  }

  /** Queries lifecycle audit logs with database-level pagination, filtering, and sorting. */
  @GetMapping("/audits/page")
  @Operation(summary = "按平台表格契约分页查询插件生命周期审计日志")
  public Response<Page<PluginLifecycleAuditView>> auditsPage(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        managementService.queryAuditsPage(filters, pageable), PluginLifecycleAuditView.class);
  }

  /** Returns the platform table schema for plugin lifecycle audit logs. */
  @GetMapping({"/audits/schema", "/audits/page/schema"})
  @Operation(summary = "查询插件审计日志表格结构")
  public Response<Map<String, Object>> auditsSchema() {
    PluginCapabilitiesView caps = managementService.capabilities();
    if (!caps.canViewAudits()) {
      throw new AccessDeniedException("缺少平台级插件审计查看权限");
    }
    return Response.okay(
        PluginTableSchemaSupport.schema(schemas, PluginLifecycleAuditView.class, button -> false));
  }

  /** Explicitly triggers idempotent synchronization of built-in Tier 1 plugin contributors. */
  @PostMapping("/sync-builtin")
  @Operation(summary = "同步内置原生插件目录")
  public Response<List<PluginCatalogView>> syncBuiltInCatalog() {
    managementService.syncBuiltInCatalog();
    return Response.okay(managementService.listCatalog(null, null, null));
  }
}
