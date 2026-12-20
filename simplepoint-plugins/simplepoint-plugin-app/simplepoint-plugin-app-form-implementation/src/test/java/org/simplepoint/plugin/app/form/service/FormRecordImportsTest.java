package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordMutationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormIndexDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordImport;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

class FormRecordImportsTest {
  private final PublishedApplicationFormResolver resolver =
      mock(PublishedApplicationFormResolver.class);
  private final ApplicationFormRecordServiceImpl records =
      mock(ApplicationFormRecordServiceImpl.class);
  private final FormRuntimeDocumentCompiler documents = mock(FormRuntimeDocumentCompiler.class);
  private final FormRecordImports service = new FormRecordImports(resolver, documents, records);
  private final ApplicationFormRuntimeIdentity version =
      new ApplicationFormRuntimeIdentity("form-a", 1);
  private final UUID batchId = UUID.randomUUID();
  private PublishedApplicationForm form;

  @BeforeEach
  void setUp() {
    var name = field("name", FormFieldType.STRING, true);
    var amount = field("amount", FormFieldType.DECIMAL, false);
    var secret = field("secret", FormFieldType.STRING, false);
    var masked = field("masked", FormFieldType.STRING, false);
    var fields = List.of(name, amount, secret, masked);
    var inputs =
        fields.stream()
            .map(
                field ->
                    new FormComponentDefinition(
                        field.fieldId() + "-input",
                        "field.text",
                        "1",
                        field.fieldId(),
                        24,
                        null,
                        null,
                        null,
                        null,
                        false,
                        Map.of(),
                        List.of()))
            .toList();
    var root =
        new FormComponentDefinition(
            "root", "layout.form", "1", null, 24, null, null, null, null, false, Map.of(), inputs);
    var doc =
        new ApplicationFormDocument(
            "1",
            fields,
            List.of(new FormIndexDefinition("unique", "name_idx", true, List.of("name"))),
            List.of(
                new FormSceneDefinition("main", "main", "Main", FormSceneType.MAIN, null, root)),
            List.of());
    form =
        new PublishedApplicationForm(
            "tenant",
            "app",
            "page",
            "Page",
            "form-a",
            "Form",
            1,
            "page-resource",
            "model",
            1,
            "a".repeat(64),
            doc);
    when(resolver.resolve("app", "page")).thenReturn(form);
    String prefix = RecordPermissionModel.key("model") + "#";
    var runtime =
        new FormRuntimeDocumentCompiler()
            .compile(
                form,
                Map.of(
                    prefix + RecordPermissionModel.field("secret"),
                    "HIDDEN",
                    prefix + RecordPermissionModel.field("masked"),
                    "MASKED"));
    when(documents.compile(form)).thenReturn(runtime);
  }

  @Test
  void templateAndDirectCommandsUseTheProjectedCreateFields() {
    assertThat(service.template("app", "page").columns())
        .extracting(FormRecordImport.Column::fieldId)
        .containsExactly("name", "amount");
    var stale = batch(List.of("name"), List.of(row("n", "test")));
    var old =
        new FormRecordImport.Batch(
            new ApplicationFormRuntimeIdentity("form-a", 2),
            batchId.toString(),
            stale.columns(),
            stale.rows());
    assertThatThrownBy(() -> service.preview("app", "page", old))
        .isInstanceOf(ApplicationFormException.class);
    for (var forbidden : List.of("secret", "masked", "createdBy")) {
      var result =
          service.create(
              "app", "page", batch(List.of("name", forbidden), List.of(row("n", "good", "leak"))));
      assertThat(result.getFirst().issues())
          .containsExactly(new FormRecordImport.Issue(2, "app.import.columnUnavailable"));
    }
    verifyNoInteractions(records);
    doThrow(new ApplicationFormException(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED, "denied"))
        .when(resolver)
        .requireAction(form, "records.create");
    assertThatThrownBy(() -> service.create("app", "page", stale))
        .isInstanceOf(ApplicationFormException.class);
  }

  @Test
  void locationsMatchFileColumnsAndDuplicateRowsCannotPartiallyCommit() {
    var batch =
        batch(
            List.of("name", "amount"),
            List.of(row("a", "Repeat", "3.001"), row("b", "Repeat", "10.00"), row("b", "", "")));
    var results = service.create("app", "page", batch);
    assertThat(results).extracting(FormRecordImport.Result::status).containsOnly("INVALID");
    assertThat(results.get(0).issues())
        .contains(
            new FormRecordImport.Issue(2, "app.import.invalidValue"),
            new FormRecordImport.Issue(1, "app.import.duplicateValue"));
    assertThat(results.get(2).issues())
        .contains(
            new FormRecordImport.Issue(1, "app.import.missingValue"),
            new FormRecordImport.Issue(0, "app.import.duplicateKey"));
    verifyNoInteractions(records);
  }

