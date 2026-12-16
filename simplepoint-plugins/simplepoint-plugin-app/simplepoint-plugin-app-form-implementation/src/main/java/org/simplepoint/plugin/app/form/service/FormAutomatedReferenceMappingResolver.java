package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingConfirmation;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingIntent;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingObservation;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.RecordReferenceMappingQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSchemaReference;
import org.simplepoint.plugin.dna.runtime.api.service.DnaOwnedRecordService;
import org.springframework.stereotype.Component;

/**
 * Observes server-side reference mappings when automated receipts or writebacks populate a mapped
 * reference field, preserving DNA mapping confirmation and snapshot invariants without requiring
 * browser pre-observation.
 */
@Component
class FormAutomatedReferenceMappingResolver {
  private final DnaOwnedRecordService dna;
  private final FormReferenceMappingAuthority mappingAuthority;

  FormAutomatedReferenceMappingResolver(
      final DnaOwnedRecordService dna, final FormReferenceMappingAuthority mappingAuthority) {
    this.dna = dna;
    this.mappingAuthority = mappingAuthority;
  }

  ResolvedWrite resolveForCreate(
      final PublishedApplicationForm target, final Map<String, Object> input) {
    var mappedRelations =
        target.document().relations().stream()
            .filter(
                relation ->
                    !relation.retired()
                        && relation.sourceField() != null
                        && hasWriteMappings(relation))
            .toList();
    if (mappedRelations.isEmpty() || input == null || input.isEmpty()) {
      return new ResolvedWrite(input == null ? Map.of() : input, null);
    }
    var mutableValues = new LinkedHashMap<>(input);
    var clonedDetails = new LinkedHashMap<String, List<Map<String, Object>>>();
    var confirmations = new ArrayList<FormReferenceMappingConfirmation>();
    for (var relation : mappedRelations) {
      String detailId = relation.sourceField().detailId();
      String fieldId = relation.sourceField().fieldId();
      if (detailId == null) {
        String targetRecordId = normalizeId(mutableValues.get(fieldId));
        if (targetRecordId == null) {
          continue;
        }
        var defaults =
            prepareMappings(target.document().fields(), relation, mutableValues, null, true);
        var observation = observe(target, relation, targetRecordId, defaults);
        confirmations.add(
            new FormReferenceMappingConfirmation(
                relation.relationId(), null, null, null, observation, defaults));
      } else {
        var rows = ensureMutableDetailRows(mutableValues, clonedDetails, detailId);
        if (rows == null || rows.isEmpty()) {
          continue;
        }
        var detailFields = FormApprovalMapping.detail(target, detailId).fields();
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
          var rowValues = mutableRowValues(rows.get(rowIndex));
          if (rowValues == null) {
            continue;
          }
          String targetRecordId = normalizeId(rowValues.get(fieldId));
          if (targetRecordId == null) {
            continue;
          }
          var defaults = prepareMappings(detailFields, relation, rowValues, null, true);
          var observation = observe(target, relation, targetRecordId, defaults);
          confirmations.add(
              new FormReferenceMappingConfirmation(
                  relation.relationId(), detailId, rowIndex, null, observation, defaults));
        }
      }
    }
    if (confirmations.isEmpty()) {
      return new ResolvedWrite(input, null);
    }
    return new ResolvedWrite(
        Collections.unmodifiableMap(mutableValues),
        new FormReferenceMappingIntent("1", confirmations));
  }

  /**
   * Observes missing parent reference mappings for server-populated {@code autoSelectSingle} fields
   * so direct API / submission / preview calls succeed with valid DNA mapping confirmations while
   * preserving any confirmations already supplied by the client.
   */
  ResolvedWrite supplementForAutoFilled(
      final PublishedApplicationForm form,
      final Map<String, Object> values,
      final Set<String> autoFilledFields,
      final @Nullable FormReferenceMappingIntent existingIntent) {
    if (form == null
        || values == null
        || values.isEmpty()
        || autoFilledFields == null
        || autoFilledFields.isEmpty()) {
      return new ResolvedWrite(values, existingIntent);
    }
    Set<String> confirmedRelations =
        existingIntent == null
            ? Set.of()
            : existingIntent.confirmations().stream()
                .filter(c -> c.detailId() == null)
                .map(FormReferenceMappingConfirmation::relationId)
                .collect(Collectors.toSet());
    var candidates =
        form.document().relations().stream()
            .filter(
                relation ->
                    !relation.retired()
                        && relation.sourceField() != null
                        && relation.sourceField().detailId() == null
                        && autoFilledFields.contains(relation.sourceField().fieldId())
                        && !confirmedRelations.contains(relation.relationId())
                        && hasWriteMappings(relation))
            .toList();
    if (candidates.isEmpty()) {
      return new ResolvedWrite(values, existingIntent);
    }
    var mutableValues = new LinkedHashMap<>(values);
    var added = new ArrayList<FormReferenceMappingConfirmation>();
    for (var relation : candidates) {
      String targetRecordId = normalizeId(mutableValues.get(relation.sourceField().fieldId()));
      if (targetRecordId == null) {
        continue;
      }
      var defaults = prepareMappings(form.document().fields(), relation, mutableValues, null, true);
      var observation = observe(form, relation, targetRecordId, defaults);
      added.add(
          new FormReferenceMappingConfirmation(
              relation.relationId(), null, null, null, observation, defaults));
    }
    if (added.isEmpty()) {
      return new ResolvedWrite(values, existingIntent);
    }
    var merged = new ArrayList<FormReferenceMappingConfirmation>();
    if (existingIntent != null) {
      merged.addAll(existingIntent.confirmations());
    }
    merged.addAll(added);
    return new ResolvedWrite(
        Collections.unmodifiableMap(mutableValues),
        new FormReferenceMappingIntent("1", List.copyOf(merged)));
  }

  ResolvedWrite resolveForUpdate(
      final PublishedApplicationForm target,
      final ApplicationFormRecordView current,
      final Map<String, Object> patchValues) {
    var mappedRelations =
        target.document().relations().stream()
            .filter(
                relation ->
                    !relation.retired()
                        && relation.sourceField() != null
                        && relation.sourceField().detailId() == null
                        && hasWriteMappings(relation))
            .toList();
    if (mappedRelations.isEmpty() || patchValues == null || patchValues.isEmpty()) {
      return new ResolvedWrite(patchValues == null ? Map.of() : patchValues, null);
    }
    var mutableValues = new LinkedHashMap<>(patchValues);
    var confirmations = new ArrayList<FormReferenceMappingConfirmation>();
    for (var relation : mappedRelations) {
      String fieldId = relation.sourceField().fieldId();
      if (!mutableValues.containsKey(fieldId)) {
        continue;
      }
      String prior = normalizeId(current == null ? null : current.values().get(fieldId));
      String next = normalizeId(mutableValues.get(fieldId));
      if (Objects.equals(prior, next)) {
        continue;
      }
      FormRecordState state = current == null ? null : current.state();
      var defaults =
          prepareMappings(target.document().fields(), relation, mutableValues, state, next != null);
      var observation = observe(target, relation, next, defaults);
      confirmations.add(
          new FormReferenceMappingConfirmation(
              relation.relationId(), null, null, null, observation, defaults));
    }
    if (confirmations.isEmpty()) {
      return new ResolvedWrite(patchValues, null);
    }
    return new ResolvedWrite(
        Collections.unmodifiableMap(mutableValues),
        new FormReferenceMappingIntent("1", confirmations));
  }

  private FormReferenceMappingObservation observe(
      final PublishedApplicationForm form,
      final FormRelationDefinition relation,
      final String targetRecordId,
      final List<String> applyDefaultMappingIds) {
    try {
      var authority =
          mappingAuthority.observe(form, relation, targetRecordId, applyDefaultMappingIds);
      var result =
          dna.observeMapping(
              authority,
              new RecordReferenceMappingQuery(
                  "1",
                  form.physicalModelId(),
                  new RecordSchemaReference(form.physicalModelVersion(), form.storageChecksum()),
                  form.writeAdmissionVersion(),
                  relation.relationId(),
                  targetRecordId,
                  applyDefaultMappingIds,
                  30_000));
      if (result == null
          || result.observation() == null
          || !Objects.equals(targetRecordId, result.observation().targetRecordId())) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_OPERATION_FAILED,
            "Automated reference mapping observation is inconsistent");
      }
      var observed = result.observation();
      return new FormReferenceMappingObservation(
          observed.revision(), observed.targetRecordId(), observed.targetVersion());
    } catch (DnaRuntimeException failure) {
      throw FormRecordFailures.fromDna(failure);
    } catch (IllegalArgumentException failure) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID,
          "Automated reference mapping observation is invalid",
          failure);
    }
  }

  private static List<String> prepareMappings(
      final List<FormFieldDefinition> fields,
      final FormRelationDefinition relation,
      final Map<String, Object> values,
      final FormRecordState state,
      final boolean applyDefaults) {
    var defaultIds = new ArrayList<String>();
    for (var mapping : relation.mappings()) {
      String destination = mapping.destinationFieldId();
      if (mapping.mode() != FormReferenceMapping.Mode.EDITABLE_DEFAULT) {
        // SERVER_SNAPSHOT values are owned by DNA and must not be supplied in the write envelope.
        values.remove(destination);
      } else if (applyDefaults
          && (!values.containsKey(destination) || values.get(destination) == null)
          && allowsWrite(fields, destination, state)) {
        defaultIds.add(mapping.mappingId());
      }
    }
    return List.copyOf(defaultIds);
  }

  private static boolean allowsWrite(
      final List<FormFieldDefinition> fields, final String fieldId, final FormRecordState state) {
    return fields.stream()
        .filter(candidate -> candidate.fieldId().equals(fieldId))
        .findFirst()
        .map(field -> field.allowsWrite(state))
        .orElse(false);
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> ensureMutableDetailRows(
      final Map<String, Object> parentValues,
      final Map<String, List<Map<String, Object>>> clonedDetails,
      final String detailId) {
    if (clonedDetails.containsKey(detailId)) {
      return clonedDetails.get(detailId);
    }
    Object raw = parentValues.get(detailId);
    if (!(raw instanceof List<?> list)) {
      return null;
    }
    var rows = new ArrayList<Map<String, Object>>(list.size());
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> map)) {
        return null;
      }
      var rowCopy = new LinkedHashMap<String, Object>();
      map.forEach((k, v) -> rowCopy.put(String.valueOf(k), v));
      Object rawRowValues = rowCopy.get("values");
      if (rawRowValues instanceof Map<?, ?> valuesMap) {
        var valuesCopy = new LinkedHashMap<String, Object>();
        valuesMap.forEach((k, v) -> valuesCopy.put(String.valueOf(k), v));
        rowCopy.put("values", valuesCopy);
      }
      rows.add(rowCopy);
    }
    clonedDetails.put(detailId, rows);
    parentValues.put(detailId, rows);
    return rows;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> mutableRowValues(final Map<String, Object> row) {
    Object raw = row.get("values");
    return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
  }

  private static boolean hasWriteMappings(final FormRelationDefinition relation) {
    return relation.mappings().stream()
        .anyMatch(mapping -> mapping.mode() != FormReferenceMapping.Mode.LIVE);
  }

  private static String normalizeId(final Object raw) {
    if (raw == null) {
      return null;
    }
    String text = raw.toString().trim();
    return text.isEmpty() ? null : text;
  }

  record ResolvedWrite(Map<String, Object> values, FormReferenceMappingIntent referenceMappings) {}
}
