package org.simplepoint.plugin.dna.federation.rest.controller;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Lightweight zero-dependency OOXML (.xlsx) workbook writer for SQL console result exports.
 */
final class SimpleXlsxWriter {

  private SimpleXlsxWriter() {}

  static byte[] write(final List<String> headers, final List<List<Object>> rows) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
      putEntry(zip, "[Content_Types].xml", contentTypesXml());
      putEntry(zip, "_rels/.rels", rootRelsXml());
      putEntry(zip, "xl/workbook.xml", workbookXml());
      putEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml());
      putEntry(zip, "xl/styles.xml", stylesXml());
      putEntry(zip, "xl/worksheets/sheet1.xml", sheetXml(headers, rows));
    }
    return baos.toByteArray();
  }

  private static void putEntry(final ZipOutputStream zip, final String path, final String content)
      throws IOException {
    zip.putNextEntry(new ZipEntry(path));
    zip.write(content.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }

  private static String contentTypesXml() {
    return """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="xml" ContentType="application/xml"/>
          <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
          <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
          <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
        </Types>
        """;
  }

  private static String rootRelsXml() {
    return """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
        </Relationships>
        """;
  }

  private static String workbookXml() {
    return """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
          <sheets>
            <sheet name="QueryResult" sheetId="1" r:id="rId1"/>
          </sheets>
        </workbook>
        """;
  }

  private static String workbookRelsXml() {
    return """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
          <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
        </Relationships>
        """;
  }

  private static String stylesXml() {
    return """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
          <fonts count="2">
            <font><sz val="11"/><name val="Calibri"/></font>
            <font><b/><sz val="11"/><name val="Calibri"/></font>
          </fonts>
          <fills count="2">
            <fill><patternFill patternType="none"/></fill>
            <fill><patternFill patternType="solid"><fgColor rgb="FFF2F4F7"/></patternFill></fill>
          </fills>
          <borders count="1"><border/></borders>
          <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
          <cellXfs count="2">
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
            <xf numFmtId="0" fontId="1" fillId="1" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
          </cellXfs>
        </styleSheet>
        """;
  }

  private static String sheetXml(final List<String> headers, final List<List<Object>> rows) {
    StringBuilder xml = new StringBuilder(Math.max(1024, rows.size() * 96));
    xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
    xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
    xml.append("<sheetData>");
    appendRow(xml, 1, headers, true);
    for (int r = 0; r < rows.size(); r++) {
      appendRow(xml, r + 2, rows.get(r), false);
    }
    xml.append("</sheetData></worksheet>");
    return xml.toString();
  }

  private static void appendRow(
      final StringBuilder xml, final int rowNumber, final List<?> values, final boolean header) {
    xml.append("<row r=\"").append(rowNumber).append("\">");
    if (values != null) {
      for (int c = 0; c < values.size(); c++) {
        Object value = values.get(c);
        if (value == null) {
          continue;
        }
        String ref = columnRef(c) + rowNumber;
        if (!header && value instanceof Number num && isFiniteNumber(num)) {
          xml.append("<c r=\"").append(ref).append("\"><v>").append(num).append("</v></c>");
        } else {
          String text = String.valueOf(value);
          // Prevent spreadsheet formula injection on untrusted database text values.
          if (!header && value instanceof String && isFormulaPrefix(text)) {
            text = "'" + text;
          }
          xml.append("<c r=\"").append(ref).append("\"");
          if (header) {
            xml.append(" s=\"1\"");
          }
          xml.append(" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
              .append(escapeXml(text))
              .append("</t></is></c>");
        }
      }
    }
    xml.append("</row>");
  }

  private static boolean isFiniteNumber(final Number num) {
    if (num instanceof Double d) {
      return Double.isFinite(d);
    }
    if (num instanceof Float f) {
      return Float.isFinite(f);
    }
    return true;
  }

  private static boolean isFormulaPrefix(final String text) {
    String trimmed = text.stripLeading();
    if (trimmed.isEmpty()) {
      return false;
    }
    char first = trimmed.charAt(0);
    return first == '=' || first == '+' || first == '-' || first == '@';
  }

  private static String columnRef(final int zeroBasedIndex) {
    StringBuilder sb = new StringBuilder();
    int n = zeroBasedIndex;
    while (n >= 0) {
      sb.insert(0, (char) ('A' + (n % 26)));
      n = (n / 26) - 1;
    }
    return sb.toString();
  }

  private static String escapeXml(final String value) {
    StringBuilder out = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '&') {
        out.append("&amp;");
      } else if (c == '<') {
        out.append("&lt;");
      } else if (c == '>') {
        out.append("&gt;");
      } else if (c == '"') {
        out.append("&quot;");
      } else if (c == '\'') {
        out.append("&apos;");
      } else if (c == '\t' || c == '\n' || c == '\r' || (c >= 0x20 && c <= 0xD7FF)
          || (c >= 0xE000 && c <= 0xFFFD)) {
        out.append(c);
      }
    }
    return out.toString();
  }
}
