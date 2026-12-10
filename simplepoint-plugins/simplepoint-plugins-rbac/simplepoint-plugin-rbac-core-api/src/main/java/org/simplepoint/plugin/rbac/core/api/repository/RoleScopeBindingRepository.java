package org.simplepoint.plugin.rbac.core.api.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.security.entity.RoleScopeBinding;

/** Tenant-qualified access to role policy bindings. */
public interface RoleScopeBindingRepository {
  /** Finds the scope binding for a role within a tenant. */
  Optional<RoleScopeBinding> findByTenantIdAndRoleId(String tenantId, String roleId);

  /** Lists scope bindings for the specified roles within a tenant. */
  List<RoleScopeBinding> findByTenantIdAndRoleIdIn(String tenantId, Collection<String> roleIds);

  /** Persists the given role scope binding. */
  RoleScopeBinding save(RoleScopeBinding binding);
}
