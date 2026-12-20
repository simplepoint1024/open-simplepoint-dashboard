package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;

class FormImportWorkbookCodecTest {

  @Test
  void writesTwoSheetTemplateWithRequiredMarkersHiddenKeysAndFieldGuide() throws Exception {
    var name = field("customer_name", "客户名称", FormFieldType.STRING, true, List.of());
    var priority =
        field(
            "priority",
            "=优先级",
            FormFieldType.STRING,
            false,
            List.of(new FormChoiceOption("HIGH", "高"), new FormChoiceOption("LOW", "低")));
    var amount =
        new FormFieldDefinition(
            "amount",
            "amount",
            "金额",
            "金额",
            FormFieldType.DECIMAL,
            FormStorageMode.STORED,
            false,
            false,
            null,
            18,
            2,
            null,
            List.of());

    byte[] xlsx = FormImportWorkbookCodec.writeTemplate(List.of(name, priority, amount));
    Map<String, String> entries = unzipUtf8(xlsx);

    assertThat(entries.keySet())
        .containsExactlyInAnyOrder(
            "[Content_Types].xml",
            "_rels/.rels",
            "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels",
            "xl/styles.xml",
            "xl/worksheets/sheet1.xml",
            "xl/worksheets/sheet2.xml");
    assertThat(entries.get("xl/workbook.xml")).contains("ImportData").contains("FieldGuide");
    assertThat(entries.get("xl/worksheets/sheet1.xml"))
        .contains("*客户名称")
        .contains("&apos;=优先级")
        .contains("hidden=\"1\"")
        .contains("customer_name")
        .contains("priority")
        .contains("amount");
    assertThat(entries.get("xl/worksheets/sheet2.xml"))
        .contains("Field Key")
        .contains("Allowed Options")
        .contains("customer_name")
        .contains("HIGH (高), LOW (低)")
        .contains("DECIMAL (18,2)")
        .contains("YES")
        .contains("NO");

    var parsedEmpty = FormImportWorkbookCodec.readXlsx(xlsx);
    assertThat(parsedEmpty.headers()).containsExactly("*客户名称", "'=优先级", "金额");
    assertThat(parsedEmpty.columnKeys()).containsExactly("customer_name", "priority", "amount");
    assertThat(parsedEmpty.rows()).isEmpty();
  }

  @Test
  void readsGeneratedTemplateAfterPopulatingRowsStartingAtRowThree() throws Exception {
    var name = field("name", "Name", FormFieldType.STRING, true, List.of());
    var count =
        new FormFieldDefinition(
            "qty",
            "qty",
            "Quantity",
            "Quantity",
            FormFieldType.INT32,
            FormStorageMode.STORED,
            false,
            false,
            null,
            null,
            null,
            null,
            List.of());
    byte[] template = FormImportWorkbookCodec.writeTemplate(List.of(name, count));
    byte[] filled =
        appendDataRowsToTemplate(
            template,
            "<row r=\"3\"><c r=\"A3\" t=\"inlineStr\"><is><t>Acme</t></is></c>"
                + "<c r=\"B3\" t=\"n\"><v>42</v></c></row>"
                + "<row r=\"4\"><c r=\"A4\" t=\"inlineStr\"><is><t>Beta</t></is></c>"
                + "<c r=\"B4\" t=\"n\"><v>7</v></c></row>");

    var parsed = FormImportWorkbookCodec.readXlsx(filled);
    assertThat(parsed.headers()).containsExactly("*Name", "Quantity");
    assertThat(parsed.columnKeys()).containsExactly("name", "qty");
    assertThat(parsed.rows()).containsExactly(List.of("Acme", "42"), List.of("Beta", "7"));
  }

