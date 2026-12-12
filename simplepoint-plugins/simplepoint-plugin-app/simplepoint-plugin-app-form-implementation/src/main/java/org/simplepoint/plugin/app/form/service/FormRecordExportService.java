package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordExportCommand;
import org.simplepoint.plugin.app.form.api.model.FormRecordExportView;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSystemField;
import org.springframework.stereotype.Service;

/**
 * Exports authorized published-form records to CSV or Excel (.xlsx) honoring tenant, data-scope,
 * hidden/masked field policies, choice labels, reference display labels, and formula safety.
 */
@Service
public class FormRecordExportService {
  static final int MAX_EXPORT_ROWS = 10_000;
  static final int PAGE_BATCH_SIZE = 500;
  private static final String CSV_MIME = "text/csv;charset=utf-8";
  private static final String XLSX_MIME =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
  private static final DateTimeFormatter FILE_STAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

  private final PublishedApplicationFormResolver resolver;
  private final DnaInvocationContextFactory contexts;
  private final FormRecordQueries queries;
  private final Clock clock;

  /** Creates the controlled business record export service. */
  public FormRecordExportService(
      PublishedApplicationFormResolver resolver,
      DnaInvocationContextFactory contexts,
      FormRecordQueries queries,
      Clock clock) {
    this.resolver = resolver;
    this.contexts = contexts;
    this.queries = queries;
    this.clock = clock;
  }

