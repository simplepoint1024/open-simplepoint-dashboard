package org.simplepoint.plugin.invoice.api.service;

import org.simplepoint.plugin.invoice.api.InvoiceErrorDecoder;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract invoked by the unified scheduler module when a tenant's
 * scheduled invoice red-flush/void re-verification patrol fires.
 */
@RemoteContract(
    name = "invoice.patrol.callback",
    version = "1",
    errorDecoder = InvoiceErrorDecoder.class)
public interface InvoicePatrolCallbackPort {

  /**
   * Executes one bounded, idempotent red-flush/void re-verification patrol batch for a tenant.
   *
   * @param command patrol dispatch payload including tenantId, jobId, executionId, and overrides
   * @return batch scan, verification, risk-flag, alert, and failure counts
   */
  @RemoteOperation(idempotent = true)
  InvoicePatrolExecutionResult executeRedFlushPatrol(InvoicePatrolExecutionCommand command);
}
