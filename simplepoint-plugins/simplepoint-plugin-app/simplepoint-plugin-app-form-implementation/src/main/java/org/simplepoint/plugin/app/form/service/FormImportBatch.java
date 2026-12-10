package org.simplepoint.plugin.app.form.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormIndexDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport.Issue;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;

/** Parses transport values once and locates field and unique-key errors within this file. */
final class FormImportBatch {
  record Prepared(int row, String operationId, Map<String, Object> values, List<Issue> issues) {
    void issue(Integer column, String key) {
      Issue issue = new Issue(column, "app.import." + key);
      if (!issues.contains(issue)) {
        issues.add(issue);
      }
    }
  }

  private FormImportBatch() {}

  static List<Prepared> prepare(
      FormRecordImport.Batch batch,
      String page,
      Map<String, FormFieldDefinition> allowed,
      List<FormIndexDefinition> indexes) {
    if (batch == null
        || batch.batchId() == null
        || batch.columns() == null
        || batch.columns().isEmpty()
        || batch.columns().size() > 300
        || batch.rows() == null
        || batch.rows().isEmpty()
        || batch.rows().size() > FormRecordImport.MAX_ROWS) {
      throw invalid();
    }
    String uuid = batch.usesTransactionReceipt() ? batch.batchId().substring(3) : batch.batchId();
    if (!uuid.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
      throw invalid();
    }
    String batchKey = (batch.usesTransactionReceipt() ? "v2:" : "") + UUID.fromString(uuid);
    long bytes = 0;
    var positions = new LinkedHashMap<String, Integer>();
    for (int i = 0; i < batch.columns().size(); i++) {
      String id = batch.columns().get(i);
      if (id == null || id.length() > 128 || positions.put(id, i + 1) != null) {
        throw invalid();
      }
    }
    List<Prepared> result = new ArrayList<>();
    Map<String, Prepared> keys = new HashMap<>();
    for (var source : batch.rows()) {
      if (source == null
          || source.key() == null
          || source.key().length() > 128
          || source.cells() == null
          || source.cells().size() != positions.size()) {
        throw invalid();
      }
      String operationKey =
          UUID.nameUUIDFromBytes(
                  (page + "/" + batchKey + "/" + source.key()).getBytes(StandardCharsets.UTF_8))
              .toString();
      var row =
          new Prepared(
              result.size() + 1,
              "import:" + operationKey,
              new LinkedHashMap<>(),
              new ArrayList<>());
      if (source.key().isBlank()) {
        row.issue(0, "missingKey");
      }
      var previous = keys.putIfAbsent(source.key(), row);
      if (previous != null) {
        previous.issue(0, "duplicateKey");
        row.issue(0, "duplicateKey");
      }
      for (var column : positions.entrySet()) {
        int position = column.getValue();
        String text = source.cells().get(position - 1);
        if (text == null
            || text.length() > 65536
            || (bytes += text.getBytes(StandardCharsets.UTF_8).length) > 2_000_000) {
          throw invalid();
        }
        var field = allowed.get(column.getKey());
        if (field == null) {
          row.issue(position, "columnUnavailable");
        } else if (!text.isEmpty()) {
          try {
            row.values().put(field.fieldId(), FormImportColumns.value(field, text));
          } catch (IllegalArgumentException
              | DnaRuntimeException
              | ApplicationFormException invalid) {
            row.issue(position, "invalidValue");
          }
        } else if (field.storageRequired() && field.defaultValue() == null) {
          row.issue(position, "missingValue");
        }
      }
      result.add(row);
    }
    for (var index : indexes) {
      if (!index.unique()
          || !positions.keySet().containsAll(index.fieldIds())
          || !allowed.keySet().containsAll(index.fieldIds())) {
        continue;
      }
      Map<List<Object>, Prepared> distinct = new HashMap<>();
      for (var row : result) {
        var tuple = index.fieldIds().stream().map(row.values()::get).toList();
        if (!tuple.isEmpty() && tuple.stream().noneMatch(java.util.Objects::isNull)) {
          var prior = distinct.putIfAbsent(tuple, row);
          if (prior != null) {
            int column = positions.get(index.fieldIds().getFirst());
            prior.issue(column, "duplicateValue");
            row.issue(column, "duplicateValue");
          }
        }
      }
    }
    return result;
  }

  static ApplicationFormException invalid() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RECORD_INVALID, "Invalid form record import");
  }
}
