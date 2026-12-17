package org.simplepoint.plugin.invoice.api.service;

import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolScheduleView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpdateInvoicePatrolScheduleRequest;

/**
 * Domain service contract for managing and triggering a tenant's scheduled red-flush/void
 * re-verification patrol backed by the unified scheduler module.
 */
public interface InvoicePatrolService {

  /** Returns the current tenant's red-flush patrol schedule configuration and live status. */
  InvoicePatrolScheduleView getPatrolSchedule();

  /** Creates, updates, enables, or disables the current tenant's recurring patrol schedule. */
  InvoicePatrolScheduleView updatePatrolSchedule(UpdateInvoicePatrolScheduleRequest request);

  /** Executes an immediate synchronous red-flush patrol batch for the current tenant. */
  InvoicePatrolExecutionResult runPatrolNow();
}
