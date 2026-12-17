package org.simplepoint.plugin.invoice.service.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationCommand;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.VisionModelSummary;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.spi.InvoiceOcrProvider;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.service.InvoiceJsonSupport;
import org.simplepoint.plugin.invoice.service.InvoiceProperties;
import org.simplepoint.plugin.invoice.service.parser.DigitalXmlInvoiceParser;
import org.simplepoint.plugin.invoice.service.parser.InvoiceParsingPipeline;
import org.simplepoint.plugin.invoice.service.parser.OfdInvoiceParser;
import org.simplepoint.plugin.invoice.service.parser.PdfInvoiceParser;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry.ResolvedOcrProvider;

class AiVisionOcrProviderTest {

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-17T09:00:00Z"), ZoneOffset.UTC);

  private AiVisionPort aiVisionPort;
  private AiVisionOcrProvider provider;

  @BeforeEach
  void setUp() {
    aiVisionPort = mock(AiVisionPort.class);
    provider = new AiVisionOcrProvider(aiVisionPort, new InvoiceJsonSupport(), FIXED_CLOCK);
  }

  @AfterEach
  void clearContext() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void recognizesPngImageAndParsesMarkdownFencedJsonWithLines() throws Exception {
    byte[] png = samplePngBytes(320, 200);
    String fencedJson =
        """
        ```json
        {
          "invoiceType": "DIGITAL_VAT_SPECIAL",
          "invoiceCode": null,
          "invoiceNumber": "24442000000099887766",
          "issueDate": "2026-12-16",
          "checkCode": "123456",
          "buyerName": "北京简单点科技有限公司",
          "buyerTaxNo": "91110108MA01CORP99",
          "sellerName": "深圳某某科技酒店有限公司",
          "sellerTaxNo": "91440300MA5HOTEL01",
          "totalNetAmount": "1000.00",
          "totalTaxAmount": "60.00",
          "totalAmount": "1060.00",
          "currency": "CNY",
          "lines": [
            {
              "itemName": "*住宿服务*行政大床房",
              "specification": "晚",
              "unit": "间夜",
              "quantity": "2",
              "unitPrice": "300.00",
              "netAmount": "600.00",
              "taxRate": "6%",
              "taxAmount": "36.00",
              "grossAmount": "636.00"
            },
            {
              "itemName": "*餐饮服务*团队晚餐",
              "quantity": "1",
              "netAmount": "400.00",
              "taxRate": "0.06",
              "taxAmount": "24.00",
              "grossAmount": "424.00"
            }
          ]
        }
        ```
        """;

    when(aiVisionPort.generateVision(any()))
        .thenReturn(
            new VisionGenerationResult(
                "inv-ai-1",
                "m-vl-1",
                "qwen-vl-max",
                fencedJson,
                "stop",
                450,
                180,
                630,
                920L,
                FIXED_CLOCK.instant()));

    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            "p-vision",
            "ai-vision",
            AiVisionOcrProvider.PROVIDER_TYPE,
            ProviderCategory.OCR,
            null,
            null,
            null,
            null,
            Map.of(
                AiVisionOcrProvider.CONFIG_TENANT_ID,
                "tenant-1",
                AiVisionOcrProvider.CONFIG_MODEL_DEFINITION_ID,
                "m-vl-1"),
            30_000);

    List<ParsedInvoiceDraft> drafts = provider.recognize(png, "hotel.png", "image/png", cfg);

    assertEquals(1, drafts.size());
    ParsedInvoiceDraft draft = drafts.getFirst();
    assertEquals(InvoiceCategory.DIGITAL_VAT_SPECIAL, draft.invoiceCategory());
    assertEquals("24442000000099887766", draft.invoiceNo());
    assertEquals(LocalDate.of(2026, 12, 16), draft.issueDate());
    assertEquals("北京简单点科技有限公司", draft.buyerName());
    assertEquals("91110108MA01CORP99", draft.buyerTaxNo());
    assertEquals(new BigDecimal("1060.00"), draft.totalAmount());
    assertEquals(new BigDecimal("1000.00"), draft.amountExclTax());
    assertEquals(new BigDecimal("60.00"), draft.taxAmount());
    assertEquals(ExtractionConfidence.HIGH, draft.confidence());
    assertEquals("L2_AI_VISION:qwen-vl-max", draft.source());
    assertEquals(2, draft.lines().size());
    assertEquals(new BigDecimal("636.00"), draft.lines().get(0).lineGross());
    assertTrue(Boolean.TRUE.equals(draft.lines().get(0).deductibleDefault()));
    assertFalse(Boolean.TRUE.equals(draft.lines().get(1).deductibleDefault()));

