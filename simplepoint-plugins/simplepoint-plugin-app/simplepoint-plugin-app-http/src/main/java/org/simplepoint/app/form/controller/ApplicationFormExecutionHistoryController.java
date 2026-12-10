package org.simplepoint.app.form.controller;

import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.model.FormExecutionHistory;
import org.simplepoint.plugin.app.form.service.FormExecutionHistoryService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Exposes authorized execution history steps, changes, and retry endpoints for submissions. */
@RestController
@PreAuthorize("isAuthenticated()")
public class ApplicationFormExecutionHistoryController {
  private static final String PAGE = "/runtime/applications/{applicationId}/pages/{pageId}";
  private final FormExecutionHistoryService history;

  /** Creates the form execution history controller. */
  public ApplicationFormExecutionHistoryController(FormExecutionHistoryService history) {
    this.history = history;
  }

  /** Returns authorized field changes recorded for a submission execution step. */
  @GetMapping({
    PAGE + "/submissions/{id}/execution-steps/{operationId}/changes",
    PAGE + "/records/{recordId}/submissions/{id}/execution-steps/{operationId}/changes"
  })
  public Response<java.util.List<FormExecutionHistory.Change>> changes(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @PathVariable(name = "recordId", required = false) String record,
      @PathVariable("id") String submission,
      @PathVariable("operationId") String operation) {
    return Response.okay(history.changes(app, page, record, submission, operation));
  }

  /** Returns a page of execution history steps for a submission. */
  @GetMapping({
    PAGE + "/submissions/{id}/execution-steps",
    PAGE + "/records/{recordId}/submissions/{id}/execution-steps"
  })
  public Response<FormExecutionHistory.Page> steps(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @PathVariable(name = "recordId", required = false) String record,
      @PathVariable("id") String submission,
      @RequestParam(defaultValue = "0", name = "page") int number,
      @RequestParam(defaultValue = "50", name = "size") int size) {
    return Response.okay(history.page(app, page, record, submission, number, size));
  }

  /** Retries a failed execution step for an owned submission. */
  @PostMapping(PAGE + "/submissions/{id}/execution-steps/{operationId}/retry")
  public Response<Void> retry(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @PathVariable("id") String submission,
      @PathVariable("operationId") String operation) {
    history.retry(app, page, submission, operation);
    return Response.okay(null);
  }
}
