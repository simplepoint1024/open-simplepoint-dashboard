package org.simplepoint.app.form.controller;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.simplepoint.plugin.app.form.api.service.FormRecordImportService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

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

  /** Downloads a standards-compliant .xlsx import template workbook for authorized writable fields. */
  @GetMapping(value = "/template.xlsx", produces = FormRecordImport.XLSX_CONTENT_TYPE)
  public ResponseEntity<byte[]> templateWorkbook(
      @PathVariable("applicationId") String app, @PathVariable("pageId") String page) {
    FormRecordImport.WorkbookTemplate workbook = imports.exportTemplateWorkbook(app, page);
    byte[] content = workbook.content();
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.parseMediaType(workbook.contentType()));
    headers.setContentDisposition(
        ContentDisposition.attachment()
            .filename(workbook.filename(), StandardCharsets.UTF_8)
            .build());
    headers.setContentLength(content.length);
    return ResponseEntity.ok().headers(headers).body(content);
  }

  /** Validates and previews an import batch without creating records. */
  @PostMapping("/preview")
  public Response<List<FormRecordImport.Result>> preview(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestBody FormRecordImport.Batch batch) {
    return Response.okay(imports.preview(app, page, batch));
  }

  /** Parses an uploaded .xlsx or .csv file and previews validation outcomes without saving. */
  @PostMapping(value = "/upload/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Response<List<FormRecordImport.Result>> previewUpload(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestParam("file") MultipartFile file) {
    return Response.okay(
        imports.previewUpload(app, page, file.getOriginalFilename(), readBoundedBytes(file)));
  }

  /** Validates and imports a batch of draft records into the page. */
  @PostMapping
  public Response<List<FormRecordImport.Result>> create(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestBody FormRecordImport.Batch batch) {
    return Response.okay(imports.create(app, page, batch));
  }

  /** Parses an uploaded .xlsx or .csv file and imports validated draft records. */
  @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Response<List<FormRecordImport.Result>> createUpload(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestParam("file") MultipartFile file) {
    return Response.okay(
        imports.importUpload(app, page, file.getOriginalFilename(), readBoundedBytes(file)));
  }

  private static byte[] readBoundedBytes(final MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID, "Uploaded import file is required");
    }
    if (file.getSize() > FormRecordImport.MAX_UPLOAD_BYTES) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID,
          "Uploaded import file exceeds the 5 MiB size limit");
    }
    try (InputStream in = file.getInputStream();
        var out = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[8192];
      int total = 0;
      int read;
      while ((read = in.read(buffer)) != -1) {
        total += read;
        if (total > FormRecordImport.MAX_UPLOAD_BYTES) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_INVALID,
              "Uploaded import file exceeds the 5 MiB size limit");
        }
        out.write(buffer, 0, read);
      }
      return out.toByteArray();
    } catch (IOException failure) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID,
          "Uploaded import file could not be read",
          failure);
    }
  }
}
