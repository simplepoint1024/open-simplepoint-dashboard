package org.simplepoint.plugin.app.form.api.model;

import java.util.List;
import org.simplepoint.api.locale.LocalizedText;

/** UTF-8 tabular import contract. Column positions in issues are one-based, with zero for the row key. */
public final class FormRecordImport {
  private FormRecordImport() {}

  public static final int MAX_ROWS = 100;
  public record Column(String fieldId, String label, LocalizedText labelLocalization) {}
  public record Template(ApplicationFormRuntimeIdentity runtime, List<Column> columns, int maxRows) {}
  public record Row(String key, List<String> cells) {}
  public record Batch(ApplicationFormRuntimeIdentity runtime, String batchId, List<String> columns, List<Row> rows) {
    public boolean usesTransactionReceipt() {
      return batchId != null && batchId.startsWith("v2:");
    }
  }
  public record Issue(Integer column, String messageKey) {}
  public record Result(int row, String status, List<Issue> issues,
      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String retryKey) {
    public Result(int row, String status, List<Issue> issues) { this(row, status, issues, null); }
  }
}
