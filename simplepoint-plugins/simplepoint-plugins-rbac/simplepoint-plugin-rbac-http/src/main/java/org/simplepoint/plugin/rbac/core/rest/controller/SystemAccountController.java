package org.simplepoint.plugin.rbac.core.rest.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.plugin.rbac.core.api.pojo.command.SystemAccountCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.SystemAccountView;
import org.simplepoint.plugin.rbac.core.api.service.SystemAccountService;
import org.simplepoint.security.entity.PlatformSecurityAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** SYSTEM workspace identity reads and step-up guarded system role assignments. */
@RestController
@RequestMapping("/system/accounts")
@PreAuthorize("isAuthenticated()")
public class SystemAccountController {
  private final SystemAccountService service;

  /** Uses the domain service that rechecks persisted SYSTEM identity on every operation. */
  public SystemAccountController(SystemAccountService service) {
    this.service = service;
  }

  /** Lists caller's effective SYSTEM capabilities and step-up requirements. */
  @GetMapping("/capabilities")
  public Response<Map<String, Object>> capabilities() {
    return Response.okay(service.capabilities());
  }

  /** Returns the account table schema for the SYSTEM identity console. */
  @GetMapping("/schema")
  public Response<Map<String, Object>> accountSchema() {
    return Response.okay(service.accountSchema());
  }

  /** Returns the audit table schema for SYSTEM identity changes. */
  @GetMapping("/audit/schema")
  public Response<Map<String, Object>> auditSchema() {
    return Response.okay(service.auditSchema());
  }

  /** Lists accounts with their delegated SYSTEM operations roles. */
  @GetMapping
  public Response<Page<Map<String, Object>>> list(
      @RequestParam Map<String, String> attributes, Pageable page) {
    return Response.okay(service.list(attributes, page).map(SystemAccountView::project));
  }

  /** Assigns or revokes SYSTEM workspace roles through the dedicated identity control plane. */
  @PutMapping("/{userId}/identity")
  public Response<SystemAccountView> identity(
      @PathVariable("userId") String userId, @RequestBody SystemAccountCommand command) {
    return Response.okay(service.assignIdentity(userId, command));
  }

  /** Returns filtered SYSTEM identity audit records projected through field policies. */
  @GetMapping("/audit")
  public Response<Page<Map<String, Object>>> audit(
      @RequestParam Map<String, String> attributes, Pageable page) {
    return Response.okay(
        service
            .audit(attributes, page)
            .map(
                entry -> {
                  Map<String, Object> fields = new LinkedHashMap<>();
                  fields.put("id", entry.getId());
                  fields.put("actorId", entry.getActorId());
                  fields.put("targetId", entry.getTargetId());
                  fields.put("action", entry.getAction());
                  fields.put("beforeState", entry.getBeforeState());
                  fields.put("afterState", entry.getAfterState());
                  fields.put("reason", entry.getReason());
                  fields.put("occurredAt", entry.getOccurredAt());
                  Map<String, Object> projected =
                      new LinkedHashMap<>(
                          FieldPermissionPolicy.project(PlatformSecurityAudit.class, fields));
                  if (entry.getDisplayLabels() != null && !entry.getDisplayLabels().isEmpty()) {
                    Map<String, Object> visibleLabels = new LinkedHashMap<>();
                    entry
                        .getDisplayLabels()
                        .forEach(
                            (key, label) -> {
                              Object visible = projected.get(key);
                              if (visible instanceof String text
                                  && !"***".equals(text)
                                  && text.equals(label.id())) {
                                visibleLabels.put(key, label);
                              }
                            });
                    if (!visibleLabels.isEmpty()) {
                      projected.put("$displayLabels", visibleLabels);
                    }
                  }
                  return projected;
                }));
  }
}