  @Test
  void readOnlyPreviewAndRetriesRetainRowIdentityAcrossFileReordering() {
    var receipt = new HashMap<String, Map<String, Object>>();
    when(records.imported(eq(form), any(), eq(false)))
        .thenAnswer(
            invocation -> {
              CreateApplicationFormRecordCommand command = invocation.getArgument(1);
              var prior = receipt.get(command.idempotencyKey());
              if (prior != null && !prior.equals(command.values())) {
                throw new ApplicationFormException(
                    ApplicationFormErrorCode.RECORD_CONFLICT, "changed input");
              }
              return prior != null;
            });
    when(records.create(eq("app"), eq("page"), any()))
        .thenAnswer(
            invocation -> {
              CreateApplicationFormRecordCommand command = invocation.getArgument(2);
              assertThat(command.state()).isEqualTo(FormRecordState.DRAFT);
              receipt.put(command.idempotencyKey(), command.values());
              return new ApplicationFormRecordMutationView(
                  "record", 1, FormRecordState.DRAFT, null);
            });
    var rows =
        List.of(row("ref-a", "Vendor a", "23.40"), row("ref-b", "Vendor b", "9876543210123.12"));
    var original = batch(List.of("name", "amount"), rows);
    assertThat(service.preview("app", "page", original))
        .extracting(FormRecordImport.Result::status)
        .containsOnly("READY");
    assertThat(receipt).isEmpty();
    assertThat(service.create("app", "page", original))
        .extracting(FormRecordImport.Result::status)
        .containsOnly("SAVED");
    assertThat(service.create("app", "page", batch(original.columns(), rows.reversed())))
        .extracting(FormRecordImport.Result::status)
        .containsOnly("SAVED");
    assertThat(
            service.create(
                "app",
                "page",
                batch(original.columns(), List.of(row("ref-a", "Changed", "23.40")))))
        .extracting(FormRecordImport.Result::status)
        .containsExactly("INVALID");
    verify(records, times(2)).create(eq("app"), eq("page"), any());
    assertThat(receipt.values())
        .anyMatch(values -> "9876543210123.12".equals(values.get("amount")));
  }

