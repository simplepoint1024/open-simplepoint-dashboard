package org.simplepoint.plugin.app.form.service;

import static org.simplepoint.plugin.app.form.service.FormRecordProjection.mapping;
import static org.simplepoint.plugin.app.form.service.FormRecordProjection.schema;
import static org.simplepoint.plugin.app.form.service.FormRecordProjection.view;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordMutationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPreviewView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.DeleteApplicationFormRecordsCommand;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.PreviewApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormRecordService;
import org.simplepoint.plugin.app.form.service.FormRecordProjection.FieldMapping;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.MappedOwnedRecordCommand;
import org.simplepoint.plugin.dna.runtime.api.record.OwnedRecordCommand;
import org.simplepoint.plugin.dna.runtime.api.record.OwnedRecordDeleteTransaction;
import org.simplepoint.plugin.dna.runtime.api.record.RecordCommandResult;
import org.simplepoint.plugin.dna.runtime.api.record.RecordCreateCommand;
import org.simplepoint.plugin.dna.runtime.api.record.RecordDeleteCommand;
import org.simplepoint.plugin.dna.runtime.api.record.RecordDeleteMutation;
import org.simplepoint.plugin.dna.runtime.api.record.RecordMutation;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPageQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordTransactionCommand;
import org.simplepoint.plugin.dna.runtime.api.record.RecordUpdateCommand;
import org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Executes page-bound form record operations through the narrow DNA contract. */
@Service
public class ApplicationFormRecordServiceImpl implements ApplicationFormRecordService {

  private final PublishedApplicationFormResolver resolver;
  private final FormRecordPayloadCompiler payloads;
  private final DnaFormRuntimeService dna;
  private final DnaInvocationContextFactory contexts;
  private final FormRecordInvariantValidator invariants;
  private final FormDetailRecordCoordinator details;
  private final FormRecordQueries queries;
  private final FormRecordPreview previews;
  private final FormRecordReadAuthority readAuthority;
  private final FormReferenceMappingAuthority mappingAuthority;
  private final @Nullable FormRecordAutomationDispatcher automation;
  private final @Nullable FormCrossRecordConstraintValidator crossRecordValidator;
  private final @Nullable FormRoleValueValidator roleValidator;
  private final @Nullable FormScheduleExecutor scheduleExecutor;
  private final @Nullable FormReferenceAutoSelect referenceAutoSelect;
  private final @Nullable FormAutomatedReferenceMappingResolver automatedMappings;
  private final @Nullable FormInvoiceLifecycleCoordinator invoiceCoordinator;

