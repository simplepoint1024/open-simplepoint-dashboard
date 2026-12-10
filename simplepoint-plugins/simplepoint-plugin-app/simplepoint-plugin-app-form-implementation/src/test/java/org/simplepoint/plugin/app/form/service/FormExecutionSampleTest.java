package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Sample;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

class FormExecutionSampleTest {
  private static final Map<String, String> POLICY =
      Map.of(
          RecordPermissionModel.key("model") + "#" + RecordPermissionModel.field("secret"),
              "HIDDEN",
          RecordPermissionModel.key("items-model") + "#" + RecordPermissionModel.field("secret"),
              "MASKED");

  @Test
  void normalizesDetailAndParentUsingDistinctProtectedModelIdentities() {
    var sample =
        new Sample(
            Map.of("qty", "9007199254740993.12"), Map.of("items", List.of(Map.of("qty", "12"))));
    var a = FormExecutionSample.record(form(), sample, POLICY);
    var b = FormExecutionSample.record(form(), sample, POLICY);
    assertThat(a).isEqualTo(b);
    assertThat(a.values()).containsEntry("qty", "9007199254740993.12").doesNotContainKey("secret");
    var row = FormDetailRecordCoordinator.parseRows(a.values().get("items")).getFirst();
    assertThat(row.id()).isNotNull().isNotEqualTo(a.id());
    assertThat(row.values()).containsEntry("qty", "12.00").doesNotContainKey("secret");
    var omitted = FormExecutionSample.record(form(), new Sample(null, null), POLICY);
    assertThat(omitted.values()).containsEntry("qty", null).containsEntry("items", List.of());
  }

  @Test
  void rejectsHiddenFieldsForgedSystemAttributesAndOverprecisionBeforeAnyProjection() {
    for (var sample :
        List.of(
            new Sample(Map.of("secret", "x"), null),
            new Sample(Map.of("recordId", "business-record"), null),
            new Sample(null, Map.of("items", List.of(Map.of("secret", "x")))),
            new Sample(null, Map.of("items", List.of(Map.of("id", "existing")))),
            new Sample(null, Map.of("externalReceipt", List.of())))) {
      assertThatThrownBy(() -> FormExecutionSample.record(form(), sample, POLICY))
          .isInstanceOfSatisfying(
              ApplicationFormException.class,
              error ->
                  assertThat(error.errorCode())
                      .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));
    }
    assertThatThrownBy(
            () ->
                FormExecutionSample.record(
                    form(), new Sample(Map.of("qty", "1.001"), null), POLICY))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            error ->
                assertThat(error.errorCode()).isEqualTo(ApplicationFormErrorCode.RECORD_INVALID));
  }

  private static PublishedApplicationForm form() {
    var qty =
        new FormFieldDefinition(
            "qty",
            "qty",
            "Quantity",
            "Quantity",
            FormFieldType.DECIMAL,
            FormStorageMode.STORED,
            false,
            false,
            null,
            19,
            2,
            null,
            List.of());
    var secret =
        new FormFieldDefinition(
            "secret",
            "secret",
            "Secret",
            "Secret",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            40,
            null,
            null,
            null,
            List.of());
    var doc =
        new ApplicationFormDocument(
            "1",
            List.of(qty, secret),
            List.of(),
            List.of(),
            List.of(),
            List.of(
                new FormDetailDefinition(
                    "items", "items", "Items", List.of(qty, secret), List.of())));
    return new PublishedApplicationForm(
        "tenant",
        "app",
        "page",
        "Page",
        "form",
        "Form",
        1,
        "page-resource",
        "model",
        1,
        "a".repeat(64),
        doc,
        1,
        0,
        List.of(new FormDetailBinding("items", "items-model", 1, "b".repeat(64))),
        null);
  }
}
