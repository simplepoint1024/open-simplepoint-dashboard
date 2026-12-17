package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint;

/** Pure aggregate checks shared by create, patch and workflow submission preflight. */
final class FormAggregateValidation {
  private static final Set<FormFieldType> NUMERIC =
      Set.of(FormFieldType.DECIMAL, FormFieldType.INT32, FormFieldType.INT64);
  private static final Set<FormFieldType> TEMPORAL =
      Set.of(FormFieldType.DATE, FormFieldType.TIME, FormFieldType.DATETIME);
  private static final Set<FormFieldType> EQUALITY_ONLY =
      Set.of(FormFieldType.UUID, FormFieldType.STRING);
  static final Set<String> COMPARE_OPERATORS = Set.of("LT", "LE", "GT", "GE", "EQ", "NE");
  static final Set<String> MATCH_OPERATORS = Set.of("EQ", "NE", "IN", "NOT_IN");
  private static final Set<String> EQUALITY_OPERATORS = Set.of("EQ", "NE");

  private FormAggregateValidation() {}

  static void validateDefinition(ApplicationFormDocument document) {
    if (document.constraints().size() > 100) {
      invalidDefinition("At most 100 aggregate constraints are supported");
    }
    Set<String> ids = new HashSet<>();
    for (var rule : document.constraints()) {
      if (rule.kind() == null
          || rule.constraintId() == null
          || !rule.constraintId().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
          || !ids.add(rule.constraintId())
          || rule.message() == null
          || rule.message().isBlank()
          || rule.message().length() > 200) {
        invalidDefinition("Invalid aggregate constraint identity or message");
      }
      switch (rule.kind()) {
        case RANGE -> numeric(field(document.fields(), rule.fieldId()));
        case AFTER -> {
          var left = field(document.fields(), rule.fieldId());
          var right = field(document.fields(), rule.otherFieldId());
          if (!TEMPORAL.contains(left.type())
              || left.type() != right.type()
              || left.fieldId().equals(right.fieldId())) {
            invalidDefinition("AFTER requires two different fields of the same temporal type");
          }
        }
        case COMPARE -> {
          var left = field(document.fields(), rule.fieldId());
          var right = field(document.fields(), rule.otherFieldId());
          boolean numericPair = NUMERIC.contains(left.type()) && NUMERIC.contains(right.type());
          boolean temporalPair =
              TEMPORAL.contains(left.type()) && left.type() == right.type();
          boolean identityPair =
              EQUALITY_ONLY.contains(left.type()) && left.type() == right.type();
          if (left.fieldId().equals(right.fieldId())
              || rule.operator() == null
              || !COMPARE_OPERATORS.contains(rule.operator())
              || (!numericPair && !temporalPair && !identityPair)
              || (identityPair && !EQUALITY_OPERATORS.contains(rule.operator()))) {
            invalidDefinition(
                "COMPARE requires two compatible fields and a valid comparison operator");
          }
        }
        case NO_OVERLAP -> {
          if (rule.scopeFieldIds() == null
              || rule.scopeFieldIds().isEmpty()
              || rule.scopeFieldIds().size() > 6) {
            invalidDefinition("NO_OVERLAP requires 1 to 6 scope fields");
          }
          for (String scopeFieldId : rule.scopeFieldIds()) {
            var scopeField = field(document.fields(), scopeFieldId);
            if (!scopeField.persistent()) {
              invalidDefinition("NO_OVERLAP scope fields must be persistent");
            }
          }
          var start = field(document.fields(), rule.startFieldId());
          var end = field(document.fields(), rule.endFieldId());
          if (!start.persistent()
              || !end.persistent()
              || !TEMPORAL.contains(start.type())
              || start.type() != end.type()
              || start.fieldId().equals(end.fieldId())) {
            invalidDefinition(
                "NO_OVERLAP requires two different persistent fields of the same temporal type");
          }
          if (rule.excludeFieldId() != null) {
            var excludeField = field(document.fields(), rule.excludeFieldId());
            if (!excludeField.persistent()
                || rule.excludeValues() == null
                || rule.excludeValues().isEmpty()
                || rule.excludeValues().size() > 20) {
              invalidDefinition("NO_OVERLAP exclusion requires a persistent field and 1-20 values");
            }
          }
        }
        case RELATION_LIMIT -> {
          if (rule.relationId() == null
              || rule.targetFieldId() == null
              || !rule.targetFieldId().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
              || rule.operator() == null
              || !COMPARE_OPERATORS.contains(rule.operator())) {
            invalidDefinition(
                "RELATION_LIMIT requires a numeric field, relation, target field, and operator");
          }
          if (rule.detailId() == null) {
            var source = field(document.fields(), rule.fieldId());
            numeric(source);
            if (!source.persistent()) {
              invalidDefinition("RELATION_LIMIT requires a persistent numeric field");
            }
            boolean hasRelation =
                document.relations().stream()
                    .anyMatch(
                        rel ->
                            !rel.retired()
                                && rel.relationId().equals(rule.relationId())
                                && rel.sourceField() != null
                                && rel.sourceField().detailId() == null);
            if (!hasRelation) {
              invalidDefinition("RELATION_LIMIT references an unknown root relation");
            }
          } else {
            var detail =
                document.details().stream()
                    .filter(d -> d.detailId().equals(rule.detailId()))
                    .findFirst()
                    .orElseThrow(
                        () -> definition("RELATION_LIMIT references an unknown detail"));
            var detailSource = field(detail.fields(), rule.detailFieldId());
            numeric(detailSource);
            if (!detailSource.persistent()) {
              invalidDefinition("RELATION_LIMIT requires a persistent numeric detail field");
            }
            boolean hasDetailRelation =
                document.relations().stream()
                    .anyMatch(
                        rel ->
                            !rel.retired()
                                && rel.relationId().equals(rule.relationId())
                                && rel.sourceField() != null
                                && rule.detailId().equals(rel.sourceField().detailId()));
            if (!hasDetailRelation) {
              invalidDefinition("RELATION_LIMIT references an unknown detail relation");
            }
          }
        }
        case RELATION_MATCH -> {
          if (rule.relationId() == null
              || rule.targetFieldId() == null
              || !rule.targetFieldId().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
              || rule.operator() == null
              || !MATCH_OPERATORS.contains(rule.operator())
              || rule.expectedValues() == null
              || rule.expectedValues().isEmpty()
              || rule.expectedValues().size() > 20
              || rule.expectedValues().stream().anyMatch(v -> v == null || v.isBlank())
              || (EQUALITY_OPERATORS.contains(rule.operator())
                  && rule.expectedValues().size() != 1)) {
            invalidDefinition(
                "RELATION_MATCH requires a relation, target field, match operator, and 1-20 values");
          }
          if (rule.detailId() == null) {
            boolean hasRelation =
                document.relations().stream()
                    .anyMatch(
                        rel ->
                            !rel.retired()
                                && rel.relationId().equals(rule.relationId())
                                && rel.sourceField() != null
                                && rel.sourceField().detailId() == null);
            if (!hasRelation) {
              invalidDefinition("RELATION_MATCH references an unknown root relation");
            }
          } else {
            boolean hasDetail =
                document.details().stream().anyMatch(d -> d.detailId().equals(rule.detailId()));
            if (!hasDetail) {
              invalidDefinition("RELATION_MATCH references an unknown detail");
            }
            boolean hasDetailRelation =
                document.relations().stream()
                    .anyMatch(
                        rel ->
                            !rel.retired()
                                && rel.relationId().equals(rule.relationId())
                                && rel.sourceField() != null
                                && rule.detailId().equals(rel.sourceField().detailId()));
            if (!hasDetailRelation) {
              invalidDefinition("RELATION_MATCH references an unknown detail relation");
            }
          }
        }
        case DETAIL_COUNT, DETAIL_RANGE, DETAIL_SUM -> {
          var detail =
              document.details().stream()
                  .filter(d -> d.detailId().equals(rule.detailId()))
                  .findFirst()
                  .orElseThrow(() -> definition("Constraint references an unknown detail"));
          if (rule.kind() != FormValidationConstraint.Kind.DETAIL_COUNT) {
            numeric(field(detail.fields(), rule.detailFieldId()));
          }
          if (rule.kind() == FormValidationConstraint.Kind.DETAIL_SUM) {
            numeric(field(document.fields(), rule.fieldId()));
          }
        }
        default -> throw definition("Unsupported constraint");
      }
      if (Set.of(
              FormValidationConstraint.Kind.RANGE,
              FormValidationConstraint.Kind.DETAIL_COUNT,
              FormValidationConstraint.Kind.DETAIL_RANGE)
          .contains(rule.kind())) {
        if (rule.minimum() == null && rule.maximum() == null) {
          invalidDefinition("Range needs a bound");
        }
        try {
          BigDecimal min = bound(rule.minimum());
          BigDecimal max = bound(rule.maximum());
          if (min != null && max != null && min.compareTo(max) > 0) {
            throw new IllegalArgumentException();
          }
          if (rule.kind() == FormValidationConstraint.Kind.DETAIL_COUNT
              && (min != null && (min.intValueExact() < 0 || min.intValueExact() > 40)
                  || max != null && (max.intValueExact() < 0 || max.intValueExact() > 40))) {
            throw new IllegalArgumentException();
          }
        } catch (RuntimeException failure) {
          invalidDefinition("Invalid constraint bounds");
        }
      }
    }
  }

