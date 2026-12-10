package org.simplepoint.plugin.app.form.service;

import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Binding;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.service.FormExecutionRules.ReceiptPlan;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimeForm;

/** Frozen server-resolved command; replay can finish only this previously authorized operation. */
record AcceptedFormSubmission(
    PublishedApplicationForm form,
    SubmitApplicationFormCommand command,
    DnaInvocationContext dataAuthority,
    WorkflowInvocationContext workflowAuthority,
    RuntimeForm workflow,
    String previousInstanceId,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        java.util.List<org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
            snapshotRequirements,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope relatedScope,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        String roleId,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        ReceiptPlan approvalPlan,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        org.simplepoint.plugin.app.form.api.model.FormCondition executionCondition,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        Integer publishedExecutionVersion,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        String externalClient,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        FormExecutionPlan executionPlan) {

  AcceptedFormSubmission withPublishedRule(FormExecutionRules.PublishedRule rule) {
    return new AcceptedFormSubmission(
        form,
        command,
        dataAuthority,
        workflowAuthority,
        workflow,
        previousInstanceId,
        snapshotRequirements,
        relatedScope,
        roleId,
        rule.receipt(),
        rule.condition(),
        rule.version(),
        rule.externalClient(),
        rule.executionPlan());
  }

  AcceptedFormSubmission forStep(Spec action) {
    var binding =
        new Binding(form.formVersion(), command.definitionId(), command.definitionVersion());
    return withPublishedRule(
        FormExecutionRules.compile(
            new FormExecutionRuleStore.Scope(form, binding), action, publishedExecutionVersion));
  }

  AcceptedFormSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      DnaInvocationContext dataAuthority,
      WorkflowInvocationContext workflowAuthority,
      RuntimeForm workflow,
      String previousInstanceId,
      java.util.List<org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements,
      org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope relatedScope,
      String roleId,
      ReceiptPlan approvalPlan) {
    this(
        form,
        command,
        dataAuthority,
        workflowAuthority,
        workflow,
        previousInstanceId,
        requirements,
        relatedScope,
        roleId,
        approvalPlan,
        null,
        null,
        null,
        null);
  }

  AcceptedFormSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      DnaInvocationContext dataAuthority,
      WorkflowInvocationContext workflowAuthority,
      RuntimeForm workflow,
      String previousInstanceId,
      java.util.List<org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements,
      org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope relatedScope) {
    this(
        form,
        command,
        dataAuthority,
        workflowAuthority,
        workflow,
        previousInstanceId,
        requirements,
        relatedScope,
        null,
        null);
  }

  /** Legacy accepted operations retain the exact snapshot request and durable receipt identity. */
  AcceptedFormSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      DnaInvocationContext dataAuthority,
      WorkflowInvocationContext workflowAuthority,
      RuntimeForm workflow,
      String previousInstanceId) {
    this(form, command, dataAuthority, workflowAuthority, workflow, previousInstanceId, null);
  }

  /** Existing accepted submissions retain absent optional scope metadata. */
  AcceptedFormSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      DnaInvocationContext dataAuthority,
      WorkflowInvocationContext workflowAuthority,
      RuntimeForm workflow,
      String previousInstanceId,
      java.util.List<org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          snapshotRequirements) {
    this(
        form,
        command,
        dataAuthority,
        workflowAuthority,
        workflow,
        previousInstanceId,
        snapshotRequirements,
        null);
  }

  AcceptedFormSubmission {
    if (relatedScope != null
        && (relatedScope.mode()
                != org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope.Mode.MAINTAIN
            || command.recordId() == null
            || command.previousSubmissionId() != null
            || !command.values().isEmpty())) {
      throw new IllegalArgumentException(
          "Related submissions confirm one saved record without replacing business values");
    }
    snapshotRequirements =
        new org.simplepoint.plugin.dna.runtime.api.record.OwnedRecordSnapshotRequest(
                java.util.List.of(), snapshotRequirements)
            .requirements();
  }
}
