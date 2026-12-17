package org.simplepoint.plugin.invoice.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;

/**
 * Declares the enterprise invoice management domain module, its exclusive package ownership,
 * schema migrations, provided remote contracts, and consumed platform contracts.
 */
@ModuleMigrations
@PlatformModule(
    id = "invoice",
    packages = {
      "org.simplepoint.plugin.invoice.api",
      "org.simplepoint.plugin.invoice.service",
      "org.simplepoint.plugin.invoice.repository",
      "org.simplepoint.plugin.invoice.module"
    },
    provides = {
      InvoiceAllocationPort.class,
      InvoiceAnalyticsPort.class,
      InvoicePatrolCallbackPort.class
    },
    consumes = {
      ObjectStorageSourceService.class,
      AiVisionPort.class,
      SchedulerControlPort.class
    })
public final class InvoiceModule {

  private InvoiceModule() {}
}
