package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordSummaryQuery;
import org.simplepoint.plugin.app.form.api.model.FormRecordSummaryView;
import org.simplepoint.plugin.app.form.api.model.FormRecordSummaryView.FieldSummary;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.springframework.stereotype.Service;

/**
 * Computes bounded server-side summary metrics for authorized, readable, non-masked numeric fields
 * of a published form page.
 */
@Service
public class FormRecordSummaryService {
  static final int MAX_SUMMARY_FIELDS = 4;
  static final int MAX_SCAN_ROWS = 5_000;
  static final int PAGE_BATCH_SIZE = 500;

  private final PublishedApplicationFormResolver resolver;
  private final DnaInvocationContextFactory contexts;
  private final FormRecordQueries queries;

  /** Creates the record summary metrics service. */
  public FormRecordSummaryService(
      PublishedApplicationFormResolver resolver,
      DnaInvocationContextFactory contexts,
      FormRecordQueries queries) {
    this.resolver = resolver;
    this.contexts = contexts;
    this.queries = queries;
  }

  /** Summarizes matching authorized records for the given published page and filter. */
  public FormRecordSummaryView summarize(
      String applicationId, String pageId, FormRecordSummaryQuery query) {
    PublishedApplicationForm form = resolver.resolve(applicationId, pageId);
    var context = contexts.forForm(form);
    var numericFields = selectNumericFields(form, context.fieldPermissions());
    var filter = query == null ? null : query.filter();
    if (numericFields.isEmpty()) {
      var first =
          queries.page(
              form,
              new ApplicationFormRecordPageQuery(0, 1, List.of(), filter, List.of()),
              null,
              false);
      return new FormRecordSummaryView(first.total(), 0, false, List.of());
    }
    var fieldIds = numericFields.stream().map(FormFieldDefinition::fieldId).toList();
    var accumulators = new ArrayList<Accumulator>(numericFields.size());
    for (var field : numericFields) {
      accumulators.add(new Accumulator(field));
    }
    long total = 0;
    long scanned = 0;
    boolean truncated = false;
    int pageNumber = 0;
    while (scanned < MAX_SCAN_ROWS) {
      var page =
          queries.page(
              form,
              new ApplicationFormRecordPageQuery(
                  pageNumber, PAGE_BATCH_SIZE, fieldIds, filter, List.of()),
              null,
              false);
      total = page.total();
      for (var record : page.records()) {
        if (scanned >= MAX_SCAN_ROWS) {
          truncated = true;
          break;
        }
        scanned++;
        for (var accumulator : accumulators) {
          accumulator.accept(record.values().get(accumulator.field().fieldId()));
        }
      }
      if (page.records().size() < PAGE_BATCH_SIZE || scanned >= total) {
        if (total > MAX_SCAN_ROWS) {
          truncated = true;
        }
        break;
      }
      if (scanned >= MAX_SCAN_ROWS) {
        truncated = total > MAX_SCAN_ROWS;
        break;
      }
      pageNumber++;
    }
    return new FormRecordSummaryView(
        total,
        scanned,
        truncated,
        accumulators.stream().map(Accumulator::toSummary).toList());
  }

  private static List<FormFieldDefinition> selectNumericFields(
      PublishedApplicationForm form, Map<String, String> permissions) {
    var defaults =
        form.document().presentation() == null
            ? List.<String>of()
            : form.document().presentation().listFieldOrder();
    return form.document().fields().stream()
        .filter(FormFieldDefinition::persistent)
        .filter(field -> field.choices().isEmpty())
        .filter(
            field ->
                field.type() == FormFieldType.INT32
                    || field.type() == FormFieldType.INT64
                    || field.type() == FormFieldType.DECIMAL)
        .filter(
            field ->
                FormExecutionFields.readable(
                    RecordPermissionModel.access(
                        permissions,
                        form.physicalModelId(),
                        field.fieldId(),
                        field.storageCode())))
        .sorted(
            Comparator.comparingInt(
                field -> {
                  int idx = defaults.indexOf(field.fieldId());
                  return idx < 0 ? Integer.MAX_VALUE : idx;
                }))
        .limit(MAX_SUMMARY_FIELDS)
        .toList();
  }

  private static final class Accumulator {
    private final FormFieldDefinition field;
    private long count;
    private BigDecimal sum = BigDecimal.ZERO;
    private BigDecimal min;
    private BigDecimal max;

    Accumulator(FormFieldDefinition field) {
      this.field = field;
    }

    FormFieldDefinition field() {
      return field;
    }

    void accept(Object raw) {
      if (raw == null) {
        return;
      }
      BigDecimal value;
      try {
        value = new BigDecimal(raw.toString());
      } catch (NumberFormatException ignored) {
        return;
      }
      count++;
      sum = sum.add(value);
      if (min == null || value.compareTo(min) < 0) {
        min = value;
      }
      if (max == null || value.compareTo(max) > 0) {
        max = value;
      }
    }

    FieldSummary toSummary() {
      int scale = field.scale() != null ? Math.min(field.scale(), 4) : 2;
      String avg =
          count == 0
              ? "0"
              : sum.divide(BigDecimal.valueOf(count), scale, RoundingMode.HALF_UP)
                  .stripTrailingZeros()
                  .toPlainString();
      return new FieldSummary(
          field.fieldId(),
          field.label(),
          field.labelLocalization(),
          count,
          sum.stripTrailingZeros().toPlainString(),
          avg,
          min == null ? null : min.stripTrailingZeros().toPlainString(),
          max == null ? null : max.stripTrailingZeros().toPlainString());
    }
  }
}
