package org.simplepoint.plugin.rbac.core.api.service;

import java.util.Collection;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationCandidate;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationResult;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationValidation;
import org.simplepoint.remoting.RemoteContract;

/**
 * Trusted service contract for tenant-scoped automated membership and role mutations.
 *
 * <p>Operations are strictly idempotent by {@code command.operationId()}, enforce tenant boundaries
 * and anti-escalation guardrails on the identity side, refresh authorization versions, and record
 * durable audit receipts.
 */
@RemoteContract(name = "identity.permission-automation", version = "1")
public interface IdentityPermissionAutomationPort {

  /** Executes an idempotent tenant membership or role automation mutation. */
  PermissionAutomationResult execute(PermissionAutomationCommand command);

  /** Validates that requested role IDs belong to the tenant and satisfy admin-role policy. */
  PermissionAutomationValidation validateRoles(
      String tenantId, Collection<String> roleIds, boolean allowProtectedAdminRoles);

  /** Inspects a user's current tenant membership and roles for rule dry-run previews. */
  PermissionAutomationCandidate inspectCandidate(String tenantId, String userId);
}
