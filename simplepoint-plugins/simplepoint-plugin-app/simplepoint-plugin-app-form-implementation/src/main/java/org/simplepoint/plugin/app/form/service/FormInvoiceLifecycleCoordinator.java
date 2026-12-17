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
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.component.InvoiceComponentContributor;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalJsonValues;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationLineRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RuleAction;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Coordinates synchronous invoice quota reservations on low-code form submission, rollback
 * compensation on DNA failure, and idempotent consumption/release upon terminal workflow outcomes
 * (EP-02 {@code FORM_LIFECYCLE_HOOK}).
 */
@Service
public class FormInvoiceLifecycleCoordinator {

  /** Canonical plugin identifier for the flagship Invoice Management plugin. */
  public static final String INVOICE_PLUGIN_ID = "com.simplepoint.invoice";

  private static final Logger LOGGER =
      LoggerFactory.getLogger(FormInvoiceLifecycleCoordinator.class);
  private static final int MAX_KEY_LENGTH = 128;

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
    return !collectInvoiceComponents(document).isEmpty();
  }

  /**
   * Returns true when a submission carries non-null {@code field.invoice} payloads that require
   * server-side reservation enrichment on {@link FormRecordState#SUBMITTED}.
   */
  public static boolean hasInvoicePayload(
      @Nullable final ApplicationFormDocument document,
      @Nullable final FormRecordState targetState,
      @Nullable final Map<String, Object> rawValues) {
    if (targetState != FormRecordState.SUBMITTED || rawValues == null || rawValues.isEmpty()) {
      return false;
    }
    Map<String, FormComponentDefinition> invoiceNodes = collectInvoiceComponents(document);
    for (String fieldId : invoiceNodes.keySet()) {
      if (rawValues.get(fieldId) != null) {
        return true;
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
    Map<String, FormComponentDefinition> invoiceNodes = collectInvoiceComponents(document);
    if (invoiceNodes.isEmpty()) {
      return submittedValues;
    }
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
      merged = copyCommittedTarget(merged, submittedValues, committedValues,
          InvoiceComponentContributor.grossAmountFieldId(node));
      merged = copyCommittedTarget(merged, submittedValues, committedValues,
          InvoiceComponentContributor.expenseBookAmountFieldId(node));
      merged = copyCommittedTarget(merged, submittedValues, committedValues,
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
   * Synchronously validates plugin activation and reserves invoice allocations when a form record
   * enters {@link FormRecordState#SUBMITTED}, enriching record values with the authoritative
   * self-contained invoice snapshot and optional auto-filled amount fields.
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
    Map<String, FormComponentDefinition> invoiceNodes = collectInvoiceComponents(form.document());
    if (invoiceNodes.isEmpty()) {
      return ReservationContext.none(rawValues);
    }

    Map<String, Object> patched = null;
    List<ReservedHandle> handles = new ArrayList<>();
    String attemptToken = resolveAttemptToken(operationKey);
    String effectiveSourceRecordId =
        resolveSourceRecordId(recordId, operationKey, form.formId(), attemptToken);

    for (Map.Entry<String, FormComponentDefinition> entry : invoiceNodes.entrySet()) {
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
      requirePluginActive(form.tenantId());
      if (invoiceAllocationPort == null) {
        compensateRelease(new ReservationContext(rawValues, handles));
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Invoice allocation port is unavailable");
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
                  + fieldId);
      ReserveAllocationsCommand command =
          new ReserveAllocationsCommand(
              form.tenantId(),
              actorId,
              idemKey,
              form.applicationId(),
              form.formId(),
              effectiveSourceRecordId,
              null,
              null,
              parseBudgetBasisOverride(InvoiceComponentContributor.budgetBasisOverride(node)),
              parseRuleActionOverride(InvoiceComponentContributor.requireVerifiedOverride(node)),
              items);
      try {
        ReserveAllocationsReceipt receipt = invoiceAllocationPort.reserveAllocations(command);
        handles.add(
            new ReservedHandle(
                form.tenantId(),
                actorId,
                effectiveSourceRecordId,
                fieldId,
                receipt.idempotentReplay()));
        if (patched == null) {
          patched = new LinkedHashMap<>(rawValues);
        }
        Map<String, Object> enrichedSnapshot =
            enrichFieldSnapshot(receipt, effectiveSourceRecordId);
        if (!enrichedSnapshot.isEmpty()) {
          patched.put(fieldId, serializeSnapshot(enrichedSnapshot));
        }
        applyAutoFillAmounts(patched, node, receipt);
      } catch (InvoiceException ex) {
        compensateRelease(new ReservationContext(rawValues, handles));
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_OPERATION_REJECTED, ex.getMessage(), ex);
      } catch (RuntimeException ex) {
        compensateRelease(new ReservationContext(rawValues, handles));
        throw ex;
      }
    }
    return new ReservationContext(patched == null ? rawValues : patched, handles);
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
   * persisted reservation {@code sourceRecordId} captured on its invoice fields.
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
   * Extracts persisted reservation {@code sourceRecordId} bindings stored on {@code field.invoice}
   * snapshots within a committed record payload.
   */
  public List<String> extractPersistedSourceRecordIds(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> recordValues) {
    return extractPersistedSourceRecordIds(document, recordValues, objectMapper);
  }

  /**
   * Extracts persisted reservation {@code sourceRecordId} bindings stored on {@code field.invoice}
   * snapshots using the provided {@link ObjectMapper}.
   */
  public static List<String> extractPersistedSourceRecordIds(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> recordValues,
      final ObjectMapper mapper) {
    if (document == null || recordValues == null || recordValues.isEmpty()) {
      return List.of();
    }
    Map<String, FormComponentDefinition> invoiceNodes = collectInvoiceComponents(document);
    if (invoiceNodes.isEmpty()) {
      return List.of();
    }
    Set<String> sourceIds = new LinkedHashSet<>();
    for (String fieldId : invoiceNodes.keySet()) {
      JsonNode node = tryReadJsonNode(recordValues.get(fieldId), mapper);
      if (node == null || !node.isObject()) {
        continue;
      }
      String direct = optionalText(node, "sourceRecordId");
      if (direct != null) {
        sourceIds.add(direct);
      }
      JsonNode allocations = node.get("allocations");
      if (allocations != null && allocations.isArray()) {
        for (JsonNode item : allocations) {
          String itemSource = optionalText(item, "sourceRecordId");
          if (itemSource != null) {
            sourceIds.add(itemSource);
          }
        }
      }
    }
    return List.copyOf(sourceIds);
  }

  /**
   * Extracts persisted {@code allocationIds} captured inside {@code field.invoice} snapshots within
   * a committed record payload.
   */
  public static List<String> extractPersistedAllocationIds(
      @Nullable final ApplicationFormDocument document,
      @Nullable final Map<String, Object> recordValues,
      final ObjectMapper mapper) {
    if (document == null || recordValues == null || recordValues.isEmpty()) {
      return List.of();
    }
    Map<String, FormComponentDefinition> invoiceNodes = collectInvoiceComponents(document);
    if (invoiceNodes.isEmpty()) {
      return List.of();
    }
    Set<String> allocationIds = new LinkedHashSet<>();
    for (String fieldId : invoiceNodes.keySet()) {
      JsonNode node = tryReadJsonNode(recordValues.get(fieldId), mapper);
      if (node == null || !node.isObject()) {
        continue;
      }
      JsonNode idArray = node.get("allocationIds");
      if (idArray != null && idArray.isArray()) {
        for (JsonNode entry : idArray) {
          if (entry != null && entry.isTextual() && !entry.asText().isBlank()) {
            allocationIds.add(entry.asText().trim());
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
            allocationIds.add(allocId);
          }
        }
      }
    }
    return List.copyOf(allocationIds);
  }

  private static Map<String, Object> enrichFieldSnapshot(
      final ReserveAllocationsReceipt receipt, final String effectiveSourceRecordId) {
    Map<String, Object> enriched = new LinkedHashMap<>();
    if (receipt.fieldSnapshot() != null && !receipt.fieldSnapshot().isEmpty()) {
      enriched.putAll(receipt.fieldSnapshot());
    }
    List<String> allocationIds = new ArrayList<>();
    if (receipt.allocations() != null) {
      for (var alloc : receipt.allocations()) {
        if (alloc != null && alloc.id() != null && !alloc.id().isBlank()) {
          allocationIds.add(alloc.id().trim());
        }
      }
    }
    if (!enriched.isEmpty() || !allocationIds.isEmpty()) {
      enriched.put("sourceRecordId", effectiveSourceRecordId);
      if (!allocationIds.isEmpty()) {
        enriched.put("allocationIds", List.copyOf(allocationIds));
      }
    }
    return enriched;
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
      if (item.hasNonNull("taxDeductibleOverride") && item.get("taxDeductibleOverride").isBoolean()) {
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

  private static Map<String, FormComponentDefinition> collectInvoiceComponents(
      @Nullable final ApplicationFormDocument document) {
    if (document == null || document.scenes() == null || document.scenes().isEmpty()) {
      return Map.of();
    }
    Map<String, FormComponentDefinition> result = new LinkedHashMap<>();
    for (FormSceneDefinition scene : document.scenes()) {
      if (scene != null && scene.root() != null) {
        walkComponents(List.of(scene.root()), result);
      }
    }
    return result;
  }

  private static void walkComponents(
      final List<FormComponentDefinition> components,
      final Map<String, FormComponentDefinition> target) {
    for (FormComponentDefinition node : components) {
      if (node == null) {
        continue;
      }
      if (InvoiceComponentContributor.INVOICE_TYPE.equals(node.componentType())
          && node.fieldId() != null
          && !node.fieldId().isBlank()) {
        target.putIfAbsent(node.fieldId(), node);
      }
      if (node.children() != null && !node.children().isEmpty()) {
        walkComponents(node.children(), target);
      }
    }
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

  /** One reserved batch handle used for DNA-failure compensation. */
  public record ReservedHandle(
      String tenantId, String actorId, String sourceRecordId, String fieldId, boolean replayed) {

    /** Creates a handle for a newly reserved allocation batch. */
    public ReservedHandle(
        final String tenantId,
        final String actorId,
        final String sourceRecordId,
        final String fieldId) {
      this(tenantId, actorId, sourceRecordId, fieldId, false);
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
