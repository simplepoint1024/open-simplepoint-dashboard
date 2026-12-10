package org.simplepoint.app.form.controller;

import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.service.ApplicationResourceLifecycleService;
import org.simplepoint.plugin.app.form.service.ApplicationResourceLifecycleService.LifecycleView;
import org.simplepoint.plugin.app.form.service.ApplicationResourceLifecycleService.OfflineBatch;
import org.simplepoint.plugin.app.form.service.ApplicationResourceLifecycleService.OfflinePage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Lifecycle actions use the same server permission boundary as form publication. */
@RestController
@RequestMapping("/applications/{applicationId}")
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
@PreAuthorize("hasRole('Administrator') or hasAuthority('app.workbench.forms.publish')")
public class ApplicationResourceLifecycleController {
  private final ApplicationResourceLifecycleService service;

  /** Creates the thin transport. */
  public ApplicationResourceLifecycleController(ApplicationResourceLifecycleService service) {
    this.service = service;
  }

  /** Inspects blockers and durable completion receipts. */
  @GetMapping("/pages/{pageId}/resource-lifecycle")
  public Response<LifecycleView> inspect(
      @PathVariable("applicationId") String applicationId, @PathVariable("pageId") String pageId) {
    return Response.okay(service.inspect(applicationId, pageId));
  }

  /** Records an idempotent offline intent after checking the inspected generation. */
  @PostMapping("/pages/{pageId}/resource-lifecycle/offline")
  public Response<LifecycleView> offline(
      @PathVariable("applicationId") String applicationId,
      @PathVariable("pageId") String pageId,
      @RequestBody OfflineRequest request) {
    return Response.okay(
        service.offline(
            applicationId, pageId, request.operationId(), request.expectedGeneration()));
  }

  /** Reissues a pending operation without changing its resource identity or generation. */
  @PostMapping("/pages/{pageId}/resource-lifecycle/retry")
  public Response<LifecycleView> retry(
      @PathVariable("applicationId") String applicationId,
      @PathVariable("pageId") String pageId,
      @RequestBody RetryRequest request) {
    return Response.okay(
        service.retry(applicationId, pageId, request.operationId(), request.requestId()));
  }

  /** Builds the offline impact plan for the selected forms under the application. */
  @GetMapping("/resource-lifecycle/offline-plan")
  @PreAuthorize(
      ApplicationWorkbenchResources.CAN_VIEW
          + " and "
          + ApplicationWorkbenchResources.CAN_PUBLISH_FORM)
  public Response<List<OfflinePage>> planOffline(
      @PathVariable("applicationId") String applicationId,
      @RequestParam("formIds") List<String> formIds) {
    return Response.okay(service.planOffline(applicationId, formIds));
  }

  /** Starts or replays a durable batch offline operation for the selected forms. */
  @PostMapping("/resource-lifecycle/offline")
  @PreAuthorize(
      ApplicationWorkbenchResources.CAN_VIEW
          + " and "
          + ApplicationWorkbenchResources.CAN_PUBLISH_FORM)
  public Response<List<LifecycleView>> offlineForms(
      @PathVariable("applicationId") String applicationId, @RequestBody OfflineBatch batch) {
    return Response.okay(service.offlineForms(applicationId, batch));
  }

  /** Audited business recovery identity; retries keep the original lifecycle operation. */
  public record RetryRequest(String operationId, String requestId) {}

  /** Stable client operation identity enables safe retry after an uncertain HTTP response. */
  public record OfflineRequest(String operationId, long expectedGeneration) {}
}
