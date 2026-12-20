package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldAccess;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormPrintTemplate;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

class FormPrintTemplateValidationTest {
  private final FormDocumentValidator validator =
      new FormDocumentValidator(new DefaultFormComponentRegistry());
  private final FormDocumentCodec codec =
      new FormDocumentCodec(new ObjectMapper().findAndRegisterModules());

  @Test
  void legacySnapshotsWithoutPrintTemplateRemainByteCompatible() throws Exception {
    ApplicationFormDocument legacy = document(null);
    validator.validatePublication(legacy);

    FormDocumentCodec.EncodedDocument encoded = codec.encode(legacy);
    assertThat(encoded.json()).doesNotContain("printTemplate");
    assertThat(codec.decode(encoded.json())).isEqualTo(legacy);
    assertThat(codec.encode(codec.decode(encoded.json())).checksum()).isEqualTo(encoded.checksum());

    var runtime = new FormRuntimeDocumentCompiler().compile(published(legacy), Map.of());
    assertThat(runtime.printTemplate()).isNull();
    String runtimeJson = new ObjectMapper().writeValueAsString(runtime);
    assertThat(runtimeJson).doesNotContain("printTemplate");
  }

  @Test
  void validPrintTemplateRoundTripsAndCanonicalizesHiddenFieldOrder() {
    FormPrintTemplate first =
        new FormPrintTemplate(
            true,
            "A4",
            "PORTRAIT",
            "采购申请单",
            "内部流转联",
            "obj-logo-2026.png",
            true,
            "机密文件",
            List.of("申请人", "部门主管", "财务审核"),
            "本单据经电子签批后生效",
            List.of("secret", "title"));
    FormPrintTemplate reorderedHidden =
        new FormPrintTemplate(
            true,
            "A4",
            "PORTRAIT",
            "采购申请单",
            "内部流转联",
            "obj-logo-2026.png",
            true,
            "机密文件",
            List.of("申请人", "部门主管", "财务审核"),
            "本单据经电子签批后生效",
            List.of("title", "secret"));

    ApplicationFormDocument docA = document(first);
    ApplicationFormDocument docB = document(reorderedHidden);
    validator.validatePublication(docA);
    validator.validatePublication(docB);

    FormDocumentCodec.EncodedDocument encodedA = codec.encode(docA);
    FormDocumentCodec.EncodedDocument encodedB = codec.encode(docB);
    FormDocumentCodec.EncodedDocument encodedLegacy = codec.encode(document(null));

    assertThat(encodedA.json()).contains("\"printTemplate\"");
    assertThat(codec.decode(encodedA.json())).isEqualTo(docA);
    assertThat(encodedA.checksum()).isEqualTo(encodedB.checksum());
    assertThat(encodedA.checksum()).isNotEqualTo(encodedLegacy.checksum());
  }

