package org.simplepoint.plugin.invoice.service.provider;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationOutcome;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationProvider;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationRequest;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.service.InvoiceAllocationCalculator;
import org.simplepoint.plugin.invoice.service.InvoiceJsonSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Built-in zero-dependency sandbox verification provider ({@code BUILTIN_SANDBOX}) performing
 * strict local structural & arithmetic checks and deterministic suffix-based tax status
 * simulation ({@code *9991 -> RED_FLUSHED}, {@code *9992 -> VOIDED},
 * {@code *9993 -> PARTIAL_RED_FLUSHED}, {@code *9994 -> FAILED}, {@code *9995 -> ABNORMAL}).
 */
@Component
public class BuiltinSandboxVerificationProvider implements InvoiceVerificationProvider {

  /** Canonical provider type key for the built-in sandbox verifier. */
  public static final String PROVIDER_TYPE = "BUILTIN_SANDBOX";

  private static final BigDecimal ARITHMETIC_TOLERANCE = new BigDecimal("0.01");

  private final InvoiceJsonSupport jsonSupport;
  private final Clock clock;

  /** Creates the built-in sandbox verifier with the system UTC clock. */
  @Autowired
  public BuiltinSandboxVerificationProvider(final InvoiceJsonSupport jsonSupport) {
    this(jsonSupport, Clock.systemUTC());
  }

  /**
   * Creates the built-in sandbox verifier with an explicit clock (primarily for deterministic tests).
   *
   * @param jsonSupport JSON serialization helper
   * @param clock clock used for verification timestamps
   */
  public BuiltinSandboxVerificationProvider(
      final InvoiceJsonSupport jsonSupport, final Clock clock) {
    this.jsonSupport = jsonSupport;
    this.clock = clock;
  }

  @Override
  public String providerType() {
    return PROVIDER_TYPE;
  }

  @Override
  public InvoiceVerificationOutcome verify(
      final InvoiceVerificationRequest request, final ProviderRuntimeConfig config) {
    String providerCode =
        config != null && config.providerCode() != null ? config.providerCode() : "builtin-sandbox";
    String invoiceNo = request.invoiceNo() == null ? "" : request.invoiceNo().trim();
    final String invoiceCode = request.invoiceCode() == null ? "" : request.invoiceCode().trim();

    if (invoiceNo.isEmpty()) {
      return outcome(
          InvoiceVerifyStatus.FAILED,
          "INVALID_INVOICE_NO",
          providerCode,
          "缺少发票号码，无法完成本地核验",
          request);
    }

    // Deterministic test simulation suffixes for end-to-end red-flush/void verification testing.
    if (invoiceNo.endsWith("9991")) {
      return outcome(
          InvoiceVerifyStatus.RED_FLUSHED,
          "RED_FLUSHED",
          providerCode,
          "沙箱复验检测到该发票已被开票方全额红冲",
          request);
    }
    if (invoiceNo.endsWith("9992")) {
      return outcome(
          InvoiceVerifyStatus.VOIDED,
          "VOIDED",
          providerCode,
          "沙箱复验检测到该发票已被开票方作废",
          request);
    }
    if (invoiceNo.endsWith("9993")) {
      return outcome(
          InvoiceVerifyStatus.PARTIAL_RED_FLUSHED,
          "PARTIAL_RED_FLUSHED",
          providerCode,
          "沙箱复验检测到该发票已被部分红冲",
          request);
    }
    if (invoiceNo.endsWith("9994")) {
      return outcome(
          InvoiceVerifyStatus.FAILED,
          "NOT_FOUND",
          providerCode,
          "沙箱查验未检索到该发票存证记录",
          request);
    }
    if (invoiceNo.endsWith("9995")) {
      return outcome(
          InvoiceVerifyStatus.ABNORMAL,
          "ABNORMAL",
          providerCode,
          "沙箱查验返回开票方税控状态异常",
          request);
    }

    // Structural number checks by category.
    InvoiceCategory cat = request.invoiceCategory();
    if (cat == InvoiceCategory.DIGITAL_VAT_SPECIAL || cat == InvoiceCategory.DIGITAL_VAT_NORMAL) {
      if (!invoiceNo.matches("\\d{20}")) {
        return outcome(
            InvoiceVerifyStatus.FAILED,
            "FORMAT_ERROR",
            providerCode,
            "数电发票号码须为 20 位数字（当前：" + invoiceNo + "）",
            request);
      }
    } else if (cat == InvoiceCategory.TRAD_VAT_SPECIAL || cat == InvoiceCategory.TRAD_VAT_NORMAL) {
      if (!invoiceCode.matches("\\d{10,12}") || !invoiceNo.matches("\\d{8}")) {
        return outcome(
            InvoiceVerifyStatus.FAILED,
            "FORMAT_ERROR",
            providerCode,
            "传统增值税发票须具备 10/12 位发票代码与 8 位发票号码",
            request);
      }
    }

    // Arithmetic consistency: |net + tax - gross| <= 0.01.
    BigDecimal gross = InvoiceAllocationCalculator.scaleMoney(request.totalAmount());
    BigDecimal net = InvoiceAllocationCalculator.scaleMoney(request.amountExclTax());
    BigDecimal tax = InvoiceAllocationCalculator.scaleMoney(request.taxAmount());
    if (gross.signum() <= 0) {
      return outcome(
          InvoiceVerifyStatus.FAILED,
          "AMOUNT_INVALID",
          providerCode,
          "发票价税合计金额必须大于 0",
          request);
    }
    BigDecimal diff = net.add(tax).subtract(gross).abs();
    if (diff.compareTo(ARITHMETIC_TOLERANCE) > 0) {
      return outcome(
          InvoiceVerifyStatus.FAILED,
          "ARITHMETIC_MISMATCH",
          providerCode,
          "发票价税算术不一致：不含税额 + 税额与价税合计差额为 ¥" + diff.toPlainString(),
          request);
    }

    return outcome(
        InvoiceVerifyStatus.SANDBOX_VERIFIED,
        "NORMAL",
        providerCode,
        "本地结构与价税规则核验通过（沙箱通道，未连税局）",
        request);
  }

  @Override
  public ProviderTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = clock.instant();
    return new ProviderTestResult(
        true, PROVIDER_TYPE, "内置沙箱规则验真通道运行正常（无需外部密钥）", 1L, now);
  }

  private InvoiceVerificationOutcome outcome(
      final InvoiceVerifyStatus status,
      final String providerStatus,
      final String providerCode,
      final String message,
      final InvoiceVerificationRequest request) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("provider", PROVIDER_TYPE);
    payload.put("providerCode", providerCode);
    payload.put("providerStatus", providerStatus);
    payload.put("verifyStatus", status.name());
    payload.put("invoiceNo", request.invoiceNo());
    payload.put("invoiceCode", request.invoiceCode());
    payload.put("totalAmount", request.totalAmount());
    payload.put("stage", request.stage() == null ? null : request.stage().name());
    payload.put("checkedAt", clock.instant().toString());
    return new InvoiceVerificationOutcome(
        status,
        providerStatus,
        providerCode,
        message,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        List.of(),
        jsonSupport.toJson(payload),
        true);
  }
}
