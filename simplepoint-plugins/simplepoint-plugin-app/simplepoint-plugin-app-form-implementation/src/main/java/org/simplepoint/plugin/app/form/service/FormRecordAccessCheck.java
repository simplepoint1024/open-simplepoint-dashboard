package org.simplepoint.plugin.app.form.service;

import java.util.List;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.RecordLookupQuery;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.springframework.stereotype.Component;

/** Checks page and row authority without expanding a business record. */
@Component
public class FormRecordAccessCheck {
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final DnaFormRuntimeService dna;

  /** Creates the form record access checker. */
  public FormRecordAccessCheck(
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      DnaFormRuntimeService dna) {
    this.forms = forms;
    this.contexts = contexts;
    this.dna = dna;
  }

  /** Verifies that the current caller can read the specified form record. */
  public void requireReadable(PublishedApplicationForm form, String recordId) {
    forms.requireRead(form);
    try {
      var schema = FormRecordProjection.schema(form);
      var query =
          new RecordLookupQuery(
              form.physicalModelId(),
              schema,
              recordId,
              List.of(FormStorageProjectionCompiler.RECORD_STATE_CODE));
      dna.getRecord(contexts.forForm(form), query);
    } catch (DnaRuntimeException failure) {
      throw FormRecordFailures.fromDna(failure);
    } catch (IllegalArgumentException failure) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID, "Record identity is invalid", failure);
    }
  }
}
