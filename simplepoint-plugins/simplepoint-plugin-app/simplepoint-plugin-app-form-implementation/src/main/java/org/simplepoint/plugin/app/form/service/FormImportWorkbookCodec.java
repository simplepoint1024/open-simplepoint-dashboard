package org.simplepoint.plugin.app.form.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Pure-JDK OOXML (.xlsx) template writer and hardened .xlsx / .csv tabular reader with strict
 * zip-bomb, XXE, and row/column budget protections.
 */
final class FormImportWorkbookCodec {
  static final String SHEET_IMPORT_DATA = "ImportData";
  static final String SHEET_FIELD_GUIDE = "FieldGuide";
  static final int MAX_UPLOAD_BYTES = FormRecordImport.MAX_UPLOAD_BYTES;
  static final int MAX_ZIP_ENTRIES = 128;
  static final int MAX_ENTRY_BYTES = 4 * 1024 * 1024;
  static final int MAX_TOTAL_UNCOMPRESSED_BYTES = 8 * 1024 * 1024;
  static final int MAX_COLUMNS = 300;
  static final int MAX_DATA_ROWS = FormRecordImport.MAX_ROWS;
  static final int MAX_PARSED_ROWS = 2_000;
  static final int MAX_CELL_LENGTH = 65_536;
  static final int MAX_SHARED_STRINGS = 100_000;

  private static final String XML_DECLARATION =
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";

  private static final String TEMPLATE_CONTENT_TYPES =
      XML_DECLARATION
          + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
          + "<Default Extension=\"rels\""
          + " ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
          + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
          + "<Override PartName=\"/xl/workbook.xml\""
          + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
          + "<Override PartName=\"/xl/worksheets/sheet1.xml\""
          + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
          + "<Override PartName=\"/xl/worksheets/sheet2.xml\""
          + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
          + "<Override PartName=\"/xl/styles.xml\""
          + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
          + "</Types>";

  private static final String ROOT_RELS =
      XML_DECLARATION
          + "<Relationships"
          + " xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
          + "<Relationship Id=\"rId1\""
          + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\""
          + " Target=\"xl/workbook.xml\"/>"
          + "</Relationships>";

  private static final String TEMPLATE_WORKBOOK =
      XML_DECLARATION
          + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
          + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
          + "<sheets>"
          + "<sheet name=\""
          + SHEET_IMPORT_DATA
          + "\" sheetId=\"1\" r:id=\"rId1\"/>"
          + "<sheet name=\""
          + SHEET_FIELD_GUIDE
          + "\" sheetId=\"2\" r:id=\"rId2\"/>"
          + "</sheets></workbook>";

  private static final String TEMPLATE_WORKBOOK_RELS =
      XML_DECLARATION
          + "<Relationships"
          + " xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
          + "<Relationship Id=\"rId1\""
          + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\""
          + " Target=\"worksheets/sheet1.xml\"/>"
          + "<Relationship Id=\"rId2\""
          + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\""
          + " Target=\"worksheets/sheet2.xml\"/>"
          + "<Relationship Id=\"rId3\""
          + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\""
          + " Target=\"styles.xml\"/>"
          + "</Relationships>";

  private static final String TEMPLATE_STYLES =
      XML_DECLARATION
          + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
          + "<fonts count=\"3\">"
          + "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
          + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font>"
          + "<font><i/><sz val=\"10\"/><color rgb=\"FF6B7280\"/><name val=\"Calibri\"/></font>"
          + "</fonts>"
          + "<fills count=\"4\">"
          + "<fill><patternFill patternType=\"none\"/></fill>"
          + "<fill><patternFill patternType=\"gray125\"/></fill>"
          + "<fill><patternFill patternType=\"solid\">"
          + "<fgColor rgb=\"FFF3F4F6\"/><bgColor indexed=\"64\"/>"
          + "</patternFill></fill>"
          + "<fill><patternFill patternType=\"solid\">"
          + "<fgColor rgb=\"FFFEF2F2\"/><bgColor indexed=\"64\"/>"
          + "</patternFill></fill>"
          + "</fills>"
          + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
          + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
          + "<cellXfs count=\"4\">"
          + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
          + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\""
          + " applyFont=\"1\" applyFill=\"1\"/>"
          + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"3\" borderId=\"0\" xfId=\"0\""
          + " applyFont=\"1\" applyFill=\"1\"/>"
          + "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\""
          + " applyFont=\"1\"/>"
          + "</cellXfs>"
          + "</styleSheet>";

