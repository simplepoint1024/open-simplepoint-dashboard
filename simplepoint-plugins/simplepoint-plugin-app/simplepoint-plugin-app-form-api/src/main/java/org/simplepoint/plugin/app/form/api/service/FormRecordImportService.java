package org.simplepoint.plugin.app.form.api.service;

import java.util.List;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;

/** Imports flat master-data drafts through the current page's create and field grants. */
public interface FormRecordImportService {
  FormRecordImport.Template template(String applicationId, String pageId);
  List<FormRecordImport.Result> preview(String applicationId, String pageId, FormRecordImport.Batch batch);
  List<FormRecordImport.Result> create(String applicationId, String pageId, FormRecordImport.Batch batch);
}
