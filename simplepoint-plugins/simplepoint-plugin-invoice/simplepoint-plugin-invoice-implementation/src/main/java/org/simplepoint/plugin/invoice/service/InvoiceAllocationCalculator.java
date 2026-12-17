package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationCalculationResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.springframework.stereotype.Component;

/**
 * Pure, stateless, deterministic {@link BigDecimal} invoice allocation calculator implementing
 * exact gross/net/tax splitting, last-allocation tail adjustment ({@code N + T == G} conservation),
 * statutory input VAT deductibility inference, and dual expense/budget deduction bases.
 */
@Component
public class InvoiceAllocationCalculator {

  /** Zero money value scaled to 2 decimal places. */
  public static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

  private static final Set<InvoiceCategory> DEDUCTIBLE_CATEGORIES =
      Set.of(
          InvoiceCategory.DIGITAL_VAT_SPECIAL,
          InvoiceCategory.TRAD_VAT_SPECIAL,
          InvoiceCategory.RAIL,
          InvoiceCategory.AIR,
          InvoiceCategory.TOLL);

  private static final List<String> NON_DEDUCTIBLE_GOODS_KEYWORDS =
      List.of(
          "餐饮服务",
          "餐饮费",
          "餐费",
          "娱乐服务",
          "居民日常服务",
          "集体福利",
          "个人消费",
          "贷款服务",
          "礼品",
          "烟",
          "酒");

  /**
   * Returns whether an invoice category is statutorily eligible for input VAT deduction for a
   * general taxpayer.
   *
   * @param category invoice category
   * @return {@code true} when eligible
   */
  public static boolean isCategoryDeductibleEligible(final InvoiceCategory category) {
    return category != null && DEDUCTIBLE_CATEGORIES.contains(category);
  }

  /**
   * Infers default line-level input VAT deductibility from invoice category and commodity/service
   * name.
   *
   * @param category invoice category
   * @param goodsName commodity or service name
   * @return {@code true} when deductible by default
   */
  public static boolean isGoodsNameDeductibleDefault(
      final InvoiceCategory category, final String goodsName) {
    if (!isCategoryDeductibleEligible(category)) {
      return false;
    }
    if (goodsName == null || goodsName.isBlank()) {
      return true;
    }
    for (String keyword : NON_DEDUCTIBLE_GOODS_KEYWORDS) {
      if (goodsName.contains(keyword)) {
        return false;
      }
    }
    return true;
  }

  /** Normalizes a nullable monetary value to scale 2 with {@link RoundingMode#HALF_UP}. */
  public static BigDecimal scaleMoney(final BigDecimal value) {
    return value == null ? ZERO_MONEY : value.setScale(2, RoundingMode.HALF_UP);
  }

  /**
   * Calculates exact gross/net/tax allocation, tail adjustment, deductible input VAT, and
   * expense/budget booking amount for one requested allocation unit (either one invoice line or an
   * entire invoice).
   *
   * @param input calculation parameters
   * @return exact deterministic allocation calculation result
   */
  public AllocationCalculationResult calculate(final CalculationInput input) {
    if (input == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "分摊计算入参不能为空");
    }
    BigDecimal totalGross = scaleMoney(input.totalGross());
    BigDecimal totalNet = scaleMoney(input.totalNet());
    BigDecimal totalTax = scaleMoney(input.totalTax());
    BigDecimal usedGross = scaleMoney(input.usedGross());
    BigDecimal usedNet = scaleMoney(input.usedNet());
    BigDecimal usedTax = scaleMoney(input.usedTax());

    BigDecimal remGross = totalGross.subtract(usedGross);
    BigDecimal remNet = totalNet.subtract(usedNet);
    BigDecimal remTax = totalTax.subtract(usedTax);

