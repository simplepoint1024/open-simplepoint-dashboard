package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.numbering.SerialNumberRule;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;

class FormSerialNumberPolicyTest {
  private static FormFieldDefinition field(String expression, int start) {
    var rule =
        new SerialNumberRule(
            1,
            SerialNumberRule.Mode.CUSTOM,
            expression,
            SerialNumberRule.Reset.NEVER,
            "UTC",
            start);
    return new FormFieldDefinition(
        "number",
        "number",
        "Number",
        "Number",
        FormFieldType.STRING,
        FormStorageMode.STORED,
        false,
        false,
        120,
        null,
        null,
        null,
        List.of(),
        null,
        null,
        null,
        null,
        null,
        rule);
  }

  private static ApplicationFormDocument document(
      FormFieldDefinition parent, FormFieldDefinition detail) {
    return new ApplicationFormDocument(
        "1",
        List.of(parent),
        List.of(),
        List.of(),
        List.of(),
        List.of(new FormDetailDefinition("lines", "lines", "Lines", List.of(detail), List.of())));
  }

  @Test
  void freezesTheRuleWithinEachModelAndAllowsNewUnpublishedNumbers() {
    var first = field("2{seq:1}", 1);
    var second = field("L-{seq:3}", 5);
    var published = document(first, second);
    FormSerialNumberPolicy.validate(null, document(second, first));
    FormSerialNumberPolicy.validate(published, document(first, second));
    assertThat(FormSerialNumberPolicy.publishedRules(published)).hasSize(2);
    for (var candidate :
        List.of(
            document(field("{seq:1}", 1), second),
            document(first, field("L-{seq:3}", 10)),
            document(second, first),
            new ApplicationFormDocument("1", List.of(), List.of(), List.of(), List.of()))) {
      assertThatThrownBy(() -> FormSerialNumberPolicy.validate(published, candidate))
          .isInstanceOfSatisfying(
              ApplicationFormException.class,
              e ->
                  assertThat(e.errorCode())
                      .isEqualTo(ApplicationFormErrorCode.SERIAL_RULE_PUBLISHED));
    }
  }
}
