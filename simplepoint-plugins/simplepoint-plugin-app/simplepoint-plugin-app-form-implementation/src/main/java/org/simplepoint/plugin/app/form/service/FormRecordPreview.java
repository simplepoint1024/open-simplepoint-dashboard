package org.simplepoint.plugin.app.form.service;

import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPreviewView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.PreviewApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Validates and projects proposed edits and submissions without writing a durable record. */
@Component
final class FormRecordPreview {
  private final PublishedApplicationFormResolver resolver;
  private final FormRecordPayloadCompiler payloads;
  private final DnaInvocationContextFactory contexts;
  private final FormRecordInvariantValidator invariants;
  private final FormDetailRecordCoordinator details;
  private final FormRecordQueries queries;
  private final FormReferenceMappingAuthority mappingAuthority;
  private final @Nullable FormCrossRecordConstraintValidator crossRecordValidator;
  private final @Nullable FormReferenceAutoSelect referenceAutoSelect;
  private final @Nullable FormAutomatedReferenceMappingResolver automatedMappings;

  FormRecordPreview(PublishedApplicationFormResolver resolver, FormRecordPayloadCompiler payloads,
      DnaInvocationContextFactory contexts, FormRecordInvariantValidator invariants, FormDetailRecordCoordinator details,
      FormRecordQueries queries, FormReferenceMappingAuthority mappingAuthority) {
    this(
        resolver,
        payloads,
        contexts,
        invariants,
        details,
        queries,
        mappingAuthority,
        null,
        null,
        null);
  }

  FormRecordPreview(
      PublishedApplicationFormResolver resolver,
      FormRecordPayloadCompiler payloads,
      DnaInvocationContextFactory contexts,
      FormRecordInvariantValidator invariants,
      FormDetailRecordCoordinator details,
      FormRecordQueries queries,
      FormReferenceMappingAuthority mappingAuthority,
      @Nullable FormCrossRecordConstraintValidator crossRecordValidator) {
    this(
        resolver,
        payloads,
        contexts,
        invariants,
        details,
        queries,
        mappingAuthority,
        crossRecordValidator,
        null,
        null);
  }

  FormRecordPreview(
      PublishedApplicationFormResolver resolver,
      FormRecordPayloadCompiler payloads,
      DnaInvocationContextFactory contexts,
      FormRecordInvariantValidator invariants,
      FormDetailRecordCoordinator details,
      FormRecordQueries queries,
      FormReferenceMappingAuthority mappingAuthority,
      @Nullable FormCrossRecordConstraintValidator crossRecordValidator,
      @Nullable FormReferenceAutoSelect referenceAutoSelect) {
    this(
        resolver,
        payloads,
        contexts,
        invariants,
        details,
        queries,
        mappingAuthority,
        crossRecordValidator,
        referenceAutoSelect,
        null);
  }

  @Autowired
  FormRecordPreview(
      PublishedApplicationFormResolver resolver,
      FormRecordPayloadCompiler payloads,
      DnaInvocationContextFactory contexts,
      FormRecordInvariantValidator invariants,
      FormDetailRecordCoordinator details,
      FormRecordQueries queries,
      FormReferenceMappingAuthority mappingAuthority,
      @Autowired(required = false) @Nullable FormCrossRecordConstraintValidator crossRecordValidator,
      @Autowired(required = false) @Nullable FormReferenceAutoSelect referenceAutoSelect,
      @Autowired(required = false) @Nullable
          FormAutomatedReferenceMappingResolver automatedMappings) {
    this.resolver = resolver;
    this.payloads = payloads;
    this.contexts = contexts;
    this.invariants = invariants;
    this.details = details;
    this.queries = queries;
    this.mappingAuthority = mappingAuthority;
    this.crossRecordValidator = crossRecordValidator;
    this.referenceAutoSelect = referenceAutoSelect;
    this.automatedMappings = automatedMappings;
  }

  ApplicationFormRecordPreviewView preview(
      final PublishedApplicationForm form, final PreviewApplicationFormRecordCommand command) {
    return preview(form, command, null, false, null);
  }

