package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport.Result;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.PreviewApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.service.FormRecordImportService;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.springframework.stereotype.Service;

/**
 * Each created row and its deterministic receipt share the standard business record transaction.
 */
@Service
public class FormRecordImports implements FormRecordImportService {
  private final PublishedApplicationFormResolver resolver;
  private final FormRuntimeDocumentCompiler documents;
  private final ApplicationFormRecordServiceImpl records;

  /** Creates the form record import service. */
  public FormRecordImports(
      PublishedApplicationFormResolver resolver,
      FormRuntimeDocumentCompiler documents,
      ApplicationFormRecordServiceImpl records) {
    this.resolver = resolver;
    this.documents = documents;
    this.records = records;
  }

  @Override
  public FormRecordImport.Template template(String app, String page) {
    var form = resolver.resolve(app, page);
    var available =
        columns(form).values().stream()
            .map(
                field ->
                    new FormRecordImport.Column(
                        field.fieldId(), field.label(), field.labelLocalization()))
            .toList();
    return new FormRecordImport.Template(
        new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
        available,
        FormRecordImport.MAX_ROWS);
  }

  @Override
  public List<Result> preview(String app, String page, FormRecordImport.Batch batch) {
    return process(app, page, batch, false);
  }

  private Result preview(
      PublishedApplicationForm form, FormRecordImport.Batch batch, FormImportBatch.Prepared row) {
    if (!row.issues().isEmpty()) {
      return new Result(row.row(), "INVALID", row.issues());
    }
    var outcome = outcome(form, batch, row);
    if (outcome != null) {
      return outcome;
    }
    try {
      records.preview(
          form,
          new PreviewApplicationFormRecordCommand(
              batch.runtime(), null, null, FormRecordState.DRAFT, row.values()));
      return new Result(row.row(), "READY", List.of());
    } catch (ApplicationFormException ex) {
      return failure(row, ex, false);
    }
  }

  @Override
  public List<Result> create(String app, String page, FormRecordImport.Batch batch) {
    return process(app, page, batch, true);
  }

  private Map<String, FormFieldDefinition> columns(PublishedApplicationForm form) {
    resolver.requireAction(form, "records.create");
    var columns = FormImportColumns.from(form, documents.compile(form));
    if (columns.isEmpty()) {
      throw FormImportBatch.invalid();
    }
    return columns;
  }

  private List<Result> process(
      String app, String page, FormRecordImport.Batch batch, boolean commit) {
    var form = resolver.resolve(app, page);
    var columns = columns(form);
    ApplicationFormRuntimeIdentity.requireCurrent(
        batch == null ? null : batch.runtime(), form.formId(), form.formVersion());
    var rows = FormImportBatch.prepare(batch, page, columns, form.document().indexes());
    List<Result> results = new ArrayList<>(rows.size());
    for (var row : rows) {
      results.add(preview(form, batch, row));
    }
    if (commit && results.stream().noneMatch(row -> "INVALID".equals(row.status()))) {
      for (int i = 0; i < rows.size(); i++) {
        if ("READY".equals(results.get(i).status())) {
          results.set(i, save(form, batch, rows.get(i)));
        }
      }
    }
    return results;
  }

  private Result save(
      PublishedApplicationForm form, FormRecordImport.Batch batch, FormImportBatch.Prepared row) {
    var command = command(batch, row);
    try {
      if (batch.usesTransactionReceipt()) {
        records.importRow(form.applicationId(), form.pageId(), command);
      } else {
        records.create(form.applicationId(), form.pageId(), command);
      }
      return new Result(row.row(), "SAVED", List.of());
    } catch (ApplicationFormException ex) {
      // Only a durable target-side rejection fences every writer and permits replacing this
      // attempt.
      if (batch.usesTransactionReceipt() && rejected(ex)) {
        var outcome = outcome(form, batch, row);
        if (outcome != null) {
          return outcome;
        }
      }
      return failure(row, ex, false);
    }
  }

  private Result outcome(
      PublishedApplicationForm form, FormRecordImport.Batch batch, FormImportBatch.Prepared row) {
    try {
      return records.imported(form, command(batch, row), batch.usesTransactionReceipt())
          ? new Result(row.row(), "SAVED", List.of())
          : null;
    } catch (ApplicationFormException ex) {
      return failure(row, ex, batch.usesTransactionReceipt() && rejected(ex));
    }
  }

  private static CreateApplicationFormRecordCommand command(
      FormRecordImport.Batch batch, FormImportBatch.Prepared row) {
    return new CreateApplicationFormRecordCommand(
        batch.runtime(), row.operationId(), FormRecordState.DRAFT, row.values());
  }

  private static boolean rejected(ApplicationFormException error) {
    return switch (error.errorCode()) {
      case RECORD_OPERATION_REJECTED, RECORD_REFERENCE_CONFLICT -> true;
      default -> false;
    };
  }

  private static Result failure(
      FormImportBatch.Prepared row, ApplicationFormException failure, boolean canCorrect) {
    return switch (failure.errorCode()) {
      case RECORD_CONFLICT, RECORD_INVALID, RECORD_OPERATION_REJECTED, RECORD_REFERENCE_CONFLICT ->
          new Result(
              row.row(),
              "INVALID",
              List.of(new FormRecordImport.Issue(null, "app.error." + failure.errorCode().name())),
              canCorrect
                  ? java.util
                      .UUID
                      .nameUUIDFromBytes(
                          ("correction/" + row.operationId())
                              .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                      .toString()
                  : null);
      default -> throw failure;
    };
  }
}
