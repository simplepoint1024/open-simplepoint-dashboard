package org.simplepoint.plugin.invoice.service.provider;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationCommand;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.VisionModelSummary;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceLineInput;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.spi.InvoiceOcrProvider;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.service.InvoiceAllocationCalculator;
import org.simplepoint.plugin.invoice.service.InvoiceJsonSupport;
import org.simplepoint.plugin.invoice.service.parser.InvoiceTextExtractionSupport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Built-in AI Vision OCR provider ({@code AI_VISION}) backed by the platform {@link AiVisionPort}
 * remote contract. Supports direct image uploads ({@code png}, {@code jpg}, {@code jpeg},
 * {@code webp}) and scanned PDF page-1 rasterization via PDFBox within strict size bounds.
 */
@Slf4j
@Component
public class AiVisionOcrProvider implements InvoiceOcrProvider {

  /** Canonical provider type code for the platform AI vision OCR provider. */
  public static final String PROVIDER_TYPE = "AI_VISION";

  /** Extra-config key specifying an explicit AI model definition ID or model ID. */
  public static final String CONFIG_MODEL_DEFINITION_ID = "modelDefinitionId";

  /** Optional extra-config key supplying bounded additional OCR prompt guidance. */
  public static final String CONFIG_PROMPT_OVERRIDE = "promptOverride";

  /** Maximum allowed Unicode code points for {@link #CONFIG_PROMPT_OVERRIDE}. */
  public static final int MAX_PROMPT_OVERRIDE_LENGTH = 2000;

  /** Transient extra-config key carrying the caller's tenant ID. */
  public static final String CONFIG_TENANT_ID = "tenantId";

  static final float PDF_RENDER_DPI = 150F;
  static final int MAX_IMAGE_DIMENSION = 1600;
  static final int MAX_RAW_IMAGE_BYTES = 450 * 1024;
  private static final int DEFAULT_MAX_OUTPUT_TOKENS = 2048;
  private static final int MAX_SOURCE_LENGTH = 64;

  private static final String SYSTEM_PROMPT =
      """
      You are an enterprise Chinese & international VAT invoice OCR extraction engine.
      Inspect the invoice image carefully and return ONLY a single valid JSON object (no markdown commentary).
      If multiple distinct invoices appear in one photo, return {"invoices": [ ... ]}.
      Never hallucinate unreadable digits: return null for any field not clearly visible.
      Normalize all dates to YYYY-MM-DD, monetary amounts to decimal strings with 2 decimal places,
      and tax rates to decimals (for example 0.06, 0.13, 0.00).
      """;

  private static final String USER_PROMPT =
      """
      Extract structured invoice fields from this image strictly using the JSON schema below:
      {
        "invoiceType": "DIGITAL_VAT_SPECIAL | DIGITAL_VAT_NORMAL | TRAD_VAT_SPECIAL | TRAD_VAT_NORMAL | RAIL | AIR | TOLL | QUOTA | FISCAL | OTHER",
        "invoiceCode": "string or null",
        "invoiceNumber": "string or null",
        "issueDate": "YYYY-MM-DD or null",
        "checkCode": "string or null",
        "buyerName": "string or null",
        "buyerTaxNo": "string or null",
        "sellerName": "string or null",
        "sellerTaxNo": "string or null",
        "totalNetAmount": "decimal string or null",
        "totalTaxAmount": "decimal string or null",
        "totalAmount": "decimal string or null",
        "currency": "CNY or ISO currency code or null",
        "remark": "string or null",
        "lines": [
          {
            "itemName": "string",
            "specification": "string or null",
            "unit": "string or null",
            "quantity": "decimal or null",
            "unitPrice": "decimal or null",
            "netAmount": "decimal or null",
            "taxRate": "decimal e.g. 0.06 or percentage e.g. 6%",
            "taxAmount": "decimal or null",
            "grossAmount": "decimal or null"
          }
        ]
      }
      Return JSON only.
      """;

  private final @Nullable ObjectProvider<AiVisionPort> aiVisionPortProvider;
  private final @Nullable AiVisionPort directAiVisionPort;
  private final InvoiceJsonSupport jsonSupport;
  private final Clock clock;

