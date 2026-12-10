package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordExportCommand;
import org.simplepoint.plugin.app.form.api.model.FormRecordReferenceLabel;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

class FormRecordExportServiceTest {
  private static final String CHECKSUM = "b".repeat(64);
  private static final Instant NOW = Instant.parse("2026-12-10T09:30:00Z");

  @Test
  void exportsCsvOmittingHiddenFieldsNeutralizingFormulasAndResolvingChoices() {
    var form = sampleForm();
    var secretKey =
        RecordPermissionModel.key("model") + "#" + RecordPermissionModel.field("secret");
    var service = createService(form, Map.of(secretKey, "HIDDEN"));

    var view =
        service.export(
            "app-1",
            "page-1",
            new FormRecordExportCommand("CSV", List.of(), null, List.of()));
    assertThat(view.filename()).endsWith(".csv");
    assertThat(view.rowCount()).isEqualTo(1);
    assertThat(view.truncated()).isFalse();

    String csv =
        new String(Base64.getDecoder().decode(view.contentBase64()), StandardCharsets.UTF_8);
    assertThat(csv).startsWith("\uFEFF");
    assertThat(csv).doesNotContain("Secret");
    assertThat(csv).doesNotContain("TOP-SECRET");
    assertThat(csv).contains("'=SUM(A1:A2)");
    assertThat(csv).contains("高优先级");
    assertThat(csv).contains("Alice");
    assertThat(csv).contains("128.50");
  }

  @Test
  void exportsValidOoxmlXlsxWorkbookWithExpectedZipParts() throws Exception {
    var form = sampleForm();
    var service = createService(form, Map.of());

    var view =
        service.export(
            "app-1",
            "page-1",
            new FormRecordExportCommand("XLSX", List.of("title", "amount"), null, List.of()));
    assertThat(view.filename()).endsWith(".xlsx");
    assertThat(view.contentType())
        .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    byte[] bytes = Base64.getDecoder().decode(view.contentBase64());
    var entries = new HashSet<String>();
    String sheetXml = "";
    try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
      var entry = zip.getNextEntry();
      while (entry != null) {
        entries.add(entry.getName());
        if ("xl/worksheets/sheet1.xml".equals(entry.getName())) {
          sheetXml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
        }
        entry = zip.getNextEntry();
      }
    }
    assertThat(entries)
        .containsExactlyInAnyOrder(
            "[Content_Types].xml",
            "_rels/.rels",
            "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels",
            "xl/styles.xml",
            "xl/worksheets/sheet1.xml");
    assertThat(sheetXml).contains("&apos;=SUM(A1:A2)");
    assertThat(sheetXml).contains("<v>128.50</v>");
  }

  private static FormRecordExportService createService(
      PublishedApplicationForm form, Map<String, String> fieldPermissions) {
    var resolver = mock(PublishedApplicationFormResolver.class);
    var contexts = mock(DnaInvocationContextFactory.class);
    var queries = mock(FormRecordQueries.class);
    when(resolver.resolve("app-1", "page-1")).thenReturn(form);
    when(contexts.forForm(form))
        .thenReturn(
            new DnaInvocationContext(
                "tenant-1",
                "user-1",
                null,
                form.resourceCode(),
                false,
                Set.of(),
                "ALL",
                Set.of(),
                true,
                List.of(),
                fieldPermissions));
    var record =
        new ApplicationFormRecordView(
            "rec-1",
            1L,
            FormRecordState.SUBMITTED,
            Map.of(
                "title",
                "=SUM(A1:A2)",
                "priority",
                "HIGH",
                "amount",
                "128.50",
                "secret",
                "TOP-SECRET"),
            Map.of("createdBy", "user-1", "createdAt", "2026-12-10T09:00:00Z"),
            Map.of("createdBy", new FormRecordReferenceLabel("user-1", "Alice")));
    when(queries.page(eq(form), any()))
        .thenReturn(new ApplicationFormRecordPageView(0, 500, 1L, List.of(record)));
    return new FormRecordExportService(
        resolver, contexts, queries, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private static PublishedApplicationForm sampleForm() {
    var title = field("title", "标题", FormFieldType.STRING, List.of());
    var priority =
        field(
            "priority",
            "优先级",
            FormFieldType.STRING,
            List.of(new FormChoiceOption("HIGH", "高优先级")));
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
            12,
            2,
            null,
            List.of());
    var secret = field("secret", "Secret", FormFieldType.STRING, List.of());
    var doc =
        new ApplicationFormDocument(
            "1", List.of(title, priority, amount, secret), List.of(), List.of(), List.of(), List.of());
    return new PublishedApplicationForm(
        "tenant-1",
        "app-1",
        "page-1",
        "采购单",
        "form-1",
        "采购单",
        1,
        "app.purchase",
        "model",
        1,
        CHECKSUM,
        doc,
        1,
        1,
        List.of());
  }

  private static FormFieldDefinition field(
      String id, String label, FormFieldType type, List<FormChoiceOption> choices) {
    return new FormFieldDefinition(
        id,
        id,
        label,
        label,
        type,
        FormStorageMode.STORED,
        false,
        false,
        120,
        null,
        null,
        null,
        choices);
  }
}
