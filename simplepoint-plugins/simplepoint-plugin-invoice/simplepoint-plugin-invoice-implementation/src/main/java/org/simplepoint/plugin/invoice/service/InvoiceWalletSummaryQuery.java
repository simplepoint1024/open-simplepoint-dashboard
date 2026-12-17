package org.simplepoint.plugin.invoice.service;

import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceWalletSummaryView;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;

/**
 * Package-internal query contract allowing the analytics port to compute wallet summary metrics
 * cleanly across Spring JDK dynamic proxies.
 */
interface InvoiceWalletSummaryQuery {

  InvoiceWalletSummaryView computeWalletSummary(String tenantId, ActorScope actor);
}
