package org.simplepoint.plugin.rbac.tenant.api.service;

import org.simplepoint.plugin.rbac.tenant.api.vo.AuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.AuditIdentityRequest;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityRequest;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/** Internal name projection for audit IDs already authorized by the owning business service. */
@RemoteContract(name = "saas.audit-identities", version = "2")
public interface AuditIdentityDirectory {
  /** Resolves only requested identities in one tenant; never grants directory search access. */
  @RemoteOperation(idempotent = true)
  AuditIdentityLabels resolve(AuditIdentityRequest request);

  /**
   * Resolves bounded user, tenant, department, and role display labels for SYSTEM/PLATFORM audit
   * and governance projections whose records span multiple scopes.
   */
  @RemoteOperation(idempotent = true)
  default GlobalAuditIdentityLabels resolveGlobal(GlobalAuditIdentityRequest request) {
    return GlobalAuditIdentityLabels.EMPTY;
  }
}
