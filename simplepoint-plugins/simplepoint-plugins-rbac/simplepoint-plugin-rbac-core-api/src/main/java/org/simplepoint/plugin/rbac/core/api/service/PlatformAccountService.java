package org.simplepoint.plugin.rbac.core.api.service;

import org.simplepoint.plugin.rbac.core.api.pojo.command.PlatformAccountCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PlatformAccountView;
import org.simplepoint.security.entity.PlatformSecurityAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Service contract for managing platform-level user accounts and security audits. */
public interface PlatformAccountService {
  /** Returns available platform account management capabilities for the current caller. */
  java.util.Map<String, Object> capabilities();

  /** Returns the UI table schema for platform account administration. */
  java.util.Map<String, Object> accountSchema();

  /** Returns the UI table schema for platform security audit records. */
  java.util.Map<String, Object> auditSchema();

  /** Pages platform accounts matching the given filter attributes. */
  Page<PlatformAccountView> list(java.util.Map<String, String> attributes, Pageable pageable);

  /** Creates a new platform account. */
  PlatformAccountView create(PlatformAccountCommand command);

  /** Updates an existing platform account. */
  PlatformAccountView update(String userId, PlatformAccountCommand command);

  /** Assigns or updates the platform identity role for an account. */
  PlatformAccountView assignIdentity(String userId, PlatformAccountCommand command);

  /** Pages platform security audit entries matching the given filter attributes. */
  Page<PlatformSecurityAudit> audit(java.util.Map<String, String> attributes, Pageable pageable);
}