    BigDecimal requestedGross =
        input.requestedGross() == null ? remGross : scaleMoney(input.requestedGross());
    if (requestedGross.signum() <= 0) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "本次申领金额必须大于 0.00");
    }
    if (requestedGross.compareTo(remGross) > 0) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_QUOTA_EXCEEDED,
          "发票剩余可用额度 ¥" + remGross.toPlainString() + "，不足本次申领 ¥" + requestedGross.toPlainString());
    }

    BigDecimal allocatedGross;
    BigDecimal allocatedNet;
    BigDecimal allocatedTax;
    boolean tailAdjusted;

    if (requestedGross.compareTo(remGross) == 0) {
      // Rule 1: Exact Last-Allocation Tail Adjustment ensuring total N + T == G conservation.
      allocatedGross = remGross;
      allocatedNet = remNet;
      allocatedTax = remTax;
      tailAdjusted = usedGross.signum() > 0;
    } else if (totalTax.signum() == 0) {
      // Rule 2: Tax-exempt or zero-tax invoice.
      allocatedGross = requestedGross;
      allocatedNet = requestedGross;
      allocatedTax = ZERO_MONEY;
      tailAdjusted = false;
    } else {
      // Rule 3: Exact proportional split using statutory line tax rate when available.
      allocatedGross = requestedGross;
      if (input.exactTaxRate() != null && input.exactTaxRate().signum() > 0) {
        BigDecimal divisor = BigDecimal.ONE.add(input.exactTaxRate());
        allocatedNet = requestedGross.divide(divisor, 2, RoundingMode.HALF_UP);
        allocatedTax = requestedGross.subtract(allocatedNet);
      } else {
        allocatedTax =
            requestedGross.multiply(totalTax).divide(totalGross, 2, RoundingMode.HALF_UP);
        allocatedNet = requestedGross.subtract(allocatedTax);
      }
      // Boundary clamping against remaining net/tax to guarantee non-negative remaining buckets.
      if (allocatedNet.compareTo(remNet) > 0) {
        allocatedNet = remNet;
        allocatedTax = requestedGross.subtract(allocatedNet);
      }
      if (allocatedTax.compareTo(remTax) > 0) {
        allocatedTax = remTax;
        allocatedNet = requestedGross.subtract(allocatedTax);
      }
      if (allocatedNet.signum() < 0) {
        allocatedNet = ZERO_MONEY;
        allocatedTax = requestedGross;
      }
      if (allocatedTax.signum() < 0) {
        allocatedTax = ZERO_MONEY;
        allocatedNet = requestedGross;
      }
      tailAdjusted = false;
    }

    boolean taxDeductible = resolveDeductibility(input, allocatedTax);
    BigDecimal deductibleTaxAmount = taxDeductible ? allocatedTax : ZERO_MONEY;
    BudgetBasis basis = input.budgetBasis() == null ? BudgetBasis.GROSS : input.budgetBasis();
    BigDecimal expenseBookAmount =
        basis == BudgetBasis.EXCL_DEDUCTIBLE_TAX
            ? allocatedGross.subtract(deductibleTaxAmount)
            : allocatedGross;

    return new AllocationCalculationResult(
        input.invoiceId(),
        input.invoiceLineId(),
        input.splitMode(),
        allocatedGross,
        allocatedNet,
        allocatedTax,
        taxDeductible,
        deductibleTaxAmount,
        basis,
        expenseBookAmount,
        tailAdjusted);
  }

  private static boolean resolveDeductibility(
      final CalculationInput input, final BigDecimal allocatedTax) {
    if (allocatedTax.signum() <= 0) {
      return false;
    }
    if (input.taxDeductibleOverride() != null) {
      return input.taxDeductibleOverride();
    }
    TaxpayerType taxpayerType =
        input.taxpayerType() == null ? TaxpayerType.GENERAL : input.taxpayerType();
    if (taxpayerType != TaxpayerType.GENERAL) {
      return false;
    }
    return isCategoryDeductibleEligible(input.invoiceCategory()) && input.deductibleDefault();
  }

  /**
   * Input parameters describing one invoice or invoice-line allocation unit.
   *
   * @param invoiceId physical invoice id
   * @param invoiceLineId optional line id
   * @param splitMode resolved split mode
   * @param invoiceCategory invoice category
   * @param taxpayerType tenant accounting entity taxpayer type
   * @param budgetBasis effective budget basis
   * @param deductibleDefault default line/invoice deductibility flag
   * @param taxDeductibleOverride optional explicit finance override
   * @param exactTaxRate optional statutory line tax rate (e.g. 0.06, 0.13)
   * @param totalGross unit total gross amount
   * @param totalNet unit total net amount
   * @param totalTax unit total tax amount
   * @param usedGross already reserved + consumed gross amount
   * @param usedNet already reserved + consumed net amount
   * @param usedTax already reserved + consumed tax amount
   * @param requestedGross requested gross amount (null means all remaining)
   */
  public record CalculationInput(
      String invoiceId,
      String invoiceLineId,
      SplitMode splitMode,
      InvoiceCategory invoiceCategory,
      TaxpayerType taxpayerType,
      BudgetBasis budgetBasis,
      boolean deductibleDefault,
      Boolean taxDeductibleOverride,
      BigDecimal exactTaxRate,
      BigDecimal totalGross,
      BigDecimal totalNet,
      BigDecimal totalTax,
      BigDecimal usedGross,
      BigDecimal usedNet,
      BigDecimal usedTax,
      BigDecimal requestedGross) {}
}