  private ApplicationFormRecordPreviewView preview(
      PublishedApplicationForm form,
      PreviewApplicationFormRecordCommand command,
      RelatedRecordScope relatedScope,
      boolean enforceCrossRecord,
      @Nullable Set<String> prefilledServerFields) {
    if (command == null) {
      throw invalid("Record preview command is required");
    }
    resolver.requireAction(form, command.recordId() == null ? "records.create" : "records.edit");
    ApplicationFormRuntimeIdentity.requireCurrent(
        command.runtime(), form.formId(), form.formVersion());
    try {
      var validationContext = contexts.forResourceValidation(form.resourceCode());
      var current =
          command.recordId() == null
              ? null
              : details.enrich(
                  form,
                  validationContext,
                  queries.validationView(form, command.recordId(), validationContext));
      if (current != null && current.version() != command.expectedVersion()) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_CONFLICT, "Record changed before preview");
      }
      var existing = current == null ? Map.<String, Object>of() : current.values();
      var state = current == null ? null : current.state();
      FormDynamicDefaults.FillResult fill;
      if (current != null) {
        fill = new FormDynamicDefaults.FillResult(command.values(), Set.of());
      } else if (prefilledServerFields != null) {
        fill = new FormDynamicDefaults.FillResult(command.values(), prefilledServerFields);
      } else {
        fill =
            FormDynamicDefaults.fillForCreate(
                form.document(),
                command.values(),
                actorIdOf(validationContext),
                organizationIdOf(validationContext));
        if (referenceAutoSelect != null) {
          fill =
              referenceAutoSelect.resolveForCreate(
                  form, command.values(), fill, validationContext, false);
        }
      }
      var effectiveValues = fill.values();
      var serverFilled = fill.serverFilled();
      var referenceMappings = command.referenceMappings();
      if (current == null && automatedMappings != null && !serverFilled.isEmpty()) {
        var supplemented =
            automatedMappings.supplementForAutoFilled(
                form, effectiveValues, serverFilled, referenceMappings);
        effectiveValues = supplemented.values();
        referenceMappings = supplemented.referenceMappings();
      }
      var parentValues = details.parentValues(form, effectiveValues);
      final var values =
          payloads.compile(
              form.document(),
              existing,
              parentValues,
              state,
              command.state(),
              FormRecordValueProviders.forRow(
                  form.document(), null, null, referenceMappings, serverFilled));
      details.validate(
          form,
          existing,
          effectiveValues,
          state,
          command.state(),
          referenceMappings,
          serverFilled);
      if (current == null) {
        invariants.create(form, parentValues, command.state(), referenceMappings, serverFilled);
      } else {
        invariants.update(
            form,
            validationContext,
            current.id(),
            current.version(),
            parentValues,
            command.state(),
            referenceMappings);
      }
      if (enforceCrossRecord && crossRecordValidator != null) {
        crossRecordValidator.validate(
            form,
            current == null ? null : current.id(),
            existing,
            effectiveValues,
            state,
            command.state());
      }
      org.simplepoint.plugin.dna.runtime.api.record.RecordMutation mutation =
          current == null
              ? new org.simplepoint.plugin.dna.runtime.api.record.RecordCreateMutation(
                  "parent", values)
              : new org.simplepoint.plugin.dna.runtime.api.record.RecordUpdateMutation(
                  "parent", current.id(), current.version(), values);
      // Preview never creates a durable operation. Keep its ephemeral identity separate from
      // save/submit retries.
      var intent =
          details.intent(
              form,
              mutation,
              "preview:" + java.util.UUID.randomUUID(),
              effectiveValues,
              command.state());
      if (referenceMappings != null) {
        var mapped = FormReferenceMappedIntent.bind(form, intent, relatedScope, referenceMappings);
        return details.previewMapped(form, mappingAuthority.forWrite(form, mapped), mapped);
      }
      return details.preview(form, contexts.forForm(form), intent);
    } catch (DnaRuntimeException failure) {
      throw FormRecordFailures.fromDna(failure);
    } catch (IllegalArgumentException failure) {
      throw invalid("Record preview command is invalid", failure);
    }
  }

  /** Preflight uses the same current record and validation rules as the eventual captured write. */
  Map<String, Object> previewSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command) {
    return previewSubmission(form, command, null);
  }

  Map<String, Object> previewSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      RelatedRecordScope relatedScope) {
    return previewSubmission(form, command, relatedScope, null);
  }

  Map<String, Object> previewSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      RelatedRecordScope relatedScope,
      @Nullable Set<String> prefilledServerFields) {
    if (command.referenceMappings() != null
        || form.document().relations().stream().anyMatch(relation -> !relation.mappings().isEmpty())
        || FormCalculationCompiler.hasCalculations(form.document())) {
      return preview(
              form,
              new PreviewApplicationFormRecordCommand(
                  command.runtime(),
                  command.recordId(),
                  command.expectedVersion(),
                  FormRecordState.SUBMITTED,
                  command.values(),
                  command.referenceMappings()),
              relatedScope,
              true,
              prefilledServerFields)
          .values();
    }
    resolver.requireAction(form, command.recordId() == null ? "records.create" : "records.edit");
    ApplicationFormRuntimeIdentity.requireCurrent(
        command.runtime(), form.formId(), form.formVersion());
    var context = contexts.forResourceValidation(form.resourceCode());
    ApplicationFormRecordView current =
        command.recordId() == null
            ? null
            : details.enrich(
                form,
                context,
                queries.validationView(form, command.recordId(), context));
    if (current != null && current.version() != command.expectedVersion()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_CONFLICT, "Record changed before submission");
    }
    var existing = current == null ? Map.<String, Object>of() : current.values();
    var state = current == null ? null : current.state();
    FormDynamicDefaults.FillResult fill;
    if (current != null) {
      fill = new FormDynamicDefaults.FillResult(command.values(), Set.of());
    } else if (prefilledServerFields != null) {
      fill = new FormDynamicDefaults.FillResult(command.values(), prefilledServerFields);
    } else {
      fill =
          FormDynamicDefaults.fillForCreate(
              form.document(),
              command.values(),
              actorIdOf(context),
              organizationIdOf(context));
      if (referenceAutoSelect != null) {
        fill = referenceAutoSelect.resolveForCreate(form, command.values(), fill, context, false);
      }
    }
    var effectiveValues = fill.values();
    var serverFilled = fill.serverFilled();
    details.validate(form, existing, effectiveValues, state, FormRecordState.SUBMITTED, null, serverFilled);
    var validated =
        payloads.validatedValues(
            form.document(),
            existing,
            details.parentValues(form, effectiveValues),
            state,
            FormRecordState.SUBMITTED,
            FormRecordValueProviders.forRow(form.document(), null, null, null, serverFilled));
    if (crossRecordValidator != null) {
      crossRecordValidator.validate(
          form,
          current == null ? null : current.id(),
          existing,
          effectiveValues,
          state,
          FormRecordState.SUBMITTED);
    }
    return validated;
  }

  private static String actorIdOf(@Nullable DnaInvocationContext context) {
    return context == null ? null : context.actorId();
  }

  private static String organizationIdOf(@Nullable DnaInvocationContext context) {
    return context == null ? null : context.organizationId();
  }

  private static ApplicationFormException invalid(String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message);
  }

  private static ApplicationFormException invalid(String message, RuntimeException cause) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message, cause);
  }
}
