package org.simplepoint.plugin.invoice.service.parser;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceLineInput;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.service.InvoiceAllocationCalculator;
import org.simplepoint.plugin.invoice.service.InvoiceProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * L1-A zero-cost native parser for China Digital VAT XML ({@code EInvoice}) and common structured
 * VAT XML schemas ({@code Invoice}, {@code fp}), hardened against XXE and XML bomb attacks.
 */
@Component
public class DigitalXmlInvoiceParser {

  private final InvoiceProperties properties;

  /** Creates the digital XML parser with default bounds. */
  public DigitalXmlInvoiceParser() {
    this(new InvoiceProperties());
  }

  /**
   * Creates the digital XML parser with configured upload bounds.
   *
   * @param properties invoice properties
   */
  @Autowired
  public DigitalXmlInvoiceParser(final InvoiceProperties properties) {
    this.properties = properties == null ? new InvoiceProperties() : properties;
  }

  /**
   * Parses an XML invoice byte payload into a complete {@link ParsedInvoiceDraft} with all
   * commodity line items and tax rates.
   *
   * @param bytes raw XML bytes
   * @return parsed invoice draft with {@link ExtractionConfidence#EXACT}
   */
  public ParsedInvoiceDraft parse(final byte[] bytes) {
    return parse(bytes, "L1_DIGITAL_XML");
  }

