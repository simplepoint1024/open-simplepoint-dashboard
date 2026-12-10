package org.simplepoint.app.form.controller;

import java.util.Map;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription;
import org.simplepoint.plugin.app.form.service.FormEventIntegrationService;
import org.simplepoint.plugin.app.form.service.FormExternalResultService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Browser grants and client-scoped subscription and delivery operations. */
@RestController
public class FormEventIntegrationController {
  private static final String MANAGEMENT =
      "/applications/{applicationId}/pages/{pageId}/event-subscriptions";
  private static final String SUBSCRIPTIONS = "/internal/integration/form-subscriptions";
  private static final String CLIENT = "hasAuthority('SCOPE_service-router.invoke')";
  private static final String MANAGER =
      ApplicationWorkbenchResources.CAN_VIEW
          + " and "
          + ApplicationWorkbenchResources.CAN_PUBLISH_FORM;
  private final FormEventIntegrationService service;

  private final FormExternalResultService external;

  /** Creates the form event integration controller. */
  public FormEventIntegrationController(
      FormEventIntegrationService service, FormExternalResultService external) {
    this.service = service;
    this.external = external;
  }

  /** Returns the authorized immutable input payload for an external action request. */
  @GetMapping("/internal/integration/form-action-inputs/{id}")
  @PreAuthorize(CLIENT)
  public Response<Map<String, Object>> actionInput(@PathVariable("id") String id) {
    return Response.okay(external.input(id));
  }

  /** Returns event subscription management state for the page. */
  @GetMapping(MANAGEMENT)
  @PreAuthorize(MANAGER)
  public Response<FormEventSubscription.ManagementPage> management(
      @PathVariable("applicationId") String applicationId, @PathVariable("pageId") String pageId) {
    return Response.okay(service.management(applicationId, pageId));
  }

  /** Returns a page of historical subscription grants for prior versions of the page. */
  @GetMapping(MANAGEMENT + "/history")
  @PreAuthorize(MANAGER)
  public Response<FormEventSubscription.HistoryPage> history(
      @PathVariable("applicationId") String applicationId,
      @PathVariable("pageId") String pageId,
      @RequestParam("page") int page,
      @RequestParam("size") int size) {
    return Response.okay(service.history(applicationId, pageId, page, size));
  }

  /** Revokes a historical subscription grant for a prior version of the page. */
  @PutMapping(MANAGEMENT + "/history/{id}/revocation")
  @PreAuthorize(MANAGER)
  public Response<Void> revokeHistorical(
      @PathVariable("applicationId") String applicationId,
      @PathVariable("pageId") String pageId,
      @PathVariable("id") String id,
      @RequestParam("revision") long revision) {
    service.revokeHistorical(applicationId, pageId, id, revision);
    return Response.okay();
  }

  /** Grants or revokes an event subscription ceiling for a service client. */
  @PutMapping(MANAGEMENT)
  @PreAuthorize(MANAGER)
  public Response<FormEventSubscription.View> grant(
      @PathVariable("applicationId") String applicationId,
      @PathVariable("pageId") String pageId,
      @RequestBody FormEventSubscription.Grant request) {
    return Response.okay(service.grant(applicationId, pageId, request));
  }

  /** Lists active event subscriptions granted to the authenticated service client. */
  @GetMapping(SUBSCRIPTIONS)
  @PreAuthorize(CLIENT)
  public Response<FormEventSubscription.Catalog> catalog(
      @RequestParam(name = "after", required = false) String after,
      @RequestParam(name = "limit", defaultValue = "50") int limit) {
    return Response.okay(service.catalog(after, limit));
  }

  /** Updates the authenticated service client's event selection for a subscription. */
  @PutMapping(SUBSCRIPTIONS + "/{id}")
  @PreAuthorize(CLIENT)
  public Response<FormEventSubscription.View> select(
      @PathVariable("id") String id, @RequestBody FormEventSubscription.Change request) {
    return Response.okay(service.select(id, request));
  }

  /** Returns the authorized record snapshot for an event delivery. */
  @GetMapping("/internal/integration/form-deliveries/{id}")
  @PreAuthorize(CLIENT)
  public Response<Map<String, Object>> snapshot(@PathVariable("id") String id) {
    return Response.okay(service.snapshot(id));
  }
}
