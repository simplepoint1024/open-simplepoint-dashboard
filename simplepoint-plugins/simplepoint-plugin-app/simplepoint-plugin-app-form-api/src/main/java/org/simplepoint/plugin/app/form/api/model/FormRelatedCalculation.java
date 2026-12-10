package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** An on-read formula mapped to a transient field and bound to published relation identities. */
public record FormRelatedCalculation(String fieldId, FormCalculation formula, List<Input> inputs) {
  public static final int MAX_FORMULAS = 8;
  public static final int MAX_INPUTS = 16;
  private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
  private static final Pattern ALIAS = Pattern.compile("[a-z][a-z0-9_]{0,47}");

  /** Validates field identity, formula presence, and unique bounded inputs. */
  public FormRelatedCalculation {
    requireId(fieldId);
    Objects.requireNonNull(formula, "A related calculation needs a formula");
    inputs = inputs == null ? List.of() : List.copyOf(inputs);
    if (inputs.isEmpty()
        || inputs.size() > 6
        || inputs.stream().map(Input::alias).distinct().count() != inputs.size()) {
      throw new IllegalArgumentException("Invalid related calculation inputs");
    }
  }

  /** Relation category providing input values to a related calculation. */
  public enum Source {
    REFERENCE,
    INVERSE,
    COLLECTION
  }

  /** Value extraction or aggregation operation applied to related records. */
  public enum Operation {
    VALUE,
    COUNT,
    SUM,
    AVERAGE,
    MIN,
    MAX
  }

  /** Named input binding a relation and operation to a formula alias. */
  public record Input(
      String alias,
      Source source,
      String relationId,
      Operation operation,
      @JsonInclude(JsonInclude.Include.NON_NULL) String targetFieldId) {
    /** Validates alias format, source-operation compatibility, and identifiers. */
    public Input {
      if (alias == null
          || !ALIAS.matcher(alias).matches()
          || source == null
          || operation == null
          || (source == Source.REFERENCE) != (operation == Operation.VALUE)
          || (operation == Operation.COUNT) != (targetFieldId == null)) {
        throw new IllegalArgumentException("Invalid related calculation binding");
      }
      requireId(relationId);
      if (targetFieldId != null) {
        requireId(targetFieldId);
      }
    }
  }

  private static void requireId(String value) {
    if (value == null || !ID.matcher(value).matches()) {
      throw new IllegalArgumentException("Invalid related calculation identity");
    }
  }
}
