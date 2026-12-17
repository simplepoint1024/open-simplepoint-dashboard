package org.simplepoint.plugin.invoice.service.parser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceLineInput;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;

/**
 * Shared text, regex, decimal, date, tax-rate, and national tax QR code extraction utilities used
 * by L1 XML, OFD, and PDF parsers.
 */
public final class InvoiceTextExtractionSupport {

  private static final Pattern DIGITAL_NO_PATTERN =
      Pattern.compile("(?:发票号码|电子发票号码)\\s*[:：]?\\s*(\\d{20})");
  private static final Pattern TRAD_CODE_PATTERN =
      Pattern.compile("发票代码\\s*[:：]?\\s*(\\d{10,12})");
  private static final Pattern TRAD_NO_PATTERN =
      Pattern.compile("发票号码\\s*[:：]?\\s*(\\d{8})(?!\\d)");
  private static final Pattern CHECK_CODE_PATTERN =
      Pattern.compile("校验码\\s*[:：]?\\s*([0-9A-Za-z ]{6,25})");
  private static final Pattern CN_DATE_PATTERN =
      Pattern.compile("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日");
  private static final Pattern ISO_DATE_PATTERN =
      Pattern.compile("(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})");
  private static final Pattern COMPACT_DATE_PATTERN = Pattern.compile("\\b(20\\d{2})(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])\\b");
  private static final Pattern TAX_ID_PATTERN =
      Pattern.compile("(?:纳税人识别号|统一社会信用代码|识别号)\\s*[:：]?\\s*([0-9A-Z]{15,20})");
  private static final Pattern NAME_PATTERN =
      Pattern.compile("(?:名\\s*称|购方名称|销方名称)\\s*[:：]\\s*([^\\r\\n\\t]{2,80})");
  private static final Pattern GROSS_PATTERN =
      Pattern.compile("(?:价税合计[^\\d¥￥]*[（(]?小写[）)]?\\s*[:：]?\\s*[¥￥]?|小写\\s*[:：]?\\s*[¥￥]?)\\s*([0-9,]+\\.\\d{2})");
  private static final Pattern SUM_ROW_PATTERN =
      Pattern.compile("合\\s*计[^\\d¥￥-]*[¥￥]?\\s*([0-9,]+\\.\\d{2})\\s+[¥￥]?\\s*([0-9,]+\\.\\d{2})");

  private InvoiceTextExtractionSupport() {}

  /**
   * Parses a standard China National Tax QR code string of the form
   * {@code 01,<type>,<code>,<no>,<amountExclTax>,<yyyyMMdd>,<checkCode>,<crc>}.
   *
   * @param qrText decoded QR payload text
   * @return parsed QR fields, or {@code null} when not a recognized tax QR payload
   */
  public static QrInvoiceFields parseNationalTaxQr(final String qrText) {
    if (qrText == null || qrText.isBlank()) {
      return null;
    }
    String[] parts = qrText.trim().split(",");
    if (parts.length < 6 || !"01".equals(parts[0].trim())) {
      return null;
    }
    String typeCode = parts[1].trim();
    String invoiceCode = blankToNull(parts[2]);
    String invoiceNo = blankToNull(parts[3]);
    BigDecimal amount = parseMoney(parts[4]);
    LocalDate issueDate = parseDate(parts[5]);
    String checkCode = parts.length >= 7 ? blankToNull(parts[6]) : null;
    InvoiceCategory category = resolveCategoryFromTypeCode(typeCode, invoiceNo, null);
    return new QrInvoiceFields(category, invoiceCode, invoiceNo, amount, issueDate, checkCode);
  }

