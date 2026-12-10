package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.simplepoint.api.locale.LocalizedText;

/** Authorized summary metrics computed server-side for a published form's matching records. */
public record FormRecordSummaryView(
    long totalCount, long scannedCount, boolean truncated, List<FieldSummary> fields) {
  /** Ensures immutable summary field entries. */
  public FormRecordSummaryView {
    fields = fields == null ? List.of() : List.copyOf(fields);
  }

  /** Aggregated numeric statistics for one readable, non-masked persistent field. */
  public record FieldSummary(
      String fieldId,
      String label,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText labelLocalization,
      long count,
      String sum,
      String average,
      String min,
      String max) {}
}