  @Test
  void readsSharedStringsRichTextBooleansDatesAndSparseCells() throws Exception {
    String workbook =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
            + "<sheets><sheet name=\"ImportData\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";
    String rels =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\""
            + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\""
            + " Target=\"worksheets/sheet1.xml\"/>"
            + "</Relationships>";
    String sharedStrings =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"5\">"
            + "<si><t>Name</t></si>"
            + "<si><t>Active</t></si>"
            + "<si><t>StartDate</t></si>"
            + "<si><t>Notes</t></si>"
            + "<si><r><t>Hello </t></r><r><t>World</t></r></si>"
            + "</sst>";
    String styles =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<cellXfs count=\"2\">"
            + "<xf numFmtId=\"0\"/>"
            + "<xf numFmtId=\"14\"/>"
            + "</cellXfs></styleSheet>";
    // Excel serial 46000 = 2025-12-09. Column B skipped on row 3 to verify sparse column alignment.
    String sheet =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<sheetData>"
            + "<row r=\"1\">"
            + "<c r=\"A1\" t=\"s\"><v>0</v></c>"
            + "<c r=\"B1\" t=\"s\"><v>1</v></c>"
            + "<c r=\"C1\" t=\"s\"><v>2</v></c>"
            + "<c r=\"D1\" t=\"s\"><v>3</v></c>"
            + "</row>"
            + "<row r=\"2\">"
            + "<c r=\"A2\" t=\"s\"><v>4</v></c>"
            + "<c r=\"B2\" t=\"b\"><v>1</v></c>"
            + "<c r=\"C2\" s=\"1\"><v>46000</v></c>"
            + "<c r=\"D2\" t=\"str\"><v>Note-1</v></c>"
            + "</row>"
            + "<row r=\"3\">"
            + "<c r=\"A3\" t=\"inlineStr\"><is><t>Sparse</t></is></c>"
            + "<c r=\"D3\" t=\"inlineStr\"><is><t>OnlyColD</t></is></c>"
            + "</row>"
            + "</sheetData></worksheet>";

    byte[] xlsx =
        zipParts(
            Map.of(
                "xl/workbook.xml", workbook,
                "xl/_rels/workbook.xml.rels", rels,
                "xl/sharedStrings.xml", sharedStrings,
                "xl/styles.xml", styles,
                "xl/worksheets/sheet1.xml", sheet));

    var parsed = FormImportWorkbookCodec.readXlsx(xlsx);
    assertThat(parsed.headers()).containsExactly("Name", "Active", "StartDate", "Notes");
    assertThat(parsed.columnKeys()).isEmpty();
    assertThat(parsed.rows())
        .containsExactly(
            List.of("Hello World", "true", "2025-12-09", "Note-1"),
            List.of("Sparse", "", "", "OnlyColD"));
  }

  @Test
  void parsesUtf8BomCsvWithQuotesCommasNewlinesAndEscapedQuotes() {
    String csv =
        "\uFEFF*Name,Notes,Amount\r\n"
            + "\"Acme, \"\"Inc\"\"\",\"Line 1\nLine 2\",12.50\r\n"
            + ",,\r\n"
            + "Beta,Simple,99.00\n";

    var parsed = FormImportWorkbookCodec.readCsv(csv.getBytes(StandardCharsets.UTF_8));
    assertThat(parsed.headers()).containsExactly("*Name", "Notes", "Amount");
    assertThat(parsed.rows())
        .containsExactly(
            List.of("Acme, \"Inc\"", "Line 1\nLine 2", "12.50"),
            List.of("Beta", "Simple", "99.00"));
  }

  @Test
  void rejectsXxeDoctypePayloadsInWorksheetAndSharedStrings() throws Exception {
    String xxeSheet =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
            + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<sheetData><row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>&xxe;</t></is></c></row>"
            + "</sheetData></worksheet>";
    byte[] evilSheetZip = zipParts(Map.of("xl/worksheets/sheet1.xml", xxeSheet));
    assertThatThrownBy(() -> FormImportWorkbookCodec.readXlsx(evilSheetZip))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);