  /** Creates the runtime record facade. */
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority) {
    this(
        resolver,
        payloads,
        dna,
        contexts,
        invariants,
        details,
        queries,
        previews,
        readAuthority,
        mappingAuthority,
        null,
        null);
  }

  /** Creates the runtime record facade with record-lifecycle automation dispatch. */
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority,
      @Nullable final FormRecordAutomationDispatcher automation) {
    this(
        resolver,
        payloads,
        dna,
        contexts,
        invariants,
        details,
        queries,
        previews,
        readAuthority,
        mappingAuthority,
        automation,
        null);
  }

  /** Creates the runtime record facade with record automation and cross-record validation. */
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority,
      @Nullable final FormRecordAutomationDispatcher automation,
      @Nullable final FormCrossRecordConstraintValidator crossRecordValidator) {
    this(
        resolver,
        payloads,
        dna,
        contexts,
        invariants,
        details,
        queries,
        previews,
        readAuthority,
        mappingAuthority,
        automation,
        crossRecordValidator,
        null);
  }

  /** Creates the runtime record facade with record automation, cross-record, and role validation. */
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority,
      @Nullable final FormRecordAutomationDispatcher automation,
      @Nullable final FormCrossRecordConstraintValidator crossRecordValidator,
      @Nullable final FormRoleValueValidator roleValidator) {
    this(
        resolver,
        payloads,
        dna,
        contexts,
        invariants,
        details,
        queries,
        previews,
        readAuthority,
        mappingAuthority,
        automation,
        crossRecordValidator,
        roleValidator,
        null);
  }

  /** Creates the runtime record facade with automation, cross-record, role, and schedule hooks. */
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority,
      @Nullable final FormRecordAutomationDispatcher automation,
      @Nullable final FormCrossRecordConstraintValidator crossRecordValidator,
      @Nullable final FormRoleValueValidator roleValidator,
      @Nullable final FormScheduleExecutor scheduleExecutor) {
    this(
        resolver,
        payloads,
        dna,
        contexts,
        invariants,
        details,
        queries,
        previews,
        readAuthority,
        mappingAuthority,
        automation,
        crossRecordValidator,
        roleValidator,
        scheduleExecutor,
        null);
  }

  /** Creates the runtime record facade with optional unique-reference create auto-fill. */
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority,
      @Nullable final FormRecordAutomationDispatcher automation,
      @Nullable final FormCrossRecordConstraintValidator crossRecordValidator,
      @Nullable final FormRoleValueValidator roleValidator,
      @Nullable final FormScheduleExecutor scheduleExecutor,
      @Nullable final FormReferenceAutoSelect referenceAutoSelect) {
    this(
        resolver,
        payloads,
        dna,
        contexts,
        invariants,
        details,
        queries,
        previews,
        readAuthority,
        mappingAuthority,
        automation,
        crossRecordValidator,
        roleValidator,
        scheduleExecutor,
        referenceAutoSelect,
        null);
  }

  /** Creates the runtime record facade with all optional extension hooks. */
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority,
      @Nullable final FormRecordAutomationDispatcher automation,
      @Nullable final FormCrossRecordConstraintValidator crossRecordValidator,
      @Nullable final FormRoleValueValidator roleValidator,
      @Nullable final FormScheduleExecutor scheduleExecutor,
      @Nullable final FormReferenceAutoSelect referenceAutoSelect,
      @Nullable final FormAutomatedReferenceMappingResolver automatedMappings) {
    this(
        resolver,
        payloads,
        dna,
        contexts,
        invariants,
        details,
        queries,
        previews,
        readAuthority,
        mappingAuthority,
        automation,
        crossRecordValidator,
        roleValidator,
        scheduleExecutor,
        referenceAutoSelect,
        automatedMappings,
        null);
  }

  /** Creates the runtime record facade with all optional extension and plugin lifecycle hooks. */
  @Autowired
  public ApplicationFormRecordServiceImpl(
      final PublishedApplicationFormResolver resolver,
      final FormRecordPayloadCompiler payloads,
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRecordInvariantValidator invariants,
      final FormDetailRecordCoordinator details,
      final FormRecordQueries queries,
      final FormRecordPreview previews,
      final FormRecordReadAuthority readAuthority,
      final FormReferenceMappingAuthority mappingAuthority,
      @Autowired(required = false) @Nullable final FormRecordAutomationDispatcher automation,
      @Autowired(required = false) @Nullable
          final FormCrossRecordConstraintValidator crossRecordValidator,
      @Autowired(required = false) @Nullable final FormRoleValueValidator roleValidator,
      @Autowired(required = false) @Nullable final FormScheduleExecutor scheduleExecutor,
      @Autowired(required = false) @Nullable final FormReferenceAutoSelect referenceAutoSelect,
      @Autowired(required = false) @Nullable
          final FormAutomatedReferenceMappingResolver automatedMappings,
      @Autowired(required = false) @Nullable
          final FormInvoiceLifecycleCoordinator invoiceCoordinator) {
    this.resolver = resolver;
    this.payloads = payloads;
    this.dna = dna;
    this.contexts = contexts;
    this.invariants = invariants;
    this.details = details;
    this.queries = queries;
    this.previews = previews;
    this.readAuthority = readAuthority;
    this.mappingAuthority = mappingAuthority;
    this.automation = automation;
    this.crossRecordValidator = crossRecordValidator;
    this.roleValidator = roleValidator;
    this.scheduleExecutor = scheduleExecutor;
    this.referenceAutoSelect = referenceAutoSelect;
    this.automatedMappings = automatedMappings;
    this.invoiceCoordinator = invoiceCoordinator;
  }

  @Override
  public ApplicationFormRecordPageView page(
      final String applicationId, final String pageId, final ApplicationFormRecordPageQuery query) {
    PublishedApplicationForm form = resolver.resolve(applicationId, pageId);
    return page(form, query);
  }

  ApplicationFormRecordPageView page(
      PublishedApplicationForm form, ApplicationFormRecordPageQuery query) {
    return queries.page(form, query);
  }

  ApplicationFormRecordPageView pageRelated(
      PublishedApplicationForm form,
      ApplicationFormRecordPageQuery query,
      String relationId,
      String targetModelId,
      String targetRecordId) {
    return queries.pageRelated(form, query, relationId, targetModelId, targetRecordId);
  }

  ApplicationFormRecordPageView pageCollection(
      PublishedApplicationForm form,
      ApplicationFormRecordPageQuery query,
      DnaInvocationContext context,
      org.simplepoint.plugin.dna.runtime.api.record.RecordValueCondition condition,
      java.util.function.Function<
              RecordPageQuery, org.simplepoint.plugin.dna.runtime.api.record.RecordPageView>
          select) {
    return queries.pageCollection(form, query, context, condition, select);
  }

  @Override
  public ApplicationFormRecordView get(String applicationId, String pageId, String recordId) {
    return queries.getDecorated(resolver.resolve(applicationId, pageId), recordId);
  }

  ApplicationFormRecordView get(PublishedApplicationForm form, String recordId) {
    return queries.get(form, recordId);
  }

  ApplicationFormRecordView getDecorated(PublishedApplicationForm form, String recordId) {
    return queries.getDecorated(form, recordId);
  }

  @Override
  public ApplicationFormRecordMutationView create(
      final String applicationId,
      final String pageId,
      final CreateApplicationFormRecordCommand command) {
    PublishedApplicationForm form = resolver.resolve(applicationId, pageId);
    return createRecord(form, command, CreateMode.STANDARD, null, null);
  }

  /** Internal submission write against its persisted, server-resolved form version. */
  ApplicationFormRecordView captureCreate(
      final PublishedApplicationForm form, final CreateApplicationFormRecordCommand command) {
    return captureCreate(form, command, null);
  }

  ApplicationFormRecordView captureCreate(
      final PublishedApplicationForm form,
      final CreateApplicationFormRecordCommand command,
      final java.util.List<
              org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements) {
    return createRecord(form, command, CreateMode.SNAPSHOT, requirements, null).currentRecord();
  }

  /** Uses the standard create lifecycle with a server-resolved inverse relation constraint. */
  ApplicationFormRecordMutationView createRelated(
      PublishedApplicationForm form,
      CreateApplicationFormRecordCommand command,
      RelatedRecordScope scope) {
    return createRecord(
        form, command, CreateMode.STANDARD, null, java.util.Objects.requireNonNull(scope));
  }

  private RecordCreateCommand createIntent(
      PublishedApplicationForm form, CreateApplicationFormRecordCommand command) {
    return new RecordCreateCommand(
        form.physicalModelId(),
        schema(form),
        command.idempotencyKey(),
        payloads.project(
            form.document(), details.parentValues(form, command.values()), command.state()),
        form.writeAdmissionVersion());
  }

  /** An imported flat row can be resumed after a lost response without a second business write. */
  boolean imported(
      PublishedApplicationForm form,
      CreateApplicationFormRecordCommand command,
      boolean durableOutcome) {
    try {
      var intent = createIntent(form, command);
      var context = contexts.forWrite(form);
      return durableOutcome
          ? details.findResult(context, ownedCreateIntent(form, command, intent, false, null))
              != null
          : dna.findRecordCreateResult(context, intent) != null;
    } catch (DnaRuntimeException failure) {
      throw FormRecordFailures.fromDna(failure);
    }
  }

  /** Constraint failures on a new import attempt receive a fenced, durable target-side outcome. */
  void importRow(String app, String page, CreateApplicationFormRecordCommand command) {
    createRecord(resolver.resolve(app, page), command, CreateMode.IMPORT, null, null);
  }

  private enum CreateMode {
    STANDARD,
    SNAPSHOT,
    IMPORT
  }

  private record AutoFilledCreateCommand(
      CreateApplicationFormRecordCommand command, java.util.Set<String> serverFilled) {}

  private AutoFilledCreateCommand withAutoFill(
      final PublishedApplicationForm form,
      final CreateApplicationFormRecordCommand command,
      final DnaInvocationContext context,
      final boolean trustedAcceptedSnapshot) {
    FormDynamicDefaults.FillResult filled =
        FormDynamicDefaults.fillForCreate(
            form.document(),
            command.values(),
            context.actorId(),
            context.organizationId(),
            trustedAcceptedSnapshot);
    if (referenceAutoSelect != null) {
      filled =
          referenceAutoSelect.resolveForCreate(
              form, command.values(), filled, context, trustedAcceptedSnapshot);
    }
    var values = filled.values();
    var referenceMappings = command.referenceMappings();
    if (automatedMappings != null && !filled.serverFilled().isEmpty()) {
      var supplemented =
          automatedMappings.supplementForAutoFilled(
              form, values, filled.serverFilled(), referenceMappings);
      values = supplemented.values();
      referenceMappings = supplemented.referenceMappings();
    }
    CreateApplicationFormRecordCommand effective =
        values == command.values() && referenceMappings == command.referenceMappings()
            ? command
            : new CreateApplicationFormRecordCommand(
                command.runtime(),
                command.idempotencyKey(),
                command.state(),
                values,
                referenceMappings);
    return new AutoFilledCreateCommand(effective, filled.serverFilled());
  }

  private OwnedRecordCommand ownedCreateIntent(
      PublishedApplicationForm form,
      CreateApplicationFormRecordCommand command,
      RecordCreateCommand intent,
      boolean snapshot,
      java.util.List<org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements) {
    return details.intent(
        form,
        new org.simplepoint.plugin.dna.runtime.api.record.RecordCreateMutation(
            "parent", intent.values()),
        command.idempotencyKey(),
        command.values(),
        command.state(),
        snapshot,
        requirements);
  }

  private ApplicationFormRecordMutationView createRecord(
      final PublishedApplicationForm form,
      final CreateApplicationFormRecordCommand command,
      final CreateMode mode,
      final java.util.List<
              org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements,
      final RelatedRecordScope relatedScope) {
    resolver.requireAction(form, "records.create");
    if (command == null) {
      throw invalid("Record create command is required");
    }
    ApplicationFormRuntimeIdentity.requireCurrent(
        command.runtime(), form.formId(), form.formVersion());
    try {
      FieldMapping mapping = mapping(form);
      var context = contexts.forWrite(form);
      AutoFilledCreateCommand autoFilled =
          withAutoFill(form, command, context, mode == CreateMode.SNAPSHOT);
      CreateApplicationFormRecordCommand effective = autoFilled.command();
      var serverFilled = autoFilled.serverFilled();
      var intent = createIntent(form, effective);
      var owned =
          effective.referenceMappings() == null
                  && relatedScope == null
                  && mode == CreateMode.STANDARD
                  && form.document().details().isEmpty()
              ? null
              : ownedCreateIntent(form, effective, intent, mode == CreateMode.SNAPSHOT, requirements);
      var mappedIntent =
          effective.referenceMappings() == null
              ? null
              : FormReferenceMappedIntent.bind(
                  form, owned, relatedScope, effective.referenceMappings());
      final var initialIntent = intent;
      final var initialOwned = owned;
      final var initialMapped = mappedIntent;
      Supplier<RecordCommandResult> find =
          () ->
              initialMapped != null
                  ? details.findMappedResult(context, initialMapped)
                  : initialOwned == null
                      ? dna.findRecordCreateResult(context, initialIntent)
                      : details.findResult(context, initialOwned, relatedScope);
      Supplier<RecordCommandResult> execute =
          () ->
              initialMapped != null
                  ? details.executeMapped(
                      mappingAuthority.forWrite(form, initialMapped), initialMapped)
                  : initialOwned == null
                      ? dna.createRecord(context, initialIntent)
                      : details.execute(context, initialOwned, relatedScope);
      RecordCommandResult committed = null;
      try {
        committed = find.get();
      } catch (DnaRuntimeException conflict) {
        if (conflict.errorCode()
                != org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode
                    .RECORD_IDEMPOTENCY_CONFLICT
            || invoiceCoordinator == null
            || !FormInvoiceLifecycleCoordinator.hasInvoicePayload(
                form.document(), effective.state(), effective.values())) {
          throw conflict;
        }
        var replayed =
            invoiceCoordinator.reserveBeforeSubmit(
                form,
                context.actorId(),
                null,
                effective.idempotencyKey(),
                effective.state(),
                effective.values());
        try {
          if (!replayed.hasReservations() || replayed.effectiveValues() == effective.values()) {
            throw conflict;
          }
          effective =
              new CreateApplicationFormRecordCommand(
                  effective.runtime(),
                  effective.idempotencyKey(),
                  effective.state(),
                  replayed.effectiveValues(),
                  effective.referenceMappings());
          intent = createIntent(form, effective);
          owned =
              effective.referenceMappings() == null
                      && relatedScope == null
                      && mode == CreateMode.STANDARD
                      && form.document().details().isEmpty()
                  ? null
                  : ownedCreateIntent(
                      form, effective, intent, mode == CreateMode.SNAPSHOT, requirements);
          mappedIntent =
              effective.referenceMappings() == null
                  ? null
                  : FormReferenceMappedIntent.bind(
                      form, owned, relatedScope, effective.referenceMappings());
          committed =
              mappedIntent != null
                  ? details.findMappedResult(context, mappedIntent)
                  : owned == null
                      ? dna.findRecordCreateResult(context, intent)
                      : details.findResult(context, owned, relatedScope);
          if (committed == null) {
            throw conflict;
          }
        } catch (RuntimeException recoveryFailure) {
          invoiceCoordinator.compensateNewlyReserved(replayed);
          throw recoveryFailure;
        }
      }
      if (committed != null) {
        return mutationView(
            form, mapping, context, committed, effective.state(), owned, relatedScope, mappedIntent);
      }
      FormInvoiceLifecycleCoordinator.ReservationContext invoiceReservation = null;
      try {
        payloads.compile(
            form.document(),
            Map.of(),
            details.parentValues(form, effective.values()),
            null,
            effective.state(),
            FormRecordValueProviders.forRow(
                form.document(), null, null, effective.referenceMappings(), serverFilled));
        details.validate(
            form,
            Map.of(),
            effective.values(),
            null,
            effective.state(),
            effective.referenceMappings(),
            serverFilled);
        invariants.create(
            form,
            details.parentValues(form, effective.values()),
            effective.state(),
            effective.referenceMappings(),
            serverFilled);
        if (crossRecordValidator != null) {
          crossRecordValidator.validate(
              form, null, Map.of(), effective.values(), null, effective.state());
        }
        if (roleValidator != null) {
          roleValidator.validate(form, effective.values());
        }
        if (invoiceCoordinator != null) {
          invoiceReservation =
              invoiceCoordinator.reserveBeforeSubmit(
                  form,
                  context.actorId(),
                  null,
                  effective.idempotencyKey(),
                  effective.state(),
                  effective.values());
          if (invoiceReservation.hasReservations()
              && invoiceReservation.effectiveValues() != effective.values()) {
            effective =
                new CreateApplicationFormRecordCommand(
                    effective.runtime(),
                    effective.idempotencyKey(),
                    effective.state(),
                    invoiceReservation.effectiveValues(),
                    effective.referenceMappings());
            // Re-validate aggregate constraints against server-authoritative invoice totals so
            // direct API calls cannot bypass constraints by omitting auto-filled invoice fields.
            if (!form.document().constraints().isEmpty()) {
              details.validate(
                  form,
                  Map.of(),
                  effective.values(),
                  null,
                  effective.state(),
                  effective.referenceMappings(),
                  serverFilled);
            }
            intent = createIntent(form, effective);
            owned =
                effective.referenceMappings() == null
                        && relatedScope == null
                        && mode == CreateMode.STANDARD
                        && form.document().details().isEmpty()
                    ? null
                    : ownedCreateIntent(
                        form, effective, intent, mode == CreateMode.SNAPSHOT, requirements);
            mappedIntent =
                effective.referenceMappings() == null
                    ? null
                    : FormReferenceMappedIntent.bind(
                        form, owned, relatedScope, effective.referenceMappings());
            final var patchedIntent = intent;
            final var patchedOwned = owned;
            final var patchedMapped = mappedIntent;
            find =
                () ->
                    patchedMapped != null
                        ? details.findMappedResult(context, patchedMapped)
                        : patchedOwned == null
                            ? dna.findRecordCreateResult(context, patchedIntent)
                            : details.findResult(context, patchedOwned, relatedScope);
            execute =
                () ->
                    patchedMapped != null
                        ? details.executeMapped(
                            mappingAuthority.forWrite(form, patchedMapped), patchedMapped)
                        : patchedOwned == null
                            ? dna.createRecord(context, patchedIntent)
                            : details.execute(context, patchedOwned, relatedScope);
          }
        }
        var created =
            mutationView(
                form,
                mapping,
                context,
                execute.get(),
                effective.state(),
                owned,
                relatedScope,
                mappedIntent);
        if (invoiceCoordinator != null) {
          invoiceCoordinator.bindAfterCommit(
              form,
              context.actorId(),
              created.recordId(),
              created.currentRecord() == null ? effective.values() : created.currentRecord().values(),
              invoiceReservation);
        }
        if (mode == CreateMode.STANDARD && automation != null) {
          automation.dispatch(form, created.currentRecord(), TriggerKind.RECORD_CREATED);
          if (effective.state() == FormRecordState.SUBMITTED) {
            automation.dispatch(form, created.currentRecord(), TriggerKind.RECORD_SUBMITTED);
          }
        }
        return created;
      } catch (RuntimeException failure) {
        RecordCommandResult recovered;
        try {
          recovered = recoverResult(find, failure);
        } catch (RuntimeException recoveryFailure) {
          if (invoiceCoordinator != null && invoiceReservation != null) {
            if (recoveryFailure instanceof DnaRuntimeException dnaEx
                && dnaEx.errorCode() == DnaRuntimeErrorCode.RECORD_IDEMPOTENCY_CONFLICT) {
              invoiceCoordinator.compensateNewlyReserved(invoiceReservation);
            } else {
              invoiceCoordinator.compensateRelease(invoiceReservation);
            }
          }
          throw recoveryFailure;
        }
        if (recovered != null) {
          var recoveredView =
              mutationView(
                  form,
                  mapping,
                  context,
                  recovered,
                  command.state(),
                  owned,
                  relatedScope,
                  mappedIntent);
          if (invoiceCoordinator != null) {
            invoiceCoordinator.bindAfterCommit(
                form,
                context.actorId(),
                recoveredView.recordId(),
                recoveredView.currentRecord() == null
                    ? effective.values()
                    : recoveredView.currentRecord().values(),
                invoiceReservation);
          }
          return recoveredView;
        }
        if (invoiceCoordinator != null && invoiceReservation != null) {
          invoiceCoordinator.compensateRelease(invoiceReservation);
        }
        throw failure;
      }
    } catch (DnaRuntimeException exception) {
      throw FormRecordFailures.fromDna(exception);
    } catch (IllegalArgumentException exception) {
      throw invalid("Record create command is invalid", exception);
    }
  }

  @Override
  public ApplicationFormRecordMutationView update(
      final String applicationId,
      final String pageId,
      final String recordId,
      final UpdateApplicationFormRecordCommand command) {
    PublishedApplicationForm form = resolver.resolve(applicationId, pageId);
    return updateRecord(form, recordId, command, false, null, null);
  }

  /** Internal update preserving record-lifecycle cascade depth for related writebacks. */
  ApplicationFormRecordMutationView updateInternal(
      final PublishedApplicationForm form,
      final String recordId,
      final UpdateApplicationFormRecordCommand command) {
    return updateRecord(form, recordId, command, false, null, null);
  }

  /**
   * Validates field constraints for a prospective related-writeback patch before mutating a
   * multi-record batch so constraint failures (such as negative inventory) fail cleanly upfront.
   */
  void validateRelatedWritebackMutation(
      final PublishedApplicationForm form,
      final ApplicationFormRecordView current,
      final Map<String, Object> patchValues,
      final org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingIntent
          referenceMappings) {
    payloads.compile(
        form.document(),
        current.values(),
        details.parentValues(form, patchValues),
        current.state(),
        current.state(),
        FormRecordValueProviders.forRow(form.document(), null, null, referenceMappings));
    details.validate(
        form, current.values(), patchValues, current.state(), current.state(), referenceMappings);
    if (previews != null) {
      previews.preview(
          form,
          new PreviewApplicationFormRecordCommand(
              new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
              current.id(),
              current.version(),
              current.state(),
              patchValues,
              referenceMappings));
    }
  }

  /** Computes recalculated prospective target values without writing, for post-write transitions. */
  Map<String, Object> previewTargetValues(
      final PublishedApplicationForm form,
      final ApplicationFormRecordView current,
      final Map<String, Object> patchValues,
      final org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingIntent
          referenceMappings) {
    if (previews == null) {
      return null;
    }
    return previews
        .preview(
            form,
            new PreviewApplicationFormRecordCommand(
                new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
                current.id(),
                current.version(),
                current.state(),
                patchValues,
                referenceMappings))
        .values();
  }

  /** Internal submission update against its persisted, server-resolved form version. */
  ApplicationFormRecordView captureUpdate(
      final PublishedApplicationForm form,
      final String recordId,
      final UpdateApplicationFormRecordCommand command) {
    return captureUpdate(form, recordId, command, null);
  }

  ApplicationFormRecordView captureUpdate(
      final PublishedApplicationForm form,
      final String recordId,
      final UpdateApplicationFormRecordCommand command,
      final java.util.List<
              org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements) {
    return updateRecord(form, recordId, command, true, requirements, null).currentRecord();
  }

  /** Captures one accepted relation-scoped submission through the same immutable receipt path. */
  ApplicationFormRecordView captureRelatedUpdate(
      PublishedApplicationForm form,
      String recordId,
      UpdateApplicationFormRecordCommand command,
      java.util.List<org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements,
      RelatedRecordScope scope) {
    return updateRecord(
            form, recordId, command, true, requirements, java.util.Objects.requireNonNull(scope))
        .currentRecord();
  }

  /** Retains validation, exact receipt recovery and current write policies for inverse edits. */
  ApplicationFormRecordMutationView updateRelated(
      PublishedApplicationForm form,
      String recordId,
      UpdateApplicationFormRecordCommand command,
      RelatedRecordScope scope) {
    return updateRecord(
        form, recordId, command, false, null, java.util.Objects.requireNonNull(scope));
  }

  private ApplicationFormRecordMutationView updateRecord(
      final PublishedApplicationForm form,
      final String recordId,
      final UpdateApplicationFormRecordCommand command,
      final boolean captureSnapshot,
      final java.util.List<
              org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement>
          requirements,
      final RelatedRecordScope relatedScope) {
    resolver.requireAction(form, "records.edit");
    if (command == null) {
      throw invalid("Record update command is required");
    }
    ApplicationFormRuntimeIdentity.requireCurrent(
        command.runtime(), form.formId(), form.formVersion());
    try {
      FieldMapping mapping = mapping(form);
      var context = contexts.forWrite(form);
      requireOperationKey(command.idempotencyKey());
      RecordUpdateCommand intent =
          new RecordUpdateCommand(
              form.physicalModelId(),
              schema(form),
              recordId,
              command.expectedVersion(),
              payloads.project(
                  form.document(), details.parentValues(form, command.values()), command.state()),
              command.idempotencyKey(),
              form.writeAdmissionVersion());
      var owned =
          command.referenceMappings() == null
                  && relatedScope == null
                  && !captureSnapshot
                  && form.document().details().isEmpty()
              ? null
              : details.intent(
                  form,
                  new org.simplepoint.plugin.dna.runtime.api.record.RecordUpdateMutation(
                      "parent", recordId, command.expectedVersion(), intent.values()),
                  command.idempotencyKey(),
                  command.values(),
                  command.state(),
                  captureSnapshot,
                  requirements);
      var mappedIntent =
          command.referenceMappings() == null
              ? null
              : FormReferenceMappedIntent.bind(
                  form, owned, relatedScope, command.referenceMappings());
      final var initialIntent = intent;
      final var initialOwned = owned;
      final var initialMapped = mappedIntent;
      Supplier<RecordCommandResult> find =
          () ->
              initialMapped != null
                  ? details.findMappedResult(context, initialMapped)
                  : initialOwned == null
                      ? dna.findRecordUpdateResult(context, initialIntent)
                      : details.findResult(context, initialOwned, relatedScope);
      Supplier<RecordCommandResult> execute =
          () ->
              initialMapped != null
                  ? details.executeMapped(
                      mappingAuthority.forWrite(form, initialMapped), initialMapped)
                  : initialOwned == null
                      ? dna.updateRecord(context, initialIntent)
                      : details.execute(context, initialOwned, relatedScope);
      RecordCommandResult committed = null;
      try {
        committed = find.get();
      } catch (DnaRuntimeException conflict) {
        if (conflict.errorCode()
                != org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode
                    .RECORD_IDEMPOTENCY_CONFLICT
            || invoiceCoordinator == null
            || !FormInvoiceLifecycleCoordinator.hasInvoicePayload(
                form.document(), command.state(), command.values())) {
          throw conflict;
        }
        var replayed =
            invoiceCoordinator.reserveBeforeSubmit(
                form,
                context.actorId(),
                recordId,
                command.idempotencyKey(),
                command.state(),
                command.values());
        try {
          if (!replayed.hasReservations() || replayed.effectiveValues() == command.values()) {
            throw conflict;
          }
          var patchedValues = replayed.effectiveValues();
          intent =
              new RecordUpdateCommand(
                  form.physicalModelId(),
                  schema(form),
                  recordId,
                  command.expectedVersion(),
                  payloads.project(
                      form.document(),
                      details.parentValues(form, patchedValues),
                      command.state()),
                  command.idempotencyKey(),
                  form.writeAdmissionVersion());
          owned =
              command.referenceMappings() == null
                      && relatedScope == null
                      && !captureSnapshot
                      && form.document().details().isEmpty()
                  ? null
                  : details.intent(
                      form,
                      new org.simplepoint.plugin.dna.runtime.api.record.RecordUpdateMutation(
                          "parent", recordId, command.expectedVersion(), intent.values()),
                      command.idempotencyKey(),
                      patchedValues,
                      command.state(),
                      captureSnapshot,
                      requirements);
          mappedIntent =
              command.referenceMappings() == null
                  ? null
                  : FormReferenceMappedIntent.bind(
                      form, owned, relatedScope, command.referenceMappings());
          committed =
              mappedIntent != null
                  ? details.findMappedResult(context, mappedIntent)
                  : owned == null
                      ? dna.findRecordUpdateResult(context, intent)
                      : details.findResult(context, owned, relatedScope);
          if (committed == null) {
            throw conflict;
          }
        } catch (RuntimeException recoveryFailure) {
          invoiceCoordinator.compensateNewlyReserved(replayed);
          throw recoveryFailure;
        }
      }
      if (committed != null) {
        return mutationView(
            form, mapping, context, committed, command.state(), owned, relatedScope, mappedIntent);
      }
      FormInvoiceLifecycleCoordinator.ReservationContext invoiceReservation = null;
      try {
        var validationContext = contexts.forResourceValidation(form.resourceCode());
        ApplicationFormRecordView current =
            details.enrich(
                form,
                validationContext,
                view(queries.loadRecord(form, mapping, recordId, validationContext), mapping));
        if (current.version() != command.expectedVersion()) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_CONFLICT,
              "Record version does not match the edit intent");
        }
        payloads.compile(
            form.document(),
            current.values(),
            details.parentValues(form, command.values()),
            current.state(),
            command.state(),
            FormRecordValueProviders.forRow(
                form.document(), null, null, command.referenceMappings()));
        Map<String, Object> preReconcileCurrentValues =
            invoiceCoordinator == null
                ? current.values()
                : invoiceCoordinator.stripStaleAutoFillTargetsForUpdate(
                    form.document(), current.values(), command.values(), command.state());
        details.validate(
            form,
            preReconcileCurrentValues,
            command.values(),
            current.state(),
            command.state(),
            command.referenceMappings());
        invariants.update(
            form,
            validationContext,
            recordId,
            command.expectedVersion(),
            details.parentValues(form, command.values()),
            command.state(),
            command.referenceMappings());
        if (crossRecordValidator != null) {
          crossRecordValidator.validate(
              form, recordId, current.values(), command.values(), current.state(), command.state());
        }
        if (roleValidator != null) {
          roleValidator.validate(form, command.values());
        }
        if (invoiceCoordinator != null) {
          invoiceReservation =
              invoiceCoordinator.reconcileBeforeUpdate(
                  form,
                  context.actorId(),
                  recordId,
                  command.idempotencyKey(),
                  current.state(),
                  command.state(),
                  current.values(),
                  command.values());
          if (invoiceReservation.hasReservations()
              && invoiceReservation.effectiveValues() != command.values()) {
            var patchedValues = invoiceReservation.effectiveValues();
            if (!form.document().constraints().isEmpty()) {
              details.validate(
                  form,
                  current.values(),
                  patchedValues,
                  current.state(),
                  command.state(),
                  command.referenceMappings());
            }
            intent =
                new RecordUpdateCommand(
                    form.physicalModelId(),
                    schema(form),
                    recordId,
                    command.expectedVersion(),
                    payloads.project(
                        form.document(),
                        details.parentValues(form, patchedValues),
                        command.state()),
                    command.idempotencyKey(),
                    form.writeAdmissionVersion());
            owned =
                command.referenceMappings() == null
                        && relatedScope == null
                        && !captureSnapshot
                        && form.document().details().isEmpty()
                    ? null
                    : details.intent(
                        form,
                        new org.simplepoint.plugin.dna.runtime.api.record.RecordUpdateMutation(
                            "parent", recordId, command.expectedVersion(), intent.values()),
                        command.idempotencyKey(),
                        patchedValues,
                        command.state(),
                        captureSnapshot,
                        requirements);
            mappedIntent =
                command.referenceMappings() == null
                    ? null
                    : FormReferenceMappedIntent.bind(
                        form, owned, relatedScope, command.referenceMappings());
            final var patchedIntent = intent;
            final var patchedOwned = owned;
            final var patchedMapped = mappedIntent;
            find =
                () ->
                    patchedMapped != null
                        ? details.findMappedResult(context, patchedMapped)
                        : patchedOwned == null
                            ? dna.findRecordUpdateResult(context, patchedIntent)
                            : details.findResult(context, patchedOwned, relatedScope);
            execute =
                () ->
                    patchedMapped != null
                        ? details.executeMapped(
                            mappingAuthority.forWrite(form, patchedMapped), patchedMapped)
                        : patchedOwned == null
                            ? dna.updateRecord(context, patchedIntent)
                            : details.execute(context, patchedOwned, relatedScope);
          }
        }
        var updated =
            mutationView(
                form,
                mapping,
                context,
                execute.get(),
                command.state(),
                owned,
                relatedScope,
                mappedIntent);
        if (invoiceCoordinator != null) {
          invoiceCoordinator.bindAfterCommit(
              form,
              context.actorId(),
              updated.recordId(),
              updated.currentRecord() == null ? command.values() : updated.currentRecord().values(),
              invoiceReservation);
        }
        if (!captureSnapshot && automation != null) {
          automation.dispatchUpdated(form, current, updated.currentRecord());
          if (current.state() != FormRecordState.SUBMITTED
              && command.state() == FormRecordState.SUBMITTED) {
            automation.dispatch(form, updated.currentRecord(), TriggerKind.RECORD_SUBMITTED);
          }
        }
        return updated;
      } catch (RuntimeException failure) {
        // A concurrent retry may commit between the first probe and validation/read/write.
        // Only the exact committed receipt can turn that failure into a successful acknowledgement.
        RecordCommandResult recovered;
        try {
          recovered = recoverResult(find, failure);
        } catch (RuntimeException recoveryFailure) {
          if (invoiceCoordinator != null && invoiceReservation != null) {
            invoiceCoordinator.compensateNewlyReserved(invoiceReservation);
          }
          throw recoveryFailure;
        }
        if (recovered != null) {
          var recoveredView =
              mutationView(
                  form,
                  mapping,
                  context,
                  recovered,
                  command.state(),
                  owned,
                  relatedScope,
                  mappedIntent);
          if (invoiceCoordinator != null) {
            invoiceCoordinator.bindAfterCommit(
                form,
                context.actorId(),
                recoveredView.recordId(),
                recoveredView.currentRecord() == null
                    ? command.values()
                    : recoveredView.currentRecord().values(),
                invoiceReservation);
          }
          return recoveredView;
        }
        if (invoiceCoordinator != null && invoiceReservation != null) {
          invoiceCoordinator.compensateNewlyReserved(invoiceReservation);
        }
        throw failure;
      }
    } catch (DnaRuntimeException exception) {
      throw FormRecordFailures.fromDna(exception);
    } catch (IllegalArgumentException exception) {
      throw invalid("Record update command is invalid", exception);
    }
  }

  @Override
  public ApplicationFormRecordPreviewView preview(
      final String applicationId,
      final String pageId,
      final PreviewApplicationFormRecordCommand command) {
    return preview(resolver.resolve(applicationId, pageId), command);
  }

  ApplicationFormRecordPreviewView preview(
      PublishedApplicationForm form, PreviewApplicationFormRecordCommand command) {
    return previews.preview(form, command);
  }

  Map<String, Object> previewSubmission(
      PublishedApplicationForm form, SubmitApplicationFormCommand command) {
    return previews.previewSubmission(form, command);
  }

  Map<String, Object> previewSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      RelatedRecordScope relatedScope) {
    return previews.previewSubmission(form, command, relatedScope);
  }

  Map<String, Object> previewSubmission(
      PublishedApplicationForm form,
      SubmitApplicationFormCommand command,
      RelatedRecordScope relatedScope,
      java.util.Set<String> serverFilled) {
    return previews.previewSubmission(form, command, relatedScope, serverFilled);
  }

  @Override
  public void delete(
      final String applicationId,
      final String pageId,
      final String recordId,
      final long expectedVersion,
      final ApplicationFormRuntimeIdentity runtime,
      final String idempotencyKey) {
    deleteRecord(
        resolver.resolve(applicationId, pageId),
        recordId,
        expectedVersion,
        runtime,
        idempotencyKey,
        null);
  }

  @Override
  public void deleteBatch(
      String applicationId, String pageId, DeleteApplicationFormRecordsCommand command) {
    var form = resolver.resolve(applicationId, pageId);
    resolver.requireAction(form, "records.delete");
    if (command == null
        || command.records() == null
        || command.records().isEmpty()
        || command.records().size() > RecordTransactionCommand.MAX_MUTATIONS) {
      throw invalid("Invalid record selection", null);
    }
    ApplicationFormRuntimeIdentity.requireCurrent(
        command.runtime(), form.formId(), form.formVersion());
    requireOperationKey(command.idempotencyKey());
    try {
      var seen = new HashSet<String>();
      var mutations =
          command.records().stream()
              .<RecordMutation>map(
                  item -> {
                    if (item == null || item.expectedVersion() == null || !seen.add(item.id())) {
                      throw new IllegalArgumentException(
                          "Each record requires a distinct identity and version");
                    }
                    return new RecordDeleteMutation(
                        "delete-" + seen.size(), item.id(), item.expectedVersion());
                  })
              .toList();
      var transaction =
          new RecordTransactionCommand(
              form.physicalModelId(),
              schema(form),
              mutations,
              30_000,
              command.idempotencyKey(),
              form.writeAdmissionVersion());
      var authority = contexts.forForm(form);
      Map<String, List<String>> persistedInvoiceSources =
          collectPersistedInvoiceSources(form, seen);
      if (form.document().details().isEmpty()) {
        dna.executeRecordTransaction(authority, transaction);
      } else {
        var ownedDetails =
            form.document().details().stream()
                .map(detail -> FormDetailRecordCoordinator.reference(form, detail.detailId()))
                .toList();
        dna.deleteOwnedRecords(
            authority, new OwnedRecordDeleteTransaction(transaction, ownedDetails));
      }
      if (scheduleExecutor != null) {
        for (String deletedId : seen) {
          scheduleExecutor.cancelJobsForRecord(form.tenantId(), deletedId, authority.actorId());
        }
      }
      if (invoiceCoordinator != null) {
        for (String deletedId : seen) {
          invoiceCoordinator.releaseOnRecordDelete(
              form,
              authority.actorId(),
              deletedId,
              persistedInvoiceSources.getOrDefault(deletedId, List.of()));
        }
      }
    } catch (DnaRuntimeException failure) {
      throw FormRecordFailures.fromDna(failure);
    } catch (IllegalArgumentException failure) {
      throw invalid("Invalid record selection", failure);
    }
  }

  /** Exact scoped delete receipts remain recoverable after the source record is gone. */
  void deleteRelated(
      PublishedApplicationForm form,
      String recordId,
      long expectedVersion,
      ApplicationFormRuntimeIdentity runtime,
      String idempotencyKey,
      RelatedRecordScope scope) {
    deleteRecord(
        form,
        recordId,
        expectedVersion,
        runtime,
        idempotencyKey,
        java.util.Objects.requireNonNull(scope));
  }

  private void deleteRecord(
      PublishedApplicationForm form,
      String recordId,
      long expectedVersion,
      ApplicationFormRuntimeIdentity runtime,
      String idempotencyKey,
      RelatedRecordScope relatedScope) {
    resolver.requireAction(form, "records.delete");
    ApplicationFormRuntimeIdentity.requireCurrent(runtime, form.formId(), form.formVersion());
    requireOperationKey(idempotencyKey);
    try {
      List<String> persistedInvoiceSources = collectPersistedInvoiceSources(form, recordId);
      if (relatedScope != null || !form.document().details().isEmpty()) {
        var intent =
            details.intent(
                form,
                new org.simplepoint.plugin.dna.runtime.api.record.RecordDeleteMutation(
                    "parent", recordId, expectedVersion),
                idempotencyKey,
                Map.of(),
                FormRecordState.DRAFT);
        var authority = relatedScope == null ? contexts.forForm(form) : contexts.forWrite(form);
        details.execute(authority, intent, relatedScope);
        if (scheduleExecutor != null) {
          scheduleExecutor.cancelJobsForRecord(form.tenantId(), recordId, authority.actorId());
        }
        if (invoiceCoordinator != null) {
          invoiceCoordinator.releaseOnRecordDelete(
              form, authority.actorId(), recordId, persistedInvoiceSources);
        }
        return;
      }
      var authority = contexts.forForm(form);
      dna.deleteRecord(
          authority,
          new RecordDeleteCommand(
              form.physicalModelId(),
              schema(form),
              recordId,
              expectedVersion,
              idempotencyKey,
              form.writeAdmissionVersion()));
      if (scheduleExecutor != null) {
        scheduleExecutor.cancelJobsForRecord(form.tenantId(), recordId, authority.actorId());
      }
      if (invoiceCoordinator != null) {
        invoiceCoordinator.releaseOnRecordDelete(
            form, authority.actorId(), recordId, persistedInvoiceSources);
      }
    } catch (DnaRuntimeException exception) {
      throw FormRecordFailures.fromDna(exception);
    } catch (IllegalArgumentException exception) {
      throw invalid("Record delete command is invalid", exception);
    }
  }

  private Map<String, List<String>> collectPersistedInvoiceSources(
      final PublishedApplicationForm form, final Set<String> recordIds) {
    if (invoiceCoordinator == null
        || recordIds == null
        || recordIds.isEmpty()
        || !FormInvoiceLifecycleCoordinator.hasInvoiceComponent(form.document())) {
      return Map.of();
    }
    Map<String, List<String>> result = new LinkedHashMap<>();
    for (String id : recordIds) {
      List<String> sources = collectPersistedInvoiceSources(form, id);
      if (!sources.isEmpty()) {
        result.put(id, sources);
      }
    }
    return result;
  }

  private List<String> collectPersistedInvoiceSources(
      final PublishedApplicationForm form, final String recordId) {
    if (invoiceCoordinator == null
        || recordId == null
        || recordId.isBlank()
        || !FormInvoiceLifecycleCoordinator.hasInvoiceComponent(form.document())) {
      return List.of();
    }
    try {
      var validationContext = contexts.forResourceValidation(form.resourceCode());
      var mapping = mapping(form);
      var existing = view(queries.loadRecord(form, mapping, recordId, validationContext), mapping);
      if (FormInvoiceLifecycleCoordinator.hasDetailInvoiceComponent(form.document())) {
        existing = details.enrich(form, validationContext, existing);
      }
      return invoiceCoordinator.extractPersistedSourceRecordIds(
          form.document(), existing.values());
    } catch (RuntimeException ignored) {
      return List.of();
    }
  }

  private RecordCommandResult recoverResult(
      final Supplier<RecordCommandResult> lookup, final RuntimeException original) {
    try {
      return lookup.get();
    } catch (DnaRuntimeException failure) {
      if (failure.errorCode() == DnaRuntimeErrorCode.RECORD_ACCESS_DENIED
          || failure.errorCode() == DnaRuntimeErrorCode.RECORD_IDEMPOTENCY_CONFLICT) {
        throw failure;
      }
      original.addSuppressed(failure);
      return null;
    } catch (RuntimeException failure) {
      original.addSuppressed(failure);
      return null;
    }
  }

  private ApplicationFormRecordMutationView mutationView(
      final PublishedApplicationForm form,
      final FieldMapping mapping,
      final DnaInvocationContext context,
      final RecordCommandResult result,
      final FormRecordState state,
      final OwnedRecordCommand owned,
      final RelatedRecordScope relatedScope,
      final MappedOwnedRecordCommand mappedIntent) {
    if (owned != null && owned.snapshot() != null) {
      var authority =
          readAuthority.snapshot(
              form,
              context,
              new org.simplepoint.plugin.dna.runtime.api.record.OwnedRecordHistoryQuery(
                  "1",
                  context.actorId(),
                  form.applicationId(),
                  form.formId(),
                  form.resourceCode(),
                  result.recordId(),
                  result.version(),
                  owned,
                  relatedScope,
                  mappedIntent),
              FormRecordReadAuthority.deadline());
      var snapshot =
          mappedIntent == null
              ? details.snapshot(authority, owned, relatedScope)
              : details.snapshotMapped(authority, mappedIntent);
      if (snapshot == null
          || !result.recordId().equals(snapshot.parent().id())
          || result.version() != snapshot.parent().version()) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_OPERATION_FAILED,
            "The committed submission snapshot is unavailable");
      }
      var captured = details.merge(form, view(snapshot.parent(), mapping), snapshot);
      return new ApplicationFormRecordMutationView(
          result.recordId(), result.version(), state, captured);
    }
    ApplicationFormRecordView current = null;
    try {
      current = queries.readCurrent(form, mapping, result.recordId(), context);
    } catch (ApplicationFormException failure) {
      if (failure.errorCode() != ApplicationFormErrorCode.RECORD_CONFLICT) {
        throw failure;
      }
      // The acknowledgement remains valid when its separately authorized current projection
      // changes.
    } catch (DnaRuntimeException failure) {
      if (failure.errorCode() != DnaRuntimeErrorCode.RECORD_NOT_FOUND
          && failure.errorCode() != DnaRuntimeErrorCode.RECORD_ACCESS_DENIED) {
        throw failure;
      }
      // A later delete or policy change cannot undo the committed acknowledgement.
      // Never substitute request values for a separately authorized current record.
    }
    return new ApplicationFormRecordMutationView(
        result.recordId(), result.version(), state, current);
  }

  private static void requireOperationKey(final String key) {
    if (key == null || !key.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
      throw invalid("A valid record operation idempotency key is required");
    }
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message);
  }

  private static ApplicationFormException invalid(
      final String message, final RuntimeException cause) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message, cause);
  }
}
