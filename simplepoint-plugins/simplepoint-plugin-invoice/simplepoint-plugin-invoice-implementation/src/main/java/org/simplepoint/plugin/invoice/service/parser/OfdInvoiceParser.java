package org.simplepoint.plugin.invoice.service.parser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.service.InvoiceProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * L1-B zero-cost native OFD invoice parser with strict Zip-Slip traversal defense, entry-count
 * ceiling, and decompression bomb guards.
 *
 * <p>Extracts embedded {@code original_invoice.xml} or invoice XML attachments first and delegates
 * to {@link DigitalXmlInvoiceParser}, falling back to OFD page XML text node extraction when no
 * embedded invoice XML is present.
 */
@Component
public class OfdInvoiceParser {

  private static final long MAX_UNCOMPRESSED_BYTES = 20L * 1024L * 1024L;
  private static final Path VIRTUAL_ROOT = Path.of("/ofd-sandbox").toAbsolutePath().normalize();

  private final DigitalXmlInvoiceParser xmlParser;
  private final InvoiceProperties properties;

  /** Creates an OFD parser with default settings. */
  public OfdInvoiceParser() {
    this(new DigitalXmlInvoiceParser(), new InvoiceProperties());
  }

  /**
   * Creates an OFD parser backed by the secure XML parser and configured bounds.
   *
   * @param xmlParser secure XML invoice parser
   * @param properties invoice properties
   */
  @Autowired
  public OfdInvoiceParser(
      final DigitalXmlInvoiceParser xmlParser, final InvoiceProperties properties) {
    this.xmlParser = xmlParser;
    this.properties = properties == null ? new InvoiceProperties() : properties;
  }

  /**
   * Parses an OFD ZIP container into a structured {@link ParsedInvoiceDraft}.
   *
   * @param bytes raw OFD ZIP bytes
   * @return parsed invoice draft
   */
  public ParsedInvoiceDraft parse(final byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "OFD 发票文件为空");
    }
    if (bytes.length > properties.getMaxUploadBytes()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "OFD 发票文件超出大小限制");
    }

    byte[] embeddedInvoiceXml = null;
    List<byte[]> contentXmlPayloads = new ArrayList<>();
    int entryCount = 0;
    long totalUncompressed = 0L;

    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        entryCount++;
        if (entryCount > properties.getMaxOfdEntries()) {
          throw new InvoiceException(
              InvoiceErrorCode.INVOICE_PARSE_FAILED, "OFD 容器包含过多文件条目，已拒绝解析");
        }
        String entryName = validateSafeZipPath(entry.getName());
        if (entry.isDirectory()) {
          zis.closeEntry();
          continue;
        }
        String lower = entryName.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".xml")) {
          zis.closeEntry();
          continue;
        }
        byte[] content = readBounded(zis, MAX_UNCOMPRESSED_BYTES - totalUncompressed);
        totalUncompressed += content.length;

        if (isPreferredInvoiceXml(lower)) {
          embeddedInvoiceXml = content;
        } else if (lower.contains("content") || lower.contains("customtag")) {
          contentXmlPayloads.add(content);
        } else if (embeddedInvoiceXml == null && lower.contains("attach")) {
          embeddedInvoiceXml = content;
        }
        zis.closeEntry();
      }
    } catch (InvoiceException ex) {
      throw ex;
    } catch (IOException ex) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "OFD 压缩容器解析失败", ex);
    }

    if (embeddedInvoiceXml != null) {
      return xmlParser.parse(embeddedInvoiceXml, "L1_OFD_XML");
    }

    StringBuilder textBuilder = new StringBuilder();
    for (byte[] xmlBytes : contentXmlPayloads) {
      try {
        Document doc = xmlParser.parseSecureXml(xmlBytes);
        appendOfdTextNodes(doc.getDocumentElement(), textBuilder);
      } catch (InvoiceException ignored) {
        // Ignore non-text auxiliary XML files in fallback mode.
      }
    }
    ParsedInvoiceDraft fallback =
        InvoiceTextExtractionSupport.extractFromText(
            textBuilder.toString(), null, "L1_OFD_TEXT");
    if (fallback == null) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PARSE_FAILED, "OFD 文件中未识别到内嵌发票 XML 或有效票面文本");
    }
    return fallback;
  }

  /**
   * Validates that a ZIP entry path cannot escape the virtual extraction root (Zip-Slip guard).
   *
   * @param rawName raw ZIP entry name
   * @return validated entry name
   */
  public static String validateSafeZipPath(final String rawName) {
    if (rawName == null || rawName.isBlank()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "OFD 条目名称为空");
    }
    String normalizedSlash = rawName.replace('\\', '/');
    if (normalizedSlash.startsWith("/")
        || normalizedSlash.contains("..")
        || normalizedSlash.contains(":")) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PARSE_FAILED, "检测到非法 OFD 路径穿越条目：" + rawName);
    }
    Path resolved = VIRTUAL_ROOT.resolve(normalizedSlash).normalize();
    if (!resolved.startsWith(VIRTUAL_ROOT)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_PARSE_FAILED, "检测到非法 OFD 路径穿越条目：" + rawName);
    }
    return normalizedSlash;
  }

  private static boolean isPreferredInvoiceXml(final String lowerName) {
    return lowerName.endsWith("original_invoice.xml")
        || (lowerName.contains("invoice") && lowerName.endsWith(".xml"));
  }

  private static byte[] readBounded(final ZipInputStream zis, final long remainingBudget)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[4096];
    long total = 0L;
    int read;
    while ((read = zis.read(buffer)) != -1) {
      total += read;
      if (total > remainingBudget) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_PARSE_FAILED, "OFD 解压内容超出安全上限，已中止解析");
      }
      out.write(buffer, 0, read);
    }
    return out.toByteArray();
  }

  private static void appendOfdTextNodes(final Element root, final StringBuilder target) {
    if (root == null) {
      return;
    }
    NodeList nodes = root.getElementsByTagName("*");
    for (int i = 0; i < nodes.getLength(); i++) {
      Node node = nodes.item(i);
      if (node instanceof Element el) {
        String name = el.getLocalName() != null ? el.getLocalName() : el.getTagName();
        if (name.endsWith("TextCode") || el.getChildNodes().getLength() == 1) {
          String text = el.getTextContent();
          if (text != null && !text.isBlank()) {
            target.append(text.trim()).append('\n');
          }
        }
      }
    }
  }
}
