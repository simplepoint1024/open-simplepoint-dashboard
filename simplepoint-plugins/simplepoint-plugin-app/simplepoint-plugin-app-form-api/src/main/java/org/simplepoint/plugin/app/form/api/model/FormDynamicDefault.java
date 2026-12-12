package org.simplepoint.plugin.app.form.api.model;

/** Server-resolved dynamic contextual default applied on record creation and runtime projection. */
public enum FormDynamicDefault {
  CURRENT_USER,
  CURRENT_DEPT,
  TODAY,
  NOW;

  /** Returns whether this dynamic default produces a value compatible with the field type. */
  public boolean supports(final FormFieldType type) {
    if (type == null) {
      return false;
    }
    return switch (this) {
      case CURRENT_USER, CURRENT_DEPT -> type == FormFieldType.STRING;
      case TODAY -> type == FormFieldType.DATE;
      case NOW -> type == FormFieldType.DATETIME;
    };
  }
}
