package org.simplepoint.plugin.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;

class WorkflowSubmissionWorkerTest {

  @Test
  void permanentFormFailuresRejectImmediatelyWhileTransientErrorsDefer() {
    assertThat(
            WorkflowSubmissionWorker.rejection(
                new ApplicationFormException(
                    ApplicationFormErrorCode.PERSISTENCE_FAILED, "missing table")))
        .isEqualTo("WORKFLOW_VALIDATION");
    assertThat(
            WorkflowSubmissionWorker.rejection(
                new ApplicationFormException(
                    ApplicationFormErrorCode.FORM_NOT_FOUND, "deleted form")))
        .isEqualTo("WORKFLOW_VALIDATION");
    assertThat(
            WorkflowSubmissionWorker.rejection(
                new ApplicationFormException(
                    ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED, "denied")))
        .isEqualTo("WORKFLOW_FORBIDDEN");
    assertThat(
            WorkflowSubmissionWorker.rejection(
                new ApplicationFormException(
                    ApplicationFormErrorCode.RUNTIME_UNAVAILABLE, "temporary outage")))
        .isNull();
    assertThat(
            WorkflowSubmissionWorker.rejection(
                new ApplicationFormException(
                    ApplicationFormErrorCode.RECORD_CONFLICT, "optimistic lock")))
        .isNull();
  }
}
