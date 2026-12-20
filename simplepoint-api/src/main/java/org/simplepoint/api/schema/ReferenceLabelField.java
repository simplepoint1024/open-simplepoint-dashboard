package org.simplepoint.api.schema;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an entity or DTO field as carrying an opaque identity whose human-readable display label is
 * projected alongside the row (typically in {@code $displayLabels}).
 *
 * <p>JSON Schema generators emit {@code x-reference-labels} so {@code SimpleTable} and {@code
 * DataTable} automatically render the projected display label via {@code ReferenceLabel} without
 * leaking raw UUIDs.</p>
 */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ReferenceLabelField {

  /** Top-level row map property carrying field-keyed {@link ReferenceLabel} projections. */
  String value() default "$displayLabels";
}