  @Test
  void rejectsInvalidPaperSizeOrientationBoundsUnsafeLogoAndUnknownHiddenFields() {
    List<FormPrintTemplate> invalidTemplates =
        List.of(
            // Unsupported paper size
            new FormPrintTemplate(
                true, "B5", "PORTRAIT", null, null, null, false, null, List.of(), null, List.of()),
            // Unsupported orientation
            new FormPrintTemplate(
                true, "A4", "DIAGONAL", null, null, null, false, null, List.of(), null, List.of()),
            // Header title exceeds 120 code points
            new FormPrintTemplate(
                true,
                "LETTER",
                "LANDSCAPE",
                "标".repeat(121),
                null,
                null,
                false,
                null,
                List.of(),
                null,
                List.of()),
            // Subtitle exceeds 200 code points
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                "副".repeat(201),
                null,
                false,
                null,
                List.of(),
                null,
                List.of()),
            // Watermark exceeds 80 code points (counted by Unicode code points, including surrogate pairs)
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                null,
                false,
                "🔒".repeat(81),
                List.of(),
                null,
                List.of()),
            // Footer note exceeds 500 code points
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                null,
                false,
                null,
                List.of(),
                "注".repeat(501),
                List.of()),
            // Unsafe logo object id
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                "javascript:alert(1)",
                false,
                null,
                List.of(),
                null,
                List.of()),
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                "../secret",
                false,
                null,
                List.of(),
                null,
                List.of()),
            // More than 8 signature labels
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                null,
                false,
                null,
                List.of("S1", "S2", "S3", "S4", "S5", "S6", "S7", "S8", "S9"),
                null,
                List.of()),
            // Blank signature label
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                null,
                false,
                null,
                List.of("   "),
                null,
                List.of()),
            // Unknown hidden field id
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                null,
                false,
                null,
                List.of(),
                null,
                List.of("unknown_field")),
            // Duplicate hidden field id
            new FormPrintTemplate(
                true,
                "A4",
                "PORTRAIT",
                null,
                null,
                null,
                false,
                null,
                List.of(),
                null,
                List.of("title", "title")));

    for (FormPrintTemplate invalid : invalidTemplates) {
      assertThatThrownBy(() -> validator.validate(document(invalid)))
          .isInstanceOf(ApplicationFormException.class)
          .extracting(ex -> ((ApplicationFormException) ex).errorCode())
          .isEqualTo(ApplicationFormErrorCode.DOCUMENT_INVALID);
    }

    // 80 emoji code points (160 UTF-16 code units) must pass code-point counting!
    FormPrintTemplate boundaryEmoji =
        new FormPrintTemplate(
            true,
            "LETTER",
            "LANDSCAPE",
            "标".repeat(120),
            "副".repeat(200),
            "logo_01",
            true,
            "🔒".repeat(80),
            List.of("S1", "S2", "S3", "S4", "S5", "S6", "S7", "S8"),
            "注".repeat(500),
            List.of("title"));
    validator.validatePublication(document(boundaryEmoji));
  }

  @Test
  void runtimeProjectionExposesPrintTemplateStrippingRbacHiddenFieldsAndWritePolicyPreservesIt() {
    FormPrintTemplate configured =
        new FormPrintTemplate(
            true,
            "A4",
            "LANDSCAPE",
            "审批单",
            null,
            "logo-1",
            true,
            "INTERNAL",
            List.of("制单人", "审批人"),
            "仅限内部归档",
            List.of("title", "secret"));
    ApplicationFormDocument doc = document(configured);
    String secretPermissionKey =
        RecordPermissionModel.key("model-1") + "#" + RecordPermissionModel.field("secret");

    var runtime =
        new FormRuntimeDocumentCompiler()
            .compile(published(doc), Map.of(secretPermissionKey, "HIDDEN"));
    assertThat(runtime.printTemplate()).isNotNull();
    assertThat(runtime.printTemplate().enabled()).isTrue();
    assertThat(runtime.printTemplate().headerTitle()).isEqualTo("审批单");
    assertThat(runtime.printTemplate().signatureLabels()).containsExactly("制单人", "审批人");
    // RBAC-hidden field IDs must not be exposed inside runtime printTemplate.hiddenFieldIds.
    assertThat(runtime.printTemplate().hiddenFieldIds()).containsExactly("title");

    // Write-policy projection keeps page's printTemplate intact.
    ApplicationFormDocument governing =
        new ApplicationFormDocument(
            doc.contractVersion(),
            List.of(
                new FormFieldDefinition(
                    "title",
                    "title",
                    "Title",
                    "Title",
                    FormFieldType.STRING,
                    FormStorageMode.STORED,
                    false,
                    false,
                    120,
                    null,
                    null,
                    null,
                    List.of(),
                    null,
                    null,
                    new FormFieldAccess(true, null, null)),
                doc.fields().get(1)),
            doc.indexes(),
            doc.scenes(),
            doc.rules());
    ApplicationFormDocument projected = FormWritePolicyProjection.apply(doc, governing);
    assertThat(projected.printTemplate()).isEqualTo(configured);
  }

  private static ApplicationFormDocument document(final FormPrintTemplate printTemplate) {
    FormFieldDefinition title =
        new FormFieldDefinition(
            "title",
            "title",
            "Title",
            "Title",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            120,
            null,
            null,
            null,
            List.of());
    FormFieldDefinition secret =
        new FormFieldDefinition(
            "secret",
            "secret",
            "Secret",
            "Secret",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            120,
            null,
            null,
            null,
            List.of());
    var titleInput =
        new FormComponentDefinition(
            "c-title", "field.text", "1", "title", 12, null, null, null, null, false, Map.of(), List.of());
    var secretInput =
        new FormComponentDefinition(
            "c-secret", "field.text", "1", "secret", 12, null, null, null, null, false, Map.of(), List.of());
    var root =
        new FormComponentDefinition(
            "root",
            "layout.form",
            "1",
            null,
            24,
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            List.of(titleInput, secretInput));
    return new ApplicationFormDocument(
        ApplicationFormApiVersion.DOCUMENT_V1,
        List.of(title, secret),
        List.of(),
        List.of(new FormSceneDefinition("main", "main", "Main", FormSceneType.MAIN, null, root)),
        List.of(),
        List.of(),
        List.of(),
        null,
        List.of(),
        printTemplate);
  }

  private static PublishedApplicationForm published(final ApplicationFormDocument document) {
    return new PublishedApplicationForm(
        "tenant-1",
        "app-1",
        "page-1",
        "Purchase",
        "form-1",
        "Purchase",
        1,
        "app.purchase",
        "model-1",
        1,
        "a".repeat(64),
        document);
  }
}
