package org.simplepoint.plugin.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationCalculationResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.simplepoint.plugin.invoice.service.InvoiceAllocationCalculator.CalculationInput;

class InvoiceAllocationCalculatorTest {

  private final InvoiceAllocationCalculator calculator = new InvoiceAllocationCalculator();

  @Test
  void example1HotelMultiSubjectSplitDeductibleAndNonDeductibleAcrossTwoWorkflows() {
    // Line 1: *住宿服务*标准间 (6% special VAT, deductible): net 600.00 + tax 36.00 = gross 636.00
    assertTrue(
        InvoiceAllocationCalculator.isGoodsNameDeductibleDefault(
            InvoiceCategory.DIGITAL_VAT_SPECIAL, "*住宿服务*标准间住宿费"));
    // Line 2: *餐饮服务*商务晚餐 (6% special VAT, non-deductible): net 400.00 + tax 24.00 = gross 424.00
    assertFalse(
        InvoiceAllocationCalculator.isGoodsNameDeductibleDefault(
            InvoiceCategory.DIGITAL_VAT_SPECIAL, "*餐饮服务*商务晚餐"));

    AllocationCalculationResult travelLine =
        calculator.calculate(
            new CalculationInput(
                "inv-hotel",
                "line-stay",
                SplitMode.BY_LINE,
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                TaxpayerType.GENERAL,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                true,
                null,
                new BigDecimal("0.0600"),
                new BigDecimal("636.00"),
                new BigDecimal("600.00"),
                new BigDecimal("36.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("636.00")));

    assertEquals(new BigDecimal("636.00"), travelLine.allocatedGross());
    assertEquals(new BigDecimal("600.00"), travelLine.allocatedNet());
    assertEquals(new BigDecimal("36.00"), travelLine.allocatedTax());
    assertTrue(travelLine.taxDeductible());
    assertEquals(new BigDecimal("36.00"), travelLine.deductibleTaxAmount());
    assertEquals(new BigDecimal("600.00"), travelLine.expenseBookAmount());

    AllocationCalculationResult diningLine =
        calculator.calculate(
            new CalculationInput(
                "inv-hotel",
                "line-dining",
                SplitMode.BY_LINE,
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                TaxpayerType.GENERAL,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                false,
                null,
                new BigDecimal("0.0600"),
                new BigDecimal("424.00"),
                new BigDecimal("400.00"),
                new BigDecimal("24.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("424.00")));

    assertEquals(new BigDecimal("424.00"), diningLine.allocatedGross());
    assertEquals(new BigDecimal("400.00"), diningLine.allocatedNet());
    assertEquals(new BigDecimal("24.00"), diningLine.allocatedTax());
    assertFalse(diningLine.taxDeductible());
    assertEquals(new BigDecimal("0.00"), diningLine.deductibleTaxAmount());
    assertEquals(new BigDecimal("424.00"), diningLine.expenseBookAmount());

    // Conservation check across both workflows: gross = 1060, net = 1000, tax = 60.
    assertEquals(
        new BigDecimal("1060.00"), travelLine.allocatedGross().add(diningLine.allocatedGross()));
    assertEquals(
        new BigDecimal("1000.00"), travelLine.allocatedNet().add(diningLine.allocatedNet()));
    assertEquals(
        new BigDecimal("60.00"), travelLine.allocatedTax().add(diningLine.allocatedTax()));
    assertEquals(
        new BigDecimal("1060.00"),
        travelLine
            .expenseBookAmount()
            .add(diningLine.expenseBookAmount())
            .add(travelLine.deductibleTaxAmount()));
  }

  @Test
  void example2ThreeWaySplitWithExactLastAllocationTailAdjustment() {
    BigDecimal totalGross = new BigDecimal("100.00");
    BigDecimal totalNet = new BigDecimal("88.50");
    BigDecimal totalTax = new BigDecimal("11.50");
    BigDecimal rate13 = new BigDecimal("0.1300");

    AllocationCalculationResult first =
        calculator.calculate(
            new CalculationInput(
                "inv-100",
                null,
                SplitMode.BY_AMOUNT,
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                TaxpayerType.GENERAL,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                true,
                null,
                rate13,
                totalGross,
                totalNet,
                totalTax,
                new BigDecimal("0.00"),
                new BigDecimal("0.00"),
                new BigDecimal("0.00"),
                new BigDecimal("33.33")));
    assertEquals(new BigDecimal("33.33"), first.allocatedGross());
    assertEquals(new BigDecimal("29.50"), first.allocatedNet());
    assertEquals(new BigDecimal("3.83"), first.allocatedTax());
    assertFalse(first.tailAdjusted());

    AllocationCalculationResult second =
        calculator.calculate(
            new CalculationInput(
                "inv-100",
                null,
                SplitMode.BY_AMOUNT,
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                TaxpayerType.GENERAL,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                true,
                null,
                rate13,
                totalGross,
                totalNet,
                totalTax,
                first.allocatedGross(),
                first.allocatedNet(),
                first.allocatedTax(),
                new BigDecimal("33.33")));
    assertEquals(new BigDecimal("33.33"), second.allocatedGross());
    assertEquals(new BigDecimal("29.50"), second.allocatedNet());
    assertEquals(new BigDecimal("3.83"), second.allocatedTax());
    assertFalse(second.tailAdjusted());

    BigDecimal usedGross = first.allocatedGross().add(second.allocatedGross());
    BigDecimal usedNet = first.allocatedNet().add(second.allocatedNet());
    BigDecimal usedTax = first.allocatedTax().add(second.allocatedTax());

    AllocationCalculationResult third =
        calculator.calculate(
            new CalculationInput(
                "inv-100",
                null,
                SplitMode.BY_AMOUNT,
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                TaxpayerType.GENERAL,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                true,
                null,
                rate13,
                totalGross,
                totalNet,
                totalTax,
                usedGross,
                usedNet,
                usedTax,
                new BigDecimal("33.34")));
    assertEquals(new BigDecimal("33.34"), third.allocatedGross());
    assertEquals(new BigDecimal("29.50"), third.allocatedNet());
    assertEquals(new BigDecimal("3.84"), third.allocatedTax());
    assertTrue(third.tailAdjusted());

    // Zero-cent drift proof: 29.50 + 29.50 + 29.50 = 88.50; 3.83 + 3.83 + 3.84 = 11.50.
    assertEquals(
        totalNet,
        first.allocatedNet().add(second.allocatedNet()).add(third.allocatedNet()));
    assertEquals(
        totalTax,
        first.allocatedTax().add(second.allocatedTax()).add(third.allocatedTax()));
    assertEquals(
        totalGross,
        first.allocatedGross().add(second.allocatedGross()).add(third.allocatedGross()));
  }

  @Test
  void example3DualBudgetBasisSmallScaleTaxpayerAndOverQuotaGuard() {
    AllocationCalculationResult grossBasis =
        calculator.calculate(
            new CalculationInput(
                "inv-basis",
                null,
                SplitMode.FULL,
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                TaxpayerType.GENERAL,
                BudgetBasis.GROSS,
                true,
                null,
                new BigDecimal("0.0600"),
                new BigDecimal("636.00"),
                new BigDecimal("600.00"),
                new BigDecimal("36.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("636.00")));
    assertTrue(grossBasis.taxDeductible());
    assertEquals(new BigDecimal("36.00"), grossBasis.deductibleTaxAmount());
    assertEquals(new BigDecimal("636.00"), grossBasis.expenseBookAmount());

    AllocationCalculationResult smallScale =
        calculator.calculate(
            new CalculationInput(
                "inv-small",
                null,
                SplitMode.FULL,
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                TaxpayerType.SMALL_SCALE,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                true,
                null,
                new BigDecimal("0.0600"),
                new BigDecimal("636.00"),
                new BigDecimal("600.00"),
                new BigDecimal("36.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("636.00")));
    assertFalse(smallScale.taxDeductible());
    assertEquals(new BigDecimal("0.00"), smallScale.deductibleTaxAmount());
    assertEquals(new BigDecimal("636.00"), smallScale.expenseBookAmount());

    InvoiceException overQuota =
        assertThrows(
            InvoiceException.class,
            () ->
                calculator.calculate(
                    new CalculationInput(
                        "inv-over",
                        null,
                        SplitMode.BY_AMOUNT,
                        InvoiceCategory.DIGITAL_VAT_NORMAL,
                        TaxpayerType.GENERAL,
                        BudgetBasis.GROSS,
                        false,
                        null,
                        null,
                        new BigDecimal("100.00"),
                        new BigDecimal("94.34"),
                        new BigDecimal("5.66"),
                        new BigDecimal("60.00"),
                        new BigDecimal("56.60"),
                        new BigDecimal("3.40"),
                        new BigDecimal("40.01"))));
    assertEquals(InvoiceErrorCode.INVOICE_QUOTA_EXCEEDED.code(), overQuota.code());
  }
}
