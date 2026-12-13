package org.simplepoint.plugin.app.form.service;

import java.util.List;
import java.util.Objects;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;

/**
 * Prevents implicitly dropping or mutating owned detail structures while allowing strictly
 * backward-compatible additive optional or computed detail columns.
 */
final class FormDetailEvolutionPolicy {
  private FormDetailEvolutionPolicy() {}

  static void validate(
      ApplicationFormDocument previous,
      ApplicationFormDocument next,
      FormStorageProjectionCompiler compiler) {
    for (var old : previous.details()) {
      var replacement =
          next.details().stream()
              .filter(detail -> detail.detailId().equals(old.detailId()))
              .findFirst();
      if (replacement.isEmpty()
          || !Objects.equals(old.storageCode(), replacement.get().storageCode())
          || !compatibleFields(old.fields(), replacement.get().fields())) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.PUBLICATION_REVIEW_REQUIRED,
            "Existing detail definitions must remain unchanged; add a new collection for a new"
                + " structure");
      }
      // When no new persistent fields were added, the compiled storage checksum must also remain
      // unchanged (guarding against subtle schema drift on existing fields).
      long oldPersistentCount = old.fields().stream().filter(FormFieldDefinition::persistent).count();
      long nextPersistentCount =
          replacement.get().fields().stream().filter(FormFieldDefinition::persistent).count();
      if (oldPersistentCount == nextPersistentCount
          && !compiler
              .compileDetail(old, "owner")
              .checksum()
              .equals(compiler.compileDetail(replacement.get(), "owner").checksum())) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.PUBLICATION_REVIEW_REQUIRED,
            "Existing detail definitions must remain unchanged; add a new collection for a new"
                + " structure");
      }
    }
  }

  private static boolean compatibleFields(
      List<FormFieldDefinition> previousFields, List<FormFieldDefinition> nextFields) {
    List<FormFieldDefinition> oldPersistent =
        previousFields.stream()
            .filter(FormFieldDefinition::persistent)
            .map(FormDetailEvolutionPolicy::withoutPresentation)
            .toList();
    List<FormFieldDefinition> nextPersistent =
        nextFields.stream()
            .filter(FormFieldDefinition::persistent)
            .map(FormDetailEvolutionPolicy::withoutPresentation)
            .toList();
    if (nextPersistent.size() < oldPersistent.size()) {
      return false;
    }
    if (!nextPersistent.subList(0, oldPersistent.size()).equals(oldPersistent)) {
      return false;
    }
    // Newly appended persistent detail columns must be nullable/optional (or computed) so existing
    // owned detail rows never fail schema migration or runtime reads.
    for (int i = oldPersistent.size(); i < nextPersistent.size(); i++) {
      FormFieldDefinition added = nextPersistent.get(i);
      if (added.storageRequired()
          || added.submitRequired()
          || added.storageMode() == FormStorageMode.REFERENCE) {
        return false;
      }
    }
    return true;
  }

  /**
   * Display labels do not migrate owned rows; every storage, value and behavioral property still
   * participates.
   */
  private static FormFieldDefinition withoutPresentation(FormFieldDefinition field) {
    return new FormFieldDefinition(
        field.fieldId(),
        field.storageCode(),
        field.storageLabel(),
        field.storageLabel(),
        field.type(),
        field.storageMode(),
        field.submitRequired(),
        field.storageRequired(),
        field.length(),
        field.precision(),
        field.scale(),
        field.defaultValue(),
        field.choices().stream().map(choice -> new FormChoiceOption(choice.value(), "")).toList(),
        field.writePolicy(),
        field.validation(),
        field.access(),
        field.calculation(),
        null,
        field.serialNumber(),
        field.dynamicDefault());
  }
}
