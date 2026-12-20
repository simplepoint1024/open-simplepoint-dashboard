package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Optional customizable print and PDF layout metadata stored on a form definition. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FormPrintTemplate(
    boolean enabled,
    String paperSize,
    String orientation,
    @Nullable String headerTitle,
    @Nullable String subtitle,
    @Nullable String logoObjectId,
    boolean showQrCode,
    @Nullable String watermarkText,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> signatureLabels,
    @Nullable String footerNote,
    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> hiddenFieldIds) {

  /** Keeps optional list properties immutable without manufacturing absent text metadata. */
  public FormPrintTemplate {
    signatureLabels = signatureLabels == null ? List.of() : List.copyOf(signatureLabels);
    hiddenFieldIds = hiddenFieldIds == null ? List.of() : List.copyOf(hiddenFieldIds);
  }
}
