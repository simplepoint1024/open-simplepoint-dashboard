package org.simplepoint.plugin.invoice.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceLineEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ComplianceCheckItem;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RuleAction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Evaluates configurable tenant tax compliance rules against physical invoices and their line
 * items, producing a uniform server-authoritative {@link InvoiceComplianceReport}.
 */
@Component
public class InvoiceComplianceEngine {

  private static final String LEVEL_PASS = "PASS";
  private static final String LEVEL_WARN = "WARN";
  private static final String LEVEL_BLOCK = "BLOCK";

  private final InvoiceJsonSupport jsonSupport;
  private final Clock clock;

  /** Creates the compliance engine using the system UTC clock. */
  @Autowired
  public InvoiceComplianceEngine(final InvoiceJsonSupport jsonSupport) {
    this(jsonSupport, Clock.systemUTC());
  }

  InvoiceComplianceEngine(final InvoiceJsonSupport jsonSupport, final Clock clock) {
    this.jsonSupport = jsonSupport;
    this.clock = clock;
  }

  /**
   * Evaluates all active compliance rules against one invoice and its commodity line items.
   *
   * @param invoice physical invoice
   * @param lines invoice line items
   * @param entities active tenant accounting entities
   * @param rule tenant compliance rule configuration
   * @param requireVerifiedOverride optional component-level verification policy override
   * @return aggregated compliance report
   */
  public InvoiceComplianceReport evaluate(
      final InvoiceEntity invoice,
      final List<InvoiceLineEntity> lines,
      final List<InvoiceAccountingEntity> entities,
      final InvoiceComplianceRuleEntity rule,
      final RuleAction requireVerifiedOverride) {
    List<ComplianceCheckItem> items = new ArrayList<>();
    checkTaxStatus(invoice, items);
    checkBuyerMatch(invoice, entities, parseAction(rule.getBuyerMatchAction(), RuleAction.BLOCK), items);
    RuleAction verifyAction =
        requireVerifiedOverride != null
            ? requireVerifiedOverride
            : parseAction(rule.getRequireVerifiedAction(), RuleAction.WARN);
    checkVerification(invoice, rule.isAllowSandboxAsVerified(), verifyAction, items);
    checkIssueDate(
        invoice,
        rule.getIssueDateMaxDays(),
        parseAction(rule.getIssueDateAction(), RuleAction.WARN),
        parseAction(rule.getCrossYearAction(), RuleAction.WARN),
        items);
    checkSensitiveGoods(
        invoice,
        lines,
        jsonSupport.parseStringList(rule.getSensitiveGoodsKeywordsJson()),
        parseAction(rule.getSensitiveGoodsAction(), RuleAction.WARN),
        items);
    checkOriginalArchive(
        invoice, parseAction(rule.getRequireOriginalArchiveAction(), RuleAction.WARN), items);

    return aggregate(items);
  }

  /** Aggregates multiple per-invoice compliance reports into one combined report. */
  public InvoiceComplianceReport merge(final List<InvoiceComplianceReport> reports) {
    List<ComplianceCheckItem> all = new ArrayList<>();
    if (reports != null) {
      for (InvoiceComplianceReport report : reports) {
        if (report != null && report.items() != null) {
          all.addAll(report.items());
        }
      }
    }
    return aggregate(all);
  }

  private static InvoiceComplianceReport aggregate(final List<ComplianceCheckItem> items) {
    boolean hasBlock = false;
    boolean hasWarn = false;
    for (ComplianceCheckItem item : items) {
      if (LEVEL_BLOCK.equals(item.level())) {
        hasBlock = true;
      } else if (LEVEL_WARN.equals(item.level())) {
        hasWarn = true;
      }
    }
    String overall = hasBlock ? "BLOCKED" : (hasWarn ? "WARNING" : "PASS");
    return new InvoiceComplianceReport(overall, items);
  }

  private static void checkTaxStatus(
      final InvoiceEntity invoice, final List<ComplianceCheckItem> items) {
    InvoiceVerifyStatus status = parseVerifyStatus(invoice.getVerifyStatus());
    if (status == InvoiceVerifyStatus.RED_FLUSHED
        || status == InvoiceVerifyStatus.VOIDED
        || status == InvoiceVerifyStatus.PARTIAL_RED_FLUSHED
        || status == InvoiceVerifyStatus.ABNORMAL) {
      items.add(
          new ComplianceCheckItem(
              "INVOICE_STATUS_VALID",
              LEVEL_BLOCK,
              "invoice.compliance.statusInvalid",
              "发票当前税局状态异常（" + status.name() + "），禁止报销或付款",
              "请联系开票方核实并重新开具合法有效发票"));
    } else {
      items.add(
          new ComplianceCheckItem(
              "INVOICE_STATUS_VALID",
              LEVEL_PASS,
              "invoice.compliance.statusValid",
              "发票未发现红冲或作废状态",
              null));
    }
  }

