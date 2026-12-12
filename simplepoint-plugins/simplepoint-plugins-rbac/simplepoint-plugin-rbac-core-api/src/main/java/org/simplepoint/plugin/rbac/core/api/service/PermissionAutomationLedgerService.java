package org.simplepoint.plugin.rbac.core.api.service;

import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationLedgerView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Read-only query service for inspecting tenant-scoped automated permission change history. */
public interface PermissionAutomationLedgerService {

  /** Lists automated permission change ledger rows in the active tenant workspace. */
  Page<PermissionAutomationLedgerView> listCurrentTenant(
      @Nullable Map<String, String> filters, Pageable pageable);
}