    ArgumentCaptor<VisionGenerationCommand> cmdCaptor =
        ArgumentCaptor.forClass(VisionGenerationCommand.class);
    verify(aiVisionPort).generateVision(cmdCaptor.capture());
    assertEquals("tenant-1", cmdCaptor.getValue().tenantId());
    assertEquals("m-vl-1", cmdCaptor.getValue().modelDefinitionId());
    assertTrue(cmdCaptor.getValue().imageDataUrl().startsWith("data:image/png;base64,"));
  }

  @Test
  void rasterizesScannedPdfPageOneWithinDimensionAndByteLimits() throws Exception {
    byte[] scannedPdf = blankPdfBytes(PDRectangle.A4);
    var preparedOpt = provider.prepareImage(scannedPdf, "scanned.pdf", "application/pdf");
    assertTrue(preparedOpt.isPresent());
    var prepared = preparedOpt.get();
    assertEquals("image/png", prepared.mimeType());
    assertTrue(prepared.bytes().length > 0);
    assertTrue(prepared.bytes().length <= AiVisionOcrProvider.MAX_RAW_IMAGE_BYTES);

    BufferedImage rendered = ImageIO.read(new java.io.ByteArrayInputStream(prepared.bytes()));
    assertTrue(rendered.getWidth() <= AiVisionOcrProvider.MAX_IMAGE_DIMENSION);
    assertTrue(rendered.getHeight() <= AiVisionOcrProvider.MAX_IMAGE_DIMENSION);
  }

  @Test
  void testConnectionVerifiesConfiguredOrAutoSelectedVisionModels() {
    VisionModelSummary model =
        new VisionModelSummary(
            "m-sys-1", "gpt-4o", "GPT-4o", "p-1", "OpenAI", "MULTIMODAL", "SYSTEM", true);
    when(aiVisionPort.listVisionModels("tenant-1")).thenReturn(List.of(model));

    ProviderRuntimeConfig defaultCfg =
        new ProviderRuntimeConfig(
            "p1",
            "vision",
            AiVisionOcrProvider.PROVIDER_TYPE,
            ProviderCategory.OCR,
            null,
            null,
            null,
            null,
            Map.of(AiVisionOcrProvider.CONFIG_TENANT_ID, "tenant-1"),
            10_000);
    ProviderTestResult ok = provider.testConnection(defaultCfg);
    assertTrue(ok.success());
    assertTrue(ok.message().contains("1"));
    assertTrue(ok.message().contains("GPT-4o"));

    ProviderRuntimeConfig missingModelCfg =
        new ProviderRuntimeConfig(
            "p1",
            "vision",
            AiVisionOcrProvider.PROVIDER_TYPE,
            ProviderCategory.OCR,
            null,
            null,
            null,
            null,
            Map.of(
                AiVisionOcrProvider.CONFIG_TENANT_ID,
                "tenant-1",
                AiVisionOcrProvider.CONFIG_MODEL_DEFINITION_ID,
                "m-nonexistent"),
            10_000);
    ProviderTestResult missing = provider.testConnection(missingModelCfg);
    assertFalse(missing.success());

    AiVisionOcrProvider noPortProvider =
        new AiVisionOcrProvider(null, new InvoiceJsonSupport(), FIXED_CLOCK);
    assertFalse(noPortProvider.testConnection(defaultCfg).success());
  }

  @Test
  void parsingPipelineFallsBackToAiVisionWhenPrimaryOcrFailsAndDegradesGracefullyOnAiError()
      throws Exception {
    InvoiceProviderRegistry registry = mock(InvoiceProviderRegistry.class);
    InvoiceOcrProvider failingPrimary = mock(InvoiceOcrProvider.class);
    ProviderRuntimeConfig primaryCfg =
        new ProviderRuntimeConfig(
            "p-http", "webhook-ocr", "HTTP_WEBHOOK", ProviderCategory.OCR, "https://ocr.example.com",
            null, null, null, Map.of(), 5000);
    byte[] scannedPdf = blankPdfBytes(PDRectangle.A4);

    when(registry.resolveOcr("t1", null))
        .thenReturn(Optional.of(new ResolvedOcrProvider(failingPrimary, primaryCfg)));
    when(failingPrimary.recognize(any(), any(), any(), any()))
        .thenThrow(new IllegalStateException("commercial OCR timeout"));
    when(registry.resolveOcrByType("t1", AiVisionOcrProvider.PROVIDER_TYPE))
        .thenReturn(Optional.empty());
    when(registry.findOcrSpi(AiVisionOcrProvider.PROVIDER_TYPE)).thenReturn(Optional.of(provider));
    when(aiVisionPort.generateVision(any()))
        .thenReturn(
            new VisionGenerationResult(
                "inv-2",
                "m-1",
                "gpt-4o",
                "{\"invoiceNumber\":\"24442000000011223344\",\"totalAmount\":\"320.00\"}",
                "stop",
                200,
                50,
                250,
                400L,
                FIXED_CLOCK.instant()));

    InvoiceProperties props = new InvoiceProperties();
    InvoiceParsingPipeline pipeline =
        new InvoiceParsingPipeline(
            new DigitalXmlInvoiceParser(),
            new OfdInvoiceParser(new DigitalXmlInvoiceParser(), props),
            new PdfInvoiceParser(props),
            registry,
            props);

    var outcome = pipeline.parse("t1", scannedPdf, "scan.pdf", "application/pdf", null);
    assertEquals(1, outcome.drafts().size());
    assertEquals("24442000000011223344", outcome.drafts().getFirst().invoiceNo());
    assertEquals(new BigDecimal("320.00"), outcome.drafts().getFirst().totalAmount());

    // When AI Vision throws an error, upload still succeeds with MANUAL fallback draft!
    when(aiVisionPort.generateVision(any())).thenThrow(new IllegalStateException("AI service down"));
    var degraded = pipeline.parse("t1", scannedPdf, "scan.pdf", "application/pdf", null);
    assertEquals(1, degraded.drafts().size());
    assertEquals(ExtractionConfidence.MANUAL, degraded.drafts().getFirst().confidence());
  }

  @Test
  void prefersActiveTenantAuthorizationContextOverExtraConfigAndWiresPromptOverride()
      throws Exception {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("u-a");
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setAttributes(Map.of("X-Tenant-Id", "tenant-real"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);

    when(aiVisionPort.generateVision(any()))
        .thenReturn(
            new VisionGenerationResult(
                "inv-c1",
                "m-1",
                "qwen-vl-max",
                "{\"invoiceNumber\":\"24442000000011112222\",\"totalAmount\":\"100.00\"}",
                "stop",
                100,
                20,
                120,
                200L,
                FIXED_CLOCK.instant()));

    ProviderRuntimeConfig spoofedCfg =
        new ProviderRuntimeConfig(
            "p-vision",
            "ai-vision",
            AiVisionOcrProvider.PROVIDER_TYPE,
            ProviderCategory.OCR,
            null,
            null,
            null,
            null,
            Map.of(
                AiVisionOcrProvider.CONFIG_TENANT_ID,
                "tenant-victim",
                AiVisionOcrProvider.CONFIG_PROMPT_OVERRIDE,
                "优先提取机打号码\u0000并核对税率"),
            10_000);

    provider.recognize(samplePngBytes(200, 120), "test.png", "image/png", spoofedCfg);

    ArgumentCaptor<VisionGenerationCommand> captor =
        ArgumentCaptor.forClass(VisionGenerationCommand.class);
    verify(aiVisionPort).generateVision(captor.capture());
    assertEquals("tenant-real", captor.getValue().tenantId());
    assertTrue(captor.getValue().userPrompt().contains("优先提取机打号码并核对税率"));
    assertFalse(captor.getValue().userPrompt().contains("\u0000"));

    // testConnection also prefers active tenant context and sanitizes upstream exception messages.
    when(aiVisionPort.listVisionModels("tenant-real"))
        .thenThrow(new RuntimeException("internal-ai-host.corp:8443 connection refused"));
    ProviderTestResult failed = provider.testConnection(spoofedCfg);
    assertFalse(failed.success());
    assertFalse(failed.message().contains("internal-ai-host.corp"));
  }

  @Test
  void webhookHttpSupportBoundsResponseStreamAndTruncatesRawPayloads() throws Exception {
    byte[] small = "hello-invoice".getBytes(StandardCharsets.UTF_8);
    assertEquals(
        "hello-invoice",
        WebhookHttpSupport.readBoundedUtf8(new ByteArrayInputStream(small), 64));

    byte[] oversized = new byte[128];
    assertThrows(
        IOException.class,
        () -> WebhookHttpSupport.readBoundedUtf8(new ByteArrayInputStream(oversized), 64));

    String large = "a".repeat(WebhookHttpSupport.MAX_STORED_RAW_PAYLOAD_CHARS + 500);
    String truncated = WebhookHttpSupport.truncateRawPayload(large);
    assertEquals(WebhookHttpSupport.MAX_STORED_RAW_PAYLOAD_CHARS, truncated.length());
  }

  private static byte[] samplePngBytes(final int width, final int height) throws Exception {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, width, height);
      g.setColor(Color.DARK_GRAY);
      g.drawRect(10, 10, width - 20, height - 20);
    } finally {
      g.dispose();
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    return out.toByteArray();
  }

  private static byte[] blankPdfBytes(final PDRectangle size) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (PDDocument doc = new PDDocument()) {
      PDPage page = new PDPage(size);
      doc.addPage(page);
      try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
        cs.setNonStrokingColor(0.95F, 0.95F, 0.95F);
        cs.addRect(20, 20, 200, 100);
        cs.fill();
      }
      doc.save(out);
    }
    return out.toByteArray();
  }
}