  /** Creates the AI Vision OCR provider wired to an optional {@link AiVisionPort} bean. */
  @Autowired
  public AiVisionOcrProvider(
      final ObjectProvider<AiVisionPort> aiVisionPortProvider,
      final InvoiceJsonSupport jsonSupport) {
    this.aiVisionPortProvider = aiVisionPortProvider;
    this.directAiVisionPort = null;
    this.jsonSupport = jsonSupport;
    this.clock = Clock.systemUTC();
  }

  /** Creates the AI Vision OCR provider directly (primarily for unit tests and minimal contexts). */
  public AiVisionOcrProvider(
      final @Nullable AiVisionPort aiVisionPort,
      final InvoiceJsonSupport jsonSupport,
      final Clock clock) {
    this.aiVisionPortProvider = null;
    this.directAiVisionPort = aiVisionPort;
    this.jsonSupport = jsonSupport;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public String providerType() {
    return PROVIDER_TYPE;
  }

  @Override
  public List<ParsedInvoiceDraft> recognize(
      final byte[] bytes,
      final String filename,
      final String contentType,
      final ProviderRuntimeConfig config) {
    AiVisionPort visionPort = resolveVisionPort();
    if (visionPort == null || bytes == null || bytes.length == 0) {
      return List.of();
    }
    Optional<PreparedImage> preparedOpt = prepareImage(bytes, filename, contentType);
    if (preparedOpt.isEmpty()) {
      return List.of();
    }
    PreparedImage prepared = preparedOpt.get();
    String tenantId = resolveTenantId(config);
    String configuredModelId =
        config == null ? null : trimToNull(config.extraConfig().get(CONFIG_MODEL_DEFINITION_ID));
    String dataUrl =
        "data:"
            + prepared.mimeType()
            + ";base64,"
            + Base64.getEncoder().encodeToString(prepared.bytes());

    String userPrompt = buildUserPrompt(config);

    try {
      VisionGenerationResult result =
          visionPort.generateVision(
              new VisionGenerationCommand(
                  tenantId,
                  configuredModelId,
                  SYSTEM_PROMPT,
                  userPrompt,
                  dataUrl,
                  prepared.mimeType(),
                  DEFAULT_MAX_OUTPUT_TOKENS,
                  0.0D));
      if (result == null || result.content() == null || result.content().isBlank()) {
        return List.of();
      }
      String sourceTag = buildSourceTag(result.modelId(), config);
      return parseVisionJson(result.content(), sourceTag);
    } catch (RuntimeException ex) {
      log.warn("AI Vision OCR invocation failed for file {}: {}", filename, ex.getMessage());
      return List.of();
    }
  }

  @Override
  public ProviderTestResult testConnection(final ProviderRuntimeConfig config) {
    long started = System.currentTimeMillis();
    AiVisionPort visionPort = resolveVisionPort();
    if (visionPort == null) {
      return new ProviderTestResult(
          false,
          PROVIDER_TYPE,
          "平台 AI 视觉服务未注册或暂不可用",
          Math.max(1L, System.currentTimeMillis() - started),
          clock.instant());
    }
    String tenantId = resolveTenantId(config);
    String configuredModelId =
        config == null ? null : trimToNull(config.extraConfig().get(CONFIG_MODEL_DEFINITION_ID));
    try {
      List<VisionModelSummary> models = visionPort.listVisionModels(tenantId);
      long latency = Math.max(1L, System.currentTimeMillis() - started);
      if (models == null || models.isEmpty()) {
        return new ProviderTestResult(
            false,
            PROVIDER_TYPE,
            "AI 视觉服务连通正常，但当前作用域暂无可用的多模态或视觉模型（共 0 个）",
            latency,
            clock.instant());
      }
      if (configuredModelId != null) {
        Optional<VisionModelSummary> matched =
            models.stream()
                .filter(
                    m ->
                        configuredModelId.equals(m.modelDefinitionId())
                            || configuredModelId.equals(m.modelId()))
                .findFirst();
        if (matched.isEmpty()) {
          return new ProviderTestResult(
              false,
              PROVIDER_TYPE,
              "指定的 AI 视觉模型（"
                  + configuredModelId
                  + "）不可用或无权访问；当前共有 "
                  + models.size()
                  + " 个可用视觉模型",
              latency,
              clock.instant());
        }
        return new ProviderTestResult(
            true,
            PROVIDER_TYPE,
            "AI 视觉模型「"
                + matched.get().displayName()
                + "」可用（当前作用域共 "
                + models.size()
                + " 个视觉模型）",
            latency,
            clock.instant());
      }
      VisionModelSummary primary = models.getFirst();
      return new ProviderTestResult(
          true,
          PROVIDER_TYPE,
          "AI 视觉服务连通正常，共检测到 "
              + models.size()
              + " 个可用视觉模型（默认自动选用："
              + primary.displayName()
              + "）",
          latency,
          clock.instant());
    } catch (RuntimeException ex) {
      log.warn("AI Vision connectivity test failed for tenant {}: {}", tenantId, ex.getMessage());
      return new ProviderTestResult(
          false,
          PROVIDER_TYPE,
          "AI 视觉服务连通性测试失败，请检查 AI 模型与供应商配置",
          Math.max(1L, System.currentTimeMillis() - started),
          clock.instant());
    }
  }

  Optional<PreparedImage> prepareImage(
      final byte[] bytes, final @Nullable String filename, final @Nullable String contentType) {
    String lowerName = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
    String lowerMime = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);

    if (isPdf(bytes, lowerName, lowerMime)) {
      return rasterizePdfFirstPage(bytes);
    }
    String resolvedImageMime = resolveImageMime(lowerName, lowerMime);
    if (resolvedImageMime == null) {
      return Optional.empty();
    }
    if (bytes.length <= MAX_RAW_IMAGE_BYTES) {
      return Optional.of(new PreparedImage(bytes, resolvedImageMime));
    }
    try {
      BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(bytes));
      if (decoded == null) {
        log.warn(
            "Unable to decode oversized image ({} bytes, mime={}) for AI Vision OCR compression",
            bytes.length,
            resolvedImageMime);
        return Optional.empty();
      }
      return encodeBoundedImage(decoded, "image/png".equals(resolvedImageMime));
    } catch (IOException ex) {
      log.warn("Failed to compress oversized image for AI Vision OCR: {}", ex.getMessage());
      return Optional.empty();
    }
  }

  List<ParsedInvoiceDraft> parseVisionJson(final String rawContent, final String sourceTag) {
    String cleaned = extractJsonPayload(rawContent);
    if (cleaned == null) {
      return List.of();
    }
    try {
      JsonNode root = jsonSupport.objectMapper().readTree(cleaned);
      List<ParsedInvoiceDraft> drafts = new ArrayList<>();
      if (root.isArray()) {
        for (JsonNode element : root) {
          toDraft(element, sourceTag).ifPresent(drafts::add);
        }
      } else if (root.isObject()) {
        JsonNode invoicesNode = root.path("invoices");
        if (invoicesNode.isArray()) {
          for (JsonNode element : invoicesNode) {
            toDraft(element, sourceTag).ifPresent(drafts::add);
          }
        } else {
          toDraft(root, sourceTag).ifPresent(drafts::add);
        }
      }
      return List.copyOf(drafts);
    } catch (Exception ex) {
      log.warn("Unable to parse AI Vision OCR JSON output: {}", ex.getMessage());
      return List.of();
    }
  }

  private Optional<PreparedImage> rasterizePdfFirstPage(final byte[] pdfBytes) {
    try (PDDocument document = Loader.loadPDF(pdfBytes)) {
      if (document.getNumberOfPages() <= 0) {
        return Optional.empty();
      }
      PDFRenderer renderer = new PDFRenderer(document);
      BufferedImage pageImage = renderer.renderImageWithDPI(0, PDF_RENDER_DPI, ImageType.RGB);
      return encodeBoundedImage(pageImage, true);
    } catch (IOException ex) {
      log.warn("Failed to rasterize PDF page 1 for AI Vision OCR: {}", ex.getMessage());
      return Optional.empty();
    }
  }

  private Optional<PreparedImage> encodeBoundedImage(
      final BufferedImage source, final boolean preferPng) throws IOException {
    BufferedImage current = downscaleIfNeeded(source, MAX_IMAGE_DIMENSION);
    if (preferPng) {
      byte[] png = encodePng(current);
      if (png.length <= MAX_RAW_IMAGE_BYTES) {
        return Optional.of(new PreparedImage(png, "image/png"));
      }
      int[] candidateMaxDims = {1200, 960, 768};
      for (int dim : candidateMaxDims) {
        BufferedImage smaller = downscaleIfNeeded(current, dim);
        byte[] smallerPng = encodePng(smaller);
        if (smallerPng.length <= MAX_RAW_IMAGE_BYTES) {
          return Optional.of(new PreparedImage(smallerPng, "image/png"));
        }
      }
    }

    float[] qualities = {0.82F, 0.68F, 0.55F};
    int[] dims = {MAX_IMAGE_DIMENSION, 1200, 960, 720};
    for (int dim : dims) {
      BufferedImage scaled = downscaleIfNeeded(current, dim);
      for (float quality : qualities) {
        byte[] jpeg = encodeJpeg(scaled, quality);
        if (jpeg.length <= MAX_RAW_IMAGE_BYTES) {
          return Optional.of(new PreparedImage(jpeg, "image/jpeg"));
        }
      }
    }
    return Optional.empty();
  }

  private static BufferedImage downscaleIfNeeded(
      final BufferedImage source, final int maxDimension) {
    int width = source.getWidth();
    int height = source.getHeight();
    if (width <= maxDimension && height <= maxDimension && source.getType() == BufferedImage.TYPE_INT_RGB) {
      return source;
    }
    double scale = Math.min(1.0D, (double) maxDimension / Math.max(width, height));
    int targetW = Math.max(1, (int) Math.round(width * scale));
    int targetH = Math.max(1, (int) Math.round(height * scale));
    BufferedImage target = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
    Graphics2D g2d = target.createGraphics();
    try {
      g2d.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g2d.drawImage(source, 0, 0, targetW, targetH, null);
    } finally {
      g2d.dispose();
    }
    return target;
  }

  private static byte[] encodePng(final BufferedImage image) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    return out.toByteArray();
  }

  private static byte[] encodeJpeg(final BufferedImage image, final float quality)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
    if (!writers.hasNext()) {
      ImageIO.write(image, "jpg", out);
      return out.toByteArray();
    }
    ImageWriter writer = writers.next();
    try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
      writer.setOutput(ios);
      ImageWriteParam param = writer.getDefaultWriteParam();
      if (param.canWriteCompressed()) {
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality);
      }
      writer.write(null, new IIOImage(image, null, null), param);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }

  private Optional<ParsedInvoiceDraft> toDraft(final JsonNode node, final String sourceTag) {
    if (node == null || !node.isObject()) {
      return Optional.empty();
    }
    final String invoiceNo = firstText(node, "invoiceNumber", "invoiceNo");
    final String invoiceCode = firstText(node, "invoiceCode");
    final String checkCode = firstText(node, "checkCode");
    final LocalDate issueDate = InvoiceTextExtractionSupport.parseDate(firstText(node, "issueDate"));
    final String buyerName = firstText(node, "buyerName");
    final String buyerTaxNo = firstText(node, "buyerTaxNo");
    final String sellerName = firstText(node, "sellerName");
    final String sellerTaxNo = firstText(node, "sellerTaxNo");
    String invoiceTypeRaw = firstText(node, "invoiceType", "invoiceCategory");
    String currency = firstText(node, "currency");
    String remark = firstText(node, "remark");
    if (currency != null && !"CNY".equalsIgnoreCase(currency) && !"RMB".equalsIgnoreCase(currency)) {
      remark = remark == null ? "币种：" + currency : remark + "（币种：" + currency + "）";
    }

    InvoiceCategory category = resolveCategory(invoiceTypeRaw, invoiceNo);
    List<InvoiceLineInput> lines = parseLines(node.path("lines"), category);

    BigDecimal totalAmount =
        InvoiceTextExtractionSupport.parseMoney(firstText(node, "totalAmount", "grossAmount"));
    BigDecimal netAmount =
        InvoiceTextExtractionSupport.parseMoney(
            firstText(node, "totalNetAmount", "amountExclTax", "netAmount"));
    BigDecimal taxAmount =
        InvoiceTextExtractionSupport.parseMoney(firstText(node, "totalTaxAmount", "taxAmount"));

    if (totalAmount == null && !lines.isEmpty()) {
      BigDecimal sumGross =
          lines.stream()
              .map(InvoiceLineInput::lineGross)
              .filter(v -> v != null)
              .reduce(BigDecimal.ZERO, BigDecimal::add);
      if (sumGross.signum() > 0) {
        totalAmount = sumGross.setScale(2, RoundingMode.HALF_UP);
      }
    }
    if (totalAmount == null && netAmount != null && taxAmount != null) {
      totalAmount = netAmount.add(taxAmount).setScale(2, RoundingMode.HALF_UP);
    }
    if (taxAmount == null && totalAmount != null && netAmount != null) {
      taxAmount = totalAmount.subtract(netAmount).setScale(2, RoundingMode.HALF_UP);
    }
    if (netAmount == null && totalAmount != null) {
      taxAmount = taxAmount == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : taxAmount;
      netAmount = totalAmount.subtract(taxAmount).setScale(2, RoundingMode.HALF_UP);
    }

    if (invoiceNo == null && totalAmount == null && sellerName == null && buyerName == null) {
      return Optional.empty();
    }

    ExtractionConfidence confidence =
        invoiceNo != null && totalAmount != null
            ? ExtractionConfidence.HIGH
            : ExtractionConfidence.MEDIUM;
    List<String> warnings = new ArrayList<>();
    warnings.add("发票字段由 AI 视觉模型自动识别，请核对关键要素并建议执行真伪查验");

    return Optional.of(
        new ParsedInvoiceDraft(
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
            netAmount,
            taxAmount,
            lines,
            confidence,
            sourceTag,
            remark,
            warnings));
  }

  private static List<InvoiceLineInput> parseLines(
      final JsonNode linesNode, final InvoiceCategory category) {
    if (linesNode == null || !linesNode.isArray() || linesNode.isEmpty()) {
      return List.of();
    }
    List<InvoiceLineInput> result = new ArrayList<>();
    int lineNo = 1;
    for (JsonNode item : linesNode) {
      if (item == null || !item.isObject()) {
        continue;
      }
      String name = firstText(item, "itemName", "goodsName", "name");
      BigDecimal net = InvoiceTextExtractionSupport.parseMoney(firstText(item, "netAmount", "lineNet"));
      BigDecimal tax = InvoiceTextExtractionSupport.parseMoney(firstText(item, "taxAmount", "lineTax"));
      BigDecimal gross =
          InvoiceTextExtractionSupport.parseMoney(firstText(item, "grossAmount", "lineGross"));
      if (name == null && net == null && gross == null) {
        continue;
      }
      BigDecimal taxRate = InvoiceTextExtractionSupport.parseTaxRate(firstText(item, "taxRate"));
      InvoiceLineInput normalized =
          InvoiceTextExtractionSupport.normalizeLine(
              lineNo,
              name,
              firstText(item, "specification", "model"),
              firstText(item, "unit"),
              InvoiceTextExtractionSupport.parseDecimal(firstText(item, "quantity"), 4),
              InvoiceTextExtractionSupport.parseDecimal(firstText(item, "unitPrice"), 4),
              firstText(item, "taxClassCode"),
              taxRate,
              net,
              tax,
              gross);
      boolean deductible =
          InvoiceAllocationCalculator.isGoodsNameDeductibleDefault(category, normalized.goodsName());
      result.add(
          new InvoiceLineInput(
              normalized.lineNo(),
              normalized.goodsName(),
              normalized.specification(),
              normalized.unit(),
              normalized.quantity(),
              normalized.unitPrice(),
              normalized.taxClassCode(),
              normalized.taxRate(),
              deductible,
              normalized.lineNet(),
              normalized.lineTax(),
              normalized.lineGross()));
      lineNo++;
    }
    return List.copyOf(result);
  }

  private static InvoiceCategory resolveCategory(
      final @Nullable String invoiceTypeRaw, final @Nullable String invoiceNo) {
    if (invoiceTypeRaw != null) {
      try {
        return InvoiceCategory.valueOf(invoiceTypeRaw.trim().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException ignored) {
        return InvoiceTextExtractionSupport.resolveCategoryFromTypeCode(
            null, invoiceNo, invoiceTypeRaw);
      }
    }
    return InvoiceTextExtractionSupport.resolveCategoryFromTypeCode(null, invoiceNo, null);
  }

  static @Nullable String extractJsonPayload(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String text = raw.trim();
    if (text.startsWith("```")) {
      int firstNewline = text.indexOf('\n');
      if (firstNewline > 0) {
        text = text.substring(firstNewline + 1);
      }
      int lastFence = text.lastIndexOf("```");
      if (lastFence >= 0) {
        text = text.substring(0, lastFence);
      }
      text = text.trim();
    }
    if (text.startsWith("{") || text.startsWith("[")) {
      return text;
    }
    int objStart = text.indexOf('{');
    int arrStart = text.indexOf('[');
    int start;
    char endChar;
    if (objStart >= 0 && (arrStart < 0 || objStart < arrStart)) {
      start = objStart;
      endChar = '}';
    } else if (arrStart >= 0) {
      start = arrStart;
      endChar = ']';
    } else {
      return null;
    }
    int end = text.lastIndexOf(endChar);
    if (end <= start) {
      return null;
    }
    return text.substring(start, end + 1).trim();
  }

  private @Nullable AiVisionPort resolveVisionPort() {
    if (directAiVisionPort != null) {
      return directAiVisionPort;
    }
    return aiVisionPortProvider == null ? null : aiVisionPortProvider.getIfAvailable();
  }

  private static String buildUserPrompt(final @Nullable ProviderRuntimeConfig config) {
    if (config == null) {
      return USER_PROMPT;
    }
    String rawOverride = trimToNull(config.extraConfig().get(CONFIG_PROMPT_OVERRIDE));
    if (rawOverride == null) {
      return USER_PROMPT;
    }
    String sanitized = sanitizePromptOverride(rawOverride);
    if (sanitized.isEmpty()) {
      return USER_PROMPT;
    }
    return USER_PROMPT + "\nAdditional extraction guidance:\n" + sanitized;
  }

  static String sanitizePromptOverride(final String raw) {
    StringBuilder sb = new StringBuilder();
    int codePoints = 0;
    for (int i = 0; i < raw.length() && codePoints < MAX_PROMPT_OVERRIDE_LENGTH; ) {
      int cp = raw.codePointAt(i);
      i += Character.charCount(cp);
      if (cp == '\n' || cp == '\t' || !Character.isISOControl(cp)) {
        sb.appendCodePoint(cp);
        codePoints++;
      }
    }
    return sb.toString().trim();
  }

  private static @Nullable String resolveTenantId(final @Nullable ProviderRuntimeConfig config) {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context != null) {
      if (context.getScopeType() == AuthorizationScopeType.TENANT) {
        String contextTenant = trimToNull(context.getAttribute("X-Tenant-Id"));
        if (contextTenant != null) {
          return contextTenant;
        }
      } else if (context.getScopeType() == AuthorizationScopeType.SYSTEM
          || context.getScopeType() == AuthorizationScopeType.PLATFORM) {
        return null;
      }
    }
    if (config != null) {
      String fromConfig = trimToNull(config.extraConfig().get(CONFIG_TENANT_ID));
      if (fromConfig != null) {
        return fromConfig;
      }
    }
    return null;
  }

  private static String buildSourceTag(
      final @Nullable String modelId, final @Nullable ProviderRuntimeConfig config) {
    String suffix =
        trimToNull(modelId) != null
            ? modelId.trim()
            : (config != null && trimToNull(config.providerCode()) != null
                ? config.providerCode().trim()
                : "default");
    String raw = "L2_AI_VISION:" + suffix;
    return raw.length() <= MAX_SOURCE_LENGTH ? raw : raw.substring(0, MAX_SOURCE_LENGTH);
  }

  private static @Nullable String firstText(final JsonNode node, final String... fields) {
    for (String field : fields) {
      JsonNode child = node.get(field);
      if (child != null && !child.isNull() && !child.isMissingNode()) {
        String text = child.asText();
        if (text != null) {
          String trimmed = text.trim();
          if (!trimmed.isEmpty() && !"null".equalsIgnoreCase(trimmed)) {
            return trimmed;
          }
        }
      }
    }
    return null;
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

  private static @Nullable String resolveImageMime(
      final String lowerName, final String lowerMime) {
    if (lowerMime.startsWith("image/")) {
      if (lowerMime.contains("png")) {
        return "image/png";
      }
      if (lowerMime.contains("jpeg") || lowerMime.contains("jpg")) {
        return "image/jpeg";
      }
      if (lowerMime.contains("webp")) {
        return "image/webp";
      }
    }
    if (lowerName.endsWith(".png")) {
      return "image/png";
    }
    if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) {
      return "image/jpeg";
    }
    if (lowerName.endsWith(".webp")) {
      return "image/webp";
    }
    return null;
  }

  private static @Nullable String trimToNull(final @Nullable String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  record PreparedImage(byte[] bytes, String mimeType) {}
}
