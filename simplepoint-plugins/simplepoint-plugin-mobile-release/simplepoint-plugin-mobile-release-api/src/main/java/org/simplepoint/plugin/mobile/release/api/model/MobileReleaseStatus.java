package org.simplepoint.plugin.mobile.release.api.model;

/** Publication lifecycle states for a mobile application release. */
public enum MobileReleaseStatus {
  /** Editable draft not yet visible to mobile clients. */
  DRAFT,
  /** Published release eligible for mobile update checks and downloads. */
  PUBLISHED,
  /** Deprecated release retained for history and excluded from latest checks. */
  DEPRECATED
}
