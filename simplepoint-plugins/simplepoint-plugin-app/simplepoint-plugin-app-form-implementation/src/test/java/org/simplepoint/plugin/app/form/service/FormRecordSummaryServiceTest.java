package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormRecordSummaryQuery;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

class FormRecordSummaryServiceTest {
  private static final String CHECKSUM = "c".repeat(64);

  @Test
  void aggregatesReadableNumericFieldsAndExcludesMaskedOrHiddenFields() {
    var form = sampleForm();
    var resolver = mock(PublishedApplicationFormResolver.class);
    var contexts = mock(DnaInvocationContextFactory.class);
    var queries = mock(FormRecordQueries.class);
    var maskedCost =
        RecordPermissionModel.key("model") + "#" + RecordPermissionModel.field("secretCost");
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
                Map.of(maskedCost, "MASKED")));
    when(queries.page(eq(form), any(), isNull(), eq(false)))
        .thenReturn(
            new ApplicationFormRecordPageView(
                0,
                500,
                2L,
                List.of(
                    new ApplicationFormRecordView(
                        "r1",
                        1L,
                        FormRecordState.DRAFT,
                        Map.of("amount", "100.50", "qty", 2)),
                    new ApplicationFormRecordView(
                        "r2",
                        1L,
                        FormRecordState.SUBMITTED,
                        Map.of("amount", "200.00", "qty", 4)))));

    var service = new FormRecordSummaryService(resolver, contexts, queries);
    var view = service.summarize("app-1", "page-1", new FormRecordSummaryQuery(null));

    assertThat(view.totalCount()).isEqualTo(2);
    assertThat(view.scannedCount()).isEqualTo(2);
    assertThat(view.truncated()).isFalse();
    assertThat(view.fields()).hasSize(2);
    assertThat(view.fields().get(0).fieldId()).isEqualTo("amount");
    assertThat(view.fields().get(0).sum()).isEqualTo("300.5");
    assertThat(view.fields().get(0).average()).isEqualTo("150.25");
    assertThat(view.fields().get(0).min()).isEqualTo("100.5");
    assertThat(view.fields().get(0).max()).isEqualTo("200");
    assertThat(view.fields().get(1).fieldId()).isEqualTo("qty");
    assertThat(view.fields().get(1).sum()).isEqualTo("6");
    assertThat(view.fields().get(1).average()).isEqualTo("3");
  }

  private static PublishedApplicationForm sampleForm() {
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
    var qty =
        new FormFieldDefinition(
            "qty",
            "qty",
            "数量",
            "数量",
            FormFieldType.INT32,
            FormStorageMode.STORED,
            false,
            false,
            null,
            null,
            null,
            null,
            List.of());
    var secretCost =
        new FormFieldDefinition(
            "secretCost",
            "secret_cost",
            "内部成本",
            "内部成本",
            FormFieldType.DECIMAL,
            FormStorageMode.STORED,
            false,
            false,
            null,
            12,
            2,
            null,
            List.of());
    var doc =
        new ApplicationFormDocument(
            "1", List.of(amount, qty, secretCost), List.of(), List.of(), List.of(), List.of());
    return new PublishedApplicationForm(
        "tenant-1",
        "app-1",
        "page-1",
        "订单",
        "form-1",
        "订单",
        1,
        "app.order",
        "model",
        1,
        CHECKSUM,
        doc,
        1,
        1,
        List.of());
  }
}
