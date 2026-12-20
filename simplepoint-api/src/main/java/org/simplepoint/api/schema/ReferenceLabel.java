package org.simplepoint.api.schema;

import java.io.Serializable;

/**
 * Server-projected display label for an opaque reference identity (user, department, tenant, or
 * role). Matches the frontend {@code ReferenceLabel} contract {@code {id, label}}.
 *
 * @param id exact visible reference identifier in the same response row
 * @param label human-readable display label, or {@code null} when unavailable
 */
public record ReferenceLabel(String id, String label) implements Serializable {

  /** Creates a projection entry when {@code id} is non-blank, otherwise returns {@code null}. */
  public static ReferenceLabel of(final String id, final String label) {
    if (id == null || id.isBlank()) {
      return null;
    }
    String normalizedLabel = label == null || label.isBlank() ? null : label.trim();
    return new ReferenceLabel(id, normalizedLabel);
  }
}