  /**
   * Extracts a {@link ParsedInvoiceDraft} from plain text (such as PDF text layer or OFD text
   * nodes), optionally reinforced by decoded QR fields.
   *
   * @param text extracted document text
   * @param qr optional decoded national tax QR fields
   * @param source parser source tag
   * @return extracted draft, or {@code null} when no recognizable invoice signals are found
   */
  public static ParsedInvoiceDraft extractFromText(
      final String text, final QrInvoiceFields qr, final String source) {
    String safeText = text == null ? "" : text;
    String invoiceNo = qr == null ? null : qr.invoiceNo();
    if (invoiceNo == null) {
      invoiceNo = firstGroup(DIGITAL_NO_PATTERN, safeText);
    }
    String invoiceCode = qr == null ? null : qr.invoiceCode();
    if (invoiceCode == null) {
      invoiceCode = firstGroup(TRAD_CODE_PATTERN, safeText);
    }
    if (invoiceNo == null) {
      invoiceNo = firstGroup(TRAD_NO_PATTERN, safeText);
    }
    String checkCode = qr == null ? null : qr.checkCode();
    if (checkCode == null) {
      String rawCheck = firstGroup(CHECK_CODE_PATTERN, safeText);
      if (rawCheck != null) {
        checkCode = rawCheck.replaceAll("\\s+", "");
      }
    }
    LocalDate issueDate = qr == null ? null : qr.issueDate();
    if (issueDate == null) {
      issueDate = parseDate(safeText);
    }

    List<String> taxIds = allGroups(TAX_ID_PATTERN, safeText);
    final String buyerTaxNo = taxIds.size() >= 1 ? taxIds.get(0) : null;
    final String sellerTaxNo = taxIds.size() >= 2 ? taxIds.get(1) : null;

    List<String> names = allGroups(NAME_PATTERN, safeText);
    final String buyerName = names.size() >= 1 ? cleanPartyName(names.get(0)) : null;
    final String sellerName = names.size() >= 2 ? cleanPartyName(names.get(1)) : null;

    BigDecimal totalAmount = parseMoney(firstGroup(GROSS_PATTERN, safeText));
    BigDecimal amountExclTax = null;
    BigDecimal taxAmount = null;
    Matcher sumMatcher = SUM_ROW_PATTERN.matcher(safeText);
    if (sumMatcher.find()) {
      amountExclTax = parseMoney(sumMatcher.group(1));
      taxAmount = parseMoney(sumMatcher.group(2));
    }
    if (amountExclTax == null && qr != null && qr.amount() != null) {
      if (totalAmount != null && totalAmount.compareTo(qr.amount()) >= 0) {
        amountExclTax = qr.amount();
      } else if (totalAmount == null) {
        totalAmount = qr.amount();
      }
    }
    if (totalAmount == null && amountExclTax != null && taxAmount != null) {
      totalAmount = amountExclTax.add(taxAmount).setScale(2, RoundingMode.HALF_UP);
    }
    if (taxAmount == null && totalAmount != null && amountExclTax != null) {
      taxAmount = totalAmount.subtract(amountExclTax).setScale(2, RoundingMode.HALF_UP);
    }
    if (amountExclTax == null && totalAmount != null) {
      taxAmount = taxAmount == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : taxAmount;
      amountExclTax = totalAmount.subtract(taxAmount).setScale(2, RoundingMode.HALF_UP);
    }

    if (invoiceNo == null && totalAmount == null && qr == null) {
      return null;
    }

    InvoiceCategory category =
        qr != null && qr.category() != null && qr.category() != InvoiceCategory.OTHER
            ? qr.category()
            : resolveCategoryFromTypeCode(null, invoiceNo, safeText);

    ExtractionConfidence confidence =
        (invoiceNo != null && totalAmount != null)
            ? ExtractionConfidence.HIGH
            : ExtractionConfidence.MEDIUM;
    final List<String> warnings = new ArrayList<>();
    if (buyerTaxNo == null) {
      warnings.add("未从文本中完整识别购方税号，建议核对或执行真伪查验回填");
    }

    return new ParsedInvoiceDraft(
        category,
        invoiceNo,
        invoiceCode,
        checkCode,
        issueDate,
        buyerName,
        buyerTaxNo,
        sellerName,
        sellerTaxNo,
        totalAmount,
        amountExclTax,
        taxAmount,
        List.of(),
        confidence,
        source,
        null,
        warnings);
  }