  /**
   * Parses an XML invoice byte payload with an explicit source tag (for example when delegated
   * from {@link OfdInvoiceParser}).
   *
   * @param bytes raw XML bytes
   * @param source extraction source identifier
   * @return parsed invoice draft
   */
  public ParsedInvoiceDraft parse(final byte[] bytes, final String source) {
    if (bytes == null || bytes.length == 0) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "发票 XML 文件为空");
    }
    if (bytes.length > properties.getMaxXmlBytes()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PARSE_FAILED,
          "发票 XML 文件超出大小限制（最大 " + (properties.getMaxXmlBytes() / (1024 * 1024)) + " MiB）");
    }
    Document document = parseSecureXml(bytes);
    Element root = document.getDocumentElement();
    if (root == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "无法解析 XML 根节点");
    }

    final String typeCode =
        firstText(root, "InvoiceTypeCode", "GeneralOrSpecialVATLabel", "InvoiceType", "fplxdm");
    final String invoiceTitle = firstText(root, "InvoiceTitle", "TypeName", "Title");
    final String invoiceNo =
        firstText(root, "InvoiceNumber", "EIid", "Fphm", "fphm", "InvoiceNo");
    final String invoiceCode = firstText(root, "InvoiceCode", "Fpdm", "fpdm");
    final String checkCode = firstText(root, "CheckCode", "Jym", "jym", "VerificationCode");
    final LocalDate issueDate =
        InvoiceTextExtractionSupport.parseDate(
            firstText(root, "IssueTime", "IssueDate", "Kprq", "kprq"));

    Element buyerSection = firstElement(root, "BuyerInformation", "Buyer", "gmf");
    Element sellerSection = firstElement(root, "SellerInformation", "Seller", "xsf");

    final String buyerName =
        firstText(buyerSection, "BuyerName", "Name", "mc") != null
            ? firstText(buyerSection, "BuyerName", "Name", "mc")
            : firstText(root, "BuyerName", "GmfMc", "gmfmc");
    final String buyerTaxNo =
        firstText(buyerSection, "BuyerIdNum", "BuyerTaxID", "TaxID", "nsrsbh") != null
            ? firstText(buyerSection, "BuyerIdNum", "BuyerTaxID", "TaxID", "nsrsbh")
            : firstText(root, "BuyerIdNum", "BuyerTaxNo", "GmfNsrsbh", "gmfnsrsbh");

    final String sellerName =
        firstText(sellerSection, "SellerName", "Name", "mc") != null
            ? firstText(sellerSection, "SellerName", "Name", "mc")
            : firstText(root, "SellerName", "XsfMc", "xsfmc");
    final String sellerTaxNo =
        firstText(sellerSection, "SellerIdNum", "SellerTaxID", "TaxID", "nsrsbh") != null
            ? firstText(sellerSection, "SellerIdNum", "SellerTaxID", "TaxID", "nsrsbh")
            : firstText(root, "SellerIdNum", "SellerTaxNo", "XsfNsrsbh", "xsfnsrsbh");

    BigDecimal totalAmount =
        InvoiceTextExtractionSupport.parseMoney(
            firstText(
                root,
                "TotalTax-includedAmount",
                "TotalAmount",
                "TaxInclusiveTotalAmount",
                "Jshj",
                "jshj"));
    BigDecimal amountExclTax =
        InvoiceTextExtractionSupport.parseMoney(
            firstText(root, "TotalAmWithoutTax", "AmountWithoutTax", "Hjje", "hjje"));
    BigDecimal taxAmount =
        InvoiceTextExtractionSupport.parseMoney(
            firstText(root, "TotalTaxAm", "TotalTaxAmount", "Hjse", "hjse"));
    final String remark = firstText(root, "Remark", "Bz", "bz");

    InvoiceCategory category =
        InvoiceTextExtractionSupport.resolveCategoryFromTypeCode(typeCode, invoiceNo, invoiceTitle);

    List<InvoiceLineInput> lines = parseLines(root, category);
    if ((totalAmount == null || amountExclTax == null || taxAmount == null) && !lines.isEmpty()) {
      BigDecimal sumNet = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      BigDecimal sumTax = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      BigDecimal sumGross = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      for (InvoiceLineInput line : lines) {
        sumNet = sumNet.add(line.lineNet());
        sumTax = sumTax.add(line.lineTax());
        sumGross = sumGross.add(line.lineGross());
      }
      if (amountExclTax == null) {
        amountExclTax = sumNet;
      }
      if (taxAmount == null) {
        taxAmount = sumTax;
      }
      if (totalAmount == null) {
        totalAmount = sumGross;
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

    if (invoiceNo == null && totalAmount == null && lines.isEmpty()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PARSE_FAILED, "XML 文件中未识别到有效的电子发票结构字段");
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
        lines,
        ExtractionConfidence.EXACT,
        source,
        remark,
        List.of());
  }

  /**
   * Securely parses an XML byte array with XXE, external entities, and DOCTYPE declarations
   * strictly disabled.
   *
   * @param bytes raw XML bytes
   * @return parsed DOM document
   */
  public Document parseSecureXml(final byte[] bytes) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      factory.setNamespaceAware(true);
      DocumentBuilder builder = factory.newDocumentBuilder();
      return builder.parse(new ByteArrayInputStream(bytes));
    } catch (ParserConfigurationException ex) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PARSE_FAILED, "初始化安全 XML 解析器失败", ex);
    } catch (Exception ex) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PARSE_FAILED,
          "XML 解析失败或包含不安全的 DOCTYPE/外部实体声明",
          ex);
    }
  }

  private static List<InvoiceLineInput> parseLines(
      final Element root, final InvoiceCategory category) {
    List<Element> itemElements =
        findAllElements(root, "IssuItemInformation", "GoodsDetail", "Item", "Mx", "Detail");
    List<InvoiceLineInput> lines = new ArrayList<>();
    int seq = 1;
    for (Element el : itemElements) {
      String goodsName =
          firstText(el, "ItemName", "GoodsName", "Name", "Spmc", "spmc", "ServiceName");
      if (goodsName == null) {
        continue;
      }
      String spec = firstText(el, "SpecMod", "Specification", "Ggxh", "ggxh");
      String unit = firstText(el, "MeaUnits", "Unit", "Dw", "dw");
      BigDecimal qty =
          InvoiceTextExtractionSupport.parseDecimal(
              firstText(el, "Quantity", "Num", "Spsl", "spsl"), 4);
      BigDecimal unitPrice =
          InvoiceTextExtractionSupport.parseDecimal(
              firstText(el, "UnPrice", "UnitPrice", "Dj", "dj"), 4);
      String taxClassCode = firstText(el, "TaxClassificationCode", "Spbm", "spbm");
      BigDecimal taxRate =
          InvoiceTextExtractionSupport.parseTaxRate(firstText(el, "TaxRate", "Slv", "slv"));
      BigDecimal net =
          InvoiceTextExtractionSupport.parseMoney(firstText(el, "Amount", "Je", "je", "LineNet"));
      BigDecimal tax =
          InvoiceTextExtractionSupport.parseMoney(
              firstText(el, "ComTaxAm", "TaxAmount", "Se", "se", "LineTax"));
      BigDecimal gross =
          InvoiceTextExtractionSupport.parseMoney(
              firstText(el, "TotaltaxIncludedAmount", "LineGross", "Jshj"));
      InvoiceLineInput normalized =
          InvoiceTextExtractionSupport.normalizeLine(
              seq, goodsName, spec, unit, qty, unitPrice, taxClassCode, taxRate, net, tax, gross);
      boolean deductibleDefault =
          InvoiceAllocationCalculator.isGoodsNameDeductibleDefault(category, normalized.goodsName());
      lines.add(
          new InvoiceLineInput(
              normalized.lineNo(),
              normalized.goodsName(),
              normalized.specification(),
              normalized.unit(),
              normalized.quantity(),
              normalized.unitPrice(),
              normalized.taxClassCode(),
              normalized.taxRate(),
              deductibleDefault,
              normalized.lineNet(),
              normalized.lineTax(),
              normalized.lineGross()));
      seq++;
    }
    return lines;
  }

  private static Element firstElement(final Element parent, final String... localNames) {
    if (parent == null) {
      return null;
    }
    NodeList all = parent.getElementsByTagName("*");
    for (int i = 0; i < all.getLength(); i++) {
      Node node = all.item(i);
      if (node instanceof Element el) {
        String name = localName(el);
        for (String target : localNames) {
          if (target.equalsIgnoreCase(name)) {
            return el;
          }
        }
      }
    }
    return null;
  }

  private static List<Element> findAllElements(final Element parent, final String... localNames) {
    List<Element> result = new ArrayList<>();
    if (parent == null) {
      return result;
    }
    NodeList all = parent.getElementsByTagName("*");
    for (int i = 0; i < all.getLength(); i++) {
      Node node = all.item(i);
      if (node instanceof Element el) {
        String name = localName(el);
        for (String target : localNames) {
          if (target.equalsIgnoreCase(name)) {
            result.add(el);
            break;
          }
        }
      }
    }
    return result;
  }

  private static String firstText(final Element parent, final String... localNames) {
    if (parent == null) {
      return null;
    }
    for (String target : localNames) {
      NodeList all = parent.getElementsByTagName("*");
      for (int i = 0; i < all.getLength(); i++) {
        Node node = all.item(i);
        if (node instanceof Element el && target.equalsIgnoreCase(localName(el))) {
          String text = el.getTextContent();
          if (text != null && !text.isBlank()) {
            return text.trim();
          }
        }
      }
    }
    return null;
  }

  private static String localName(final Element element) {
    String local = element.getLocalName();
    if (local != null && !local.isBlank()) {
      return local;
    }
    String tag = element.getTagName();
    int colon = tag.indexOf(':');
    return colon >= 0 ? tag.substring(colon + 1) : tag;
  }
}
