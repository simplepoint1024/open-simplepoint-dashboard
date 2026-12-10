package org.simplepoint.app.catalog.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.simplepoint.app.catalog.service.ApplicationBundleRebindService;
import org.simplepoint.app.catalog.service.ApplicationBundleService;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Bundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ExportSource;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Preview;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindPreview;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tenant-scoped export, dry-run preview, and atomic draft import endpoints for app bundles. */
@RestController
@RequestMapping("/applications")
@PreAuthorize(ApplicationWorkbenchResources.CAN_VIEW)
@Tag(name = "应用导出导入", description = "标准化通用应用定义 Bundle 协议")
public class ApplicationBundleController {

  private final ApplicationBundleService bundles;
  private final ApplicationBundleRebindService rebinds;

  /** Creates the application bundle HTTP controller. */
  public ApplicationBundleController(final ApplicationBundleService bundles) {
    this(bundles, null);
  }

  /** Creates the application bundle HTTP controller with same-application auto-rebind support. */
  @Autowired
  public ApplicationBundleController(
      final ApplicationBundleService bundles, final ApplicationBundleRebindService rebinds) {
    this.bundles = bundles;
    this.rebinds = rebinds;
  }

  /** Exports one tenant-owned application definition as a portable bundle JSON payload. */
  @GetMapping("/{id}/bundle")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_VIEW)
  @Operation(summary = "导出通用应用定义 Bundle")
  public Response<Bundle> exportBundle(
      @PathVariable("id") final String id,
      @RequestParam(name = "source", defaultValue = "DRAFT") final ExportSource source) {
    return Response.okay(bundles.exportBundle(id, source));
  }

  /** Validates an uploaded bundle on the server and returns a dry-run preview without writing. */
  @PostMapping("/bundles/preview")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_IMPORT_APPLICATION)
  @Operation(summary = "预检待导入的应用 Bundle")
  public Response<Preview> previewImport(@RequestBody final ImportCommand command) {
    return Response.okay(bundles.previewImport(command));
  }

  /** Atomically imports a validated bundle as a fresh draft application in the active tenant. */
  @PostMapping("/bundles/import")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_IMPORT_APPLICATION)
  @Operation(summary = "导入应用 Bundle 为全新草稿应用")
  public Response<ImportResult> importBundle(@RequestBody final ImportCommand command) {
    return Response.okay(bundles.importBundle(command));
  }

  /** Evaluates which same-application dependencies from a bundle are ready to auto-rebind. */
  @PostMapping("/{id}/bundles/rebind-preview")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_IMPORT_APPLICATION)
  @Operation(summary = "预检同应用自动重绑项")
  public Response<RebindPreview> previewRebind(
      @PathVariable("id") final String id, @RequestBody final RebindCommand command) {
    return Response.okay(rebinds.previewRebind(id, command == null ? null : command.bundle()));
  }

  /** Restores ready same-application navigation directories and form relations from a bundle. */
  @PostMapping("/{id}/bundles/rebind")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_IMPORT_APPLICATION)
  @Operation(summary = "执行同应用自动重绑")
  public Response<RebindResult> applyRebind(
      @PathVariable("id") final String id, @RequestBody final RebindCommand command) {
    return Response.okay(rebinds.applyRebind(id, command == null ? null : command.bundle()));
  }
}
