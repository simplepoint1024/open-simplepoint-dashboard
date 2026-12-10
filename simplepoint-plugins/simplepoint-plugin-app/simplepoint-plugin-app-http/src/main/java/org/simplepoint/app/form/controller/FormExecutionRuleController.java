package org.simplepoint.app.form.controller;

import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.service.FormExecutionRuleService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Workbench adapter. Validation and immutable publication are owned by APP. */
@RestController
@RequestMapping("/applications/{applicationId}/pages/{pageId}/execution-rule")
@PreAuthorize(
    ApplicationWorkbenchResources.CAN_VIEW
        + " and "
        + ApplicationWorkbenchResources.CAN_PUBLISH_FORM)
public class FormExecutionRuleController {
  private final FormExecutionRuleService rules;

  /** Creates the form execution rule controller. */
  public FormExecutionRuleController(FormExecutionRuleService rules) {
    this.rules = rules;
  }

  /** Returns authorized field, action, and writeback metadata for the page. */
  @GetMapping("/metadata")
  public Response<FormExecutionRule.Page> metadata(
      @PathVariable("applicationId") String app, @PathVariable("pageId") String page) {
    return Response.okay(rules.metadata(app, page));
  }

  /** Returns the execution rule draft and published versions for the workflow binding. */
  @GetMapping
  public Response<FormExecutionRule.Workspace> workspace(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestParam("formVersion") int formVersion,
      @RequestParam("definitionId") String definitionId,
      @RequestParam("definitionVersion") int definitionVersion) {
    return Response.okay(
        rules.workspace(
            app,
            page,
            new FormExecutionRule.Binding(formVersion, definitionId, definitionVersion)));
  }

  /** Returns the automation topology nodes for the bound workflow version. */
  @GetMapping("/workflow-nodes")
  public Response<org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology>
      workflowNodes(
          @PathVariable("applicationId") String app,
          @PathVariable("pageId") String page,
          @RequestParam("formVersion") int formVersion,
          @RequestParam("definitionId") String definitionId,
          @RequestParam("definitionVersion") int definitionVersion) {
    return Response.okay(
        rules.workflowNodes(
            app,
            page,
            new FormExecutionRule.Binding(formVersion, definitionId, definitionVersion)));
  }

  /** Validates and saves an execution rule draft revision. */
  @PutMapping
  @PreAuthorize(
      ApplicationWorkbenchResources.CAN_VIEW
          + " and "
          + ApplicationWorkbenchResources.CAN_EDIT_FORM
          + " and "
          + ApplicationWorkbenchResources.CAN_PUBLISH_FORM)
  public Response<Long> save(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestBody FormExecutionRule.Save command) {
    return Response.okay(rules.save(app, page, command));
  }

  /** Validates and publishes the current execution rule draft. */
  @PostMapping("/publish")
  public Response<FormExecutionRule.Version> publish(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestBody FormExecutionRule.Publish command) {
    return Response.okay(rules.publish(app, page, command));
  }

  /** Simulates execution rule evaluation against a submission or sample payload. */
  @PostMapping("/preview")
  public Response<FormExecutionRule.Preview> preview(
      @PathVariable("applicationId") String app,
      @PathVariable("pageId") String page,
      @RequestBody FormExecutionRule.DryRun command) {
    return Response.okay(rules.preview(app, page, command));
  }
}
