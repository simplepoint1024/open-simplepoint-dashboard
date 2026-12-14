package org.simplepoint.plugin.rbac.tenant.api.service;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Read-only, bounded tenant organization and active member directory for authenticated platform
 * services such as the contacts module.
 */
@RemoteContract(name = "saas.contacts-directory", version = "1")
public interface ContactsDirectory {

  /** Finds a nondeleted tenant summary by tenant identifier. */
  @RemoteOperation(idempotent = true)
  Optional<TenantSummary> findTenant(String tenantId);

  /** Lists enabled nondeleted organizations within one tenant, ordered by sort and name. */
  @RemoteOperation(idempotent = true)
  List<OrganizationNode> listEnabledOrganizations(String tenantId);

  /** Lists active enabled members of one tenant (including an active tenant owner). */
  @RemoteOperation(idempotent = true)
  List<MemberSnapshot> listActiveMembers(String tenantId);

  /** Finds one active enabled member within one tenant. */
  @RemoteOperation(idempotent = true)
  Optional<MemberSnapshot> findActiveMember(String tenantId, String userId);
}
