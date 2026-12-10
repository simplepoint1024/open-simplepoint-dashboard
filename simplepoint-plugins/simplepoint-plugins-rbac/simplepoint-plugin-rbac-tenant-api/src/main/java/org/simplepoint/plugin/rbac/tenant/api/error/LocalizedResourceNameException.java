package org.simplepoint.plugin.rbac.tenant.api.error;

/** Bounded public error, excluding user-entered names or translations. */
public final class LocalizedResourceNameException extends RuntimeException {
  /** Creates an exception for an invalid localized tenant resource name. */
  public LocalizedResourceNameException() {
    super("tenant.resources.localizedNameInvalid");
  }
}
