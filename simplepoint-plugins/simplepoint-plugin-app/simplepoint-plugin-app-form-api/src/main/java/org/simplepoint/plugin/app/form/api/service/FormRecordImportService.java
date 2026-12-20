package org.simplepoint.plugin.app.form.api.service;

import java.util.List;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;

/** Imports flat master-data drafts through the current page's create and field grants. */
public interface FormRecordImportService {
  /** Builds the import column template for the specified published form page. */
  FormRecordImport.Template template(String applicationId, String pageId);

  /** Builds a downloadable .xlsx import template workbook for authorized writable fields. */
  FormRecordImport.WorkbookTemplate exportTemplateWorkbook(String applicationId, String pageId);

  /** Parses an uploaded .xlsx or .csv file into a runtime-bound tabular import batch. */
  FormRecordImport.Batch parseUploadedFile(
      String applicationId, String pageId, String filename, byte[] bytes);

  /** Validates an import batch without persisting any form records. */
  List<FormRecordImport.Result> preview(
      String applicationId, String pageId, FormRecordImport.Batch batch);

  /** Validates and creates draft records for the rows in an import batch. */
  List<FormRecordImport.Result> create(
      String applicationId, String pageId, FormRecordImport.Batch batch);

  /** Parses an uploaded .xlsx or .csv file and previews row validation results without saving. */
  default List<FormRecordImport.Result> previewUpload(
      String applicationId, String pageId, String filename, byte[] bytes) {
    return preview(
        applicationId, pageId, parseUploadedFile(applicationId, pageId, filename, bytes));
  }

  /** Parses an uploaded .xlsx or .csv file and imports validated draft records. */
  default List<FormRecordImport.Result> importUpload(
      String applicationId, String pageId, String filename, byte[] bytes) {
    return create(
        applicationId, pageId, parseUploadedFile(applicationId, pageId, filename, bytes));
  }
}
