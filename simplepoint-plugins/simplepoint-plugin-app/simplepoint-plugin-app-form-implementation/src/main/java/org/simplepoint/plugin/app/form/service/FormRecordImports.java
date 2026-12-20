package org.simplepoint.plugin.app.form.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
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
  private static final String AMBIGUOUS = "\u0000AMBIGUOUS";
  private static final Pattern BRACKET_KEY = Pattern.compile(".*\\[([^\\]]+)\\]\\s*$");
  private static final Pattern PAREN_KEY = Pattern.compile(".*\\(([^)]+)\\)\\s*$");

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
  public FormRecordImport.WorkbookTemplate exportTemplateWorkbook(String app, String page) {
    var form = resolver.resolve(app, page);
    var allowed = columns(form);
    byte[] workbook = FormImportWorkbookCodec.writeTemplate(List.copyOf(allowed.values()));
    String base = sanitizeFilename(form.pageName() == null ? form.formName() : form.pageName());
    return new FormRecordImport.WorkbookTemplate(
        base + "-import-template.xlsx", FormRecordImport.XLSX_CONTENT_TYPE, workbook);
  }

  @Override
  public FormRecordImport.Batch parseUploadedFile(
      String app, String page, String filename, byte[] bytes) {
    var form = resolver.resolve(app, page);
    final var allowed = columns(form);
    FormImportWorkbookCodec.ParsedSheet sheet = parseSheet(filename, bytes);
    if (sheet.rows().isEmpty()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID, "Uploaded import file contains no data rows");
    }
    if (sheet.rows().size() > FormRecordImport.MAX_ROWS) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID,
          "Uploaded import file exceeds the maximum of " + FormRecordImport.MAX_ROWS + " rows");
    }
    int columnCount = Math.max(sheet.headers().size(), sheet.columnKeys().size());
    if (columnCount == 0 || columnCount > FormImportWorkbookCodec.MAX_COLUMNS) {
      throw FormImportBatch.invalid();
    }
    HeaderLookup lookup = HeaderLookup.from(allowed);
    List<String> mappedColumns = new ArrayList<>(columnCount);
    List<FormFieldDefinition> resolvedFields = new ArrayList<>(columnCount);
    Set<String> seenColumns = new HashSet<>();
    for (int col = 0; col < columnCount; col++) {
      String keyHint = col < sheet.columnKeys().size() ? sheet.columnKeys().get(col) : "";
      String headerText = col < sheet.headers().size() ? sheet.headers().get(col) : "";
      String resolvedId = lookup.resolve(keyHint, headerText);
      String columnId = resolvedId != null ? resolvedId : fallbackColumnId(keyHint, headerText, col);
      if (!seenColumns.add(columnId)) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_INVALID, "Duplicate import column: " + columnId);
      }
      mappedColumns.add(columnId);
      resolvedFields.add(resolvedId == null ? null : allowed.get(resolvedId));
    }
    List<Map<String, String>> choiceLabelMaps =
        resolvedFields.stream().map(FormRecordImports::choiceLabelLookup).toList();

    List<FormRecordImport.Row> rows = new ArrayList<>(sheet.rows().size());
    for (int r = 0; r < sheet.rows().size(); r++) {
      List<String> sourceRow = sheet.rows().get(r);
      List<String> cells = new ArrayList<>(columnCount);
      for (int col = 0; col < columnCount; col++) {
        String raw = col < sourceRow.size() && sourceRow.get(col) != null ? sourceRow.get(col) : "";
        FormFieldDefinition field = resolvedFields.get(col);
        cells.add(normalizeUploadedCell(field, raw, choiceLabelMaps.get(col)));
      }
      rows.add(new FormRecordImport.Row("row-" + (r + 1), List.copyOf(cells)));
    }
    String batchId = deterministicBatchId(app, page, form, bytes);
    return new FormRecordImport.Batch(
        new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
        batchId,
        List.copyOf(mappedColumns),
        List.copyOf(rows));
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

  private static FormImportWorkbookCodec.ParsedSheet parseSheet(
      final String filename, final byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID, "Uploaded import file is empty");
    }
    String lowerName = filename == null ? "" : filename.trim().toLowerCase(Locale.ROOT);
    if (lowerName.endsWith(".xlsx")) {
      return FormImportWorkbookCodec.readXlsx(bytes);
    }
    if (lowerName.endsWith(".csv")) {
      return FormImportWorkbookCodec.readCsv(bytes);
    }
    if (lowerName.isEmpty() && isZipMagic(bytes)) {
      return FormImportWorkbookCodec.readXlsx(bytes);
    }
    throw new ApplicationFormException(
        ApplicationFormErrorCode.RECORD_INVALID,
        "Unsupported import file format; upload a .xlsx or .csv file");
  }

  private static boolean isZipMagic(final byte[] bytes) {
    return bytes.length >= 4
        && bytes[0] == 'P'
        && bytes[1] == 'K'
        && bytes[2] == 3
        && bytes[3] == 4;
  }

  private static String fallbackColumnId(
      final String keyHint, final String headerText, final int index) {
    String candidate =
        keyHint != null && !keyHint.isBlank()
            ? keyHint.trim()
            : headerText == null ? "" : stripHeaderDecorations(headerText);
    if (candidate.isBlank()) {
      return "column_" + (index + 1);
    }
    return candidate.length() > 128 ? candidate.substring(0, 128) : candidate;
  }

  private static Map<String, String> choiceLabelLookup(final FormFieldDefinition field) {
    if (field == null || field.choices().isEmpty()) {
      return Map.of();
    }
    Map<String, String> byLabel = new HashMap<>();
    for (FormChoiceOption option : field.choices()) {
      putChoiceAlias(byLabel, option.label(), option.value());
      LocalizedText localized = option.labelLocalization();
      if (localized != null) {
        putChoiceAlias(byLabel, localized.defaultValue(), option.value());
        if (localized.translations() != null) {
          for (String translated : localized.translations().values()) {
            putChoiceAlias(byLabel, translated, option.value());
          }
        }
      }
    }
    return byLabel;
  }

  private static void putChoiceAlias(
      final Map<String, String> aliases, final String label, final String value) {
    if (label == null || label.isBlank()) {
      return;
    }
    String key = label.trim().toLowerCase(Locale.ROOT);
    String prior = aliases.putIfAbsent(key, value);
    if (prior != null && !prior.equals(value)) {
      aliases.put(key, AMBIGUOUS);
    }
  }

  private static String normalizeUploadedCell(
      final FormFieldDefinition field,
      final String raw,
      final Map<String, String> choiceLabels) {
    if (field == null || raw.isEmpty()) {
      return raw;
    }
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) {
      return "";
    }
    String effective =
        field.type() == FormFieldType.STRING || field.type() == FormFieldType.TEXT
            ? raw
            : trimmed;
    if (!field.choices().isEmpty()) {
      boolean matchesValue = false;
      try {
        String canonical = FormChoiceValues.canonical(field.type(), effective);
        for (FormChoiceOption option : field.choices()) {
          if (canonical.equals(FormChoiceValues.canonical(field.type(), option.value()))) {
            matchesValue = true;
            break;
          }
        }
      } catch (IllegalArgumentException ignored) {
        // Fall through to label lookup.
      }
      if (!matchesValue) {
        String mapped = choiceLabels.get(trimmed.toLowerCase(Locale.ROOT));
        if (mapped != null && !AMBIGUOUS.equals(mapped)) {
          return mapped;
        }
      }
    }
    return effective;
  }

  private static String deterministicBatchId(
      final String app,
      final String page,
      final PublishedApplicationForm form,
      final byte[] bytes) {
    try {
      String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
      String seed =
          "upload:"
              + app
              + "/"
              + page
              + "/"
              + form.formId()
              + "/"
              + form.formVersion()
              + "/"
              + digest;
      return "v2:" + UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException unavailable) {
      throw new IllegalStateException("SHA-256 is unavailable", unavailable);
    }
  }

  private static String sanitizeFilename(final String raw) {
    if (raw == null || raw.isBlank()) {
      return "records";
    }
    String cleaned = raw.trim().replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    return cleaned.isEmpty() ? "records" : cleaned;
  }

  private static String stripHeaderDecorations(final String raw) {
    if (raw == null) {
      return "";
    }
    String s = raw.trim();
    while (s.startsWith("*") || s.startsWith("＊")) {
      s = s.substring(1).trim();
    }
    while (s.endsWith("*") || s.endsWith("＊")) {
      s = s.substring(0, s.length() - 1).trim();
    }
    return s;
  }

  private static final class HeaderLookup {
    private final Map<String, String> exactFieldIds = new HashMap<>();
    private final Map<String, String> lowerFieldIds = new HashMap<>();
    private final Map<String, String> storageCodes = new HashMap<>();
    private final Map<String, String> labels = new HashMap<>();

    static HeaderLookup from(final Map<String, FormFieldDefinition> allowed) {
      HeaderLookup lookup = new HeaderLookup();
      for (FormFieldDefinition field : allowed.values()) {
        String id = field.fieldId();
        lookup.exactFieldIds.put(id, id);
        putUnique(lookup.lowerFieldIds, id.toLowerCase(Locale.ROOT), id);
        if (field.storageCode() != null && !field.storageCode().isBlank()) {
          putUnique(lookup.storageCodes, field.storageCode().trim().toLowerCase(Locale.ROOT), id);
        }
        putLabel(lookup.labels, field.label(), id);
        LocalizedText localized = field.labelLocalization();
        if (localized != null) {
          putLabel(lookup.labels, localized.defaultValue(), id);
          if (localized.translations() != null) {
            for (String translated : localized.translations().values()) {
              putLabel(lookup.labels, translated, id);
            }
          }
        }
      }
      return lookup;
    }

    String resolve(final String keyHint, final String headerText) {
      if (keyHint != null && !keyHint.isBlank()) {
        String byHint = matchCandidate(keyHint.trim());
        if (byHint != null) {
          return byHint;
        }
      }
      if (headerText == null || headerText.isBlank()) {
        return null;
      }
      String trimmed = headerText.trim();
      String direct = matchCandidate(trimmed);
      if (direct != null) {
        return direct;
      }
      String stripped = stripHeaderDecorations(trimmed);
      String byStripped = matchCandidate(stripped);
      if (byStripped != null) {
        return byStripped;
      }
      String extracted = extractEmbeddedKey(stripped);
      if (extracted != null) {
        return matchCandidate(extracted);
      }
      return null;
    }

    private String matchCandidate(final String candidate) {
      if (candidate == null || candidate.isBlank()) {
        return null;
      }
      if (exactFieldIds.containsKey(candidate)) {
        return exactFieldIds.get(candidate);
      }
      String lower = candidate.toLowerCase(Locale.ROOT);
      String match = lowerFieldIds.get(lower);
      if (match != null && !AMBIGUOUS.equals(match)) {
        return match;
      }
      match = storageCodes.get(lower);
      if (match != null && !AMBIGUOUS.equals(match)) {
        return match;
      }
      match = labels.get(lower);
      return match != null && !AMBIGUOUS.equals(match) ? match : null;
    }

    private static String extractEmbeddedKey(final String text) {
      Matcher bracket = BRACKET_KEY.matcher(text);
      if (bracket.matches()) {
        return bracket.group(1).trim();
      }
      Matcher paren = PAREN_KEY.matcher(text);
      if (paren.matches()) {
        return paren.group(1).trim();
      }
      return null;
    }

    private static void putLabel(
        final Map<String, String> target, final String label, final String fieldId) {
      String clean = stripHeaderDecorations(label);
      if (!clean.isBlank()) {
        putUnique(target, clean.toLowerCase(Locale.ROOT), fieldId);
      }
    }

    private static void putUnique(
        final Map<String, String> target, final String key, final String fieldId) {
      String prior = target.putIfAbsent(key, fieldId);
      if (prior != null && !prior.equals(fieldId)) {
        target.put(key, AMBIGUOUS);
      }
    }
  }
}
