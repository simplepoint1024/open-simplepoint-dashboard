package org.simplepoint.workflow.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DelegationView;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.SaveDelegationCommand;
import org.simplepoint.plugin.workflow.api.service.WorkflowCenterService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Out-of-office approval proxy rule endpoints. */
@RestController
@org.simplepoint.core.permission.DomainDataAuthorization
@RequestMapping("/delegations")
@Tag(name = "审批代理规则", description = "个人或管理员配置请假/出差审批代理")
public class WorkflowDelegationController {

  private final WorkflowCenterService service;

  /** Creates the delegation endpoint adapter. */
  public WorkflowDelegationController(final WorkflowCenterService service) {
    this.service = service;
  }

  /** Pages approval delegation rules visible to the current user. */
  @GetMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('workflow.tasks.handle',"
          + " 'workflow.instances.participate', 'workflow.instances.view')")
  @Operation(summary = "查询审批代理规则列表")
  public Response<PageResult<DelegationView>> list(
      @RequestParam(name = "includeAll", defaultValue = "false") final boolean includeAll,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(service.delegations(includeAll, page, size));
  }

  /** Creates a new approval delegation rule. */
  @PostMapping
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('workflow.tasks.handle',"
          + " 'workflow.instances.participate', 'workflow.instances.view')")
  @Operation(summary = "新增审批代理规则")
  public Response<DelegationView> create(@RequestBody final SaveDelegationCommand command) {
    return Response.okay(service.createDelegation(command));
  }

  /** Updates an existing approval delegation rule. */
  @PutMapping("/{id}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('workflow.tasks.handle',"
          + " 'workflow.instances.participate', 'workflow.instances.view')")
  @Operation(summary = "更新审批代理规则")
  public Response<DelegationView> update(
      @PathVariable("id") final String id, @RequestBody final SaveDelegationCommand command) {
    return Response.okay(service.updateDelegation(id, command));
  }

  /** Deletes an approval delegation rule. */
  @DeleteMapping("/{id}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('workflow.tasks.handle',"
          + " 'workflow.instances.participate', 'workflow.instances.view')")
  @Operation(summary = "删除审批代理规则")
  public Response<Void> delete(@PathVariable("id") final String id) {
    service.deleteDelegation(id);
    return Response.okay();
  }
}
