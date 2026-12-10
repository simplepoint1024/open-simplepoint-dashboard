package org.simplepoint.plugin.app.form.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Minimal standards-compliant OOXML (.xlsx) writer without heavyweight spreadsheet dependencies. */
final class SimpleXlsxWriter {
  private static final String CONTENT_TYPES =
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
          + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
          + "<Default Extension=\"rels\""
          + " ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
          + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
          + "<Override PartName=\"/xl/workbook.xml\""
          + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
          + "<Override PartName=\"/xl/worksheets/sheet1.xml\""
          + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
          + "<Override PartName=\"/xl/styles.xml\""
          + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
          + "</Types>";

  private static final String ROOT_RELS =
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
          + "<Relationships"
          + " xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
          + "<Relationship Id=\"rId1\""
          + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\""
          + " Target=\"xl/workbook.xml\"/>"
          + "</Relationships>";

  private static final String WORKBOOK_RELS =
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
          + "<Relationships"
          + " xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
          + "<Relationship Id=\"rId1\""
          + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\""
          + " Target=\"worksheets/sheet1.xml\"/>"
          + "<Relationship Id=\"rId2\""
          + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\""
          + " Target=\"styles.xml\"/>"
          + "</Relationships>";

  private static final String STYLES =
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
          + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
          + "<fonts count=\"2\">"
          + "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
          + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font>"
          + "</fonts>"
          + "<fills count=\"3\">"
          + "<fill><patternFill patternType=\"none\"/></fill>"
          + "<fill><patternFill patternType=\"gray125\"/></fill>"
          + "<fill><patternFill patternType=\"solid\">"
          + "<fgColor rgb=\"FFF3F4F6\"/><bgColor indexed=\"64\"/>"
          + "</patternFill></fill>"
          + "</fills>"
          + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
          + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
          + "<cellXfs count=\"2\">"
          + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
          + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\""
          + " applyFont=\"1\" applyFill=\"1\"/>"
          + "</cellXfs>"
          + "</styleSheet>";

  private SimpleXlsxWriter() {}

  static byte[] write(String sheetName, List<String> headers, List<List<Cell>> rows) {
    String safeSheet = sanitizeSheetName(sheetName);
    String workbook =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
            + "<sheets><sheet name=\""
            + escapeXml(safeSheet)
            + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";
    try (var buffer = new ByteArrayOutputStream();
        var zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
      entry(zip, "[Content_Types].xml", CONTENT_TYPES);
      entry(zip, "_rels/.rels", ROOT_RELS);
      entry(zip, "xl/workbook.xml", workbook);
      entry(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS);
      entry(zip, "xl/styles.xml", STYLES);
      writeSheet(zip, headers, rows);
      zip.finish();
      return buffer.toByteArray();
    } catch (IOException failure) {
      throw new IllegalStateException("Failed to build XLSX export stream", failure);
    }
  }

  private static void writeSheet(ZipOutputStream zip, List<String> headers, List<List<Cell>> rows)
      throws IOException {
    zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
    var xml = new StringBuilder(4096);
    xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        .append("<sheetData>");
    appendHeaderRow(xml, headers);
    flushIfLarge(zip, xml);
    int rowNumber = 2;
    for (var row : rows) {
      xml.append("<row r=\"").append(rowNumber).append("\">");
      for (int col = 0; col < row.size(); col++) {
        var cell = row.get(col);
        if (cell == null || cell.text() == null || cell.text().isEmpty()) {
          continue;
        }
        String ref = columnRef(col) + rowNumber;
        if (cell.numeric()) {
          xml.append("<c r=\"").append(ref).append("\" t=\"n\"><v>")
              .append(escapeXml(cell.text()))
              .append("</v></c>");
        } else {
          xml.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
              .append(escapeXml(cell.text()))
              .append("</t></is></c>");
        }
      }
      xml.append("</row>");
      rowNumber++;
      flushIfLarge(zip, xml);
    }
    xml.append("</sheetData></worksheet>");
    zip.write(xml.toString().getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }

  private static void appendHeaderRow(StringBuilder xml, List<String> headers) {
    xml.append("<row r=\"1\">");
    for (int col = 0; col < headers.size(); col++) {
      String ref = columnRef(col) + "1";
      xml.append("<c r=\"").append(ref).append("\" s=\"1\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
          .append(escapeXml(headers.get(col)))
          .append("</t></is></c>");
    }
    xml.append("</row>");
  }

  private static void flushIfLarge(ZipOutputStream zip, StringBuilder xml) throws IOException {
    if (xml.length() >= 32_768) {
      zip.write(xml.toString().getBytes(StandardCharsets.UTF_8));
      xml.setLength(0);
    }
  }

  private static void entry(ZipOutputStream zip, String path, String content) throws IOException {
    zip.putNextEntry(new ZipEntry(path));
    zip.write(content.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }

  static String columnRef(int zeroBasedIndex) {
    var ref = new StringBuilder();
    int value = zeroBasedIndex;
    while (value >= 0) {
      ref.append((char) ('A' + (value % 26)));
      value = (value / 26) - 1;
    }
    return ref.reverse().toString();
  }

  private static String sanitizeSheetName(String raw) {
    if (raw == null || raw.isBlank()) {
      return "Records";
    }
    String cleaned = raw.replaceAll("[\\\\/?*\\[\\]:]", "_").trim();
    if (cleaned.isEmpty()) {
      return "Records";
    }
    return cleaned.length() > 31 ? cleaned.substring(0, 31) : cleaned;
  }

  private static String escapeXml(String input) {
    if (input == null) {
      return "";
    }
    var out = new StringBuilder(input.length() + 16);
    for (int i = 0; i < input.length(); i++) {
      char ch = input.charAt(i);
      if (ch == '&') {
        out.append("&amp;");
      } else if (ch == '<') {
        out.append("&lt;");
      } else if (ch == '>') {
        out.append("&gt;");
      } else if (ch == '"') {
        out.append("&quot;");
      } else if (ch == '\'') {
        out.append("&apos;");
      } else if (ch == '\t' || ch == '\n' || ch == '\r' || (ch >= 0x20 && ch <= 0xD7FF)
          || (ch >= 0xE000 && ch <= 0xFFFD)) {
        out.append(ch);
      }
    }
    return out.toString();
  }

  record Cell(String text, boolean numeric) {}
}