  @Test
  void correctionKeyRequiresTheExactDurableNegativeReceiptAndSurvivesReopeningTheFile() {
    var input =
        new FormRecordImport.Batch(
            version, "v2:" + batchId, List.of("name"), List.of(row("a", "Duplicate")));
    var rejected =
        new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_OPERATION_REJECTED, "Rejected");
    var conflict =
        new ApplicationFormException(ApplicationFormErrorCode.RECORD_CONFLICT, "Different input");
    when(records.imported(eq(form), any(), eq(true)))
        .thenReturn(false)
        .thenThrow(rejected, rejected, conflict);
    doThrow(rejected).when(records).importRow(eq("app"), eq("page"), any());
    var result = service.create("app", "page", input).getFirst();
    assertThat(result.status()).isEqualTo("INVALID");
    assertThat(result.retryKey()).isNotNull();
    assertThat(service.preview("app", "page", input).getFirst().retryKey())
        .isEqualTo(result.retryKey());
    var changed =
        new FormRecordImport.Batch(
            version, input.batchId(), input.columns(), List.of(row("a", "Revised")));
    assertThat(service.preview("app", "page", changed).getFirst().retryKey()).isNull();
  }

  @Test
  void localValidationFailureOrUncertainWriteCannotAuthorizeNewRow() {
    var input =
        new FormRecordImport.Batch(
            version, "v2:" + batchId, List.of("name"), List.of(row("a", "Original")));
    var refused =
        new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_REFERENCE_CONFLICT, "Source changed");
    doThrow(refused).when(records).importRow(eq("app"), eq("page"), any());
    assertThat(service.create("app", "page", input).getFirst().retryKey()).isNull();
    var failed =
        new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_OPERATION_FAILED, "Outcome unknown");
    doThrow(failed).when(records).importRow(eq("app"), eq("page"), any());
    assertThatThrownBy(() -> service.create("app", "page", input)).isSameAs(failed);
  }

  @Test
  void templateWorkbookExportAndXlsxCsvUploadRoundTripThroughExistingImportValidation()
      throws Exception {
    FormRecordImport.WorkbookTemplate template = service.exportTemplateWorkbook("app", "page");
    assertThat(template.filename()).endsWith("-import-template.xlsx");
    assertThat(template.contentType()).isEqualTo(FormRecordImport.XLSX_CONTENT_TYPE);
    assertThat(template.content()).isNotEmpty();

    // Generated template must only include authorized writable columns (name, amount), never secret/masked.
    var parsedTemplate = FormImportWorkbookCodec.readXlsx(template.content());
    assertThat(parsedTemplate.columnKeys()).containsExactly("name", "amount");

    byte[] filledXlsx =
        FormImportWorkbookCodecTest.appendDataRowsToTemplate(
            template.content(),
            "<row r=\"3\"><c r=\"A3\" t=\"inlineStr\"><is><t>Acme</t></is></c>"
                + "<c r=\"B3\" t=\"n\"><v>18.50</v></c></row>"
                + "<row r=\"4\"><c r=\"A4\" t=\"inlineStr\"><is><t>Beta</t></is></c>"
                + "<c r=\"B4\" t=\"n\"><v>42.00</v></c></row>");
    var previewResults = service.previewUpload("app", "page", "vendors.xlsx", filledXlsx);
    assertThat(previewResults).extracting(FormRecordImport.Result::status).containsExactly("READY", "READY");

    var savedResults = service.importUpload("app", "page", "vendors.xlsx", filledXlsx);
    assertThat(savedResults).extracting(FormRecordImport.Result::status).containsExactly("SAVED", "SAVED");
    verify(records, times(2)).importRow(eq("app"), eq("page"), any());

    // CSV upload with UTF-8 BOM, '*' marker on required column, and forbidden hidden column.
    byte[] csvWithForbidden =
        "\uFEFF*name,secret\r\nGamma,leaked\r\n".getBytes(StandardCharsets.UTF_8);
    var forbiddenPreview = service.previewUpload("app", "page", "bad.csv", csvWithForbidden);
    assertThat(forbiddenPreview).hasSize(1);
    assertThat(forbiddenPreview.getFirst().status()).isEqualTo("INVALID");
    assertThat(forbiddenPreview.getFirst().issues())
        .containsExactly(new FormRecordImport.Issue(2, "app.import.columnUnavailable"));

    // Unsupported file extensions must be rejected cleanly.
    assertThatThrownBy(
            () ->
                service.parseUploadedFile(
                    "app", "page", "payload.pdf", "%PDF-1.7".getBytes(StandardCharsets.UTF_8)))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);
  }

  @Test
  void csvUploadMapsLocalizedHeadersAndChoiceLabelsToCanonicalFieldValues() {
    var localizedName =
        new FormFieldDefinition(
            "customer_name",
            "customer_name",
            "客户名称",
            "客户名称",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            true,
            true,
            80,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            null,
            new LocalizedText("客户名称", "zh-CN", Map.of("en-US", "Customer Name")));
    var priority =
        new FormFieldDefinition(
            "priority",
            "priority",
            "优先级",
            "优先级",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            40,
            null,
            null,
            null,
            List.of(new FormChoiceOption("HIGH", "高优先级")));
    var inputs =
        List.of(localizedName, priority).stream()
            .map(
                f ->
                    new FormComponentDefinition(
                        f.fieldId() + "-input",
                        "field.text",
                        "1",
                        f.fieldId(),
                        24,
                        null,
                        null,
                        null,
                        null,
                        false,
                        Map.of(),
                        List.of()))
            .toList();
    var root =
        new FormComponentDefinition(
            "root", "layout.form", "1", null, 24, null, null, null, null, false, Map.of(), inputs);
    var localizedDoc =
        new ApplicationFormDocument(
            "1",
            List.of(localizedName, priority),
            List.of(),
            List.of(new FormSceneDefinition("main", "main", "Main", FormSceneType.MAIN, null, root)),
            List.of());
    var localizedForm =
        new PublishedApplicationForm(
            "tenant",
            "app",
            "page-i18n",
            "Customers",
            "form-i18n",
            "Customers",
            1,
            "page-resource-i18n",
            "model-i18n",
            1,
            "b".repeat(64),
            localizedDoc);
    when(resolver.resolve("app", "page-i18n")).thenReturn(localizedForm);
    when(documents.compile(localizedForm))
        .thenReturn(new FormRuntimeDocumentCompiler().compile(localizedForm, Map.of()));

    byte[] csv =
        "\uFEFF*Customer Name,优先级\r\nAcme Corp,高优先级\r\n".getBytes(StandardCharsets.UTF_8);
    FormRecordImport.Batch parsed =
        service.parseUploadedFile("app", "page-i18n", "customers.csv", csv);
    assertThat(parsed.columns()).containsExactly("customer_name", "priority");
    assertThat(parsed.rows()).hasSize(1);
    assertThat(parsed.rows().getFirst().cells()).containsExactly("Acme Corp", "HIGH");
    assertThat(parsed.usesTransactionReceipt()).isTrue();
    assertThat(service.preview("app", "page-i18n", parsed))
        .extracting(FormRecordImport.Result::status)
        .containsExactly("READY");
  }

  private static FormFieldDefinition field(String id, FormFieldType type, boolean required) {
    return new FormFieldDefinition(
        id,
        id,
        id,
        id,
        type,
        FormStorageMode.STORED,
        required,
        required,
        type == FormFieldType.STRING ? 40 : null,
        type == FormFieldType.DECIMAL ? 18 : null,
        type == FormFieldType.DECIMAL ? 2 : null,
        null,
        List.of());
  }

  private FormRecordImport.Batch batch(List<String> fields, List<FormRecordImport.Row> rows) {
    return new FormRecordImport.Batch(version, batchId.toString(), fields, rows);
  }

  private static FormRecordImport.Row row(String key, String... cells) {
    return new FormRecordImport.Row(key, List.of(cells));
  }
}
