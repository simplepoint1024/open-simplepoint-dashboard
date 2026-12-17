package org.simplepoint.plugin.invoice.service.parser;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.service.InvoiceProperties;
import org.simplepoint.plugin.invoice.service.parser.InvoiceTextExtractionSupport.QrInvoiceFields;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * L1-C zero-cost native electronic PDF invoice parser combining PDFBox 3.0.5 text-layer
 * extraction with bounded ZXing QR code decoding for standard China National Tax QR payloads.
 */
@Component
public class PdfInvoiceParser {

  private static final float QR_RENDER_DPI = 150F;
  private static final int MAX_RENDER_PIXELS = 2400;

  private final InvoiceProperties properties;

  /** Creates a PDF invoice parser with default limits. */
  public PdfInvoiceParser() {
    this(new InvoiceProperties());
  }

  /**
   * Creates a PDF invoice parser with configured upload and page bounds.
   *
   * @param properties invoice properties
   */
  @Autowired
  public PdfInvoiceParser(final InvoiceProperties properties) {
    this.properties = properties == null ? new InvoiceProperties() : properties;
  }

  /**
   * Parses an electronic PDF invoice into a {@link ParsedInvoiceDraft}, returning {@code null}
   * when the PDF is a pure scanned image containing neither extractable text nor a readable tax QR
   * code (allowing the pipeline to escalate to L2 OCR).
   *
   * @param bytes raw PDF bytes
   * @return parsed draft, or {@code null} if scanned/unrecognized
   */
  public ParsedInvoiceDraft parse(final byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "PDF 发票文件为空");
    }
    if (bytes.length > properties.getMaxUploadBytes()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "PDF 发票文件超出大小限制");
    }
    try (PDDocument document = Loader.loadPDF(bytes)) {
      int pages = document.getNumberOfPages();
      if (pages <= 0) {
        return null;
      }
      int maxPages = Math.min(pages, properties.getMaxPdfPages());
      PDFTextStripper stripper = new PDFTextStripper();
      stripper.setStartPage(1);
      stripper.setEndPage(maxPages);
      String text = stripper.getText(document);

      QrInvoiceFields qrFields = tryDecodeFirstPageQr(document);
      String source = qrFields != null ? "L1_PDF_TEXT_QR" : "L1_PDF_TEXT";
      return InvoiceTextExtractionSupport.extractFromText(text, qrFields, source);
    } catch (IOException ex) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "PDF 发票文件解析失败", ex);
    }
  }

  /**
   * Decodes a QR code directly from a {@link BufferedImage} using pure-JDK
   * {@link BufferedImageLuminanceSource} and ZXing {@link MultiFormatReader}.
   *
   * @param image rendered page or uploaded image
   * @return decoded QR payload text, or {@code null} when no QR code is found
   */
  public String decodeQrFromImage(final BufferedImage image) {
    if (image == null) {
      return null;
    }
    Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
    hints.put(DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.QR_CODE));
    hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
    MultiFormatReader reader = new MultiFormatReader();
    reader.setHints(hints);

    // Attempt full image first, then top-left quadrant where China tax QR codes are positioned.
    String decoded = tryDecodeRegion(reader, image, 0, 0, image.getWidth(), image.getHeight());
    if (decoded != null) {
      return decoded;
    }
    int halfW = Math.max(1, image.getWidth() / 2);
    int halfH = Math.max(1, image.getHeight() / 2);
    return tryDecodeRegion(reader, image, 0, 0, halfW, halfH);
  }

  private QrInvoiceFields tryDecodeFirstPageQr(final PDDocument document) {
    try {
      PDFRenderer renderer = new PDFRenderer(document);
      BufferedImage pageImage = renderer.renderImageWithDPI(0, QR_RENDER_DPI, ImageType.RGB);
      if (pageImage.getWidth() > MAX_RENDER_PIXELS || pageImage.getHeight() > MAX_RENDER_PIXELS) {
        return null;
      }
      String qrText = decodeQrFromImage(pageImage);
      return InvoiceTextExtractionSupport.parseNationalTaxQr(qrText);
    } catch (Exception ex) {
      return null;
    }
  }

  private static String tryDecodeRegion(
      final MultiFormatReader reader,
      final BufferedImage image,
      final int left,
      final int top,
      final int width,
      final int height) {
    try {
      BufferedImageLuminanceSource source =
          new BufferedImageLuminanceSource(image, left, top, width, height);
      BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
      Result result = reader.decodeWithState(bitmap);
      return result == null ? null : result.getText();
    } catch (NotFoundException ex) {
      return null;
    } finally {
      reader.reset();
    }
  }
}
