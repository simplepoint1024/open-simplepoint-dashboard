package org.simplepoint.plugin.app.form.api.model;

import java.util.List;
import org.simplepoint.api.locale.LocalizedText;

/**
 * UTF-8 tabular import contract. Column positions in issues are one-based, with zero for the row
 * key.
 */
public final class FormRecordImport {
  private FormRecordImport() {}

  public static final int MAX_ROWS = 100;

  /** Maximum allowed uploaded spreadsheet or CSV file size in bytes (5 MiB). */
  public static final int MAX_UPLOAD_BYTES = 5 * 1024 * 1024;

  /** Standard OOXML workbook MIME content type for .xlsx downloads. */
  public static final String XLSX_CONTENT_TYPE =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

  /** Column descriptor included in a tabular import template. */
  public record Column(String fieldId, String label, LocalizedText labelLocalization) {}

  /** Downloadable Excel (.xlsx) import template workbook payload. */
  public record WorkbookTemplate(String filename, String contentType, byte[] content) {
    /** Defensively copies the binary workbook payload. */
    public WorkbookTemplate {
      content = content == null ? new byte[0] : content.clone();
    }
  }

  /** Tabular import template metadata for a published form page. */
  public record Template(
      ApplicationFormRuntimeIdentity runtime, List<Column> columns, int maxRows) {}

  /** Single tabular input row with an idempotent client key and raw cell values. */
  public record Row(String key, List<String> cells) {}

  /** Batch of tabular rows submitted for form record import. */
  public record Batch(
      ApplicationFormRuntimeIdentity runtime,
      String batchId,
      List<String> columns,
      List<Row> rows) {
    /** Returns whether the batch uses version 2 transactional receipt semantics. */
    public boolean usesTransactionReceipt() {
      return batchId != null && batchId.startsWith("v2:");
    }
  }

  /** Validation or persistence issue reported for a specific column of an imported row. */
  public record Issue(Integer column, String messageKey) {}

  /** Per-row outcome returned after processing an import batch. */
  public record Result(
      int row,
      String status,
      List<Issue> issues,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String retryKey) {
    /** Creates an import result without a retry key. */
    public Result(int row, String status, List<Issue> issues) {
      this(row, status, issues, null);
    }
  }
}