  private static final Set<Integer> BUILTIN_DATE_NUM_FMT_IDS =
      Set.of(14, 15, 16, 17, 18, 19, 20, 21, 22, 45, 46, 47);

  private static final String REL_NS =
      "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

  private FormImportWorkbookCodec() {}

  /** Parsed spreadsheet/CSV table separating header row, optional hidden column keys, and data rows. */
  record ParsedSheet(List<String> headers, List<String> columnKeys, List<List<String>> rows) {}

  /** Writes a 2-sheet .xlsx import template containing ImportData and FieldGuide sheets. */
  static byte[] writeTemplate(final List<FormFieldDefinition> columns) {
    if (columns == null || columns.isEmpty() || columns.size() > MAX_COLUMNS) {
      throw invalid("Import template requires between 1 and " + MAX_COLUMNS + " columns");
    }
    try (var buffer = new ByteArrayOutputStream();
        var zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
      writeEntry(zip, "[Content_Types].xml", TEMPLATE_CONTENT_TYPES);
      writeEntry(zip, "_rels/.rels", ROOT_RELS);
      writeEntry(zip, "xl/workbook.xml", TEMPLATE_WORKBOOK);
      writeEntry(zip, "xl/_rels/workbook.xml.rels", TEMPLATE_WORKBOOK_RELS);
      writeEntry(zip, "xl/styles.xml", TEMPLATE_STYLES);
      writeEntry(zip, "xl/worksheets/sheet1.xml", buildImportDataSheetXml(columns));
      writeEntry(zip, "xl/worksheets/sheet2.xml", buildFieldGuideSheetXml(columns));
      zip.finish();
      return buffer.toByteArray();
    } catch (IOException failure) {
      throw new IllegalStateException("Failed to generate XLSX import template", failure);
    }
  }

  /** Parses an uploaded OOXML .xlsx workbook with strict zip-bomb, XXE, and row limits. */
  static ParsedSheet readXlsx(final byte[] bytes) {
    requireNonEmptyUpload(bytes);
    Map<String, byte[]> parts = readBoundedZipParts(bytes);
    String sheetPath = resolveTargetSheetPath(parts);
    byte[] sheetBytes = parts.get(sheetPath);
    if (sheetBytes == null) {
      throw invalid("Uploaded workbook does not contain a readable worksheet");
    }
    List<String> sharedStrings = parseSharedStrings(parts.get("xl/sharedstrings.xml"));
    Set<Integer> dateStyles = parseDateStyleIndexes(parts.get("xl/styles.xml"));
    return parseWorksheet(sheetBytes, sharedStrings, dateStyles);
  }

