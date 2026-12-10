package org.simplepoint.plugin.app.form.api.service;

import java.util.List;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;

/** Imports flat master-data drafts through the current page's create and field grants. */
public interface FormRecordImportService {
  /** Builds the import column template for the specified published form page. */
  FormRecordImport.Template template(String applicationId, String pageId);

  /** Validates an import batch without persisting any form records. */
  List<FormRecordImport.Result> preview(
      String applicationId, String pageId, FormRecordImport.Batch batch);

  /** Validates and creates draft records for the rows in an import batch. */
  List<FormRecordImport.Result> create(
      String applicationId, String pageId, FormRecordImport.Batch batch);
}
