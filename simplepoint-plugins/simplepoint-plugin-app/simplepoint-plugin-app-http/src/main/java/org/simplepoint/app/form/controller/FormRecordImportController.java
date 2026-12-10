package org.simplepoint.app.form.controller;

import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.simplepoint.plugin.app.form.api.service.FormRecordImportService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Page-bound import transport. Row and field policy are checked by the owning form service. */
@RestController
@RequestMapping("/runtime/applications/{applicationId}/pages/{pageId}/records/import")
@PreAuthorize("isAuthenticated()")
public class FormRecordImportController {
  private final FormRecordImportService imports;

  /** Creates the form record import controller. */
  public FormRecordImportController(FormRecordImportService imports) {
    this.imports = imports;
  }

  /** Returns the authorized import column template and row limit for the page. */
  @GetMapping
  public Response<FormRecordImport.Template> template(
      @PathVariable("applicationId") String app, @PathVariable("pageId") String page) {
    return Response.okay(imports.template(app, page));
  }

  /** Validates and previews an import batch without creating records. */
  @PostMapping("/preview")
  public Response<List<FormRecordImport.Result>> preview(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestBody FormRecordImport.Batch batch) {
    return Response.okay(imports.preview(app, page, batch));
  }

  /** Validates and imports a batch of draft records into the page. */
  @PostMapping
  public Response<List<FormRecordImport.Result>> create(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestBody FormRecordImport.Batch batch) {
    return Response.okay(imports.create(app, page, batch));
  }
}
