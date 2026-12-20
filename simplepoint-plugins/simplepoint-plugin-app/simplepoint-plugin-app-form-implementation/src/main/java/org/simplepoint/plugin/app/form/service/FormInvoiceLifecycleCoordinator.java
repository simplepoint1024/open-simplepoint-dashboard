package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.component.InvoiceComponentContributor;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalJsonValues;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationLineRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BindSourceRecordCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReconcileAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RuleAction;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.simplepoint.security.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Coordinates synchronous invoice quota reservations on low-code form submission (across both
 * parent fields and owned detail-table rows), atomic reconciliation on edits, post-commit source
 * traceability binding, rollback compensation on DNA failure, and idempotent consumption/release
 * upon terminal workflow outcomes (EP-02 {@code FORM_LIFECYCLE_HOOK}).
 */
@Service
public class FormInvoiceLifecycleCoordinator {

  /** Canonical plugin identifier for the flagship Invoice Management plugin. */
  public static final String INVOICE_PLUGIN_ID = "com.simplepoint.invoice";

  private static final Logger LOGGER =
      LoggerFactory.getLogger(FormInvoiceLifecycleCoordinator.class);

  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
  private static final int MAX_KEY_LENGTH = 128;
  private static final String DETAIL_COMPONENT_TYPE = "data.detail";
  private static final List<String> BILL_NO_FIELD_KEYWORDS =
      List.of(
          "billno",
          "claimno",
          "requestno",
          "voucherno",
          "statementno",
          "orderno",
          "applyno",
          "docno",
          "serialno",
          "code");
  private static final List<String> TITLE_FIELD_KEYWORDS =
      List.of("title", "subject", "summary", "purpose", "name", "reason", "description");

  private final @Nullable PluginRegistryPort pluginRegistry;
  private final @Nullable InvoiceAllocationPort invoiceAllocationPort;
  private final ObjectMapper objectMapper;

  /** Creates the invoice lifecycle coordinator with optional plugin and allocation ports. */
  @Autowired
  public FormInvoiceLifecycleCoordinator(
      @Autowired(required = false) @Nullable final PluginRegistryPort pluginRegistry,
      @Autowired(required = false) @Nullable final InvoiceAllocationPort invoiceAllocationPort,
      final ObjectMapper objectMapper) {
    this.pluginRegistry = pluginRegistry;
    this.invoiceAllocationPort = invoiceAllocationPort;
    this.objectMapper = objectMapper;
  }

  /** Returns whether the given form document contains at least one {@code field.invoice} node. */
  public static boolean hasInvoiceComponent(@Nullable final ApplicationFormDocument document) {
    return !collectAllInvoiceComponents(document).isEmpty();
  }

  /**
   * Returns whether the given form document declares at least one {@code field.invoice} node inside
   * an owned {@code data.detail} table.
   */
  public static boolean hasDetailInvoiceComponent(
      @Nullable final ApplicationFormDocument document) {
    return !collectAllInvoiceComponents(document).detailComponents().isEmpty();
  }

