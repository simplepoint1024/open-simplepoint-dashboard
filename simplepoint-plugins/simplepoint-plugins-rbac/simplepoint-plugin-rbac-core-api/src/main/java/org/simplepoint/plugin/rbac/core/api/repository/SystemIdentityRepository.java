package org.simplepoint.plugin.rbac.core.api.repository;

import java.util.Optional;
import org.simplepoint.security.entity.SystemIdentity;

/** Repository contract for querying delegated SYSTEM workspace identity records. */
public interface SystemIdentityRepository {
  /** Finds a system operations identity by user identifier. */
  Optional<SystemIdentity> findById(String userId);
}
