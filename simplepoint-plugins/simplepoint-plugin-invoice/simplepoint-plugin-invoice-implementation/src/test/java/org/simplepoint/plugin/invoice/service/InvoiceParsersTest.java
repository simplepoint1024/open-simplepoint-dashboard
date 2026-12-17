package org.simplepoint.plugin.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.api.spi.InvoiceOcrProvider;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.service.parser.DigitalXmlInvoiceParser;
import org.simplepoint.plugin.invoice.service.parser.InvoiceParsingPipeline;
import org.simplepoint.plugin.invoice.service.parser.InvoiceParsingPipeline.PipelineOutcome;
import org.simplepoint.plugin.invoice.service.parser.InvoiceTextExtractionSupport;
import org.simplepoint.plugin.invoice.service.parser.InvoiceTextExtractionSupport.QrInvoiceFields;
import org.simplepoint.plugin.invoice.service.parser.OfdInvoiceParser;
import org.simplepoint.plugin.invoice.service.parser.PdfInvoiceParser;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry.ResolvedOcrProvider;

class InvoiceParsersTest {

  private static final String SAMPLE_DIGITAL_VAT_XML =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <EInvoice>
        <Header>
          <EIid>24442000000012345678</EIid>
          <InvoiceTypeCode>81</InvoiceTypeCode>
        </Header>
        <EInvoiceData>
          <SellerInformation>
            <SellerIdNum>91440300MA5HOTEL01</SellerIdNum>
            <SellerName>深圳某某大酒店有限公司</SellerName>
          </SellerInformation>
          <BuyerInformation>
            <BuyerIdNum>91110108MA01CORP99</BuyerIdNum>
            <BuyerName>北京简单点科技有限公司</BuyerName>
          </BuyerInformation>
          <BasicInformation>
            <TotalAmWithoutTax>1000.00</TotalAmWithoutTax>
            <TotalTaxAm>60.00</TotalTaxAm>
            <TotalTax-includedAmount>1060.00</TotalTax-includedAmount>
            <IssueTime>2026-12-15 14:20:00</IssueTime>
            <Remark>出差住宿及商务晚餐合开专票</Remark>
          </BasicInformation>
          <IssuItemInformation>
            <ItemName>*住宿服务*标准间住宿费</ItemName>
            <TaxClassificationCode>3070402000000000000</TaxClassificationCode>
            <Quantity>2</Quantity>
            <UnPrice>300.00</UnPrice>
            <Amount>600.00</Amount>
            <TaxRate>6%</TaxRate>
            <ComTaxAm>36.00</ComTaxAm>
          </IssuItemInformation>
          <IssuItemInformation>
            <ItemName>*餐饮服务*商务晚餐</ItemName>
            <TaxClassificationCode>3070401000000000000</TaxClassificationCode>
            <Quantity>1</Quantity>
            <UnPrice>400.00</UnPrice>
            <Amount>400.00</Amount>
            <TaxRate>0.06</TaxRate>
            <ComTaxAm>24.00</ComTaxAm>
          </IssuItemInformation>
        </EInvoiceData>
      </EInvoice>
      """;

  private final DigitalXmlInvoiceParser xmlParser = new DigitalXmlInvoiceParser();
  private final OfdInvoiceParser ofdParser = new OfdInvoiceParser(xmlParser, new InvoiceProperties());
  private final PdfInvoiceParser pdfParser = new PdfInvoiceParser();

  @Test
  void digitalXmlParserExtractsHeaderAndMultiLineDeductibilityExactly() {
    ParsedInvoiceDraft draft =
        xmlParser.parse(SAMPLE_DIGITAL_VAT_XML.getBytes(StandardCharsets.UTF_8));
    assertEquals(InvoiceCategory.DIGITAL_VAT_SPECIAL, draft.invoiceCategory());
    assertEquals("24442000000012345678", draft.invoiceNo());
    assertEquals(LocalDate.of(2026, 12, 15), draft.issueDate());
    assertEquals("北京简单点科技有限公司", draft.buyerName());
    assertEquals("91110108MA01CORP99", draft.buyerTaxNo());
    assertEquals("深圳某某大酒店有限公司", draft.sellerName());
    assertEquals("91440300MA5HOTEL01", draft.sellerTaxNo());
    assertEquals(new BigDecimal("1060.00"), draft.totalAmount());
    assertEquals(new BigDecimal("1000.00"), draft.amountExclTax());
    assertEquals(new BigDecimal("60.00"), draft.taxAmount());
    assertEquals(ExtractionConfidence.EXACT, draft.confidence());
    assertEquals(2, draft.lines().size());

    assertEquals("*住宿服务*标准间住宿费", draft.lines().get(0).goodsName());
    assertEquals(new BigDecimal("636.00"), draft.lines().get(0).lineGross());
    assertEquals(new BigDecimal("0.0600"), draft.lines().get(0).taxRate());
    assertTrue(Boolean.TRUE.equals(draft.lines().get(0).deductibleDefault()));

    assertEquals("*餐饮服务*商务晚餐", draft.lines().get(1).goodsName());
    assertEquals(new BigDecimal("424.00"), draft.lines().get(1).lineGross());
    assertFalse(Boolean.TRUE.equals(draft.lines().get(1).deductibleDefault()));
  }

  @Test
  void digitalXmlParserRejectsXxeDoctypePayloads() {
    String xxePayload =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
        <EInvoice><Header><EIid>&xxe;</EIid></Header></EInvoice>
        """;
    InvoiceException ex =
        assertThrows(
            InvoiceException.class,
            () -> xmlParser.parse(xxePayload.getBytes(StandardCharsets.UTF_8)));
    assertEquals(InvoiceErrorCode.INVOICE_PARSE_FAILED.code(), ex.code());
  }

  @Test
  void ofdParserExtractsEmbeddedInvoiceXmlAndBlocksZipSlip() throws Exception {
    ByteArrayOutputStream validZip = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(validZip)) {
      zos.putNextEntry(new ZipEntry("OFD.xml"));
      zos.write("<OFD/>".getBytes(StandardCharsets.UTF_8));
      zos.closeEntry();

      zos.putNextEntry(new ZipEntry("Doc_0/Attachs/original_invoice.xml"));
      zos.write(SAMPLE_DIGITAL_VAT_XML.getBytes(StandardCharsets.UTF_8));
      zos.closeEntry();
    }

    ParsedInvoiceDraft ofdDraft = ofdParser.parse(validZip.toByteArray());
    assertEquals("L1_OFD_XML", ofdDraft.source());
    assertEquals("24442000000012345678", ofdDraft.invoiceNo());
    assertEquals(2, ofdDraft.lines().size());

    ByteArrayOutputStream maliciousZip = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(maliciousZip)) {
      zos.putNextEntry(new ZipEntry("../../etc/evil.xml"));
      zos.write("<EInvoice/>".getBytes(StandardCharsets.UTF_8));
      zos.closeEntry();
    }

    InvoiceException ex =
        assertThrows(InvoiceException.class, () -> ofdParser.parse(maliciousZip.toByteArray()));
    assertEquals(InvoiceErrorCode.INVOICE_PARSE_FAILED.code(), ex.code());
  }

  @Test
  void pdfParserDecodesEmbeddedNationalTaxQrAndTextLayer() throws Exception {
    String qrPayload = "01,81,,24442000000088887777,1000.00,20261215,654321,ABCD";
    QrInvoiceFields parsedQr = InvoiceTextExtractionSupport.parseNationalTaxQr(qrPayload);
    assertNotNull(parsedQr);
    assertEquals(InvoiceCategory.DIGITAL_VAT_SPECIAL, parsedQr.category());
    assertEquals("24442000000088887777", parsedQr.invoiceNo());
    assertEquals(new BigDecimal("1000.00"), parsedQr.amount());
    assertEquals(LocalDate.of(2026, 12, 15), parsedQr.issueDate());

    BufferedImage qrImage = renderQrImage(qrPayload, 240);
    assertEquals(qrPayload, pdfParser.decodeQrFromImage(qrImage));

    ByteArrayOutputStream pdfBytes = new ByteArrayOutputStream();
    try (PDDocument doc = new PDDocument()) {
      PDPage page = new PDPage();
      doc.addPage(page);
      PDImageXObject pdImage = LosslessFactory.createFromImage(doc, qrImage);
      try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
        cs.drawImage(pdImage, 30, 560, 160, 160);
        cs.beginText();
        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
        cs.newLineAtOffset(220, 700);
        cs.showText("Invoice No: 24442000000088887777");
        cs.endText();
      }
      doc.save(pdfBytes);
    }

    ParsedInvoiceDraft pdfDraft = pdfParser.parse(pdfBytes.toByteArray());
    assertNotNull(pdfDraft);
    assertEquals("L1_PDF_TEXT_QR", pdfDraft.source());
    assertEquals("24442000000088887777", pdfDraft.invoiceNo());
    assertEquals(LocalDate.of(2026, 12, 15), pdfDraft.issueDate());
    assertEquals(new BigDecimal("1000.00"), pdfDraft.totalAmount());
  }

  @Test
  void parsingPipelineSupportsL2MultiInvoiceOcrAndManualFallback() throws Exception {
    InvoiceProviderRegistry registry = mock(InvoiceProviderRegistry.class);
    InvoiceOcrProvider mockOcr = mock(InvoiceOcrProvider.class);
    ProviderRuntimeConfig runtimeCfg =
        new ProviderRuntimeConfig(
            "p1", "ocr-1", "HTTP_WEBHOOK", null, "https://ocr.example.com", null, null, null, null, 5000);
    byte[] fakePhoto = blankPngBytes();

    ParsedInvoiceDraft d1 =
        new ParsedInvoiceDraft(
            InvoiceCategory.RAIL, "E123456", null, null, LocalDate.of(2026, 12, 10),
            null, null, "中国铁路", null, new BigDecimal("553.00"), new BigDecimal("507.34"),
            new BigDecimal("45.66"), List.of(), ExtractionConfidence.HIGH, "L2_OCR:ocr-1", null, List.of());
    ParsedInvoiceDraft d2 =
        new ParsedInvoiceDraft(
            InvoiceCategory.QUOTA, "Q888", null, null, LocalDate.of(2026, 12, 11),
            null, null, "深圳市出租车", null, new BigDecimal("50.00"), new BigDecimal("50.00"),
            new BigDecimal("0.00"), List.of(), ExtractionConfidence.HIGH, "L2_OCR:ocr-1", null, List.of());
    when(registry.resolveOcr("t1", null))
        .thenReturn(Optional.of(new ResolvedOcrProvider(mockOcr, runtimeCfg)));
    when(mockOcr.recognize(fakePhoto, "receipts.png", "image/png", runtimeCfg))
        .thenReturn(List.of(d1, d2));

    InvoiceParsingPipeline pipeline =
        new InvoiceParsingPipeline(xmlParser, ofdParser, pdfParser, registry, new InvoiceProperties());
    PipelineOutcome multi = pipeline.parse("t1", fakePhoto, "receipts.png", "image/png", null);
    assertEquals(2, multi.drafts().size());
    assertNotNull(multi.fileSha256());

    // When no L2 OCR is configured and image has no QR, gracefully falls back to MANUAL draft.
    when(registry.resolveOcr("t2", null)).thenReturn(Optional.empty());
    PipelineOutcome fallback = pipeline.parse("t2", fakePhoto, "blank.png", "image/png", null);
    assertEquals(1, fallback.drafts().size());
    assertEquals(ExtractionConfidence.MANUAL, fallback.drafts().get(0).confidence());
  }

  private static BufferedImage renderQrImage(final String content, final int size) throws Exception {
    BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size);
    BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < size; x++) {
      for (int y = 0; y < size; y++) {
        image.setRGB(x, y, matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
      }
    }
    return image;
  }

  private static byte[] blankPngBytes() throws Exception {
    BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(img, "png", out);
    return out.toByteArray();
  }
}