  /**
   * Returns true when a submission carries non-null {@code field.invoice} payloads (parent or
   * detail row) that require server-side reservation enrichment on {@link
   * FormRecordState#SUBMITTED}.
   */
  public static boolean hasInvoicePayload(
      @Nullable final ApplicationFormDocument document,
      @Nullable final FormRecordState targetState,
      @Nullable final Map<String, Object> rawValues) {
    if (targetState != FormRecordState.SUBMITTED || rawValues == null || rawValues.isEmpty()) {
      return false;
    }
    CollectedInvoiceComponents collected = collectAllInvoiceComponents(document);
    for (String fieldId : collected.parentComponents().keySet()) {
      if (rawValues.get(fieldId) != null) {
        return true;
      }
    }
    for (Map.Entry<String, Map<String, FormComponentDefinition>> detailEntry :
        collected.detailComponents().entrySet()) {
      List<Map<String, Object>> rows = readDetailRows(rawValues.get(detailEntry.getKey()));
      for (Map<String, Object> row : rows) {
        Map<String, Object> rowValues = readRowValues(row);
        for (String fieldId : detailEntry.getValue().keySet()) {
          if (rowValues.get(fieldId) != null) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * Overlays the authoritative committed {@code field.invoice} snapshot and auto-filled amount
   * target values from an immutable DNA record capture onto the originally submitted payload so
   * historical snapshot verification reproduces the exact committed command fingerprint.
   */
  public static Map<String, Object> mergeCommittedInvoiceValues(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> submittedValues,
      @Nullable final Map<String, Object> committedValues) {
    if (submittedValues == null
        || submittedValues.isEmpty()
        || committedValues == null
        || committedValues.isEmpty()) {
      return submittedValues == null ? Map.of() : submittedValues;
    }
    CollectedInvoiceComponents collected = collectAllInvoiceComponents(document);
    if (collected.isEmpty()) {
      return submittedValues;
    }
    Map<String, Object> merged =
        mergeComponentMap(submittedValues, committedValues, collected.parentComponents());

    for (Map.Entry<String, Map<String, FormComponentDefinition>> detailEntry :
        collected.detailComponents().entrySet()) {
      String detailId = detailEntry.getKey();
      List<Map<String, Object>> subRows = readDetailRows(submittedValues.get(detailId));
      List<Map<String, Object>> comRows = readDetailRows(committedValues.get(detailId));
      if (subRows.isEmpty() || comRows.isEmpty()) {
        continue;
      }
      List<Map<String, Object>> mergedRows = null;
      for (int i = 0; i < subRows.size(); i++) {
        Map<String, Object> subRow = subRows.get(i);
        Map<String, Object> comRow = matchCommittedDetailRow(subRow, comRows, i);
        if (comRow == null) {
          continue;
        }
        Map<String, Object> subRowValues = readRowValues(subRow);
        Map<String, Object> comRowValues = readRowValues(comRow);
        Map<String, Object> mergedRowValues =
            mergeComponentMap(subRowValues, comRowValues, detailEntry.getValue());
        if (mergedRowValues != subRowValues) {
          if (mergedRows == null) {
            mergedRows = cloneDetailRowList(subRows);
          }
          Map<String, Object> clonedRow = new LinkedHashMap<>(mergedRows.get(i));
          clonedRow.put("values", mergedRowValues);
          mergedRows.set(i, clonedRow);
        }
      }
      if (mergedRows != null) {
        if (merged == submittedValues) {
          merged = new LinkedHashMap<>(submittedValues);
        }
        merged.put(detailId, mergedRows);
      }
    }
    return merged;
  }

  private static @Nullable Map<String, Object> matchCommittedDetailRow(
      final Map<String, Object> subRow,
      final List<Map<String, Object>> comRows,
      final int index) {
    String subId = normalizeString(subRow.get("id"));
    if (subId != null) {
      for (Map<String, Object> candidate : comRows) {
        if (subId.equals(normalizeString(candidate.get("id")))) {
          return candidate;
        }
      }
    }
    return index < comRows.size() ? comRows.get(index) : null;
  }

  private static Map<String, Object> mergeComponentMap(
      final Map<String, Object> submittedValues,
      final Map<String, Object> committedValues,
      final Map<String, FormComponentDefinition> invoiceNodes) {
    Map<String, Object> merged = null;
    for (Map.Entry<String, FormComponentDefinition> entry : invoiceNodes.entrySet()) {
      String fieldId = entry.getKey();
      if (submittedValues.get(fieldId) == null) {
        continue;
      }
      FormComponentDefinition node = entry.getValue();
      Object committedSnapshot = committedValues.get(fieldId);
      if (committedSnapshot != null) {
        if (merged == null) {
          merged = new LinkedHashMap<>(submittedValues);
        }
        merged.put(fieldId, committedSnapshot);
      }
      merged =
          copyCommittedTarget(
              merged,
              submittedValues,
              committedValues,
              InvoiceComponentContributor.grossAmountFieldId(node));
      merged =
          copyCommittedTarget(
              merged,
              submittedValues,
              committedValues,
              InvoiceComponentContributor.expenseBookAmountFieldId(node));
      merged =
          copyCommittedTarget(
              merged,
              submittedValues,
              committedValues,
              InvoiceComponentContributor.deductibleTaxFieldId(node));
    }
    return merged == null ? submittedValues : merged;
  }

  private static @Nullable Map<String, Object> copyCommittedTarget(
      @Nullable final Map<String, Object> existingMerged,
      final Map<String, Object> submittedValues,
      final Map<String, Object> committedValues,
      @Nullable final String targetFieldId) {
    if (targetFieldId == null || !committedValues.containsKey(targetFieldId)) {
      return existingMerged;
    }
    Object committedVal = committedValues.get(targetFieldId);
    if (committedVal == null) {
      return existingMerged;
    }
    Map<String, Object> merged =
        existingMerged == null ? new LinkedHashMap<>(submittedValues) : existingMerged;
    merged.put(targetFieldId, committedVal);
    return merged;
  }

  /**
   * Returns a view of {@code currentValues} with stale invoice auto-fill target fields omitted
   * whenever {@code incomingValues} explicitly updates the owning {@code field.invoice} field on a
   * {@link FormRecordState#SUBMITTED} write without explicitly passing those auto-fill fields. This
   * prevents pre-reconcile validation from checking stale prior invoice totals against newly edited
   * amounts before {@link #reconcileBeforeUpdate} refreshes them and re-validates.
   */
  public Map<String, Object> stripStaleAutoFillTargetsForUpdate(
      final ApplicationFormDocument document,
      final Map<String, Object> currentValues,
      final Map<String, Object> incomingValues,
      final FormRecordState targetState) {
    if (targetState != FormRecordState.SUBMITTED
        || currentValues == null
        || currentValues.isEmpty()
        || incomingValues == null
        || incomingValues.isEmpty()) {
      return currentValues;
    }
    CollectedInvoiceComponents collected = collectAllInvoiceComponents(document);
    if (collected.isEmpty()) {
      return currentValues;
    }
    Map<String, Object> sanitized = null;
    for (Map.Entry<String, FormComponentDefinition> entry :
        collected.parentComponents().entrySet()) {
      if (!incomingValues.containsKey(entry.getKey())) {
        continue;
      }
      sanitized =
          stripStaleAutoFillKeys(sanitized, currentValues, incomingValues, entry.getValue());
    }
    return sanitized == null ? currentValues : sanitized;
  }

  private static @Nullable Map<String, Object> stripStaleAutoFillKeys(
      @Nullable final Map<String, Object> existingSanitized,
      final Map<String, Object> currentValues,
      final Map<String, Object> incomingValues,
      final FormComponentDefinition node) {
    Map<String, Object> sanitized = existingSanitized;
    for (String targetId :
        List.of(
            nonNullOrEmpty(InvoiceComponentContributor.grossAmountFieldId(node)),
            nonNullOrEmpty(InvoiceComponentContributor.expenseBookAmountFieldId(node)),
            nonNullOrEmpty(InvoiceComponentContributor.deductibleTaxFieldId(node)))) {
      if (targetId.isEmpty()
          || incomingValues.containsKey(targetId)
          || !currentValues.containsKey(targetId)) {
        continue;
      }
      if (sanitized == null) {
        sanitized = new LinkedHashMap<>(currentValues);
      }
      sanitized.remove(targetId);
    }
    return sanitized;
  }

  private static String nonNullOrEmpty(@Nullable final String value) {
    return value == null ? "" : value;
  }

  /**
   * Synchronously validates plugin activation and reserves invoice allocations (for both parent
   * fields and detail-table rows) when a form record enters {@link FormRecordState#SUBMITTED},
   * enriching record values with the authoritative self-contained invoice snapshot and optional
   * auto-filled amount fields.
   */
  public ReservationContext reserveBeforeSubmit(
      final PublishedApplicationForm form,
      final String actorId,
      @Nullable final String recordId,
      @Nullable final String operationKey,
      final FormRecordState targetState,
      final Map<String, Object> rawValues) {
    if (targetState != FormRecordState.SUBMITTED || rawValues == null || rawValues.isEmpty()) {
      return ReservationContext.none(rawValues);
    }
    CollectedInvoiceComponents collected = collectAllInvoiceComponents(form.document());
    if (collected.isEmpty()) {
      return ReservationContext.none(rawValues);
    }

    Map<String, Object> patched = null;
    List<ReservedHandle> handles = new ArrayList<>();
    final String attemptToken = resolveAttemptToken(operationKey);
    final String effectiveSourceRecordId =
        resolveSourceRecordId(recordId, operationKey, form.formId(), attemptToken);

    // 1. Reserve parent-level field.invoice components.
    for (Map.Entry<String, FormComponentDefinition> entry :
        collected.parentComponents().entrySet()) {
      String fieldId = entry.getKey();
      FormComponentDefinition node = entry.getValue();
      Object rawFieldValue = rawValues.get(fieldId);
      if (rawFieldValue == null) {
        continue;
      }
      JsonNode payload = toJsonNode(rawFieldValue);
      InvoiceComponentContributor.validatePayload(payload, node);
      List<AllocationLineRequest> items = extractLineRequests(payload);
      if (items.isEmpty()) {
        continue;
      }
      ReserveAllocationsReceipt receipt =
          executeReserve(
              form,
              actorId,
              effectiveSourceRecordId,
              attemptToken,
              null,
              fieldId,
              node,
              items,
              rawValues,
              handles);
      handles.add(
          new ReservedHandle(
              form.tenantId(),
              actorId,
              effectiveSourceRecordId,
              fieldId,
              receipt.idempotentReplay(),
              extractAllocationIdsFromReceipt(receipt)));
      if (patched == null) {
        patched = new LinkedHashMap<>(rawValues);
      }
      Map<String, Object> enrichedSnapshot =
          enrichFieldSnapshot(receipt, effectiveSourceRecordId, null);
      if (!enrichedSnapshot.isEmpty()) {
        patched.put(fieldId, serializeSnapshot(enrichedSnapshot));
      }
      applyAutoFillAmounts(patched, node, receipt);
    }

    // 2. Reserve detail-table field.invoice components per row.
    for (Map.Entry<String, Map<String, FormComponentDefinition>> detailEntry :
        collected.detailComponents().entrySet()) {
      String detailId = detailEntry.getKey();
      List<Map<String, Object>> rows = readDetailRows(rawValues.get(detailId));
      if (rows.isEmpty()) {
        continue;
      }
      List<Map<String, Object>> patchedRows = null;
      for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
        Map<String, Object> row = rows.get(rowIndex);
        Map<String, Object> rowValues = readRowValues(row);
        String detailRowKey = resolveDetailRowId(detailId, row, rowIndex);
        Map<String, Object> patchedRowValues = null;
        for (Map.Entry<String, FormComponentDefinition> fieldEntry :
            detailEntry.getValue().entrySet()) {
          String fieldId = fieldEntry.getKey();
          FormComponentDefinition node = fieldEntry.getValue();
          Object rawFieldValue = rowValues.get(fieldId);
          if (rawFieldValue == null) {
            continue;
          }
          JsonNode payload = toJsonNode(rawFieldValue);
          InvoiceComponentContributor.validatePayload(payload, node);
          List<AllocationLineRequest> items = extractLineRequests(payload);
          if (items.isEmpty()) {
            continue;
          }
          ReserveAllocationsReceipt receipt =
              executeReserve(
                  form,
                  actorId,
                  effectiveSourceRecordId,
                  attemptToken,
                  detailRowKey,
                  detailRowKey + ":" + fieldId,
                  node,
                  items,
                  rawValues,
                  handles);
          handles.add(
              new ReservedHandle(
                  form.tenantId(),
                  actorId,
                  effectiveSourceRecordId,
                  detailId + "." + fieldId,
                  receipt.idempotentReplay(),
                  extractAllocationIdsFromReceipt(receipt)));
          if (patchedRowValues == null) {
            patchedRowValues = new LinkedHashMap<>(rowValues);
          }
          Map<String, Object> enrichedSnapshot =
              enrichFieldSnapshot(receipt, effectiveSourceRecordId, detailRowKey);
          if (!enrichedSnapshot.isEmpty()) {
            patchedRowValues.put(fieldId, serializeSnapshot(enrichedSnapshot));
          }
          applyAutoFillAmounts(patchedRowValues, node, receipt);
        }
        if (patchedRowValues != null) {
          if (patchedRows == null) {
            patchedRows = cloneDetailRowList(rows);
          }
          Map<String, Object> clonedRow = new LinkedHashMap<>(patchedRows.get(rowIndex));
          clonedRow.put("values", patchedRowValues);
          patchedRows.set(rowIndex, clonedRow);
        }
      }
      if (patchedRows != null) {
        if (patched == null) {
          patched = new LinkedHashMap<>(rawValues);
        }
        patched.put(detailId, patchedRows);
      }
    }

    return new ReservationContext(patched == null ? rawValues : patched, handles);
  }

  /**
   * Atomically reconciles active invoice allocations when updating an existing business record:
   * handles {@code DRAFT -> SUBMITTED} reservation, {@code SUBMITTED -> SUBMITTED} swap/add/remove
   * without quota leaks (while blocking mutation of {@code CONSUMED} allocations), and {@code
   * SUBMITTED -> DRAFT} release across both parent fields and detail rows.
   */
  public ReservationContext reconcileBeforeUpdate(
      final PublishedApplicationForm form,
      final String actorId,
      final String recordId,
      @Nullable final String operationKey,
      @Nullable final FormRecordState currentState,
      final FormRecordState targetState,
      @Nullable final Map<String, Object> currentValues,
      final Map<String, Object> incomingValues) {
    if (incomingValues == null) {
      return ReservationContext.none(null);
    }
    CollectedInvoiceComponents collected = collectAllInvoiceComponents(form.document());
    if (collected.isEmpty()) {
      return ReservationContext.none(incomingValues);
    }
    final boolean wasSubmitted = currentState == FormRecordState.SUBMITTED;
    final boolean willSubmit = targetState == FormRecordState.SUBMITTED;
    if (!wasSubmitted && !willSubmit) {
      return ReservationContext.none(incomingValues);
    }

    final String targetRecordId = boundedKey(recordId.trim());
    final String attemptToken = resolveAttemptToken(operationKey);
    final List<String> previousSources =
        extractPersistedSourceRecordIds(form.document(), currentValues, objectMapper);
    final Map<String, Object> metadataSource =
        incomingValues.isEmpty() && currentValues != null ? currentValues : incomingValues;
    final String billNo = extractBillNo(form.document(), metadataSource, currentValues);
    final String title = extractTitle(form.document(), metadataSource, currentValues);
    final String claimantDisplayName = resolveCurrentActorDisplayName();

    Map<String, Object> patched = null;
    List<ReservedHandle> handles = new ArrayList<>();
    boolean anyMutated = false;

    // 1. Reconcile parent-level field.invoice components.
    for (Map.Entry<String, FormComponentDefinition> entry :
        collected.parentComponents().entrySet()) {
      String fieldId = entry.getKey();
      FormComponentDefinition node = entry.getValue();
      boolean keyPresent = incomingValues.containsKey(fieldId);
      if (wasSubmitted && willSubmit && !keyPresent) {
        // Partial update (e.g. workflow mark_approved or paidAmount writeback) that omits this
        // invoice field must preserve existing reservations/allocations untouched.
        continue;
      }
      Object rawIncoming =
          keyPresent
              ? incomingValues.get(fieldId)
              : (currentValues == null ? null : currentValues.get(fieldId));
      List<AllocationLineRequest> desiredItems = List.of();
      if (willSubmit && rawIncoming != null) {
        JsonNode payload = toJsonNode(rawIncoming);
        InvoiceComponentContributor.validatePayload(payload, node);
        desiredItems = extractLineRequests(payload);
      }
      boolean hadPrior =
          currentValues != null
              && (currentValues.get(fieldId) != null || !previousSources.isEmpty());
      if (desiredItems.isEmpty() && !hadPrior && !wasSubmitted) {
        continue;
      }
      ReserveAllocationsReceipt receipt =
          executeReconcile(
              form,
              actorId,
              targetRecordId,
              previousSources,
              billNo,
              title,
              claimantDisplayName,
              attemptToken,
              null,
              fieldId,
              node,
              desiredItems,
              incomingValues,
              handles);
      anyMutated = true;
      boolean treatAsExistingReconcile = wasSubmitted || receipt.idempotentReplay();
      handles.add(
          new ReservedHandle(
              form.tenantId(),
              actorId,
              targetRecordId,
              fieldId,
              treatAsExistingReconcile,
              extractAllocationIdsFromReceipt(receipt)));
      if (!desiredItems.isEmpty()) {
        if (patched == null) {
          patched = new LinkedHashMap<>(incomingValues);
        }
        Map<String, Object> enrichedSnapshot =
            enrichFieldSnapshot(receipt, targetRecordId, null);
        if (!enrichedSnapshot.isEmpty()) {
          patched.put(fieldId, serializeSnapshot(enrichedSnapshot));
        }
        applyAutoFillAmounts(patched, node, receipt);
      }
    }

    // 2. Reconcile detail-table field.invoice components (including releasing removed rows).
    for (Map.Entry<String, Map<String, FormComponentDefinition>> detailEntry :
        collected.detailComponents().entrySet()) {
      String detailId = detailEntry.getKey();
      List<Map<String, Object>> currentRows =
          currentValues == null ? List.of() : readDetailRows(currentValues.get(detailId));
      List<Map<String, Object>> incomingRows =
          incomingValues.containsKey(detailId)
              ? readDetailRows(incomingValues.get(detailId))
              : List.of();
      if (!incomingValues.containsKey(detailId) && willSubmit) {
        // Detail collection omitted from a partial parent update -> preserve untouched detail rows.
        continue;
      }

      Set<String> activeIncomingRowKeys = new LinkedHashSet<>();
      List<Map<String, Object>> patchedRows = null;
      for (int rowIndex = 0; rowIndex < incomingRows.size(); rowIndex++) {
        Map<String, Object> row = incomingRows.get(rowIndex);
        Map<String, Object> rowValues = readRowValues(row);
        String detailRowKey = resolveDetailRowId(detailId, row, rowIndex);
        activeIncomingRowKeys.add(detailRowKey);
        Map<String, Object> patchedRowValues = null;
        for (Map.Entry<String, FormComponentDefinition> fieldEntry :
            detailEntry.getValue().entrySet()) {
          String fieldId = fieldEntry.getKey();
          FormComponentDefinition node = fieldEntry.getValue();
          boolean keyPresent = rowValues.containsKey(fieldId);
          if (wasSubmitted && willSubmit && !keyPresent) {
            continue;
          }
          Object rawIncoming =
              keyPresent
                  ? rowValues.get(fieldId)
                  : findPriorDetailInvoiceValue(currentRows, detailId, detailRowKey, fieldId);
          List<AllocationLineRequest> desiredItems = List.of();
          if (willSubmit && rawIncoming != null) {
            JsonNode payload = toJsonNode(rawIncoming);
            InvoiceComponentContributor.validatePayload(payload, node);
            desiredItems = extractLineRequests(payload);
          }
          boolean hadPriorRow = hasPriorDetailInvoice(currentRows, detailId, detailRowKey, fieldId);
          if (desiredItems.isEmpty() && !hadPriorRow) {
            continue;
          }
          ReserveAllocationsReceipt receipt =
              executeReconcile(
                  form,
                  actorId,
                  targetRecordId,
                  previousSources,
                  billNo,
                  title,
                  claimantDisplayName,
                  attemptToken,
                  detailRowKey,
                  detailRowKey + ":" + fieldId,
                  node,
                  desiredItems,
                  incomingValues,
                  handles);
          anyMutated = true;
          handles.add(
              new ReservedHandle(
                  form.tenantId(),
                  actorId,
                  targetRecordId,
                  detailId + "." + fieldId,
                  wasSubmitted || receipt.idempotentReplay(),
                  extractAllocationIdsFromReceipt(receipt)));
          if (!desiredItems.isEmpty()) {
            if (patchedRowValues == null) {
              patchedRowValues = new LinkedHashMap<>(rowValues);
            }
            Map<String, Object> enrichedSnapshot =
                enrichFieldSnapshot(receipt, targetRecordId, detailRowKey);
            if (!enrichedSnapshot.isEmpty()) {
              patchedRowValues.put(fieldId, serializeSnapshot(enrichedSnapshot));
            }
            applyAutoFillAmounts(patchedRowValues, node, receipt);
          }
        }
        if (patchedRowValues != null) {
          if (patchedRows == null) {
            patchedRows = cloneDetailRowList(incomingRows);
          }
          Map<String, Object> clonedRow = new LinkedHashMap<>(patchedRows.get(rowIndex));
          clonedRow.put("values", patchedRowValues);
          patchedRows.set(rowIndex, clonedRow);
        }
      }

      // Release reservations belonging to any deleted detail rows.
      for (int oldIndex = 0; oldIndex < currentRows.size(); oldIndex++) {
        Map<String, Object> oldRow = currentRows.get(oldIndex);
        String oldRowKey = resolveDetailRowId(detailId, oldRow, oldIndex);
        if (activeIncomingRowKeys.contains(oldRowKey)) {
          continue;
        }
        Map<String, Object> oldRowValues = readRowValues(oldRow);
        for (Map.Entry<String, FormComponentDefinition> fieldEntry :
            detailEntry.getValue().entrySet()) {
          if (oldRowValues.get(fieldEntry.getKey()) == null) {
            continue;
          }
          executeReconcile(
              form,
              actorId,
              targetRecordId,
              previousSources,
              billNo,
              title,
              claimantDisplayName,
              attemptToken,
              oldRowKey,
              oldRowKey + ":removed:" + fieldEntry.getKey(),
              fieldEntry.getValue(),
              List.of(),
              incomingValues,
              handles);
          anyMutated = true;
        }
      }

      if (patchedRows != null) {
        if (patched == null) {
          patched = new LinkedHashMap<>(incomingValues);
        }
        patched.put(detailId, patchedRows);
      }
    }

    if (!anyMutated) {
      return ReservationContext.none(incomingValues);
    }
    return new ReservationContext(patched == null ? incomingValues : patched, handles);
  }

  /**
   * Best-effort post-commit binding stamping the committed DNA record ID, published page ID,
   * generated business bill number, title, and claimant display name onto previously reserved
   * invoice allocations so traceability drawers drill straight back to the business record.
   */
  public void bindAfterCommit(
      final PublishedApplicationForm form,
      final String actorId,
      @Nullable final String committedRecordId,
      @Nullable final Map<String, Object> committedValues,
      @Nullable final ReservationContext reservation) {
    if (invoiceAllocationPort == null
        || committedRecordId == null
        || committedRecordId.isBlank()
        || !hasInvoiceComponent(form.document())) {
      return;
    }
    Set<String> allocationIds = new LinkedHashSet<>();
    Set<String> previousSourceIds = new LinkedHashSet<>();
    if (reservation != null && reservation.hasReservations()) {
      for (ReservedHandle handle : reservation.handles()) {
        if (handle.sourceRecordId() != null && !handle.sourceRecordId().isBlank()) {
          previousSourceIds.add(handle.sourceRecordId().trim());
        }
        allocationIds.addAll(handle.allocationIds());
      }
    }
    if (committedValues != null && !committedValues.isEmpty()) {
      allocationIds.addAll(
          extractPersistedAllocationIds(form.document(), committedValues, objectMapper));
      previousSourceIds.addAll(
          extractPersistedSourceRecordIds(form.document(), committedValues, objectMapper));
    }
    if (allocationIds.isEmpty() && previousSourceIds.isEmpty()) {
      return;
    }

    String targetRecordId = boundedKey(committedRecordId.trim());
    String previousSource = null;
    for (String candidate : previousSourceIds) {
      if (!targetRecordId.equals(candidate)) {
        previousSource = candidate;
        break;
      }
    }
    String billNo = extractBillNo(form.document(), committedValues, null);
    String title = extractTitle(form.document(), committedValues, null);
    String claimantDisplayName = resolveCurrentActorDisplayName();

    try {
      invoiceAllocationPort.bindSourceRecord(
          new BindSourceRecordCommand(
              form.tenantId(),
              actorId,
              List.copyOf(allocationIds),
              previousSource,
              targetRecordId,
              form.pageId(),
              billNo,
              title,
              claimantDisplayName));
    } catch (RuntimeException ex) {
      LOGGER.warn(
          "Post-commit invoice source record binding failed (non-fatal): tenant={}, recordId={}",
          form.tenantId(),
          targetRecordId,
          ex);
    }
  }

  private ReserveAllocationsReceipt executeReserve(
      final PublishedApplicationForm form,
      final String actorId,
      final String effectiveSourceRecordId,
      final String attemptToken,
      @Nullable final String sourceDetailRowId,
      final String keySuffix,
      final FormComponentDefinition node,
      final List<AllocationLineRequest> items,
      final Map<String, Object> rawValues,
      final List<ReservedHandle> handles) {
    requirePluginActive(form.tenantId());
    if (invoiceAllocationPort == null) {
      compensateRelease(new ReservationContext(rawValues, handles));
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE, "Invoice allocation port is unavailable");
    }
    String idemKey =
        boundedKey(
            "app-inv:"
                + form.formId()
                + ":"
                + effectiveSourceRecordId
                + ":"
                + attemptToken
                + ":"
                + keySuffix);
    ReserveAllocationsCommand command =
        new ReserveAllocationsCommand(
            form.tenantId(),
            actorId,
            idemKey,
            form.applicationId(),
            form.formId(),
            effectiveSourceRecordId,
            sourceDetailRowId,
            null,
            parseBudgetBasisOverride(InvoiceComponentContributor.budgetBasisOverride(node)),
            parseRuleActionOverride(InvoiceComponentContributor.requireVerifiedOverride(node)),
            items);
    try {
      return invoiceAllocationPort.reserveAllocations(command);
    } catch (InvoiceException ex) {
      compensateRelease(new ReservationContext(rawValues, handles));
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_OPERATION_REJECTED,
          ex.getMessage(),
          ex,
          null,
          ex.messageKey());
    } catch (RuntimeException ex) {
      compensateRelease(new ReservationContext(rawValues, handles));
      throw ex;
    }
  }

  private ReserveAllocationsReceipt executeReconcile(
      final PublishedApplicationForm form,
      final String actorId,
      final String targetRecordId,
      final List<String> previousSources,
      @Nullable final String billNo,
      @Nullable final String title,
      @Nullable final String claimantDisplayName,
      final String attemptToken,
      @Nullable final String sourceDetailRowId,
      final String keySuffix,
      final FormComponentDefinition node,
      final List<AllocationLineRequest> items,
      final Map<String, Object> incomingValues,
      final List<ReservedHandle> handles) {
    if (!items.isEmpty()) {
      requirePluginActive(form.tenantId());
    }
    if (invoiceAllocationPort == null) {
      compensateNewlyReserved(new ReservationContext(incomingValues, handles));
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE, "Invoice allocation port is unavailable");
    }
    String idemKey =
        boundedKey(
            "app-inv-rec:"
                + form.formId()
                + ":"
                + targetRecordId
                + ":"
                + attemptToken
                + ":"
                + keySuffix);
    ReconcileAllocationsCommand command =
        new ReconcileAllocationsCommand(
            form.tenantId(),
            actorId,
            idemKey,
            form.applicationId(),
            form.formId(),
            form.pageId(),
            targetRecordId,
            previousSources,
            billNo,
            title,
            claimantDisplayName,
            sourceDetailRowId,
            null,
            parseBudgetBasisOverride(InvoiceComponentContributor.budgetBasisOverride(node)),
            parseRuleActionOverride(InvoiceComponentContributor.requireVerifiedOverride(node)),
            items);
    try {
      return invoiceAllocationPort.reconcileAllocations(command);
    } catch (InvoiceException ex) {
      compensateNewlyReserved(new ReservationContext(incomingValues, handles));
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_OPERATION_REJECTED,
          ex.getMessage(),
          ex,
          null,
          ex.messageKey());
    } catch (RuntimeException ex) {
      compensateNewlyReserved(new ReservationContext(incomingValues, handles));
      throw ex;
    }
  }

  /** Best-effort rollback releasing any newly reserved allocations if DNA persistence fails. */
  public void compensateRelease(@Nullable final ReservationContext reservation) {
    compensateInternal(reservation, false);
  }

  /**
   * Releases only freshly created (non-replayed) allocations after a failed idempotency conflict
   * recovery so previously committed allocations remain intact.
   */
  public void compensateNewlyReserved(@Nullable final ReservationContext reservation) {
    compensateInternal(reservation, true);
  }

  private void compensateInternal(
      @Nullable final ReservationContext reservation, final boolean onlyFreshReservations) {
    if (reservation == null || !reservation.hasReservations() || invoiceAllocationPort == null) {
      return;
    }
    Set<String> releasedRecords = new LinkedHashSet<>();
    for (ReservedHandle handle : reservation.handles()) {
      if (onlyFreshReservations && handle.replayed()) {
        continue;
      }
      String dedup = handle.tenantId() + "|" + handle.sourceRecordId();
      if (!releasedRecords.add(dedup)) {
        continue;
      }
      try {
        invoiceAllocationPort.releaseAllocations(
            new SettleAllocationsCommand(
                handle.tenantId(),
                handle.actorId(),
                boundedKey("app-comp:" + handle.sourceRecordId()),
                handle.sourceRecordId(),
                null,
                "表单数据落库失败自动释放预占发票额度"));
      } catch (RuntimeException ex) {
        LOGGER.warn(
            "Invoice reservation compensation failed: tenant={}, sourceRecordId={}",
            handle.tenantId(),
            handle.sourceRecordId(),
            ex);
      }
    }
  }

  /**
   * Returns {@code true} when a workflow submission outcome state requires invoice allocation
   * settlement (either terminal approval/rejection/withdrawal/cancellation or start rejection).
   */
  public static boolean isSettleableState(@Nullable final String state) {
    return state != null
        && (WorkflowSubmissionEvents.terminal(state)
            || WorkflowSubmissionEvents.REJECTED_START.equals(state));
  }

  /**
   * Settles invoice allocations after a workflow reaches a terminal state (outside DB locks).
   *
   * <p>Approved submissions run pre-payment re-verification before idempotently consuming quotas;
   * rejected, withdrawn, or canceled submissions idempotently release reserved quotas. Risk blocks
   * and transient settlement failures are surfaced to the caller instead of silently swallowed.
   */
  public void onWorkflowTerminalOutcome(
      @Nullable final SettlementTarget target, @Nullable final Outcome outcome) {
    if (target == null
        || !target.hasInvoiceField()
        || outcome == null
        || !isSettleableState(outcome.state())
        || invoiceAllocationPort == null) {
      return;
    }
    Set<String> candidateSourceRecordIds = new LinkedHashSet<>();
    for (String persistedSource : target.sourceRecordIds()) {
      if (persistedSource != null && !persistedSource.isBlank()) {
        candidateSourceRecordIds.add(persistedSource.trim());
      }
    }
    if (target.recordId() != null && !target.recordId().isBlank()) {
      candidateSourceRecordIds.add(target.recordId().trim());
    }
    String opSourceId =
        boundedKey("op:" + WorkflowSubmissionEvents.operation(target.submissionId()));
    candidateSourceRecordIds.add(opSourceId);

    String state = outcome.state();
    boolean approvedCompletion =
        "COMPLETED".equals(state) && !Boolean.FALSE.equals(outcome.approved());
    boolean releaseOutcome =
        ("COMPLETED".equals(state) && Boolean.FALSE.equals(outcome.approved()))
            || "REJECTED".equals(state)
            || "WITHDRAWN".equals(state)
            || "CANCELED".equals(state)
            || WorkflowSubmissionEvents.REJECTED_START.equals(state);
    if (!approvedCompletion && !releaseOutcome) {
      return;
    }

    for (String sourceRecordId : candidateSourceRecordIds) {
      if (approvedCompletion) {
        var report =
            invoiceAllocationPort.prePaymentReverify(
                target.tenantId(), target.actorId(), sourceRecordId);
        if (report != null && "BLOCKED".equals(report.overallLevel())) {
          LOGGER.warn(
              "Pre-payment invoice re-verification blocked settlement: submission={}, record={}",
              target.submissionId(),
              sourceRecordId);
          throw new InvoiceException(
              InvoiceErrorCode.INVOICE_RISK_BLOCKED,
              "单据关联的发票在审批核销前复核触发高风险阻断，禁止自动核销",
              Map.of("submissionId", target.submissionId(), "sourceRecordId", sourceRecordId));
        }
        invoiceAllocationPort.consumeAllocations(
            new SettleAllocationsCommand(
                target.tenantId(),
                target.actorId(),
                boundedKey("wf-consume:" + target.submissionId() + ":" + sourceRecordId),
                sourceRecordId,
                outcome.instanceId(),
                "审批通过自动核销发票额度"));
      } else {
        invoiceAllocationPort.releaseAllocations(
            new SettleAllocationsCommand(
                target.tenantId(),
                target.actorId(),
                boundedKey("wf-release:" + target.submissionId() + ":" + sourceRecordId),
                sourceRecordId,
                outcome.instanceId(),
                "审批" + state + "自动释放发票额度"));
      }
    }
  }

  /** Releases any still-reserved invoice allocations when an unapproved business record is deleted. */
  public void releaseOnRecordDelete(
      final PublishedApplicationForm form, final String actorId, final String recordId) {
    releaseOnRecordDelete(form, actorId, recordId, List.of());
  }

  /**
   * Releases any still-reserved invoice allocations associated with the deleted record or any
   * persisted reservation {@code sourceRecordId} captured on its parent or detail invoice fields.
   */
  public void releaseOnRecordDelete(
      final PublishedApplicationForm form,
      final String actorId,
      @Nullable final String recordId,
      @Nullable final Collection<String> persistedSourceRecordIds) {
    if (invoiceAllocationPort == null || !hasInvoiceComponent(form.document())) {
      return;
    }
    Set<String> targets = new LinkedHashSet<>();
    if (recordId != null && !recordId.isBlank()) {
      targets.add(recordId.trim());
    }
    if (persistedSourceRecordIds != null) {
      for (String persisted : persistedSourceRecordIds) {
        if (persisted != null && !persisted.isBlank()) {
          targets.add(persisted.trim());
        }
      }
    }
    for (String targetSourceId : targets) {
      try {
        invoiceAllocationPort.releaseAllocations(
            new SettleAllocationsCommand(
                form.tenantId(),
                actorId,
                boundedKey("rec-delete:" + targetSourceId),
                targetSourceId,
                null,
                "业务单据删除自动释放预占发票额度"));
      } catch (RuntimeException ex) {
        LOGGER.warn(
            "Invoice release on record delete failed: tenant={}, sourceRecordId={}",
            form.tenantId(),
            targetSourceId,
            ex);
      }
    }
  }

  /**
   * Extracts persisted reservation {@code sourceRecordId} bindings stored on parent or detail-row
   * {@code field.invoice} snapshots within a committed record payload.
   */
  public List<String> extractPersistedSourceRecordIds(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> recordValues) {
    return extractPersistedSourceRecordIds(document, recordValues, objectMapper);
  }

  /**
   * Extracts persisted reservation {@code sourceRecordId} bindings stored on parent or detail-row
   * {@code field.invoice} snapshots using the provided {@link ObjectMapper}.
   */
  public static List<String> extractPersistedSourceRecordIds(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> recordValues,
      final ObjectMapper mapper) {
    if (document == null || recordValues == null || recordValues.isEmpty()) {
      return List.of();
    }
    CollectedInvoiceComponents collected = collectAllInvoiceComponents(document);
    if (collected.isEmpty()) {
      return List.of();
    }
    Set<String> sourceIds = new LinkedHashSet<>();
    for (String fieldId : collected.parentComponents().keySet()) {
      collectSourceIdsFromValue(recordValues.get(fieldId), mapper, sourceIds);
    }
    for (Map.Entry<String, Map<String, FormComponentDefinition>> detailEntry :
        collected.detailComponents().entrySet()) {
      for (Map<String, Object> row : readDetailRows(recordValues.get(detailEntry.getKey()))) {
        Map<String, Object> rowValues = readRowValues(row);
        for (String fieldId : detailEntry.getValue().keySet()) {
          collectSourceIdsFromValue(rowValues.get(fieldId), mapper, sourceIds);
        }
      }
    }
    return List.copyOf(sourceIds);
  }

  private static void collectSourceIdsFromValue(
      @Nullable final Object rawValue, final ObjectMapper mapper, final Set<String> target) {
    JsonNode node = tryReadJsonNode(rawValue, mapper);
    if (node == null || !node.isObject()) {
      return;
    }
    String direct = optionalText(node, "sourceRecordId");
    if (direct != null) {
      target.add(direct);
    }
    JsonNode allocations = node.get("allocations");
    if (allocations != null && allocations.isArray()) {
      for (JsonNode item : allocations) {
        String itemSource = optionalText(item, "sourceRecordId");
        if (itemSource != null) {
          target.add(itemSource);
        }
      }
    }
  }

  /**
   * Extracts persisted {@code allocationIds} captured inside parent or detail-row {@code
   * field.invoice} snapshots within a committed record payload.
   */
  public static List<String> extractPersistedAllocationIds(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> recordValues,
      final ObjectMapper mapper) {
    if (document == null || recordValues == null || recordValues.isEmpty()) {
      return List.of();
    }
    CollectedInvoiceComponents collected = collectAllInvoiceComponents(document);
    if (collected.isEmpty()) {
      return List.of();
    }
    Set<String> allocationIds = new LinkedHashSet<>();
    for (String fieldId : collected.parentComponents().keySet()) {
      collectAllocationIdsFromValue(recordValues.get(fieldId), mapper, allocationIds);
    }
    for (Map.Entry<String, Map<String, FormComponentDefinition>> detailEntry :
        collected.detailComponents().entrySet()) {
      for (Map<String, Object> row : readDetailRows(recordValues.get(detailEntry.getKey()))) {
        Map<String, Object> rowValues = readRowValues(row);
        for (String fieldId : detailEntry.getValue().keySet()) {
          collectAllocationIdsFromValue(rowValues.get(fieldId), mapper, allocationIds);
        }
      }
    }
    return List.copyOf(allocationIds);
  }

  private static void collectAllocationIdsFromValue(
      @Nullable final Object rawValue, final ObjectMapper mapper, final Set<String> target) {
    JsonNode node = tryReadJsonNode(rawValue, mapper);
    if (node == null || !node.isObject()) {
      return;
    }
    JsonNode idArray = node.get("allocationIds");
    if (idArray != null && idArray.isArray()) {
      for (JsonNode entry : idArray) {
        if (entry != null && entry.isTextual() && !entry.asText().isBlank()) {
          target.add(entry.asText().trim());
        }
      }
    }
    JsonNode allocations = node.get("allocations");
    if (allocations != null && allocations.isArray()) {
      for (JsonNode item : allocations) {
        String allocId = optionalText(item, "allocationId");
        if (allocId == null) {
          allocId = optionalText(item, "id");
        }
        if (allocId != null) {
          target.add(allocId);
        }
      }
    }
  }

  private static List<String> extractAllocationIdsFromReceipt(
      final ReserveAllocationsReceipt receipt) {
    if (receipt == null || receipt.allocations() == null || receipt.allocations().isEmpty()) {
      return List.of();
    }
    List<String> ids = new ArrayList<>(receipt.allocations().size());
    for (AllocationView alloc : receipt.allocations()) {
      if (alloc != null && alloc.id() != null && !alloc.id().isBlank()) {
        ids.add(alloc.id().trim());
      }
    }
    return List.copyOf(ids);
  }

  private static Map<String, Object> enrichFieldSnapshot(
      final ReserveAllocationsReceipt receipt,
      final String effectiveSourceRecordId,
      @Nullable final String sourceDetailRowId) {
    Map<String, Object> enriched = new LinkedHashMap<>();
    if (receipt.fieldSnapshot() != null && !receipt.fieldSnapshot().isEmpty()) {
      enriched.putAll(receipt.fieldSnapshot());
    }
    List<String> allocationIds = extractAllocationIdsFromReceipt(receipt);
    if (!enriched.isEmpty() || !allocationIds.isEmpty()) {
      enriched.put("sourceRecordId", effectiveSourceRecordId);
      if (sourceDetailRowId != null && !sourceDetailRowId.isBlank()) {
        enriched.put("sourceDetailRowId", sourceDetailRowId);
      }
      if (!allocationIds.isEmpty()) {
        enriched.put("allocationIds", allocationIds);
      }
    }
    return enriched;
  }

  private static @Nullable String extractBillNo(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> primaryValues,
      @Nullable final Map<String, Object> fallbackValues) {
    if (document == null || document.fields() == null) {
      return null;
    }
    // 1. Prefer an explicit serialNumber-configured field on the form.
    for (FormFieldDefinition field : document.fields()) {
      if (field != null && field.serialNumber() != null) {
        String value = readNonBlankString(primaryValues, fallbackValues, field.fieldId());
        if (value != null) {
          return truncate(value, 128);
        }
      }
    }
    // 2. Fallback to conventional bill-number field identifiers.
    for (FormFieldDefinition field : document.fields()) {
      if (field == null || field.fieldId() == null) {
        continue;
      }
      String lower = field.fieldId().toLowerCase(Locale.ROOT);
      for (String keyword : BILL_NO_FIELD_KEYWORDS) {
        if (lower.contains(keyword)) {
          String value = readNonBlankString(primaryValues, fallbackValues, field.fieldId());
          if (value != null) {
            return truncate(value, 128);
          }
        }
      }
    }
    return null;
  }

  private static @Nullable String extractTitle(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> primaryValues,
      @Nullable final Map<String, Object> fallbackValues) {
    if (document == null || document.fields() == null) {
      return null;
    }
    for (FormFieldDefinition field : document.fields()) {
      if (field == null
          || field.fieldId() == null
          || field.serialNumber() != null
          || (field.type() != FormFieldType.STRING && field.type() != FormFieldType.TEXT)) {
        continue;
      }
      String lower = field.fieldId().toLowerCase(Locale.ROOT);
      for (String keyword : TITLE_FIELD_KEYWORDS) {
        if (lower.contains(keyword)) {
          String value = readNonBlankString(primaryValues, fallbackValues, field.fieldId());
          if (value != null) {
            return truncate(value, 255);
          }
        }
      }
    }
    return null;
  }

  private static @Nullable String readNonBlankString(
      @Nullable final Map<String, Object> primaryValues,
      @Nullable final Map<String, Object> fallbackValues,
      final String fieldId) {
    String primary =
        primaryValues == null ? null : normalizeString(primaryValues.get(fieldId));
    if (primary != null) {
      return primary;
    }
    return fallbackValues == null ? null : normalizeString(fallbackValues.get(fieldId));
  }

  private static @Nullable String resolveCurrentActorDisplayName() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context != null) {
      for (String key :
          List.of(
              "X-User-Display-Name",
              "X-User-Real-Name",
              "X-User-Name",
              "displayName",
              "realName",
              "nickname",
              "username")) {
        String value = normalizeReadableName(context.getAttribute(key));
        if (value != null) {
          return truncate(value, 128);
        }
      }
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null) {
      Object principal = authentication.getPrincipal();
      if (principal instanceof User user) {
        for (String candidate :
            List.of(
                nonNullOrEmpty(user.getNickname()),
                nonNullOrEmpty(user.getName()),
                nonNullOrEmpty(user.getEmail()),
                nonNullOrEmpty(user.getUsername()))) {
          String readable = normalizeReadableName(candidate);
          if (readable != null) {
            return truncate(readable, 128);
          }
        }
      }
      String authName = normalizeReadableName(authentication.getName());
      if (authName != null) {
        return truncate(authName, 128);
      }
    }
    return null;
  }

  private static @Nullable String normalizeReadableName(@Nullable final Object raw) {
    String text = normalizeString(raw);
    if (text == null || UUID_PATTERN.matcher(text).matches()) {
      return null;
    }
    return text;
  }

  private static @Nullable Object findPriorDetailInvoiceValue(
      final List<Map<String, Object>> currentRows,
      final String detailId,
      final String detailRowKey,
      final String fieldId) {
    for (int i = 0; i < currentRows.size(); i++) {
      Map<String, Object> row = currentRows.get(i);
      if (detailRowKey.equals(resolveDetailRowId(detailId, row, i))) {
        return readRowValues(row).get(fieldId);
      }
    }
    return null;
  }

  private static @Nullable String normalizeString(@Nullable final Object raw) {
    if (raw == null) {
      return null;
    }
    String text = raw.toString().trim();
    return text.isEmpty() ? null : text;
  }

  private static String truncate(final String value, final int maxLength) {
    return value.length() <= maxLength ? value : value.substring(0, maxLength);
  }

  private static boolean hasPriorDetailInvoice(
      final List<Map<String, Object>> currentRows,
      final String detailId,
      final String detailRowKey,
      final String fieldId) {
    for (int i = 0; i < currentRows.size(); i++) {
      Map<String, Object> row = currentRows.get(i);
      if (detailRowKey.equals(resolveDetailRowId(detailId, row, i))
          && readRowValues(row).get(fieldId) != null) {
        return true;
      }
    }
    return false;
  }

  private static String resolveDetailRowId(
      final String detailId, final Map<String, Object> row, final int index) {
    String existingId = normalizeString(row.get("id"));
    if (existingId != null) {
      return boundedKey(detailId + ":" + existingId);
    }
    return boundedKey(detailId + ":row-" + index);
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> readDetailRows(@Nullable final Object raw) {
    if (!(raw instanceof List<?> list) || list.isEmpty()) {
      return List.of();
    }
    List<Map<String, Object>> rows = new ArrayList<>(list.size());
    for (Object item : list) {
      if (item instanceof Map<?, ?> map) {
        rows.add((Map<String, Object>) map);
      }
    }
    return rows;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> readRowValues(final Map<String, Object> row) {
    Object values = row.get("values");
    if (values instanceof Map<?, ?> map) {
      return (Map<String, Object>) map;
    }
    return Map.of();
  }

  private static List<Map<String, Object>> cloneDetailRowList(
      final List<Map<String, Object>> rows) {
    List<Map<String, Object>> copy = new ArrayList<>(rows.size());
    for (Map<String, Object> row : rows) {
      copy.add(new LinkedHashMap<>(row));
    }
    return copy;
  }

  private static @Nullable JsonNode tryReadJsonNode(
      @Nullable final Object rawValue, final ObjectMapper mapper) {
    if (rawValue == null) {
      return null;
    }
    if (rawValue instanceof JsonNode jsonNode) {
      return jsonNode;
    }
    if (rawValue instanceof String text) {
      String trimmed = text.trim();
      if (trimmed.isEmpty()) {
        return null;
      }
      try {
        return mapper.readTree(trimmed);
      } catch (Exception ignored) {
        return null;
      }
    }
    try {
      return mapper.valueToTree(rawValue);
    } catch (Exception ignored) {
      return null;
    }
  }

  private void requirePluginActive(final String tenantId) {
    if (pluginRegistry != null
        && !pluginRegistry.isPluginActiveForTenant(tenantId, INVOICE_PLUGIN_ID)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_OPERATION_REJECTED,
          "发票管理插件当前未在租户启用，历史发票仅支持只读查看");
    }
  }

  private String serializeSnapshot(final Map<String, Object> snapshot) {
    try {
      return LogicalJsonValues.canonicalize(objectMapper.writeValueAsString(snapshot));
    } catch (Exception ex) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_OPERATION_FAILED,
          "Failed to serialize authoritative invoice snapshot",
          ex);
    }
  }

  private JsonNode toJsonNode(final Object rawFieldValue) {
    if (rawFieldValue instanceof JsonNode jsonNode) {
      return jsonNode;
    }
    if (rawFieldValue instanceof String text) {
      String trimmed = text.trim();
      if (trimmed.isEmpty()) {
        return objectMapper.nullNode();
      }
      try {
        return objectMapper.readTree(trimmed);
      } catch (Exception ex) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_INVALID,
            "Invoice binding JSON value is malformed",
            ex);
      }
    }
    return objectMapper.valueToTree(rawFieldValue);
  }

  private List<AllocationLineRequest> extractLineRequests(final JsonNode payload) {
    if (payload == null || payload.isNull() || !payload.isObject()) {
      return List.of();
    }
    JsonNode allocations = payload.get("allocations");
    if (allocations == null || !allocations.isArray() || allocations.isEmpty()) {
      return List.of();
    }
    List<AllocationLineRequest> items = new ArrayList<>(allocations.size());
    for (JsonNode item : allocations) {
      String invoiceId = item.path("invoiceId").asText("").trim();
      String lineId = optionalText(item, "invoiceLineId");
      SplitMode splitMode = parseSplitMode(item.path("splitMode").asText("FULL"));
      BigDecimal requestedGross = parseOptionalDecimal(item, "requestedGross");
      if (requestedGross == null) {
        requestedGross = parseOptionalDecimal(item, "allocatedGross");
      }
      Boolean taxDeductibleOverride = null;
      if (item.hasNonNull("taxDeductibleOverride")
          && item.get("taxDeductibleOverride").isBoolean()) {
        taxDeductibleOverride = item.get("taxDeductibleOverride").asBoolean();
      }
      String subjectCode = optionalText(item, "expenseSubjectCode");
      String budgetLedgerId = optionalText(item, "budgetLedgerId");
      items.add(
          new AllocationLineRequest(
              invoiceId,
              lineId,
              splitMode,
              requestedGross,
              taxDeductibleOverride,
              subjectCode,
              budgetLedgerId));
    }
    return items;
  }

  private static void applyAutoFillAmounts(
      final Map<String, Object> targetValues,
      final FormComponentDefinition node,
      final ReserveAllocationsReceipt receipt) {
    String grossField = InvoiceComponentContributor.grossAmountFieldId(node);
    if (grossField != null && receipt.grossTotal() != null) {
      targetValues.put(grossField, canonicalDecimal(receipt.grossTotal()));
    }
    String bookField = InvoiceComponentContributor.expenseBookAmountFieldId(node);
    if (bookField != null && receipt.expenseBookTotal() != null) {
      targetValues.put(bookField, canonicalDecimal(receipt.expenseBookTotal()));
    }
    String taxField = InvoiceComponentContributor.deductibleTaxFieldId(node);
    if (taxField != null && receipt.deductibleTaxTotal() != null) {
      targetValues.put(taxField, canonicalDecimal(receipt.deductibleTaxTotal()));
    }
  }

  private static String canonicalDecimal(final BigDecimal amount) {
    BigDecimal normalized =
        amount.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : amount.stripTrailingZeros();
    return normalized.toPlainString();
  }

  private static CollectedInvoiceComponents collectAllInvoiceComponents(
      @Nullable final ApplicationFormDocument document) {
    if (document == null || document.scenes() == null || document.scenes().isEmpty()) {
      return CollectedInvoiceComponents.EMPTY;
    }
    Map<String, FormComponentDefinition> parent = new LinkedHashMap<>();
    Map<String, Map<String, FormComponentDefinition>> details = new LinkedHashMap<>();
    for (FormSceneDefinition scene : document.scenes()) {
      if (scene != null && scene.root() != null) {
        walkComponents(List.of(scene.root()), null, parent, details);
      }
    }
    return new CollectedInvoiceComponents(parent, details);
  }

  private static void walkComponents(
      final List<FormComponentDefinition> components,
      @Nullable final String activeDetailId,
      final Map<String, FormComponentDefinition> parentTarget,
      final Map<String, Map<String, FormComponentDefinition>> detailTargets) {
    for (FormComponentDefinition node : components) {
      if (node == null) {
        continue;
      }
      if (DETAIL_COMPONENT_TYPE.equals(node.componentType())) {
        String detailId = extractDetailIdProperty(node);
        if (detailId != null && node.children() != null && !node.children().isEmpty()) {
          walkComponents(node.children(), detailId, parentTarget, detailTargets);
        }
        continue;
      }
      if (InvoiceComponentContributor.INVOICE_TYPE.equals(node.componentType())
          && node.fieldId() != null
          && !node.fieldId().isBlank()) {
        if (activeDetailId == null) {
          parentTarget.putIfAbsent(node.fieldId(), node);
        } else {
          detailTargets
              .computeIfAbsent(activeDetailId, ignored -> new LinkedHashMap<>())
              .putIfAbsent(node.fieldId(), node);
        }
      }
      if (node.children() != null && !node.children().isEmpty()) {
        walkComponents(node.children(), activeDetailId, parentTarget, detailTargets);
      }
    }
  }

  private static @Nullable String extractDetailIdProperty(final FormComponentDefinition node) {
    if (node.properties() == null) {
      return null;
    }
    FormValue value = node.properties().get("detailId");
    if (value == null || value.kind() != FormValueKind.STRING || value.value() == null) {
      return null;
    }
    String trimmed = value.value().trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String resolveAttemptToken(@Nullable final String operationKey) {
    if (operationKey != null && !operationKey.isBlank()) {
      return operationKey.trim();
    }
    return UUID.randomUUID().toString();
  }

  private static String resolveSourceRecordId(
      @Nullable final String recordId,
      @Nullable final String operationKey,
      final String formId,
      final String attemptToken) {
    if (recordId != null && !recordId.isBlank()) {
      return boundedKey(recordId.trim());
    }
    if (operationKey != null && !operationKey.isBlank()) {
      return boundedKey("op:" + operationKey.trim());
    }
    return boundedKey("op:" + formId + ":" + attemptToken);
  }

  private static String boundedKey(final String raw) {
    if (raw.length() <= MAX_KEY_LENGTH) {
      return raw;
    }
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      String hash = HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
      return raw.substring(0, 60) + ":" + hash.substring(0, 32);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }

  private static @Nullable String optionalText(final JsonNode node, final String key) {
    if (!node.hasNonNull(key)) {
      return null;
    }
    String text = node.get(key).asText("").trim();
    return text.isEmpty() ? null : text;
  }

  private static @Nullable BigDecimal parseOptionalDecimal(final JsonNode node, final String key) {
    if (!node.hasNonNull(key)) {
      return null;
    }
    String text = node.get(key).asText("").trim();
    if (text.isEmpty()) {
      return null;
    }
    return new BigDecimal(text);
  }

  private static SplitMode parseSplitMode(final String raw) {
    return SplitMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }

  private static @Nullable BudgetBasis parseBudgetBasisOverride(final String raw) {
    if ("INHERIT_TENANT".equalsIgnoreCase(raw)) {
      return null;
    }
    return BudgetBasis.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }

  private static @Nullable RuleAction parseRuleActionOverride(final String raw) {
    if ("INHERIT_TENANT".equalsIgnoreCase(raw)) {
      return null;
    }
    return RuleAction.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }

  private record CollectedInvoiceComponents(
      Map<String, FormComponentDefinition> parentComponents,
      Map<String, Map<String, FormComponentDefinition>> detailComponents) {

    private static final CollectedInvoiceComponents EMPTY =
        new CollectedInvoiceComponents(Map.of(), Map.of());

    boolean isEmpty() {
      return parentComponents.isEmpty() && detailComponents.isEmpty();
    }
  }

  /** Reservation outcome carried across a single form submission write attempt. */
  public record ReservationContext(
      @Nullable Map<String, Object> effectiveValues, List<ReservedHandle> handles) {

    /** Returns an empty reservation context when no invoice reservations were created. */
    public static ReservationContext none(@Nullable final Map<String, Object> values) {
      return new ReservationContext(values, List.of());
    }

    /** Returns whether at least one invoice allocation batch was reserved. */
    public boolean hasReservations() {
      return handles != null && !handles.isEmpty();
    }
  }

  /** One reserved batch handle used for DNA-failure compensation and post-commit binding. */
  public record ReservedHandle(
      String tenantId,
      String actorId,
      String sourceRecordId,
      String fieldId,
      boolean replayed,
      List<String> allocationIds) {

    /** Defensively copies allocation identifiers. */
    public ReservedHandle {
      allocationIds = allocationIds == null ? List.of() : List.copyOf(allocationIds);
    }

    /** Creates a handle without pre-extracted allocation identifiers. */
    public ReservedHandle(
        final String tenantId,
        final String actorId,
        final String sourceRecordId,
        final String fieldId,
        final boolean replayed) {
      this(tenantId, actorId, sourceRecordId, fieldId, replayed, List.of());
    }

    /** Creates a handle for a newly reserved allocation batch. */
    public ReservedHandle(
        final String tenantId,
        final String actorId,
        final String sourceRecordId,
        final String fieldId) {
      this(tenantId, actorId, sourceRecordId, fieldId, false, List.of());
    }
  }

  /** Minimal immutable submission target needed to settle invoice quotas on workflow completion. */
  public record SettlementTarget(
      String tenantId,
      String submissionId,
      String actorId,
      @Nullable String recordId,
      boolean hasInvoiceField,
      List<String> sourceRecordIds,
      List<String> allocationIds) {

    /** Defensively copies persisted invoice reservation targets. */
    public SettlementTarget {
      sourceRecordIds = sourceRecordIds == null ? List.of() : List.copyOf(sourceRecordIds);
      allocationIds = allocationIds == null ? List.of() : List.copyOf(allocationIds);
    }

    /** Creates a target without pre-extracted persisted sourceRecordIds or allocationIds. */
    public SettlementTarget(
        final String tenantId,
        final String submissionId,
        final String actorId,
        @Nullable final String recordId,
        final boolean hasInvoiceField) {
      this(tenantId, submissionId, actorId, recordId, hasInvoiceField, List.of(), List.of());
    }
  }
}
