package org.simplepoint.plugin.invoice.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationLineRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

class InvoiceApiContractsTest {

  @Test
  void errorCodesExposeStableNamespacedMessageKeysAndHttpStatuses() {
    for (InvoiceErrorCode code : InvoiceErrorCode.values()) {
      assertTrue(code.messageKey().startsWith("invoice.error."));
      assertNotNull(code.defaultMessage());
      assertTrue(code.httpStatus() >= 200 && code.httpStatus() < 600);
    }

    Map<String, Object> mutable = new HashMap<>();
    mutable.put("available", "424.00");
    InvoiceException ex =
        new InvoiceException(InvoiceErrorCode.INVOICE_QUOTA_EXCEEDED, "额度不足", mutable);
    mutable.put("mutated", true);
    assertEquals(409, ex.httpStatus());
    assertEquals("INVOICE_QUOTA_EXCEEDED", ex.code());
    assertEquals("invoice.error.quotaExceeded", ex.messageKey());
    assertEquals("424.00", ex.details().get("available"));
    assertEquals(1, ex.details().size());
    assertThrows(UnsupportedOperationException.class, () -> ex.details().put("x", "y"));
  }

  @Test
  void remoteContractsDeclareExplicitVersionsAndIdempotentOperations() {
    RemoteContract allocContract = InvoiceAllocationPort.class.getAnnotation(RemoteContract.class);
    assertNotNull(allocContract);
    assertEquals("invoice.allocation", allocContract.name());
    assertEquals("1", allocContract.version());
    for (Method method : InvoiceAllocationPort.class.getDeclaredMethods()) {
      RemoteOperation op = method.getAnnotation(RemoteOperation.class);
      assertNotNull(op, () -> "Missing @RemoteOperation on " + method.getName());
      assertTrue(op.idempotent());
    }

    RemoteContract analyticsContract =
        InvoiceAnalyticsPort.class.getAnnotation(RemoteContract.class);
    assertNotNull(analyticsContract);
    assertEquals("invoice.analytics", analyticsContract.name());
    assertEquals("1", analyticsContract.version());
    for (Method method : InvoiceAnalyticsPort.class.getDeclaredMethods()) {
      RemoteOperation op = method.getAnnotation(RemoteOperation.class);
      assertNotNull(op, () -> "Missing @RemoteOperation on " + method.getName());
      assertTrue(op.idempotent());
    }

    RemoteContract patrolContract =
        InvoicePatrolCallbackPort.class.getAnnotation(RemoteContract.class);
    assertNotNull(patrolContract);
    assertEquals("invoice.patrol.callback", patrolContract.name());
    assertEquals("1", patrolContract.version());
    for (Method method : InvoicePatrolCallbackPort.class.getDeclaredMethods()) {
      RemoteOperation op = method.getAnnotation(RemoteOperation.class);
      assertNotNull(op, () -> "Missing @RemoteOperation on " + method.getName());
      assertTrue(op.idempotent());
    }
  }

  @Test
  void recordConstructorsDefensivelyCopyMutableCollections() {
    List<AllocationLineRequest> items = new ArrayList<>();
    items.add(
        new AllocationLineRequest(
            "inv-1", "line-1", SplitMode.BY_LINE, new BigDecimal("636.00"), null, "6601", "b1"));
    ReserveAllocationsCommand cmd =
        new ReserveAllocationsCommand(
            "t1", "u1", "idem-1", "app-1", "form-1", "rec-1", "row-1", "wf-1",
            BudgetBasis.EXCL_DEDUCTIBLE_TAX, null, items);
    items.clear();
    assertEquals(1, cmd.items().size());

    InvoiceComplianceReport report = new InvoiceComplianceReport("PASS", null);
    assertTrue(report.items().isEmpty());

    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            "p1", "sandbox", "BUILTIN_SANDBOX", null, null, null, null, null, null, 0);
    assertEquals(8000, cfg.timeoutMs());
    assertTrue(cfg.extraConfig().isEmpty());
  }
}