  /** Resolves the normalized {@link InvoiceCategory} from tax type codes, invoice number, or title text. */
  public static InvoiceCategory resolveCategoryFromTypeCode(
      final String typeCode, final String invoiceNo, final String titleOrText) {
    final String code = typeCode == null ? "" : typeCode.trim();
    final String text = titleOrText == null ? "" : titleOrText;
    final boolean isTwentyDigit = invoiceNo != null && invoiceNo.trim().matches("\\d{20}");
    if ("81".equals(code) || "31".equals(code)) {
      return InvoiceCategory.DIGITAL_VAT_SPECIAL;
    }
    if ("82".equals(code) || "32".equals(code)) {
      return InvoiceCategory.DIGITAL_VAT_NORMAL;
    }
    if ("01".equals(code)) {
      return InvoiceCategory.TRAD_VAT_SPECIAL;
    }
    if ("04".equals(code) || "10".equals(code) || "11".equals(code)) {
      return InvoiceCategory.TRAD_VAT_NORMAL;
    }
    if ("14".equals(code)) {
      return InvoiceCategory.TOLL;
    }
    if (text.contains("铁路") || text.contains("火车票")) {
      return InvoiceCategory.RAIL;
    }
    if (text.contains("航空") || text.contains("行程单")) {
      return InvoiceCategory.AIR;
    }
    if (text.contains("通行费")) {
      return InvoiceCategory.TOLL;
    }
    if (text.contains("财政")) {
      return InvoiceCategory.FISCAL;
    }
    if (text.contains("专用发票")) {
      return isTwentyDigit
          ? InvoiceCategory.DIGITAL_VAT_SPECIAL
          : InvoiceCategory.TRAD_VAT_SPECIAL;
    }
    if (text.contains("普通发票") || text.contains("电子发票")) {
      return isTwentyDigit
          ? InvoiceCategory.DIGITAL_VAT_NORMAL
          : InvoiceCategory.TRAD_VAT_NORMAL;
    }
    if (isTwentyDigit) {
      return InvoiceCategory.DIGITAL_VAT_NORMAL;
    }
    return InvoiceCategory.OTHER;
  }

