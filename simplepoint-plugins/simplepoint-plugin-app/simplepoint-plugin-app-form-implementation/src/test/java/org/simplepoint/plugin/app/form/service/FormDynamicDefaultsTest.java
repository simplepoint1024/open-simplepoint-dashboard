package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormDynamicDefault;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;

class FormDynamicDefaultsTest {

  private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-11T08:30:00Z"), SHANGHAI);

  @Test
  void resolvesContextualDefaultsAndPreservesExplicitClientValues() {
    FormFieldDefinition applicant =
        dynamicField("applicantId", FormFieldType.STRING, 64, FormDynamicDefault.CURRENT_USER);
    FormFieldDefinition dept =
        dynamicField("departmentId", FormFieldType.STRING, 64, FormDynamicDefault.CURRENT_DEPT);
    FormFieldDefinition date =
        dynamicField("reportDate", FormFieldType.DATE, null, FormDynamicDefault.TODAY);
    FormFieldDefinition created =
        dynamicField("createdTs", FormFieldType.DATETIME, null, FormDynamicDefault.NOW);
    ApplicationFormDocument doc =
        new ApplicationFormDocument(
            "1", List.of(applicant, dept, date, created), List.of(), List.of(), List.of());

    Map<String, Object> filled =
        FormDynamicDefaults.fillMissingForCreate(
            doc,
            Map.of("applicantId", "explicit-user", "reportDate", ""),
            "actor-1",
            "dept-1",
            SHANGHAI,
            FIXED_CLOCK);

    assertThat(filled.get("applicantId")).isEqualTo("explicit-user");
    assertThat(filled.get("departmentId")).isEqualTo("dept-1");
    assertThat(filled.get("reportDate")).isEqualTo("2026-12-11");
    assertThat(filled.get("createdTs")).isEqualTo("2026-12-11T08:30:00Z");
  }

  @Test
  void leavesDepartmentEmptyWhenActorHasNoOrganization() {
    FormValue resolved =
        FormDynamicDefaults.resolve(
            FormDynamicDefault.CURRENT_DEPT, "actor-1", null, SHANGHAI, FIXED_CLOCK);
    assertThat(resolved).isNull();
  }

  @Test
  void validatorAcceptsCompatibleDynamicDefaultsAndRejectsMismatchedTypes() {
    FormDocumentValidator validator = new FormDocumentValidator(new DefaultFormComponentRegistry());
    FormFieldDefinition okField =
        dynamicField("applicantId", FormFieldType.STRING, 64, FormDynamicDefault.CURRENT_USER);
    ApplicationFormDocument validDoc = documentWithField(okField, "field.user");
    validator.validate(validDoc);

    FormFieldDefinition wrongType =
        dynamicField("badDate", FormFieldType.STRING, 64, FormDynamicDefault.TODAY);
    assertThatThrownBy(() -> validator.validate(documentWithField(wrongType, "field.text")))
        .isInstanceOf(ApplicationFormException.class);

    FormFieldDefinition bothDefaults =
        new FormFieldDefinition(
            "both",
            "both",
            "Both",
            "Both",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            64,
            null,
            null,
            new FormValue(FormValueKind.STRING, "fixed"),
            List.of(),
            null,
            null,
            null,
            null,
            null,
            null,
            FormDynamicDefault.CURRENT_USER);
    assertThatThrownBy(() -> validator.validate(documentWithField(bothDefaults, "field.text")))
        .isInstanceOf(ApplicationFormException.class);
  }

  private static FormFieldDefinition dynamicField(
      final String id,
      final FormFieldType type,
      final Integer length,
      final FormDynamicDefault dynamicDefault) {
    return new FormFieldDefinition(
        id,
        id.toLowerCase(),
        id,
        id,
        type,
        FormStorageMode.STORED,
        false,
        false,
        length,
        null,
        null,
        null,
        List.of(),
        null,
        null,
        null,
        null,
        null,
        null,
        dynamicDefault);
  }

  private static ApplicationFormDocument documentWithField(
      final FormFieldDefinition field, final String componentType) {
    FormComponentDefinition input =
        new FormComponentDefinition(
            "c_" + field.fieldId(),
            componentType,
            "1",
            field.fieldId(),
            12,
            field.label(),
            null,
            null,
            null,
            false,
            Map.of(),
            List.of());
    FormComponentDefinition root =
        new FormComponentDefinition(
            "root",
            "layout.form",
            "1",
            null,
            24,
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            List.of(input));
    return new ApplicationFormDocument(
        "1",
        List.of(field),
        List.of(),
        List.of(new FormSceneDefinition("main", "main", "Main", FormSceneType.MAIN, null, root)),
        List.of());
  }
}
