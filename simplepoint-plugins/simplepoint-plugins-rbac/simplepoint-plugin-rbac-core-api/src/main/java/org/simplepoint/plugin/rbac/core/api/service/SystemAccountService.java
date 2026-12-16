package org.simplepoint.plugin.rbac.core.api.service;

import java.util.Map;
import org.simplepoint.plugin.rbac.core.api.pojo.command.SystemAccountCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.SystemAccountView;
import org.simplepoint.security.entity.PlatformSecurityAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Dedicated SYSTEM workspace role assignment & audit control plane. */
public interface SystemAccountService {
  /** Lists accounts with their delegated SYSTEM operations roles. */
  Page<SystemAccountView> list(Map<String, String> attributes, Pageable pageable);

  /** Returns the account table schema for the SYSTEM identity console. */
  Map<String, Object> accountSchema();

  /** Returns the security audit table schema for SYSTEM identity changes. */
  Map<String, Object> auditSchema();

  /** Returns effective SYSTEM-scope capabilities and 2FA step-up requirements for the caller. */
  Map<String, Object> capabilities();

  /** Assigns or revokes delegated SYSTEM roles after step-up and optimistic revision checks. */
  SystemAccountView assignIdentity(String userId, SystemAccountCommand command);

  /** Lists SYSTEM identity change audit entries. */
  Page<PlatformSecurityAudit> audit(Map<String, String> attributes, Pageable pageable);
}
