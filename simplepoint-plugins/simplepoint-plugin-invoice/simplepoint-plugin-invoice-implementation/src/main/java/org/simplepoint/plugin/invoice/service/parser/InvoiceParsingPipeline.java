package org.simplepoint.plugin.invoice.service.parser;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.spi.InvoiceOcrProvider;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.service.InvoiceProperties;
import org.simplepoint.plugin.invoice.service.parser.InvoiceTextExtractionSupport.QrInvoiceFields;
import org.simplepoint.plugin.invoice.service.provider.AiVisionOcrProvider;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry.ResolvedOcrProvider;
import org.springframework.stereotype.Component;

/**
 * Three-tier invoice recognition pipeline.
 *
 * <ol>
 *   <li>L1 zero-cost native parsers: Digital VAT XML, OFD ZIP, electronic PDF text + QR, and
 *       uploaded photo QR detection.
 *   <li>L2 pluggable {@code InvoiceOcrProvider} SPI for scanned PDFs and single/multi-invoice
 *       photos, with automatic AI Vision fallback when configured OCR is absent or returns empty.
 *   <li>Graceful {@link ExtractionConfidence#MANUAL} draft fallback so users can always preview
 *       and complete missing fields without blocking.
 * </ol>
 */
@Slf4j
@Component
public class InvoiceParsingPipeline {

  private final DigitalXmlInvoiceParser xmlParser;
  private final OfdInvoiceParser ofdParser;
  private final PdfInvoiceParser pdfParser;
  private final InvoiceProviderRegistry providerRegistry;
  private final InvoiceProperties properties;

  /**
   * Creates the three-tier parsing pipeline.
   *
   * @param xmlParser L1 XML parser
   * @param ofdParser L1 OFD parser
   * @param pdfParser L1 PDF parser
   * @param providerRegistry OCR/verification provider registry
   * @param properties invoice properties
   */
  public InvoiceParsingPipeline(
      final DigitalXmlInvoiceParser xmlParser,
      final OfdInvoiceParser ofdParser,
      final PdfInvoiceParser pdfParser,
      final InvoiceProviderRegistry providerRegistry,
      final InvoiceProperties properties) {
    this.xmlParser = xmlParser;
    this.ofdParser = ofdParser;
    this.pdfParser = pdfParser;
    this.providerRegistry = providerRegistry;
    this.properties = properties;
  }