  private static void checkBuyerMatch(
      final InvoiceEntity invoice,
      final List<InvoiceAccountingEntity> entities,
      final RuleAction action,
      final List<ComplianceCheckItem> items) {
    if (action == RuleAction.OFF) {
      return;
    }
    List<InvoiceAccountingEntity> configured =
        entities == null
            ? List.of()
            : entities.stream()
                .filter(e -> e.isEnabled() && e.getTaxNo() != null && !e.getTaxNo().isBlank())
                .toList();
    if (configured.isEmpty()) {
      items.add(
          new ComplianceCheckItem(
              "BUYER_NAME_TAX_MATCH",
              LEVEL_PASS,
              "invoice.compliance.buyerEntityNotConfigured",
              "租户尚未配置企业税号，暂跳过购方抬头严格比对",
              "建议前往【发票设置】维护本企业法定抬头与纳税人识别号"));
      return;
    }
    InvoiceCategory category = parseCategory(invoice.getInvoiceCategory());
    if (category == InvoiceCategory.QUOTA
        || category == InvoiceCategory.RAIL
        || category == InvoiceCategory.AIR
        || category == InvoiceCategory.OTHER) {
      items.add(
          new ComplianceCheckItem(
              "BUYER_NAME_TAX_MATCH",
              LEVEL_PASS,
              "invoice.compliance.buyerExemptCategory",
              "当前票种豁免购方税号严格比对",
              null));
      return;
    }
    String buyerTax = normalizeToken(invoice.getBuyerTaxNo());
    String buyerName = normalizeName(invoice.getBuyerName());
    boolean matched = false;
    for (InvoiceAccountingEntity entity : configured) {
      String expectedTax = normalizeToken(entity.getTaxNo());
      String expectedName = normalizeName(entity.getEntityName());
      boolean taxMatches = expectedTax != null && expectedTax.equals(buyerTax);
      boolean nameMatches = expectedName != null && expectedName.equals(buyerName);
      if (taxMatches && (buyerName == null || nameMatches)) {
        matched = true;
        break;
      }
      if (buyerTax == null && nameMatches) {
        matched = true;
        break;
      }
    }
    if (matched) {
      items.add(
          new ComplianceCheckItem(
              "BUYER_NAME_TAX_MATCH",
              LEVEL_PASS,
              "invoice.compliance.buyerMatched",
              "购方抬头与纳税人识别号与企业主体档案一致",
              null));
    } else {
      items.add(
          new ComplianceCheckItem(
              "BUYER_NAME_TAX_MATCH",
              action == RuleAction.BLOCK ? LEVEL_BLOCK : LEVEL_WARN,
              "invoice.compliance.buyerMismatch",
              "购方抬头或税号不符：票面购方为 "
                  + safeDisplay(invoice.getBuyerName())
                  + "（"
                  + safeDisplay(invoice.getBuyerTaxNo())
                  + "）",
              "请退回供应商按企业法定抬头与税号重新开票，或检查企业核算主体配置"));
    }
  }

  private static void checkVerification(
      final InvoiceEntity invoice,
      final boolean allowSandboxAsVerified,
      final RuleAction action,
      final List<ComplianceCheckItem> items) {
    if (action == RuleAction.OFF) {
      return;
    }
    InvoiceVerifyStatus status = parseVerifyStatus(invoice.getVerifyStatus());
    boolean verified =
        status == InvoiceVerifyStatus.VERIFIED
            || (allowSandboxAsVerified && status == InvoiceVerifyStatus.SANDBOX_VERIFIED);
    if (verified) {
      items.add(
          new ComplianceCheckItem(
              "REQUIRE_VERIFIED",
              LEVEL_PASS,
              "invoice.compliance.verifiedPass",
              status == InvoiceVerifyStatus.VERIFIED ? "已通过税局真伪查验" : "已通过内置本地规则核验（沙箱）",
              null));
    } else {
      items.add(
          new ComplianceCheckItem(
              "REQUIRE_VERIFIED",
              action == RuleAction.BLOCK ? LEVEL_BLOCK : LEVEL_WARN,
              "invoice.compliance.unverified",
              "发票尚未通过真伪查验（当前状态：" + status.name() + "）",
              "请点击「真伪查验」完成核验后再提交单据"));
    }
  }

