package org.simplepoint.plugin.rbac.core.rest.controller;

import java.util.Map;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationLedgerView;
import org.simplepoint.plugin.rbac.core.api.service.PermissionAutomationLedgerService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only HTTP endpoint exposing tenant automated permission change audit history. */
@RestController
@RequestMapping("/permission-automation")
@PreAuthorize("isAuthenticated()")
public class PermissionAutomationLedgerController {

  private final PermissionAutomationLedgerService ledgerService;

  /** Creates the ledger query controller. */
  public PermissionAutomationLedgerController(
      final PermissionAutomationLedgerService ledgerService) {
    this.ledgerService = ledgerService;
  }

  /** Lists automated permission change ledger rows in the active tenant workspace. */
  @GetMapping("/ledger")
  @DomainDataAuthorization
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('users.view','users.config.role',"
          + "'roles.view','roles.config.resource')")
  public Response<Page<PermissionAutomationLedgerView>> ledger(
      @RequestParam(required = false) final Map<String, String> filters, final Pageable pageable) {
    return Response.okay(ledgerService.listCurrentTenant(filters, pageable));
  }
}