  /**
   * Checks input-only rules; DNA validates every persistent rule after producing current outputs.
   */
  static void validateInputs(
      ApplicationFormDocument document,
      Map<String, Object> values,
      Map<String, List<Map<String, Object>>> details) {
    Map<String, Set<String>> deferredDetails = new java.util.LinkedHashMap<>();
    document
        .details()
        .forEach(
            detail ->
                deferredDetails.put(
                    detail.detailId(),
                    FormRecordValueProviders.forRow(document, detail.detailId(), null, null)
                        .deferred()));
    validateInputs(
        document,
        values,
        details,
        FormRecordValueProviders.forRow(document, null, null, null).deferred(),
        deferredDetails);
  }

  /** Defers exact producer-dependent rules; ordinary input and row-count rules still run here. */
  static void validateInputs(
      ApplicationFormDocument document,
      Map<String, Object> values,
      Map<String, List<Map<String, Object>>> details,
      Set<String> deferred,
      Map<String, Set<String>> deferredDetails) {
    validate(document, values, details, deferred, deferredDetails);
  }

  static void validate(
      ApplicationFormDocument document,
      Map<String, Object> values,
      Map<String, List<Map<String, Object>>> details) {
    validate(document, values, details, Set.of(), Map.of());
  }

  private static void validate(
      ApplicationFormDocument document,
      Map<String, Object> values,
      Map<String, List<Map<String, Object>>> details,
      Set<String> deferred,
      Map<String, Set<String>> deferredDetails) {
    for (var rule : document.constraints()) {
      if (rule.fieldId() != null && deferred.contains(rule.fieldId())
          || rule.otherFieldId() != null && deferred.contains(rule.otherFieldId())
          || rule.detailId() != null
              && rule.detailFieldId() != null
              && deferredDetails
                  .getOrDefault(rule.detailId(), Set.of())
                  .contains(rule.detailFieldId())) {
        continue;
      }
      boolean valid;
      try {
        valid = matches(document, values, details, rule);
      } catch (IllegalArgumentException
          | ArithmeticException
          | java.time.DateTimeException failure) {
        valid = false;
      }
      if (!valid) {
        throw new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, rule.message());
      }
    }
  }

  private static boolean matches(
      ApplicationFormDocument document,
      Map<String, Object> values,
      Map<String, List<Map<String, Object>>> details,
      FormValidationConstraint rule) {
    return switch (rule.kind()) {
      case RANGE -> inRange(decimal(values.get(rule.fieldId())), rule);
      case AFTER ->
          after(
              field(document.fields(), rule.fieldId()).type(),
              values.get(rule.fieldId()),
              values.get(rule.otherFieldId()));
      case COMPARE ->
          compareValues(
              field(document.fields(), rule.fieldId()).type(),
              values.get(rule.fieldId()),
              values.get(rule.otherFieldId()),
              rule.operator());
      case NO_OVERLAP, RELATION_LIMIT, RELATION_MATCH -> true;
      case DETAIL_COUNT -> inRange(BigDecimal.valueOf(details.get(rule.detailId()).size()), rule);
      case DETAIL_RANGE ->
          details.get(rule.detailId()).stream()
              .allMatch(row -> inRange(decimal(row.get(rule.detailFieldId())), rule));
      case DETAIL_SUM ->
          decimal(values.get(rule.fieldId()))
                  .compareTo(
                      details.get(rule.detailId()).stream()
                          .map(row -> decimal(row.get(rule.detailFieldId())))
                          .reduce(BigDecimal.ZERO, BigDecimal::add))
              == 0;
    };
  }

  private static BigDecimal bound(String value) {
    if (value == null) {
      return null;
    }
    if (value.length() > 80 || !value.matches("-?[0-9]+(\\.[0-9]+)?")) {
      throw new IllegalArgumentException();
    }
    return new BigDecimal(value);
  }

  private static BigDecimal decimal(Object value) {
    if (value == null) {
      throw new IllegalArgumentException();
    }
    return new BigDecimal(value.toString());
  }

  private static boolean inRange(BigDecimal value, FormValidationConstraint rule) {
    return (rule.minimum() == null || value.compareTo(bound(rule.minimum())) >= 0)
        && (rule.maximum() == null || value.compareTo(bound(rule.maximum())) <= 0);
  }

  static boolean compareValues(
      FormFieldType type, Object left, Object right, String operator) {
    if (left == null || right == null) {
      return true;
    }
    if (NUMERIC.contains(type)) {
      return compareNumeric(left, right, operator);
    }
    if (TEMPORAL.contains(type)) {
      int cmp =
          switch (type) {
            case DATE -> LocalDate.parse(left.toString()).compareTo(LocalDate.parse(right.toString()));
            case TIME -> LocalTime.parse(left.toString()).compareTo(LocalTime.parse(right.toString()));
            case DATETIME -> Instant.parse(left.toString()).compareTo(Instant.parse(right.toString()));
            default -> throw new IllegalArgumentException();
          };
      return compareOrder(cmp, operator);
    }
    if (EQUALITY_ONLY.contains(type)) {
      String a = type == FormFieldType.UUID ? left.toString().toLowerCase() : left.toString();
      String b = type == FormFieldType.UUID ? right.toString().toLowerCase() : right.toString();
      return switch (operator) {
        case "EQ" -> a.equals(b);
        case "NE" -> !a.equals(b);
        default -> false;
      };
    }
    return false;
  }

  static boolean compareNumeric(Object left, Object right, String operator) {
    if (left == null || right == null) {
      return true;
    }
    return compareOrder(decimal(left).compareTo(decimal(right)), operator);
  }

  private static boolean compareOrder(int cmp, String operator) {
    return switch (operator) {
      case "LT" -> cmp < 0;
      case "LE" -> cmp <= 0;
      case "GT" -> cmp > 0;
      case "GE" -> cmp >= 0;
      case "EQ" -> cmp == 0;
      case "NE" -> cmp != 0;
      default -> false;
    };
  }

  private static boolean after(FormFieldType type, Object left, Object right) {
    if (left == null || right == null) {
      return false;
    }
    return switch (type) {
      case DATE -> LocalDate.parse(left.toString()).isAfter(LocalDate.parse(right.toString()));
      case TIME -> LocalTime.parse(left.toString()).isAfter(LocalTime.parse(right.toString()));
      case DATETIME -> Instant.parse(left.toString()).isAfter(Instant.parse(right.toString()));
      default -> false;
    };
  }

  private static FormFieldDefinition field(List<FormFieldDefinition> fields, String id) {
    return fields.stream()
        .filter(f -> f.fieldId().equals(id))
        .findFirst()
        .orElseThrow(() -> definition("Constraint references an unknown field"));
  }

  private static void numeric(FormFieldDefinition field) {
    if (!NUMERIC.contains(field.type())) {
      invalidDefinition("Constraint requires a numeric field");
    }
  }

  private static void invalidDefinition(String message) {
    throw definition(message);
  }

  private static ApplicationFormException definition(String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }
}
