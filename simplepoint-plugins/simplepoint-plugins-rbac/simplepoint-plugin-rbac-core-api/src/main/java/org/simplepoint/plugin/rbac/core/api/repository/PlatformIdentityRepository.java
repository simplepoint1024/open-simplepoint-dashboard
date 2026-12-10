package org.simplepoint.plugin.rbac.core.api.repository;

import java.util.Optional;
import org.simplepoint.security.entity.PlatformIdentity;

/** Repository contract for querying platform identity records. */
public interface PlatformIdentityRepository {
  /** Finds a platform identity by user identifier. */
  Optional<PlatformIdentity> findById(String userId);
}