    String xxeShared =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<!DOCTYPE lolz [<!ENTITY lol \"lol\">]>"
            + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<si><t>&lol;</t></si></sst>";
    String okSheet =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<sheetData><row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c></row></sheetData></worksheet>";
    byte[] evilSharedZip =
        zipParts(
            Map.of(
                "xl/sharedStrings.xml", xxeShared,
                "xl/worksheets/sheet1.xml", okSheet));
    assertThatThrownBy(() -> FormImportWorkbookCodec.readXlsx(evilSharedZip))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);
  }

  @Test
  void rejectsZipBombExpandingPastUncompressedLimitAndExcessEntries() throws Exception {
    // 5 MiB of repeating XML comment compresses to a few kilobytes -> triggers MAX_ENTRY_BYTES (4 MiB).
    var huge = new StringBuilder(5 * 1024 * 1024 + 256);
    huge.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet><!--");
    huge.append("A".repeat(5 * 1024 * 1024));
    huge.append("--><sheetData/></worksheet>");
    byte[] zipBomb = zipParts(Map.of("xl/worksheets/sheet1.xml", huge.toString()));
    assertThat(zipBomb.length).isLessThan(100_000);
    assertThatThrownBy(() -> FormImportWorkbookCodec.readXlsx(zipBomb))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);

    Map<String, String> tooMany = new HashMap<>();
    for (int i = 0; i <= FormImportWorkbookCodec.MAX_ZIP_ENTRIES; i++) {
      tooMany.put("xl/worksheets/extra_" + i + ".xml", "<x/>");
    }
    byte[] manyEntriesZip = zipParts(tooMany);
    assertThatThrownBy(() -> FormImportWorkbookCodec.readXlsx(manyEntriesZip))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);
  }

  @Test
  void rejectsRowCountExceedingFormRecordImportMaxRows() throws Exception {
    var csv = new StringBuilder("name\n");
    for (int i = 0; i <= FormRecordImport.MAX_ROWS; i++) {
      csv.append("Row").append(i).append('\n');
    }
    assertThatThrownBy(
            () -> FormImportWorkbookCodec.readCsv(csv.toString().getBytes(StandardCharsets.UTF_8)))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);

    var sheet =
        new StringBuilder(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<sheetData><row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>name</t></is></c></row>");
    for (int i = 0; i <= FormRecordImport.MAX_ROWS; i++) {
      int rowNum = i + 2;
      sheet
          .append("<row r=\"")
          .append(rowNum)
          .append("\"><c r=\"A")
          .append(rowNum)
          .append("\" t=\"inlineStr\"><is><t>R")
          .append(i)
          .append("</t></is></c></row>");
    }
    sheet.append("</sheetData></worksheet>");
    byte[] overLimitXlsx = zipParts(Map.of("xl/worksheets/sheet1.xml", sheet.toString()));
    assertThatThrownBy(() -> FormImportWorkbookCodec.readXlsx(overLimitXlsx))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);
  }

  private static FormFieldDefinition field(
      final String id,
      final String label,
      final FormFieldType type,
      final boolean required,
      final List<FormChoiceOption> choices) {
    return new FormFieldDefinition(
        id,
        id,
        label,
        label,
        type,
        FormStorageMode.STORED,
        required,
        required,
        type == FormFieldType.STRING ? 80 : null,
        null,
        null,
        null,
        choices);
  }

  static byte[] appendDataRowsToTemplate(final byte[] template, final String rowXml)
      throws IOException {
    Map<String, String> entries = unzipUtf8(template);
    String sheet1 = entries.get("xl/worksheets/sheet1.xml");
    entries.put(
        "xl/worksheets/sheet1.xml", sheet1.replace("</sheetData>", rowXml + "</sheetData>"));
    return zipParts(entries);
  }

  private static Map<String, String> unzipUtf8(final byte[] bytes) throws IOException {
    Map<String, String> entries = new HashMap<>();
    try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
      ZipEntry entry = zip.getNextEntry();
      while (entry != null) {
        entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        entry = zip.getNextEntry();
      }
    }
    return entries;
  }

  private static byte[] zipParts(final Map<String, String> parts) throws IOException {
    try (var buffer = new ByteArrayOutputStream();
        var zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
      for (Map.Entry<String, String> entry : parts.entrySet()) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
      zip.finish();
      return buffer.toByteArray();
    }
  }
}