  private void checkIssueDate(
      final InvoiceEntity invoice,
      final int maxDays,
      final RuleAction ageAction,
      final RuleAction crossYearAction,
      final List<ComplianceCheckItem> items) {
    LocalDate issueDate = invoice.getIssueDate();
    if (issueDate == null) {
      return;
    }
    LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    long ageDays = ChronoUnit.DAYS.between(issueDate, today);
    if (ageAction != RuleAction.OFF && maxDays > 0 && ageDays > maxDays) {
      items.add(
          new ComplianceCheckItem(
              "ISSUE_DATE_MAX_DAYS",
              ageAction == RuleAction.BLOCK ? LEVEL_BLOCK : LEVEL_WARN,
              "invoice.compliance.issueDateExpired",
              "开票日期距今已超过 " + ageDays + " 天（企业上限 " + maxDays + " 天）",
              "超期发票请附特殊说明或联系财务确认是否允许入账"));
    }
    if (crossYearAction != RuleAction.OFF && issueDate.getYear() < today.getYear()) {
      items.add(
          new ComplianceCheckItem(
              "ISSUE_DATE_CROSS_YEAR",
              crossYearAction == RuleAction.BLOCK ? LEVEL_BLOCK : LEVEL_WARN,
              "invoice.compliance.crossYear",
              "该发票属于跨会计年度票据（开票年份：" + issueDate.getYear() + "）",
              "跨年费用入账请遵循企业所得税汇算清缴与财务跨期规定"));
    }
  }

  private static void checkSensitiveGoods(
      final InvoiceEntity invoice,
      final List<InvoiceLineEntity> lines,
      final List<String> keywords,
      final RuleAction action,
      final List<ComplianceCheckItem> items) {
    if (action == RuleAction.OFF || keywords == null || keywords.isEmpty()) {
      return;
    }
    List<String> matched = new ArrayList<>();
    for (String keyword : keywords) {
      if (keyword == null || keyword.isBlank()) {
        continue;
      }
      boolean hit = false;
      if (invoice.getRemark() != null && invoice.getRemark().contains(keyword)) {
        hit = true;
      }
      if (!hit && lines != null) {
        for (InvoiceLineEntity line : lines) {
          if (line.getGoodsName() != null && line.getGoodsName().contains(keyword)) {
            hit = true;
            break;
          }
        }
      }
      if (hit) {
        matched.add(keyword);
      }
    }
    if (!matched.isEmpty()) {
      items.add(
          new ComplianceCheckItem(
              "SENSITIVE_GOODS_BLOCKLIST",
              action == RuleAction.BLOCK ? LEVEL_BLOCK : LEVEL_WARN,
              "invoice.compliance.sensitiveGoods",
              "发票明细命中敏感品名关键词：" + String.join("、", matched),
              "请核实费用合规性与税前扣除属性，必要时调整为业务招待或福利费用"));
    }
  }

  private static void checkOriginalArchive(
      final InvoiceEntity invoice,
      final RuleAction action,
      final List<ComplianceCheckItem> items) {
    if (action == RuleAction.OFF) {
      return;
    }
    InvoiceCategory category = parseCategory(invoice.getInvoiceCategory());
    if (category != InvoiceCategory.DIGITAL_VAT_SPECIAL
        && category != InvoiceCategory.DIGITAL_VAT_NORMAL) {
      return;
    }
    String fileName = invoice.getFileName() == null ? "" : invoice.getFileName().toLowerCase(Locale.ROOT);
    boolean hasElectronicArchive =
        (invoice.getFileSha256() != null && !invoice.getFileSha256().isBlank())
            && (fileName.endsWith(".xml")
                || fileName.endsWith(".ofd")
                || fileName.endsWith(".pdf"));
    if (!hasElectronicArchive) {
      items.add(
          new ComplianceCheckItem(
              "REQUIRE_ORIGINAL_ARCHIVE",
              action == RuleAction.BLOCK ? LEVEL_BLOCK : LEVEL_WARN,
              "invoice.compliance.missingOriginalArchive",
              "数电票未留存 XML/OFD/PDF 电子原件版式文件",
              "建议上传原始电子发票文件以满足财政部电子会计凭证归档要求"));
    }
  }

  private static RuleAction parseAction(final String value, final RuleAction fallback) {
    if (value == null || value.isBlank()) {
      return fallback;
    }
    try {
      return RuleAction.valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return fallback;
    }
  }

  private static InvoiceVerifyStatus parseVerifyStatus(final String value) {
    if (value == null || value.isBlank()) {
      return InvoiceVerifyStatus.UNVERIFIED;
    }
    try {
      return InvoiceVerifyStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return InvoiceVerifyStatus.UNVERIFIED;
    }
  }

  private static InvoiceCategory parseCategory(final String value) {
    if (value == null || value.isBlank()) {
      return InvoiceCategory.OTHER;
    }
    try {
      return InvoiceCategory.valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return InvoiceCategory.OTHER;
    }
  }

  private static String normalizeToken(final String raw) {
    if (raw == null) {
      return null;
    }
    String cleaned = raw.replaceAll("\\s+", "").trim();
    return cleaned.isEmpty() ? null : cleaned.toUpperCase(Locale.ROOT);
  }

  private static String normalizeName(final String raw) {
    if (raw == null) {
      return null;
    }
    String cleaned = raw.replaceAll("\\s+", "").replace("（", "(").replace("）", ")").trim();
    return cleaned.isEmpty() ? null : cleaned;
  }

  private static String safeDisplay(final String raw) {
    return raw == null || raw.isBlank() ? "未填写" : raw.trim();
  }
}