  /** Parses money strings containing optional currency symbols or commas into scale-2 {@link BigDecimal}. */
  public static BigDecimal parseMoney(final String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String cleaned = raw.replaceAll("[¥￥,\\s元]", "").trim();
    if (cleaned.isEmpty()) {
      return null;
    }
    try {
      return new BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  /** Parses decimal quantities or unit prices into {@link BigDecimal}. */
  public static BigDecimal parseDecimal(final String raw, final int scale) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String cleaned = raw.replaceAll("[,\\s]", "").trim();
    if (cleaned.isEmpty()) {
      return null;
    }
    try {
      return new BigDecimal(cleaned).setScale(scale, RoundingMode.HALF_UP);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  /** Parses tax rate strings such as {@code 6%}, {@code 0.06}, {@code 13%}, or {@code 免税}. */
  public static BigDecimal parseTaxRate(final String raw) {
    if (raw == null || raw.isBlank()) {
      return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
    }
    String cleaned = raw.trim();
    if (cleaned.contains("免") || cleaned.contains("不征") || "***".equals(cleaned)) {
      return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
    }
    try {
      if (cleaned.endsWith("%")) {
        BigDecimal pct = new BigDecimal(cleaned.substring(0, cleaned.length() - 1).trim());
        return pct.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
      }
      BigDecimal val = new BigDecimal(cleaned);
      if (val.compareTo(BigDecimal.ONE) > 0) {
        return val.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
      }
      return val.setScale(4, RoundingMode.HALF_UP);
    } catch (NumberFormatException ex) {
      return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
    }
  }

  /** Parses ISO, Chinese, or compact {@code yyyyMMdd} date strings into {@link LocalDate}. */
  public static LocalDate parseDate(final String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String text = raw.trim();
    Matcher cn = CN_DATE_PATTERN.matcher(text);
    if (cn.find()) {
      return safeDate(
          Integer.parseInt(cn.group(1)),
          Integer.parseInt(cn.group(2)),
          Integer.parseInt(cn.group(3)));
    }
    Matcher iso = ISO_DATE_PATTERN.matcher(text);
    if (iso.find()) {
      return safeDate(
          Integer.parseInt(iso.group(1)),
          Integer.parseInt(iso.group(2)),
          Integer.parseInt(iso.group(3)));
    }
    Matcher compact = COMPACT_DATE_PATTERN.matcher(text);
    if (compact.find()) {
      try {
        return LocalDate.parse(compact.group(0), DateTimeFormatter.BASIC_ISO_DATE);
      } catch (DateTimeParseException ex) {
        return null;
      }
    }
    return null;
  }

  /** Normalizes line item gross/net/tax values when one of the three is missing. */
  public static InvoiceLineInput normalizeLine(
      final int lineNo,
      final String goodsName,
      final String specification,
      final String unit,
      final BigDecimal quantity,
      final BigDecimal unitPrice,
      final String taxClassCode,
      final BigDecimal taxRate,
      final BigDecimal net,
      final BigDecimal tax,
      final BigDecimal gross) {
    BigDecimal resolvedRate =
        taxRate == null ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP) : taxRate;
    BigDecimal resolvedNet = net;
    BigDecimal resolvedTax = tax;
    BigDecimal resolvedGross = gross;
    if (resolvedGross == null && resolvedNet != null && resolvedTax != null) {
      resolvedGross = resolvedNet.add(resolvedTax).setScale(2, RoundingMode.HALF_UP);
    } else if (resolvedGross == null && resolvedNet != null) {
      resolvedTax = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      resolvedGross = resolvedNet;
    } else if (resolvedNet == null && resolvedGross != null && resolvedTax != null) {
      resolvedNet = resolvedGross.subtract(resolvedTax).setScale(2, RoundingMode.HALF_UP);
    } else if (resolvedTax == null && resolvedGross != null && resolvedNet != null) {
      resolvedTax = resolvedGross.subtract(resolvedNet).setScale(2, RoundingMode.HALF_UP);
    } else if (resolvedNet == null && resolvedTax == null && resolvedGross != null) {
      resolvedNet =
          resolvedGross.divide(BigDecimal.ONE.add(resolvedRate), 2, RoundingMode.HALF_UP);
      resolvedTax = resolvedGross.subtract(resolvedNet).setScale(2, RoundingMode.HALF_UP);
    }
    return new InvoiceLineInput(
        lineNo,
        goodsName == null || goodsName.isBlank() ? "未命名商品明细" : goodsName.trim(),
        blankToNull(specification),
        blankToNull(unit),
        quantity,
        unitPrice,
        blankToNull(taxClassCode),
        resolvedRate,
        null,
        resolvedNet == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : resolvedNet,
        resolvedTax == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : resolvedTax,
        resolvedGross == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : resolvedGross);
  }

  private static LocalDate safeDate(final int year, final int month, final int day) {
    try {
      return LocalDate.of(year, month, day);
    } catch (RuntimeException ex) {
      return null;
    }
  }

  private static String firstGroup(final Pattern pattern, final String text) {
    Matcher matcher = pattern.matcher(text);
    return matcher.find() ? blankToNull(matcher.group(1)) : null;
  }

  private static List<String> allGroups(final Pattern pattern, final String text) {
    List<String> values = new ArrayList<>();
    Matcher matcher = pattern.matcher(text);
    while (matcher.find()) {
      String found = blankToNull(matcher.group(1));
      if (found != null) {
        values.add(found);
      }
    }
    return values;
  }

  private static String cleanPartyName(final String raw) {
    String trimmed = raw.trim();
    int idx = trimmed.indexOf("纳税人识别号");
    if (idx > 0) {
      trimmed = trimmed.substring(0, idx).trim();
    }
    return trimmed.toLowerCase(Locale.ROOT).isEmpty() ? null : trimmed;
  }

  static String blankToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  /** Structured fields decoded from a national tax QR code payload. */
  public record QrInvoiceFields(
      InvoiceCategory category,
      String invoiceCode,
      String invoiceNo,
      BigDecimal amount,
      LocalDate issueDate,
      String checkCode) {}
}
