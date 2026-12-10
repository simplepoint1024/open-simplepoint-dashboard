package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** Browser-safe field metadata required to render an authorized immutable form. */
public record ApplicationFormRuntimeFieldDefinition(
    String fieldId,
    String label,
    FormFieldType type,
    boolean submitRequired,
    Integer length,
    Integer precision,
    Integer scale,
    FormValue defaultValue,
    List<FormChoiceOption> choices,
    @JsonInclude(JsonInclude.Include.NON_NULL) FormFieldWritePolicy writePolicy,
    @JsonInclude(JsonInclude.Include.NON_NULL) FormFieldValidation validation,
    @JsonInclude(JsonInclude.Include.NON_NULL) FormFieldAccess access,
    @JsonInclude(JsonInclude.Include.NON_NULL) Boolean calculated,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        @org.simplepoint.api.schema.LocalizedField(maxLength = 120)
        org.simplepoint.api.locale.LocalizedText labelLocalization,
    @JsonInclude(JsonInclude.Include.NON_NULL)
        org.simplepoint.plugin.app.form.api.model.relation.FormRuntimeReference reference,
    @JsonInclude(JsonInclude.Include.NON_NULL)
        org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping.Mode
            referenceValueMode,
    @JsonInclude(JsonInclude.Include.NON_NULL) Boolean generatedSerialNumber) {

  /** Creates runtime field metadata without a generated serial-number marker. */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy,
      FormFieldValidation validation,
      FormFieldAccess access,
      Boolean calculated,
      org.simplepoint.api.locale.LocalizedText labelLocalization,
      org.simplepoint.plugin.app.form.api.model.relation.FormRuntimeReference reference,
      org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping.Mode
          referenceValueMode) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        writePolicy,
        validation,
        access,
        calculated,
        labelLocalization,
        reference,
        referenceValueMode,
        null);
  }

  /** Keeps ordinary runtime field metadata unchanged when no relation provides its value. */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy,
      FormFieldValidation validation,
      FormFieldAccess access,
      Boolean calculated,
      org.simplepoint.api.locale.LocalizedText labelLocalization,
      org.simplepoint.plugin.app.form.api.model.relation.FormRuntimeReference reference) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        writePolicy,
        validation,
        access,
        calculated,
        labelLocalization,
        reference,
        null);
  }

  /**
   * Existing snapshots do not acquire reference capabilities from field names or raw UUID values.
   */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy,
      FormFieldValidation validation,
      FormFieldAccess access,
      Boolean calculated,
      org.simplepoint.api.locale.LocalizedText labelLocalization) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        writePolicy,
        validation,
        access,
        calculated,
        labelLocalization,
        null);
  }

  /** Retains source and snapshot compatibility when translated labels are absent. */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy,
      FormFieldValidation validation,
      FormFieldAccess access,
      Boolean calculated) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        writePolicy,
        validation,
        access,
        calculated,
        null);
  }

  /** Older runtime snapshots contain no calculation capability marker. */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy,
      FormFieldValidation validation,
      FormFieldAccess access) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        writePolicy,
        validation,
        access,
        null);
  }

  /** Preserves legacy documents without operation policies. */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy,
      FormFieldValidation validation) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        writePolicy,
        validation,
        null);
  }

  /** Keeps choice metadata immutable. */
  public ApplicationFormRuntimeFieldDefinition {
    labelLocalization =
        labelLocalization == null
            ? null
            : org.simplepoint.api.locale.LocalizedTexts.validate(labelLocalization, 120, 32);
    calculated = Boolean.TRUE.equals(calculated) ? Boolean.TRUE : null;
    generatedSerialNumber = Boolean.TRUE.equals(generatedSerialNumber) ? Boolean.TRUE : null;
    choices = choices == null ? List.of() : List.copyOf(choices);
    writePolicy = writePolicy == FormFieldWritePolicy.EDITABLE ? null : writePolicy;
  }

  /** Preserves callers rendering legacy editable fields. */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        null);
  }

  /** Backward-compatible constructor for fields without business validation. */
  public ApplicationFormRuntimeFieldDefinition(
      String fieldId,
      String label,
      FormFieldType type,
      boolean submitRequired,
      Integer length,
      Integer precision,
      Integer scale,
      FormValue defaultValue,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy) {
    this(
        fieldId,
        label,
        type,
        submitRequired,
        length,
        precision,
        scale,
        defaultValue,
        choices,
        writePolicy,
        null);
  }
}