  /** Parses an uploaded UTF-8 (with optional BOM) RFC 4180 CSV file with strict row/column limits. */
  static ParsedSheet readCsv(final byte[] bytes) {
    requireNonEmptyUpload(bytes);
    String text = decodeStrictUtf8(bytes);
    if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
      text = text.substring(1);
    }
    List<List<String>> parsedRows = parseCsvRecords(text);
    if (parsedRows.isEmpty()) {
      throw invalid("Uploaded CSV file is empty");
    }
    List<String> headers = List.copyOf(parsedRows.getFirst());
    if (headers.isEmpty() || headers.size() > MAX_COLUMNS) {
      throw invalid("Uploaded CSV header count is invalid");
    }
    List<List<String>> dataRows = new ArrayList<>();
    for (int i = 1; i < parsedRows.size(); i++) {
      List<String> row = parsedRows.get(i);
      if (isRowBlank(row)) {
        continue;
      }
      dataRows.add(List.copyOf(row));
      if (dataRows.size() > MAX_DATA_ROWS) {
        throw invalid("Uploaded file exceeds the maximum of " + MAX_DATA_ROWS + " data rows");
      }
    }
    return new ParsedSheet(headers, List.of(), List.copyOf(dataRows));
  }

  /** Returns whether a field should be marked required in the import template and guide. */
  static boolean isRequired(final FormFieldDefinition field) {
    return (field.storageRequired() && field.defaultValue() == null) || field.submitRequired();
  }

  private static String buildImportDataSheetXml(final List<FormFieldDefinition> columns) {
    var xml = new StringBuilder(2048);
    xml.append(XML_DECLARATION)
        .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        .append("<sheetData>");
    // Row 1: business-friendly headers with '*' marker on required fields.
    xml.append("<row r=\"1\">");
    for (int col = 0; col < columns.size(); col++) {
      FormFieldDefinition field = columns.get(col);
      boolean required = isRequired(field);
      String header = FormRecordExportService.neutralizeFormula(
          required ? "*" + field.label() : field.label());
      String style = required ? "2" : "1";
      appendInlineStringCell(xml, SimpleXlsxWriter.columnRef(col) + "1", style, header);
    }
    xml.append("</row>");
    // Row 2 (hidden): stable fieldId mapping so round-trip uploads remain language-independent.
    xml.append("<row r=\"2\" hidden=\"1\">");
    for (int col = 0; col < columns.size(); col++) {
      appendInlineStringCell(
          xml, SimpleXlsxWriter.columnRef(col) + "2", "3", columns.get(col).fieldId());
    }
    xml.append("</row>");
    xml.append("</sheetData></worksheet>");
    return xml.toString();
  }

  private static String buildFieldGuideSheetXml(final List<FormFieldDefinition> columns) {
    var xml = new StringBuilder(4096);
    xml.append(XML_DECLARATION)
        .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        .append("<sheetData>");
    List<String> guideHeaders =
        List.of("Field Key", "Label", "Type", "Required", "Allowed Options");
    xml.append("<row r=\"1\">");
    for (int col = 0; col < guideHeaders.size(); col++) {
      appendInlineStringCell(
          xml, SimpleXlsxWriter.columnRef(col) + "1", "1", guideHeaders.get(col));
    }
    xml.append("</row>");
    for (int i = 0; i < columns.size(); i++) {
      FormFieldDefinition field = columns.get(i);
      int rowNum = i + 2;
      xml.append("<row r=\"").append(rowNum).append("\">");
      List<String> values =
          List.of(
              field.fieldId(),
              FormRecordExportService.neutralizeFormula(field.label()),
              describeType(field),
              isRequired(field) ? "YES" : "NO",
              describeChoices(field));
      for (int col = 0; col < values.size(); col++) {
        appendInlineStringCell(
            xml, SimpleXlsxWriter.columnRef(col) + rowNum, "0", values.get(col));
      }
      xml.append("</row>");
    }
    xml.append("</sheetData></worksheet>");
    return xml.toString();
  }

  private static String describeType(final FormFieldDefinition field) {
    return switch (field.type()) {
      case STRING ->
          field.length() == null ? "STRING" : "STRING (max " + field.length() + ")";
      case DECIMAL ->
          field.precision() != null && field.scale() != null
              ? "DECIMAL (" + field.precision() + "," + field.scale() + ")"
              : "DECIMAL";
      case DATE -> "DATE (YYYY-MM-DD)";
      case TIME -> "TIME (HH:mm:ss)";
      case DATETIME -> "DATETIME (ISO-8601)";
      case BOOLEAN -> "BOOLEAN (true/false)";
      default -> field.type().name();
    };
  }

  private static String describeChoices(final FormFieldDefinition field) {
    if (field.choices().isEmpty()) {
      return "";
    }
    var joined = new StringBuilder();
    for (FormChoiceOption option : field.choices()) {
      if (!joined.isEmpty()) {
        joined.append(", ");
      }
      joined.append(option.value());
      if (option.label() != null
          && !option.label().isBlank()
          && !option.label().equals(option.value())) {
        joined.append(" (").append(option.label()).append(')');
      }
    }
    return FormRecordExportService.neutralizeFormula(joined.toString());
  }

  private static void appendInlineStringCell(
      final StringBuilder xml, final String ref, final String style, final String text) {
    xml.append("<c r=\"")
        .append(ref)
        .append("\" s=\"")
        .append(style)
        .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
        .append(escapeXml(text))
        .append("</t></is></c>");
  }

  private static void writeEntry(
      final ZipOutputStream zip, final String path, final String content) throws IOException {
    zip.putNextEntry(new ZipEntry(path));
    zip.write(content.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }

  private static void requireNonEmptyUpload(final byte[] bytes) {
    if (bytes == null || bytes.length == 0 || bytes.length > MAX_UPLOAD_BYTES) {
      throw invalid("Uploaded import file is empty or exceeds the 5 MiB limit");
    }
  }

  private static Map<String, byte[]> readBoundedZipParts(final byte[] bytes) {
    Map<String, byte[]> parts = new HashMap<>();
    int entryCount = 0;
    long totalUncompressed = 0L;
    byte[] buffer = new byte[8192];
    try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
      ZipEntry entry = zip.getNextEntry();
      while (entry != null) {
        entryCount++;
        if (entryCount > MAX_ZIP_ENTRIES) {
          throw invalid("Uploaded workbook exceeds maximum allowed archive entries");
        }
        String normalized = normalizeZipPath(entry.getName());
        if (!entry.isDirectory()) {
          long declared = entry.getSize();
          if (declared > MAX_ENTRY_BYTES) {
            throw invalid("Uploaded workbook entry exceeds maximum uncompressed size");
          }
          if (isRelevantPart(normalized)) {
            var out = new ByteArrayOutputStream();
            int entryBytes = 0;
            int read;
            while ((read = zip.read(buffer)) != -1) {
              entryBytes += read;
              totalUncompressed += read;
              if (entryBytes > MAX_ENTRY_BYTES
                  || totalUncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                throw invalid("Uploaded workbook exceeds maximum uncompressed size limit");
              }
              out.write(buffer, 0, read);
            }
            parts.put(normalized, out.toByteArray());
          }
        }
        zip.closeEntry();
        entry = zip.getNextEntry();
      }
    } catch (ApplicationFormException domain) {
      throw domain;
    } catch (IOException | IllegalArgumentException failure) {
      throw invalid("Uploaded file is not a valid OOXML (.xlsx) archive");
    }
    if (parts.isEmpty()) {
      throw invalid("Uploaded file is not a valid OOXML (.xlsx) archive");
    }
    return parts;
  }

  private static String normalizeZipPath(final String rawName) {
    if (rawName == null || rawName.isBlank()) {
      throw invalid("Uploaded workbook contains an invalid archive entry");
    }
    String normalized = rawName.replace('\\', '/');
    while (normalized.startsWith("/")) {
      normalized = normalized.substring(1);
    }
    for (String segment : normalized.split("/")) {
      if ("..".equals(segment)) {
        throw invalid("Uploaded workbook contains an unsafe archive path");
      }
    }
    return normalized.toLowerCase(Locale.ROOT);
  }

  private static boolean isRelevantPart(final String lowerPath) {
    return "xl/workbook.xml".equals(lowerPath)
        || "xl/_rels/workbook.xml.rels".equals(lowerPath)
        || "xl/sharedstrings.xml".equals(lowerPath)
        || "xl/styles.xml".equals(lowerPath)
        || (lowerPath.startsWith("xl/worksheets/") && lowerPath.endsWith(".xml"));
  }

  private static String resolveTargetSheetPath(final Map<String, byte[]> parts) {
    byte[] workbookBytes = parts.get("xl/workbook.xml");
    byte[] relsBytes = parts.get("xl/_rels/workbook.xml.rels");
    if (workbookBytes == null || relsBytes == null) {
      return "xl/worksheets/sheet1.xml";
    }
    Document relsDoc = parseXmlSecure(relsBytes);
    Map<String, String> relTargets = new HashMap<>();
    NodeList relNodes = relsDoc.getElementsByTagNameNS("*", "Relationship");
    for (int i = 0; i < relNodes.getLength(); i++) {
      if (relNodes.item(i) instanceof Element el) {
        String id = el.getAttribute("Id");
        String target = el.getAttribute("Target");
        if (!id.isBlank() && !target.isBlank()) {
          relTargets.put(id, resolveRelativeXlPath(target));
        }
      }
    }
    Document wbDoc = parseXmlSecure(workbookBytes);
    NodeList sheets = wbDoc.getElementsByTagNameNS("*", "sheet");
    String firstTarget = null;
    for (int i = 0; i < sheets.getLength(); i++) {
      if (sheets.item(i) instanceof Element sheet) {
        String relId = sheet.getAttributeNS(REL_NS, "id");
        if (relId.isBlank()) {
          relId = sheet.getAttribute("r:id");
        }
        String target = relTargets.get(relId);
        if (target == null) {
          continue;
        }
        if (firstTarget == null) {
          firstTarget = target;
        }
        if (SHEET_IMPORT_DATA.equalsIgnoreCase(sheet.getAttribute("name"))) {
          return target;
        }
      }
    }
    return firstTarget != null ? firstTarget : "xl/worksheets/sheet1.xml";
  }

  private static String resolveRelativeXlPath(final String target) {
    String clean = target.replace('\\', '/');
    if (clean.startsWith("/")) {
      return normalizeZipPath(clean);
    }
    return normalizeZipPath(clean.startsWith("xl/") ? clean : "xl/" + clean);
  }

  private static List<String> parseSharedStrings(final byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      return List.of();
    }
    Document doc = parseXmlSecure(bytes);
    NodeList items = doc.getElementsByTagNameNS("*", "si");
    if (items.getLength() > MAX_SHARED_STRINGS) {
      throw invalid("Uploaded workbook shared strings exceed allowed budget");
    }
    List<String> strings = new ArrayList<>(items.getLength());
    for (int i = 0; i < items.getLength(); i++) {
      String text = collectElementText(items.item(i), "t");
      if (text.length() > MAX_CELL_LENGTH) {
        throw invalid("Uploaded workbook cell exceeds maximum text length");
      }
      strings.add(text);
    }
    return strings;
  }

  private static Set<Integer> parseDateStyleIndexes(final byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      return Set.of();
    }
    Document doc = parseXmlSecure(bytes);
    Set<Integer> dateFormatIds = new HashSet<>(BUILTIN_DATE_NUM_FMT_IDS);
    NodeList numFmts = doc.getElementsByTagNameNS("*", "numFmt");
    for (int i = 0; i < numFmts.getLength(); i++) {
      if (numFmts.item(i) instanceof Element el) {
        String idAttr = el.getAttribute("numFmtId");
        String code = el.getAttribute("formatCode");
        if (!idAttr.isBlank() && isDateFormatCode(code)) {
          try {
            dateFormatIds.add(Integer.parseInt(idAttr.trim()));
          } catch (NumberFormatException ignored) {
            // Ignore malformed style format IDs.
          }
        }
      }
    }
    Set<Integer> dateStyles = new HashSet<>();
    NodeList cellXfsList = doc.getElementsByTagNameNS("*", "cellXfs");
    if (cellXfsList.getLength() > 0 && cellXfsList.item(0) instanceof Element cellXfs) {
      int index = 0;
      NodeList children = cellXfs.getChildNodes();
      for (int i = 0; i < children.getLength(); i++) {
        if (children.item(i) instanceof Element xf && "xf".equals(localName(xf))) {
          String fmt = xf.getAttribute("numFmtId");
          if (!fmt.isBlank()) {
            try {
              if (dateFormatIds.contains(Integer.parseInt(fmt.trim()))) {
                dateStyles.add(index);
              }
            } catch (NumberFormatException ignored) {
              // Ignore non-numeric format reference.
            }
          }
          index++;
        }
      }
    }
    return dateStyles;
  }

  private static boolean isDateFormatCode(final String rawCode) {
    if (rawCode == null || rawCode.isBlank()) {
      return false;
    }
    String stripped = rawCode.replaceAll("\"[^\"]*\"", "").replaceAll("\\[[^\\]]*\\]", "");
    String lower = stripped.toLowerCase(Locale.ROOT);
    return (lower.contains("yy") || lower.contains("dd"))
        && !lower.contains("#")
        && !lower.contains("0.0");
  }

  private static ParsedSheet parseWorksheet(
      final byte[] sheetBytes,
      final List<String> sharedStrings,
      final Set<Integer> dateStyles) {
    Document doc = parseXmlSecure(sheetBytes);
    NodeList sheetDataNodes = doc.getElementsByTagNameNS("*", "sheetData");
    if (sheetDataNodes.getLength() == 0) {
      throw invalid("Uploaded worksheet is missing sheetData");
    }
    Node sheetData = sheetDataNodes.item(0);
    NodeList rowNodes = sheetData.getChildNodes();
    List<String> headers = null;
    List<String> columnKeys = List.of();
    List<List<String>> dataRows = new ArrayList<>();
    int parsedRowElements = 0;
    boolean sawRowTwo = false;

    for (int i = 0; i < rowNodes.getLength(); i++) {
      if (!(rowNodes.item(i) instanceof Element rowEl) || !"row".equals(localName(rowEl))) {
        continue;
      }
      parsedRowElements++;
      if (parsedRowElements > MAX_PARSED_ROWS) {
        throw invalid("Uploaded worksheet exceeds maximum parsed row budget");
      }
      List<String> cells = extractRowCells(rowEl, sharedStrings, dateStyles);
      if (headers == null) {
        if (isRowBlank(cells)) {
          continue;
        }
        if (cells.size() > MAX_COLUMNS) {
          throw invalid("Uploaded worksheet exceeds maximum column budget");
        }
        headers = List.copyOf(cells);
        continue;
      }
      if (!sawRowTwo) {
        sawRowTwo = true;
        String hidden = rowEl.getAttribute("hidden");
        if ("1".equals(hidden) || "true".equalsIgnoreCase(hidden)) {
          columnKeys = List.copyOf(cells);
          continue;
        }
      }
      if (isRowBlank(cells)) {
        continue;
      }
      dataRows.add(List.copyOf(cells));
      if (dataRows.size() > MAX_DATA_ROWS) {
        throw invalid("Uploaded file exceeds the maximum of " + MAX_DATA_ROWS + " data rows");
      }
    }
    if (headers == null || headers.isEmpty()) {
      throw invalid("Uploaded worksheet contains no header row");
    }
    return new ParsedSheet(headers, columnKeys, List.copyOf(dataRows));
  }

  private static List<String> extractRowCells(
      final Element rowEl,
      final List<String> sharedStrings,
      final Set<Integer> dateStyles) {
    Map<Integer, String> byCol = new LinkedHashMap<>();
    int maxCol = -1;
    int sequentialCol = 0;
    NodeList children = rowEl.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      if (!(children.item(i) instanceof Element cellEl) || !"c".equals(localName(cellEl))) {
        continue;
      }
      String ref = cellEl.getAttribute("r");
      int colIndex = ref.isBlank() ? sequentialCol : parseColumnIndex(ref);
      if (colIndex < 0 || colIndex >= MAX_COLUMNS) {
        throw invalid("Uploaded worksheet column index exceeds maximum budget");
      }
      sequentialCol = colIndex + 1;
      String value = extractCellValue(cellEl, sharedStrings, dateStyles);
      if (value.length() > MAX_CELL_LENGTH) {
        throw invalid("Uploaded cell value exceeds maximum length");
      }
      byCol.put(colIndex, value);
      if (colIndex > maxCol) {
        maxCol = colIndex;
      }
    }
    if (maxCol < 0) {
      return List.of();
    }
    List<String> cells = new ArrayList<>(maxCol + 1);
    for (int col = 0; col <= maxCol; col++) {
      cells.add(byCol.getOrDefault(col, ""));
    }
    return cells;
  }

  private static String extractCellValue(
      final Element cellEl,
      final List<String> sharedStrings,
      final Set<Integer> dateStyles) {
    String type = cellEl.getAttribute("t");
    if ("inlineStr".equals(type)) {
      return collectElementText(cellEl, "t");
    }
    String raw = firstDirectChildText(cellEl, "v");
    if (raw == null) {
      return "";
    }
    if ("s".equals(type)) {
      try {
        int idx = Integer.parseInt(raw.trim());
        if (idx < 0 || idx >= sharedStrings.size()) {
          throw invalid("Uploaded workbook references an invalid shared string");
        }
        return sharedStrings.get(idx);
      } catch (NumberFormatException failure) {
        throw invalid("Uploaded workbook references a malformed shared string index");
      }
    }
    if ("b".equals(type)) {
      return "1".equals(raw.trim()) || "true".equalsIgnoreCase(raw.trim()) ? "true" : "false";
    }
    if ("str".equals(type) || "e".equals(type)) {
      return raw;
    }
    String styleAttr = cellEl.getAttribute("s");
    if (!styleAttr.isBlank() && !dateStyles.isEmpty()) {
      try {
        int styleIdx = Integer.parseInt(styleAttr.trim());
        if (dateStyles.contains(styleIdx)) {
          String converted = excelSerialToIsoDate(raw);
          if (converted != null) {
            return converted;
          }
        }
      } catch (NumberFormatException ignored) {
        // Leave raw text when style index is not numeric.
      }
    }
    return raw;
  }

  private static String excelSerialToIsoDate(final String raw) {
    try {
      long serial = new BigDecimal(raw.trim()).longValue();
      if (serial < 1 || serial > 2_958_465L) {
        return null;
      }
      // Account for Excel's 1900 leap-year compatibility offset (day 60 = fictitious 1900-02-29).
      LocalDate date =
          serial <= 59
              ? LocalDate.of(1899, 12, 31).plusDays(serial)
              : LocalDate.of(1899, 12, 30).plusDays(serial);
      return date.toString();
    } catch (NumberFormatException | ArithmeticException ignored) {
      return null;
    }
  }

  private static int parseColumnIndex(final String cellRef) {
    int col = 0;
    boolean sawLetter = false;
    for (int i = 0; i < cellRef.length(); i++) {
      char ch = cellRef.charAt(i);
      if (ch >= 'A' && ch <= 'Z') {
        sawLetter = true;
        col = col * 26 + (ch - 'A' + 1);
      } else if (ch >= 'a' && ch <= 'z') {
        sawLetter = true;
        col = col * 26 + (ch - 'a' + 1);
      } else if (ch >= '0' && ch <= '9') {
        break;
      } else {
        throw invalid("Uploaded worksheet contains an invalid cell reference");
      }
      if (col > MAX_COLUMNS) {
        return col;
      }
    }
    return sawLetter ? col - 1 : -1;
  }

  private static String firstDirectChildText(final Element parent, final String localName) {
    NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node node = children.item(i);
      if (node instanceof Element el && localName.equals(localName(el))) {
        return el.getTextContent();
      }
    }
    return null;
  }

  private static String collectElementText(final Node node, final String targetLocalName) {
    var out = new StringBuilder();
    collectElementTextRecursive(node, targetLocalName, out);
    return out.toString();
  }

  private static void collectElementTextRecursive(
      final Node node, final String targetLocalName, final StringBuilder out) {
    if (node instanceof Element el && targetLocalName.equals(localName(el))) {
      out.append(el.getTextContent());
      return;
    }
    NodeList children = node.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      collectElementTextRecursive(children.item(i), targetLocalName, out);
    }
  }

  private static String localName(final Element element) {
    return element.getLocalName() != null ? element.getLocalName() : element.getTagName();
  }

  private static Document parseXmlSecure(final byte[] xmlBytes) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));
    } catch (ParserConfigurationException | SAXException | IOException failure) {
      throw invalid("Uploaded workbook XML is malformed or disallowed");
    }
  }

  private static String decodeStrictUtf8(final byte[] bytes) {
    try {
      return StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes))
          .toString();
    } catch (CharacterCodingException failure) {
      throw invalid("Uploaded CSV file must be valid UTF-8");
    }
  }

  private static List<List<String>> parseCsvRecords(final String text) {
    List<List<String>> rows = new ArrayList<>();
    List<String> currentRow = new ArrayList<>();
    var cell = new StringBuilder();
    boolean inQuotes = false;
    int len = text.length();
    int i = 0;
    while (i < len) {
      char ch = text.charAt(i);
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < len && text.charAt(i + 1) == '"') {
            appendCsvChar(cell, '"');
            i += 2;
          } else {
            inQuotes = false;
            i++;
          }
        } else {
          appendCsvChar(cell, ch);
          i++;
        }
      } else {
        if (ch == '"' && cell.isEmpty()) {
          inQuotes = true;
          i++;
        } else if (ch == ',') {
          addCsvCell(currentRow, cell);
          i++;
        } else if (ch == '\r' || ch == '\n') {
          addCsvCell(currentRow, cell);
          addCsvRow(rows, currentRow);
          currentRow = new ArrayList<>();
          if (ch == '\r' && i + 1 < len && text.charAt(i + 1) == '\n') {
            i += 2;
          } else {
            i++;
          }
        } else {
          appendCsvChar(cell, ch);
          i++;
        }
      }
    }
    if (inQuotes) {
      throw invalid("Uploaded CSV file contains an unclosed quoted value");
    }
    if (!cell.isEmpty() || !currentRow.isEmpty()) {
      addCsvCell(currentRow, cell);
      addCsvRow(rows, currentRow);
    }
    return rows;
  }

  private static void appendCsvChar(final StringBuilder cell, final char ch) {
    if (cell.length() >= MAX_CELL_LENGTH) {
      throw invalid("Uploaded CSV cell exceeds maximum length");
    }
    cell.append(ch);
  }

  private static void addCsvCell(final List<String> row, final StringBuilder cell) {
    if (row.size() >= MAX_COLUMNS) {
      throw invalid("Uploaded CSV exceeds maximum column count");
    }
    row.add(cell.toString());
    cell.setLength(0);
  }

  private static void addCsvRow(final List<List<String>> rows, final List<String> row) {
    if (rows.size() >= MAX_PARSED_ROWS) {
      throw invalid("Uploaded CSV exceeds maximum row budget");
    }
    if (!isRowBlank(row)) {
      rows.add(row);
    }
  }

  private static boolean isRowBlank(final List<String> row) {
    for (String cell : row) {
      if (cell != null && !cell.isBlank()) {
        return false;
      }
    }
    return true;
  }

  private static String escapeXml(final String input) {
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
      } else if (ch == '\t'
          || ch == '\n'
          || ch == '\r'
          || (ch >= 0x20 && ch <= 0xD7FF)
          || (ch >= 0xE000 && ch <= 0xFFFD)) {
        out.append(ch);
      }
    }
    return out.toString();
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message);
  }
}