  /** Exports matching authorized records into a bounded CSV or XLSX download payload. */
  public FormRecordExportView export(
      String applicationId, String pageId, FormRecordExportCommand command) {
    var effective =
        command == null
            ? new FormRecordExportCommand("XLSX", List.of(), null, List.of())
            : command;
    String format = normalizeFormat(effective.format());
    PublishedApplicationForm form = resolver.resolve(applicationId, pageId);
    var context = contexts.forForm(form);
    var columns = resolveColumns(form, context.fieldPermissions(), effective.fieldIds());
    if (columns.isEmpty()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.DOCUMENT_INVALID, "No exportable fields are authorized");
    }
    var queryFieldIds =
        columns.stream().filter(col -> col.field() != null).map(ExportColumn::key).toList();
    var collected = new ArrayList<ApplicationFormRecordView>();
    boolean truncated = false;
    int pageNumber = 0;
    while (collected.size() < MAX_EXPORT_ROWS) {
      var page =
          queries.page(
              form,
              new ApplicationFormRecordPageQuery(
                  pageNumber,
                  PAGE_BATCH_SIZE,
                  queryFieldIds,
                  effective.filter(),
                  effective.sorts()));
      for (var row : page.records()) {
        if (collected.size() >= MAX_EXPORT_ROWS) {
          truncated = true;
          break;
        }
        collected.add(row);
      }
      if (page.records().size() < PAGE_BATCH_SIZE || collected.size() >= page.total()) {
        if (page.total() > MAX_EXPORT_ROWS) {
          truncated = true;
        }
        break;
      }
      if (collected.size() >= MAX_EXPORT_ROWS) {
        truncated = page.total() > MAX_EXPORT_ROWS;
        break;
      }
      pageNumber++;
    }
    List<String> headers = columns.stream().map(ExportColumn::header).toList();
    byte[] payload =
        "CSV".equals(format)
            ? toCsv(headers, columns, collected)
            : toXlsx(form.pageName(), headers, columns, collected);
    String safeName = sanitizeFilename(form.pageName() == null ? form.formName() : form.pageName());
    String extension = "CSV".equals(format) ? ".csv" : ".xlsx";
    String filename = safeName + "-" + FILE_STAMP.format(clock.instant()) + extension;
    return new FormRecordExportView(
        filename,
        "CSV".equals(format) ? CSV_MIME : XLSX_MIME,
        Base64.getEncoder().encodeToString(payload),
        collected.size(),
        truncated);
  }

  private static String normalizeFormat(String raw) {
    if (raw == null || raw.isBlank()) {
      return "XLSX";
    }
    String normalized = raw.trim().toUpperCase(Locale.ROOT);
    if (!Set.of("CSV", "XLSX").contains(normalized)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.DOCUMENT_INVALID, "Unsupported export format: " + raw);
    }
    return normalized;
  }

  private static List<ExportColumn> resolveColumns(
      PublishedApplicationForm form,
      Map<String, String> permissions,
      List<String> requestedFieldIds) {
    var available = new LinkedHashMap<String, ExportColumn>();
    available.put("recordState", new ExportColumn("recordState", "状态", null, false, Map.of()));
    var defaults =
        form.document().presentation() == null
            ? List.<String>of()
            : form.document().presentation().listFieldOrder();
    var ordered =
        form.document().fields().stream()
            .filter(FormFieldDefinition::persistent)
            .sorted(
                Comparator.comparingInt(
                    field -> {
                      int idx = defaults.indexOf(field.fieldId());
                      return idx < 0 ? Integer.MAX_VALUE : idx;
                    }))
            .toList();
    for (var field : ordered) {
      String access =
          RecordPermissionModel.access(
              permissions, form.physicalModelId(), field.fieldId(), field.storageCode());
      if ("HIDDEN".equals(access)) {
        continue;
      }
      boolean masked = "MASKED".equals(access);
      Map<String, String> choiceLabels = choiceMap(field);
      available.put(
          field.fieldId(),
          new ExportColumn(field.fieldId(), field.label(), field, masked, choiceLabels));
    }
    String prefix = RecordPermissionModel.key(form.physicalModelId()) + "#";
    for (var system :
        List.of(
            RecordSystemField.CREATOR,
            RecordSystemField.CREATED_AT,
            RecordSystemField.UPDATER,
            RecordSystemField.UPDATED_AT)) {
      String access = permissions.get(prefix + system.storageCode());
      if ("HIDDEN".equals(access)) {
        continue;
      }
      available.put(
          system.property(),
          new ExportColumn(
              system.property(), system.title(), null, "MASKED".equals(access), Map.of()));
    }
    if (requestedFieldIds == null || requestedFieldIds.isEmpty()) {
      return List.copyOf(available.values());
    }
    var selected = new ArrayList<ExportColumn>();
    var seen = new java.util.HashSet<String>();
    for (String id : requestedFieldIds) {
      if (id != null && seen.add(id) && available.containsKey(id)) {
        selected.add(available.get(id));
      }
    }
    return List.copyOf(selected);
  }

  private static Map<String, String> choiceMap(FormFieldDefinition field) {
    if (field.choices().isEmpty()) {
      return Map.of();
    }
    var map = new LinkedHashMap<String, String>();
    for (FormChoiceOption option : field.choices()) {
      map.put(FormChoiceValues.canonical(field.type(), option.value()), option.label());
    }
    return Map.copyOf(map);
  }

  private static byte[] toCsv(
      List<String> headers,
      List<ExportColumn> columns,
      List<ApplicationFormRecordView> records) {
    var out = new StringBuilder(Math.max(1024, records.size() * 96));
    out.append('\uFEFF');
    appendCsvRow(out, headers.stream().map(FormRecordExportService::neutralizeFormula).toList());
    for (var record : records) {
      var cells = new ArrayList<String>(columns.size());
      for (var column : columns) {
        var cell = formatCell(column, record);
        cells.add(cell.numeric() ? cell.text() : neutralizeFormula(cell.text()));
      }
      appendCsvRow(out, cells);
    }
    return out.toString().getBytes(StandardCharsets.UTF_8);
  }

  private static byte[] toXlsx(
      String sheetName,
      List<String> headers,
      List<ExportColumn> columns,
      List<ApplicationFormRecordView> records) {
    var safeHeaders = headers.stream().map(FormRecordExportService::neutralizeFormula).toList();
    var rows = new ArrayList<List<SimpleXlsxWriter.Cell>>(records.size());
    for (var record : records) {
      var cells = new ArrayList<SimpleXlsxWriter.Cell>(columns.size());
      for (var column : columns) {
        var cell = formatCell(column, record);
        cells.add(
            cell.numeric()
                ? cell
                : new SimpleXlsxWriter.Cell(neutralizeFormula(cell.text()), false));
      }
      rows.add(cells);
    }
    return SimpleXlsxWriter.write(sheetName, safeHeaders, rows);
  }

  private static SimpleXlsxWriter.Cell formatCell(
      ExportColumn column, ApplicationFormRecordView record) {
    if ("recordState".equals(column.key())) {
      return new SimpleXlsxWriter.Cell(
          record.state() == FormRecordState.SUBMITTED ? "已提交" : "草稿", false);
    }
    if (column.field() == null) {
      var systemVal = record.systemValues().get(column.key());
      if (systemVal == null) {
        return new SimpleXlsxWriter.Cell("", false);
      }
      if (!column.masked()) {
        var ref = record.systemLabels().get(column.key());
        if (ref != null && ref.label() != null && !ref.label().isBlank()) {
          return new SimpleXlsxWriter.Cell(ref.label(), false);
        }
      }
      return new SimpleXlsxWriter.Cell(systemVal.toString(), false);
    }
    Object raw = record.values().get(column.key());
    if (raw == null) {
      return new SimpleXlsxWriter.Cell("", false);
    }
    if (column.masked()) {
      return new SimpleXlsxWriter.Cell(raw.toString(), false);
    }
    var identityLabel = record.valueLabels().get(column.key());
    if (identityLabel != null
        && identityLabel.label() != null
        && !identityLabel.label().isBlank()) {
      return new SimpleXlsxWriter.Cell(identityLabel.label(), false);
    }
    var refLabel =
        record.referenceSnapshots().stream()
            .filter(snap -> snap.detailId() == null && column.key().equals(snap.fieldId()))
            .map(org.simplepoint.plugin.app.form.api.model.relation.FormReferenceSnapshot::label)
            .filter(label -> label != null && !label.isBlank())
            .findFirst()
            .orElse(null);
    if (refLabel != null) {
      return new SimpleXlsxWriter.Cell(refLabel, false);
    }
    if (!column.choiceLabels().isEmpty()) {
      try {
        String canonical = FormChoiceValues.canonical(column.field().type(), raw);
        String choiceLabel = column.choiceLabels().get(canonical);
        if (choiceLabel != null) {
          return new SimpleXlsxWriter.Cell(choiceLabel, false);
        }
      } catch (RuntimeException ignored) {
        // Fallback to raw display value if historical data is outside current choice list.
      }
    }
    if (column.field().type() == FormFieldType.BOOLEAN) {
      return new SimpleXlsxWriter.Cell(Boolean.TRUE.equals(raw) ? "是" : "否", false);
    }
    if (isSafeNumeric(column.field(), raw)) {
      return new SimpleXlsxWriter.Cell(raw.toString(), true);
    }
    return new SimpleXlsxWriter.Cell(raw.toString(), false);
  }

  private static boolean isSafeNumeric(FormFieldDefinition field, Object raw) {
    if (field.type() != FormFieldType.INT32 && field.type() != FormFieldType.DECIMAL) {
      return false;
    }
    if (!field.choices().isEmpty()) {
      return false;
    }
    try {
      var number = new BigDecimal(raw.toString());
      // Keep Excel 15-digit IEEE-754 precision lossless; longer decimals export as text.
      return number.precision() <= 15;
    } catch (NumberFormatException ignored) {
      return false;
    }
  }

  /** Neutralizes spreadsheet formula injection (OWASP CSV/Excel safety). */
  static String neutralizeFormula(String value) {
    if (value == null || value.isEmpty()) {
      return "";
    }
    char first = value.charAt(0);
    if (first == '=' || first == '+' || first == '-' || first == '@'
        || first == '\t' || first == '\r') {
      return "'" + value;
    }
    return value;
  }

  private static void appendCsvRow(StringBuilder out, List<String> cells) {
    for (int i = 0; i < cells.size(); i++) {
      if (i > 0) {
        out.append(',');
      }
      String cell = cells.get(i) == null ? "" : cells.get(i);
      boolean quote =
          cell.indexOf(',') >= 0
              || cell.indexOf('"') >= 0
              || cell.indexOf('\n') >= 0
              || cell.indexOf('\r') >= 0;
      if (quote) {
        out.append('"').append(cell.replace("\"", "\"\"")).append('"');
      } else {
        out.append(cell);
      }
    }
    out.append("\r\n");
  }

  private static String sanitizeFilename(String raw) {
    if (raw == null || raw.isBlank()) {
      return "records";
    }
    String cleaned = raw.trim().replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    return cleaned.isEmpty() ? "records" : cleaned;
  }

  private record ExportColumn(
      String key,
      String header,
      FormFieldDefinition field,
      boolean masked,
      Map<String, String> choiceLabels) {}
}
