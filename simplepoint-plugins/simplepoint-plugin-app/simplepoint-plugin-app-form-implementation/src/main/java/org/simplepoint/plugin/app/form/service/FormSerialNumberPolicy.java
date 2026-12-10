package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDraftView.PublishedSerialRule;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;

/**
 * Publication fixes the rule for the lifetime of the owning field, independently of its layouts.
 */
final class FormSerialNumberPolicy {
  private FormSerialNumberPolicy() {}

  static List<PublishedSerialRule> publishedRules(ApplicationFormDocument document) {
    if (document == null) {
      return List.of();
    }
    var result = new ArrayList<PublishedSerialRule>();
    collect(result, null, document.fields());
    document.details().forEach(detail -> collect(result, detail.detailId(), detail.fields()));
    return List.copyOf(result);
  }

  private static void collect(
      List<PublishedSerialRule> result, String detailId, List<FormFieldDefinition> fields) {
    for (var field : fields) {
      if (field.serialNumber() != null) {
        result.add(new PublishedSerialRule(detailId, field.fieldId(), field.serialNumber()));
      }
    }
  }

  static void validate(ApplicationFormDocument published, ApplicationFormDocument candidate) {
    if (published == null) {
      return;
    }
    validateFields(published.fields(), candidate.fields());
    var details =
        candidate.details().stream()
            .collect(Collectors.toMap(FormDetailDefinition::detailId, Function.identity()));
    for (var detail : published.details()) {
      var next = details.get(detail.detailId());
      validateFields(detail.fields(), next == null ? List.of() : next.fields());
    }
  }

  private static void validateFields(
      List<FormFieldDefinition> existing, List<FormFieldDefinition> candidate) {
    Map<String, FormFieldDefinition> next =
        candidate.stream()
            .collect(Collectors.toMap(FormFieldDefinition::fieldId, Function.identity()));
    for (var field : existing) {
      var replacement = next.get(field.fieldId());
      if (!Objects.equals(
          field.serialNumber(), replacement == null ? null : replacement.serialNumber())) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.SERIAL_RULE_PUBLISHED,
            "Published fields must retain their numbering rules");
      }
    }
  }
}