  /**
   * Executes the L1 -> L2 -> manual fallback parsing pipeline on uploaded file bytes.
   *
   * @param tenantId owning tenant id
   * @param bytes raw file bytes
   * @param filename original filename
   * @param contentType MIME content type
   * @param explicitOcrProviderCode optional explicit OCR provider code
   * @return parsing outcome containing SHA-256 digest, parsed drafts, and warnings
   */
  public PipelineOutcome parse(
      final String tenantId,
      final byte[] bytes,
      final String filename,
      final String contentType,
      final String explicitOcrProviderCode) {
    if (bytes == null || bytes.length == 0) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "上传的发票文件内容为空");
    }
    if (bytes.length > properties.getMaxUploadBytes()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST,
          "上传文件超出大小限制（最大 " + (properties.getMaxUploadBytes() / (1024 * 1024)) + " MiB）");
    }

    String sha256 = sha256Hex(bytes);
    List<String> warnings = new ArrayList<>();
    String lowerName = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
    String lowerMime = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);

    // L1: Zero-cost structured parsing (XML / OFD / electronic PDF).
    if (isXml(bytes, lowerName, lowerMime)) {
      ParsedInvoiceDraft xmlDraft = xmlParser.parse(bytes);
      return new PipelineOutcome(sha256, List.of(xmlDraft), xmlDraft.warnings());
    }
    if (isOfd(bytes, lowerName, lowerMime)) {
      ParsedInvoiceDraft ofdDraft = ofdParser.parse(bytes);
      return new PipelineOutcome(sha256, List.of(ofdDraft), ofdDraft.warnings());
    }
    if (isPdf(bytes, lowerName, lowerMime)) {
      ParsedInvoiceDraft pdfDraft = pdfParser.parse(bytes);
      if (pdfDraft != null) {
        return new PipelineOutcome(sha256, List.of(pdfDraft), pdfDraft.warnings());
      }
      warnings.add("未从 PDF 提取到文本层或二维码，尝试进入 L2 OCR 识别");
    }

    // L2: Configured commercial/custom OCR SPI (supports multi-invoice mixed photos).
    boolean primaryWasAiVision = false;
    Optional<ResolvedOcrProvider> ocr =
        providerRegistry.resolveOcr(tenantId, explicitOcrProviderCode);
    if (ocr.isPresent()) {
      ResolvedOcrProvider resolved = ocr.get();
      primaryWasAiVision =
          AiVisionOcrProvider.PROVIDER_TYPE.equalsIgnoreCase(resolved.config().providerType());
      try {
        List<ParsedInvoiceDraft> ocrDrafts =
            resolved.spi().recognize(bytes, filename, contentType, resolved.config());
        if (ocrDrafts != null && !ocrDrafts.isEmpty()) {
          return new PipelineOutcome(sha256, ocrDrafts, warnings);
        }
      } catch (RuntimeException ex) {
        log.warn(
            "Primary L2 OCR provider {} failed for {}: {}",
            resolved.config().providerCode(),
            filename,
            ex.getMessage());
      }
      warnings.add("主 OCR 通道未返回有效票据结果，尝试降级识别");
    }

    // L2.5: Automatic AI Vision OCR fallback when enabled and primary OCR is absent or failed.
    if (properties.isAiVisionFallbackEnabled() && !primaryWasAiVision) {
      List<ParsedInvoiceDraft> visionDrafts =
          tryAiVisionFallback(tenantId, bytes, filename, contentType);
      if (!visionDrafts.isEmpty()) {
        return new PipelineOutcome(sha256, visionDrafts, warnings);
      }
    }

    // Opportunistic L1 image QR code extraction for uploaded photos when OCR is absent.
    ParsedInvoiceDraft imageQrDraft = tryImageQrFallback(bytes);
    if (imageQrDraft != null) {
      warnings.add("已通过图片国税二维码提取发票关键要素，建议点击真伪查验补全明细");
      return new PipelineOutcome(sha256, List.of(imageQrDraft), warnings);
    }

    // Graceful MANUAL draft fallback.
    warnings.add("当前未配置商用 OCR 通道且无法直接提取文本，已生成手工补录草稿，请核对并补充票面信息");
    ParsedInvoiceDraft manualDraft =
        new ParsedInvoiceDraft(
            InvoiceCategory.OTHER,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(),
            ExtractionConfidence.MANUAL,
            "MANUAL_FALLBACK",
            null,
            warnings);
    return new PipelineOutcome(sha256, List.of(manualDraft), warnings);
  }

  /** Computes lowercase SHA-256 hex digest of raw document bytes. */
  public static String sha256Hex(final byte[] bytes) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
    }
  }

  private List<ParsedInvoiceDraft> tryAiVisionFallback(
      final String tenantId,
      final byte[] bytes,
      final String filename,
      final String contentType) {
    try {
      Optional<ResolvedOcrProvider> configuredVision =
          providerRegistry.resolveOcrByType(tenantId, AiVisionOcrProvider.PROVIDER_TYPE);
      if (configuredVision.isPresent()) {
        List<ParsedInvoiceDraft> drafts =
            configuredVision
                .get()
                .spi()
                .recognize(bytes, filename, contentType, configuredVision.get().config());
        return drafts == null ? List.of() : drafts;
      }
      Optional<InvoiceOcrProvider> visionSpi =
          providerRegistry.findOcrSpi(AiVisionOcrProvider.PROVIDER_TYPE);
      if (visionSpi.isEmpty()) {
        return List.of();
      }
      Map<String, String> extra =
          tenantId == null || tenantId.isBlank()
              ? Map.of()
              : Map.of(AiVisionOcrProvider.CONFIG_TENANT_ID, tenantId.trim());
      ProviderRuntimeConfig defaultVisionConfig =
          new ProviderRuntimeConfig(
              null,
              "ai-vision-default",
              AiVisionOcrProvider.PROVIDER_TYPE,
              ProviderCategory.OCR,
              null,
              null,
              null,
              null,
              extra,
              30_000);
      List<ParsedInvoiceDraft> drafts =
          visionSpi.get().recognize(bytes, filename, contentType, defaultVisionConfig);
      return drafts == null ? List.of() : drafts;
    } catch (RuntimeException ex) {
      log.warn("AI Vision OCR fallback failed gracefully for {}: {}", filename, ex.getMessage());
      return List.of();
    }
  }

  private ParsedInvoiceDraft tryImageQrFallback(final byte[] bytes) {
    try {
      BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
      if (img == null) {
        return null;
      }
      String qrText = pdfParser.decodeQrFromImage(img);
      QrInvoiceFields qr = InvoiceTextExtractionSupport.parseNationalTaxQr(qrText);
      if (qr == null) {
        return null;
      }
      return InvoiceTextExtractionSupport.extractFromText("", qr, "L1_IMAGE_QR");
    } catch (Exception ex) {
      return null;
    }
  }

  private static boolean isXml(
      final byte[] bytes, final String lowerName, final String lowerMime) {
    if (lowerName.endsWith(".xml") || lowerMime.contains("xml")) {
      return true;
    }
    int offset = 0;
    if (bytes.length >= 3
        && (bytes[0] & 0xff) == 0xEF
        && (bytes[1] & 0xff) == 0xBB
        && (bytes[2] & 0xff) == 0xBF) {
      offset = 3;
    }
    while (offset < bytes.length && Character.isWhitespace((char) bytes[offset])) {
      offset++;
    }
    return offset < bytes.length && bytes[offset] == '<';
  }

  private static boolean isOfd(
      final byte[] bytes, final String lowerName, final String lowerMime) {
    if (lowerName.endsWith(".ofd") || lowerMime.contains("ofd")) {
      return true;
    }
    return bytes.length >= 4
        && bytes[0] == 'P'
        && bytes[1] == 'K'
        && bytes[2] == 3
        && bytes[3] == 4
        && (lowerName.endsWith(".zip") || lowerName.isEmpty());
  }

  private static boolean isPdf(
      final byte[] bytes, final String lowerName, final String lowerMime) {
    if (lowerName.endsWith(".pdf") || lowerMime.contains("pdf")) {
      return true;
    }
    return bytes.length >= 4
        && bytes[0] == '%'
        && bytes[1] == 'P'
        && bytes[2] == 'D'
        && bytes[3] == 'F';
  }

  /** Aggregated parsing result returned by {@link InvoiceParsingPipeline}. */
  public record PipelineOutcome(
      String fileSha256, List<ParsedInvoiceDraft> drafts, List<String> warnings) {

    /** Defensively copies drafts and warnings. */
    public PipelineOutcome {
      drafts = drafts == null ? List.of() : List.copyOf(drafts);
      warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
  }
}
