package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** One node in a bounded declarative rule condition tree. */
public record FormCondition(
    FormConditionOperator operator,
    String fieldId,
    List<FormValue> values,
    List<FormCondition> children,
    @JsonInclude(JsonInclude.Include.NON_NULL) String compareFieldId
) {

  /** Preserves legacy 4-argument callers without a field-to-field comparison target. */
  public FormCondition(
      FormConditionOperator operator,
      String fieldId,
      List<FormValue> values,
      List<FormCondition> children) {
    this(operator, fieldId, values, children, null);
  }

  /** Keeps values and child conditions immutable. */
  public FormCondition {
    values = values == null ? List.of() : List.copyOf(values);
    children = children == null ? List.of() : List.copyOf(children);
    compareFieldId =
        compareFieldId == null || compareFieldId.isBlank() ? null : compareFieldId.trim();
  }
}
