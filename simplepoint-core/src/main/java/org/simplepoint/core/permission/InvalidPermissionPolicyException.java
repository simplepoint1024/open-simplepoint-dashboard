package org.simplepoint.core.permission;

/** A bounded, user-facing validation failure from the permission configuration domain. */
public class InvalidPermissionPolicyException extends IllegalArgumentException {
  /** Creates an exception with a bounded, user-facing validation message. */
  public InvalidPermissionPolicyException(String message) {
    super(message);
  }
}
