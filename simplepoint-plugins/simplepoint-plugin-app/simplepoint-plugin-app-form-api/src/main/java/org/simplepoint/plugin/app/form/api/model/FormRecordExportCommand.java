package org.simplepoint.plugin.app.form.api.model;

import java.util.List;

/** Export request preserving the active record filter, sorting, target format, and columns. */
public record FormRecordExportCommand(
    String format,
    List<String> fieldIds,
    ApplicationFormRecordFilter filter,
    List<ApplicationFormRecordSort> sorts) {
  /** Normalizes optional field selection and sort ordering into immutable lists. */
  public FormRecordExportCommand {
    fieldIds = fieldIds == null ? List.of() : List.copyOf(fieldIds);
    sorts = sorts == null ? List.of() : List.copyOf(sorts);
  }
}
