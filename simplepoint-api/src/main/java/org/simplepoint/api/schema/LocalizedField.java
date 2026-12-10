package org.simplepoint.api.schema;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares a localized field value, independently of the translation of its schema title. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.METHOD})
public @interface LocalizedField {
  /** Returns the maximum permitted text length in Unicode code points. */
  int maxLength() default 255;

  /** Returns the maximum number of language translations allowed. */
  int maxLanguages() default 32;

  /** Returns whether the localized field accepts multiline text. */
  boolean multiline() default false;

  /** Returns whether tenant-level display overrides are permitted for this field. */
  boolean tenantOverride() default true;
}
