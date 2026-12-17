package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** Bounded declarative business validation. Decimal bounds are lossless strings, never expressions. */
public record FormValidationConstraint(
    String constraintId,
    Kind kind,
    String fieldId,
    String otherFieldId,
    String detailId,
    String detailFieldId,
    String minimum,
    String maximum,
    String message,
    @JsonInclude(JsonInclude.Include.NON_NULL) String operator,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> scopeFieldIds,
    @JsonInclude(JsonInclude.Include.NON_NULL) String startFieldId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String endFieldId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String excludeFieldId,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> excludeValues,
    @JsonInclude(JsonInclude.Include.NON_NULL) String relationId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String targetFieldId,
    @JsonInclude(JsonInclude.Include.NON_NULL) FormCondition condition,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> expectedValues) {

  /** Supported operations over prospective parent values, owned detail rows, and linked records. */
  public enum Kind {
    RANGE,
    AFTER,
    COMPARE,
    DETAIL_COUNT,
    DETAIL_RANGE,
    DETAIL_SUM,
    NO_OVERLAP,
    RELATION_LIMIT,
    RELATION_MATCH
  }

  /** Normalizes optional list fields into immutable copies when present. */
  public FormValidationConstraint {
    scopeFieldIds = scopeFieldIds == null || scopeFieldIds.isEmpty()
        ? null
        : List.copyOf(scopeFieldIds);
    excludeValues = excludeValues == null || excludeValues.isEmpty()
        ? null
        : List.copyOf(excludeValues);
    expectedValues = expectedValues == null || expectedValues.isEmpty()
        ? null
        : List.copyOf(expectedValues);
  }

  /** Preserves legacy 18-argument callers and snapshots without expectedValues metadata. */
  public FormValidationConstraint(
      final String constraintId,
      final Kind kind,
      final String fieldId,
      final String otherFieldId,
      final String detailId,
      final String detailFieldId,
      final String minimum,
      final String maximum,
      final String message,
      final String operator,
      final List<String> scopeFieldIds,
      final String startFieldId,
      final String endFieldId,
      final String excludeFieldId,
      final List<String> excludeValues,
      final String relationId,
      final String targetFieldId,
      final FormCondition condition) {
    this(
        constraintId,
        kind,
        fieldId,
        otherFieldId,
        detailId,
        detailFieldId,
        minimum,
        maximum,
        message,
        operator,
        scopeFieldIds,
        startFieldId,
        endFieldId,
        excludeFieldId,
        excludeValues,
        relationId,
        targetFieldId,
        condition,
        null);
  }

  /** Preserves legacy 9-argument callers and snapshots without extended rule metadata. */
  public FormValidationConstraint(
      final String constraintId,
      final Kind kind,
      final String fieldId,
      final String otherFieldId,
      final String detailId,
      final String detailFieldId,
      final String minimum,
      final String maximum,
      final String message) {
    this(
        constraintId,
        kind,
        fieldId,
        otherFieldId,
        detailId,
        detailFieldId,
        minimum,
        maximum,
        message,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }
}
