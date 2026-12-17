package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEventEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceLineEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationCalculationResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationEventView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationLineRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewResponse;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTraceabilityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationService;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationEventRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceLineRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceShareGrantRepository;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.simplepoint.plugin.invoice.service.InvoiceAllocationCalculator.CalculationInput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional invoice allocation ledger implementing deterministic sorted-ID pessimistic
 * locking, idempotent reservation/consumption/release, split-mode mutex enforcement, cross-user
 * share cap checks, and multi-workflow balance traceability.
 */
@Service
public class InvoiceAllocationServiceImpl
    implements InvoiceAllocationPort, InvoiceAllocationService {

  private static final List<String> ACTIVE_ALLOCATION_STATUSES =
      List.of(
          AllocationStatus.RESERVED.name(),
          AllocationStatus.CONSUMED.name(),
          AllocationStatus.RISK_FLAGGED.name());

  private final InvoiceRepository invoiceRepository;
  private final InvoiceLineRepository lineRepository;
  private final InvoiceAllocationRepository allocationRepository;
  private final InvoiceAllocationEventRepository eventRepository;
  private final InvoiceShareGrantRepository shareGrantRepository;
  private final InvoiceTenantDefaults tenantDefaults;
  private final InvoiceAllocationCalculator calculator;
  private final InvoiceComplianceEngine complianceEngine;
  private final InvoiceAccessPolicy accessPolicy;
  private final InvoiceActorAccess actorAccess;
  private final InvoiceVerificationOperations verificationService;
  private final InvoiceViewMapper viewMapper;
  private final InvoiceJsonSupport jsonSupport;
  private final Clock clock;

  /** Creates the allocation ledger service using the system UTC clock. */
  @Autowired
  public InvoiceAllocationServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceAllocationEventRepository eventRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceAllocationCalculator calculator,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceVerificationOperations verificationService,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        eventRepository,
        shareGrantRepository,
        tenantDefaults,
        calculator,
        complianceEngine,
        accessPolicy,
        actorAccess,
        verificationService,
        viewMapper,
        jsonSupport,
        Clock.systemUTC());
  }

  InvoiceAllocationServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceAllocationEventRepository eventRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceAllocationCalculator calculator,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceVerificationOperations verificationService,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final Clock clock) {
    this.invoiceRepository = invoiceRepository;
    this.lineRepository = lineRepository;
    this.allocationRepository = allocationRepository;
    this.eventRepository = eventRepository;
    this.shareGrantRepository = shareGrantRepository;
    this.tenantDefaults = tenantDefaults;
    this.calculator = calculator;
    this.complianceEngine = complianceEngine;
    this.accessPolicy = accessPolicy;
    this.actorAccess = actorAccess;
    this.verificationService = verificationService;
    this.viewMapper = viewMapper;
    this.jsonSupport = jsonSupport;
    this.clock = clock;
  }

  @Override
  @Transactional(readOnly = true)
  public AllocationPreviewResponse preview(final AllocationPreviewRequest request) {
    ActorScope actor = actorAccess.requireTenantActor();
    if (request == null || request.items().isEmpty()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "请至少选择一张发票进行分摊预览");
    }
    Set<String> invoiceIds = collectSortedInvoiceIds(request.items());
    Map<String, InvoiceEntity> invoicesById = loadInvoicesReadOnly(actor.tenantId(), invoiceIds);
    Map<String, List<InvoiceLineEntity>> linesByInvoice =
        lineRepository.findByInvoiceIdInOrderByInvoiceIdAscLineNoAsc(invoiceIds).stream()
            .collect(Collectors.groupingBy(InvoiceLineEntity::getInvoiceId));
    Map<String, InvoiceLineEntity> linesById = indexLines(linesByInvoice);
    Map<String, List<InvoiceShareGrantEntity>> grantsByInvoice =
        shareGrantRepository
            .findByTenantIdAndInvoiceIdInAndGrantStatus(
                actor.tenantId(), invoiceIds, InvoiceAccessPolicy.GRANT_ACTIVE)
            .stream()
            .collect(Collectors.groupingBy(InvoiceShareGrantEntity::getInvoiceId));
    Map<String, List<InvoiceAllocationEntity>> activeByInvoice =
        allocationRepository
            .findByInvoiceIdInAndAllocationStatusIn(invoiceIds, ACTIVE_ALLOCATION_STATUSES)
            .stream()
            .collect(Collectors.groupingBy(InvoiceAllocationEntity::getInvoiceId));

    InvoiceComplianceRuleEntity rule =
        tenantDefaults.readComplianceRuleOrDefault(actor.tenantId());
    List<InvoiceAccountingEntity> entities =
        tenantDefaults.readEntitiesOrFallback(actor.tenantId());
    InvoiceAccountingEntity defaultEntity =
        tenantDefaults.readDefaultEntityOrFallback(actor.tenantId());
    BudgetBasis effectiveBasis = resolveBudgetBasis(request.budgetBasisOverride(), rule);
    TaxpayerType taxpayerType =
        InvoiceViewMapper.parseEnum(
            TaxpayerType.class, defaultEntity.getTaxpayerType(), TaxpayerType.GENERAL);

    Map<String, RunningBucket> invoiceBuckets = new HashMap<>();
    Map<String, RunningBucket> lineBuckets = new HashMap<>();
    Map<String, SplitMode> activeModes = new HashMap<>();
    Map<String, BigDecimal> actorClaimRunning = new HashMap<>();
    List<InvoiceComplianceReport> complianceReports = new ArrayList<>();
    Set<String> evaluatedInvoices = new LinkedHashSet<>();

    List<AllocationCalculationResult> results = new ArrayList<>();
    BigDecimal grossTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal netTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal taxTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal deductibleTaxTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal expenseBookTotal = InvoiceAllocationCalculator.ZERO_MONEY;

    for (AllocationLineRequest item : request.items()) {
      InvoiceEntity invoice = requireFound(invoicesById, item.invoiceId());
      List<InvoiceShareGrantEntity> grants = grantsByInvoice.getOrDefault(invoice.getId(), List.of());
      if (!accessPolicy.canAllocate(actor, invoice, grants)) {
        throw new InvoiceException(InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权选用该发票");
      }
      assertInvoiceNotInvalidated(invoice);
      if (evaluatedInvoices.add(invoice.getId())) {
        complianceReports.add(
            complianceEngine.evaluate(
                invoice,
                linesByInvoice.getOrDefault(invoice.getId(), List.of()),
                entities,
                rule,
                request.requireVerifiedOverride()));
      }

      List<InvoiceAllocationEntity> existingActive =
          activeByInvoice.getOrDefault(invoice.getId(), List.of());
      SplitMode resolvedMode =
          resolveAndCheckSplitMode(invoice, item, existingActive, activeModes);

      AllocationCalculationResult calc =
          computeItemAllocation(
              actor,
              invoice,
              item,
              resolvedMode,
              linesById,
              grants,
              existingActive,
              taxpayerType,
              effectiveBasis,
              invoiceBuckets,
              lineBuckets,
              actorClaimRunning);
      results.add(calc);
      grossTotal = grossTotal.add(calc.allocatedGross());
      netTotal = netTotal.add(calc.allocatedNet());
      taxTotal = taxTotal.add(calc.allocatedTax());
      deductibleTaxTotal = deductibleTaxTotal.add(calc.deductibleTaxAmount());
      expenseBookTotal = expenseBookTotal.add(calc.expenseBookAmount());
    }

    InvoiceComplianceReport combinedReport = complianceEngine.merge(complianceReports);
    boolean blocked = "BLOCKED".equals(combinedReport.overallLevel());
    return new AllocationPreviewResponse(
        results,
        grossTotal,
        netTotal,
        taxTotal,
        deductibleTaxTotal,
        expenseBookTotal,
        combinedReport,
        blocked);
  }

  @Override
  @Transactional
  public ReserveAllocationsReceipt reserveForCurrentActor(
      final ReserveAllocationsCommand command) {
    ActorScope actor = actorAccess.requireTenantActor();
    ReserveAllocationsCommand bound =
        new ReserveAllocationsCommand(
            actor.tenantId(),
            actor.userId(),
            command == null ? null : command.idempotencyKey(),
            command == null ? null : command.sourceAppId(),
            command == null ? null : command.sourceFormId(),
            command == null ? null : command.sourceRecordId(),
            command == null ? null : command.sourceDetailRowId(),
            command == null ? null : command.workflowInstanceId(),
            command == null ? null : command.budgetBasisOverride(),
            command == null ? null : command.requireVerifiedOverride(),
            command == null ? List.of() : command.items());
    return reserveInternal(actor, bound);
  }

  @Override
  @Transactional
  public ReserveAllocationsReceipt reserveAllocations(final ReserveAllocationsCommand command) {
    if (command == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "预占请求不能为空");
    }
    ActorScope actor = actorAccess.forRemoteCall(command.tenantId(), command.actorId());
    return reserveInternal(actor, command);
  }

  private ReserveAllocationsReceipt reserveInternal(
      final ActorScope actor, final ReserveAllocationsCommand command) {
    validateReserveCommand(command);
    String tenantId = actor.tenantId();
    String cmdKey = command.idempotencyKey().trim();

    // 1. Deadlock-free deterministic ascending-ID pessimistic write locking FIRST so concurrent
    // duplicate commands linearize before checking commandIdempotencyKey.
    Set<String> sortedInvoiceIds = collectSortedInvoiceIds(command.items());
    List<InvoiceEntity> lockedInvoices =
        invoiceRepository.findByTenantIdAndIdInOrderByIdForUpdate(tenantId, sortedInvoiceIds);
    Map<String, InvoiceEntity> invoicesById = new LinkedHashMap<>();
    for (InvoiceEntity inv : lockedInvoices) {
      invoicesById.put(inv.getId(), inv);
    }
    for (String requestedId : sortedInvoiceIds) {
      if (!invoicesById.containsKey(requestedId)) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票：" + requestedId);
      }
    }

    // 2. Re-check idempotency key INSIDE the FOR UPDATE lock before mutating balances.
    List<InvoiceAllocationEntity> existingReplay =
        allocationRepository.findByTenantIdAndCommandIdempotencyKeyOrderByCreatedAtAsc(
            tenantId, cmdKey);
    if (!existingReplay.isEmpty()) {
      boolean sameClaimant =
          actor.userId() != null
              && existingReplay.stream()
                  .allMatch(a -> actor.userId().equals(a.getClaimantUserId()));
      if (!sameClaimant) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_IDEMPOTENCY_KEY_CONFLICT,
            "该幂等键已被其他申领请求占用，请更换幂等键后重试");
      }
      boolean allLocked =
          existingReplay.stream().allMatch(a -> invoicesById.containsKey(a.getInvoiceId()));
      return buildReceipt(
          tenantId, cmdKey, true, existingReplay, allLocked ? invoicesById : null, null);
    }

    List<InvoiceLineEntity> lockedLines =
        lineRepository.findByInvoiceIdInOrderByIdForUpdate(sortedInvoiceIds);
    Map<String, InvoiceLineEntity> linesById = new LinkedHashMap<>();
    Map<String, List<InvoiceLineEntity>> linesByInvoice = new LinkedHashMap<>();
    for (InvoiceLineEntity line : lockedLines) {
      linesById.put(line.getId(), line);
      linesByInvoice.computeIfAbsent(line.getInvoiceId(), k -> new ArrayList<>()).add(line);
    }

    Map<String, List<InvoiceShareGrantEntity>> grantsByInvoice =
        shareGrantRepository
            .findByTenantIdAndInvoiceIdInAndGrantStatus(
                tenantId, sortedInvoiceIds, InvoiceAccessPolicy.GRANT_ACTIVE)
            .stream()
            .collect(Collectors.groupingBy(InvoiceShareGrantEntity::getInvoiceId));
    Map<String, List<InvoiceAllocationEntity>> activeByInvoice =
        allocationRepository
            .findByInvoiceIdInAndAllocationStatusIn(sortedInvoiceIds, ACTIVE_ALLOCATION_STATUSES)
            .stream()
            .collect(Collectors.groupingBy(InvoiceAllocationEntity::getInvoiceId));

    InvoiceComplianceRuleEntity rule =
        tenantDefaults.ensureComplianceRule(tenantId, actor.userId());
    List<InvoiceAccountingEntity> entities =
        tenantDefaults.ensureDefaultEntity(tenantId, actor.userId());
    InvoiceAccountingEntity defaultEntity =
        tenantDefaults.resolveDefaultEntity(tenantId, actor.userId());
    BudgetBasis effectiveBasis = resolveBudgetBasis(command.budgetBasisOverride(), rule);
    TaxpayerType taxpayerType =
        InvoiceViewMapper.parseEnum(
            TaxpayerType.class, defaultEntity.getTaxpayerType(), TaxpayerType.GENERAL);

    Map<String, RunningBucket> invoiceBuckets = new HashMap<>();
    Map<String, RunningBucket> lineBuckets = new HashMap<>();
    Map<String, SplitMode> activeModes = new HashMap<>();
    Map<String, BigDecimal> actorClaimRunning = new HashMap<>();
    Set<String> complianceChecked = new LinkedHashSet<>();

    Instant now = clock.instant();
    List<InvoiceAllocationEntity> savedAllocations = new ArrayList<>();
    int idx = 0;

    for (AllocationLineRequest item : command.items()) {
      InvoiceEntity invoice = requireFound(invoicesById, item.invoiceId());
      List<InvoiceShareGrantEntity> grants =
          grantsByInvoice.getOrDefault(invoice.getId(), List.of());
      if (!accessPolicy.canAllocate(actor, invoice, grants)) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_ACCESS_DENIED, "当前用户无权使用发票 " + invoice.getId());
      }
      assertInvoiceNotInvalidated(invoice);

      if (complianceChecked.add(invoice.getId())) {
        InvoiceComplianceReport report =
            complianceEngine.evaluate(
                invoice,
                linesByInvoice.getOrDefault(invoice.getId(), List.of()),
                entities,
                rule,
                command.requireVerifiedOverride());
        if ("BLOCKED".equals(report.overallLevel())) {
          throw new InvoiceException(
              InvoiceErrorCode.INVOICE_COMPLIANCE_BLOCKED,
              "发票未通过税务合规拦截校验，无法提交预占",
              Map.of("invoiceId", invoice.getId(), "complianceReport", report));
        }
      }

      List<InvoiceAllocationEntity> existingActive =
          activeByInvoice.getOrDefault(invoice.getId(), List.of());
      SplitMode resolvedMode =
          resolveAndCheckSplitMode(invoice, item, existingActive, activeModes);

      AllocationCalculationResult calc =
          computeItemAllocation(
              actor,
              invoice,
              item,
              resolvedMode,
              linesById,
              grants,
              existingActive,
              taxpayerType,
              effectiveBasis,
              invoiceBuckets,
              lineBuckets,
              actorClaimRunning);

      InvoiceAllocationEntity alloc = new InvoiceAllocationEntity();
      alloc.setId(UUID.randomUUID().toString());
      alloc.setTenantId(tenantId);
      alloc.setInvoiceId(invoice.getId());
      alloc.setInvoiceLineId(calc.invoiceLineId());
      alloc.setIdempotencyKey(cmdKey + "#" + idx);
      alloc.setCommandIdempotencyKey(cmdKey);
      alloc.setSplitMode(calc.splitMode().name());
      alloc.setSourceAppId(trimToNull(command.sourceAppId()));
      alloc.setSourceFormId(trimToNull(command.sourceFormId()));
      alloc.setSourceRecordId(command.sourceRecordId().trim());
      alloc.setSourceDetailRowId(trimToNull(command.sourceDetailRowId()));
      alloc.setWorkflowInstanceId(trimToNull(command.workflowInstanceId()));
      alloc.setClaimantUserId(actor.userId());
      alloc.setExpenseSubjectCode(trimToNull(item.expenseSubjectCode()));
      alloc.setBudgetLedgerId(trimToNull(item.budgetLedgerId()));
      alloc.setAllocatedGross(calc.allocatedGross());
      alloc.setAllocatedNet(calc.allocatedNet());
      alloc.setAllocatedTax(calc.allocatedTax());
      alloc.setTaxDeductible(calc.taxDeductible());
      alloc.setDeductibleTaxAmount(calc.deductibleTaxAmount());
      alloc.setBudgetBasis(calc.budgetBasis().name());
      alloc.setExpenseBookAmount(calc.expenseBookAmount());
      alloc.setAllocationStatus(AllocationStatus.RESERVED.name());
      alloc.setPriorStatus(null);
      alloc.setReason("业务单据提交同步预占");
      alloc.setCreatedAt(now);
      alloc.setUpdatedAt(now);
      alloc.setCreatedBy(actor.userId());
      alloc.setUpdatedBy(actor.userId());
      savedAllocations.add(allocationRepository.save(alloc));

      if (calc.invoiceLineId() != null) {
        InvoiceLineEntity line = linesById.get(calc.invoiceLineId());
        line.setReservedGross(line.getReservedGross().add(calc.allocatedGross()));
        line.setReservedNet(line.getReservedNet().add(calc.allocatedNet()));
        line.setReservedTax(line.getReservedTax().add(calc.allocatedTax()));
        line.setUpdatedAt(now);
        lineRepository.save(line);
      }

      invoice.setReservedGross(invoice.getReservedGross().add(calc.allocatedGross()));
      invoice.setReservedNet(invoice.getReservedNet().add(calc.allocatedNet()));
      invoice.setReservedTax(invoice.getReservedTax().add(calc.allocatedTax()));
      invoice.setUsageStatus(InvoiceViewMapper.deriveUsageStatus(invoice).name());
      invoice.setUpdatedAt(now);
      invoice.setUpdatedBy(actor.userId());
      invoiceRepository.save(invoice);

      recordEvent(
          alloc,
          "RESERVE",
          actor.userId(),
          calc.allocatedGross(),
          calc.allocatedNet(),
          calc.allocatedTax(),
          null,
          AllocationStatus.RESERVED.name(),
          "业务单据提交预占",
          now);
      idx++;
    }

    return buildReceipt(tenantId, cmdKey, false, savedAllocations, invoicesById, linesById);
  }

  @Override
  @Transactional
  public int consumeForCurrentActor(final SettleAllocationsCommand command) {
    ActorScope actor = actorAccess.requirePoolManager();
    SettleAllocationsCommand bound =
        new SettleAllocationsCommand(
            actor.tenantId(),
            actor.userId(),
            command == null ? null : command.idempotencyKey(),
            command == null ? null : command.sourceRecordId(),
            command == null ? null : command.workflowInstanceId(),
            command == null ? null : command.reason());
    return consumeAllocations(bound);
  }

  @Override
  @Transactional
  public int consumeAllocations(final SettleAllocationsCommand command) {
    validateSettleCommand(command);
    String tenantId = command.tenantId().trim();
    // 1. Discover invoice IDs via scalar query (no allocation entities enter JPA L1 cache yet).
    List<String> candidateInvoiceIds =
        allocationRepository.findDistinctInvoiceIdsByTenantIdAndSourceRecordId(
            tenantId, command.sourceRecordId().trim());
    if (candidateInvoiceIds.isEmpty()) {
      return 0;
    }

    // 2. Acquire deterministic ascending-ID FOR UPDATE locks BEFORE reading allocation state.
    Set<String> sortedInvoiceIds = new TreeSet<>(candidateInvoiceIds);
    final Map<String, InvoiceEntity> invoicesById = lockInvoicesMap(tenantId, sortedInvoiceIds);
    final Map<String, InvoiceLineEntity> linesById = lockLinesMap(sortedInvoiceIds);

    // 3. Re-fetch allocation rows freshly inside the lock to eliminate concurrent double-settle.
    List<InvoiceAllocationEntity> matched = findMatchingSettlementAllocations(tenantId, command);
    if (matched.isEmpty()) {
      return 0;
    }
    for (InvoiceAllocationEntity alloc : matched) {
      if (AllocationStatus.RISK_FLAGGED.name().equals(alloc.getAllocationStatus())) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_RISK_BLOCKED,
            "单据关联的发票已触发红冲或作废高风险阻断，禁止审批核销放行",
            Map.of("allocationId", alloc.getId(), "invoiceId", alloc.getInvoiceId()));
      }
    }

    List<InvoiceAllocationEntity> toConsume =
        matched.stream()
            .filter(a -> AllocationStatus.RESERVED.name().equals(a.getAllocationStatus()))
            .toList();
    if (toConsume.isEmpty()) {
      return 0;
    }

    Instant now = clock.instant();
    String actorId = command.actorId().trim();
    String reason =
        trimToNull(command.reason()) == null ? "审批通过正式核销" : command.reason().trim();

    for (InvoiceAllocationEntity alloc : toConsume) {
      InvoiceEntity invoice = invoicesById.get(alloc.getInvoiceId());
      if (invoice != null) {
        assertInvoiceNotInvalidated(invoice);
        invoice.setReservedGross(nonNegativeSubtract(invoice.getReservedGross(), alloc.getAllocatedGross()));
        invoice.setReservedNet(nonNegativeSubtract(invoice.getReservedNet(), alloc.getAllocatedNet()));
        invoice.setReservedTax(nonNegativeSubtract(invoice.getReservedTax(), alloc.getAllocatedTax()));
        invoice.setConsumedGross(invoice.getConsumedGross().add(alloc.getAllocatedGross()));
        invoice.setConsumedNet(invoice.getConsumedNet().add(alloc.getAllocatedNet()));
        invoice.setConsumedTax(invoice.getConsumedTax().add(alloc.getAllocatedTax()));
        invoice.setUsageStatus(InvoiceViewMapper.deriveUsageStatus(invoice).name());
        invoice.setUpdatedAt(now);
        invoice.setUpdatedBy(actorId);
        invoiceRepository.save(invoice);
      }
      if (alloc.getInvoiceLineId() != null) {
        InvoiceLineEntity line = linesById.get(alloc.getInvoiceLineId());
        if (line != null) {
          line.setReservedGross(nonNegativeSubtract(line.getReservedGross(), alloc.getAllocatedGross()));
          line.setReservedNet(nonNegativeSubtract(line.getReservedNet(), alloc.getAllocatedNet()));
          line.setReservedTax(nonNegativeSubtract(line.getReservedTax(), alloc.getAllocatedTax()));
          line.setConsumedGross(line.getConsumedGross().add(alloc.getAllocatedGross()));
          line.setConsumedNet(line.getConsumedNet().add(alloc.getAllocatedNet()));
          line.setConsumedTax(line.getConsumedTax().add(alloc.getAllocatedTax()));
          line.setUpdatedAt(now);
          lineRepository.save(line);
        }
      }
      String before = alloc.getAllocationStatus();
      String wfId = trimToNull(command.workflowInstanceId());
      if (wfId != null && trimToNull(alloc.getWorkflowInstanceId()) == null) {
        alloc.setWorkflowInstanceId(wfId);
      }
      alloc.setPriorStatus(before);
      alloc.setAllocationStatus(AllocationStatus.CONSUMED.name());
      alloc.setReason(reason);
      alloc.setUpdatedAt(now);
      alloc.setUpdatedBy(actorId);
      allocationRepository.save(alloc);

      recordEvent(
          alloc,
          "CONSUME",
          actorId,
          alloc.getAllocatedGross(),
          alloc.getAllocatedNet(),
          alloc.getAllocatedTax(),
          before,
          AllocationStatus.CONSUMED.name(),
          reason,
          now);
    }
    return toConsume.size();
  }

  @Override
  @Transactional
  public int releaseForCurrentActor(final SettleAllocationsCommand command) {
    ActorScope actor = actorAccess.requirePoolManager();
    SettleAllocationsCommand bound =
        new SettleAllocationsCommand(
            actor.tenantId(),
            actor.userId(),
            command == null ? null : command.idempotencyKey(),
            command == null ? null : command.sourceRecordId(),
            command == null ? null : command.workflowInstanceId(),
            command == null ? null : command.reason());
    return releaseAllocations(bound);
  }

  @Override
  @Transactional
  public int releaseAllocations(final SettleAllocationsCommand command) {
    validateSettleCommand(command);
    String tenantId = command.tenantId().trim();
    // 1. Discover invoice IDs via scalar query (no allocation entities enter JPA L1 cache yet).
    List<String> candidateInvoiceIds =
        allocationRepository.findDistinctInvoiceIdsByTenantIdAndSourceRecordId(
            tenantId, command.sourceRecordId().trim());
    if (candidateInvoiceIds.isEmpty()) {
      return 0;
    }

    // 2. Acquire deterministic ascending-ID FOR UPDATE locks BEFORE reading allocation state.
    Set<String> sortedInvoiceIds = new TreeSet<>(candidateInvoiceIds);
    final Map<String, InvoiceEntity> invoicesById = lockInvoicesMap(tenantId, sortedInvoiceIds);
    final Map<String, InvoiceLineEntity> linesById = lockLinesMap(sortedInvoiceIds);

    // 3. Re-fetch allocation rows freshly inside the lock.
    List<InvoiceAllocationEntity> matched = findMatchingSettlementAllocations(tenantId, command);
    List<InvoiceAllocationEntity> toRelease =
        matched.stream()
            .filter(
                a ->
                    AllocationStatus.RESERVED.name().equals(a.getAllocationStatus())
                        || AllocationStatus.RISK_FLAGGED.name().equals(a.getAllocationStatus()))
            .toList();
    if (toRelease.isEmpty()) {
      return 0;
    }

    Instant now = clock.instant();
    String actorId = command.actorId().trim();
    String reason =
        trimToNull(command.reason()) == null ? "单据驳回或撤回释放预占" : command.reason().trim();

    for (InvoiceAllocationEntity alloc : toRelease) {
      boolean wasConsumed =
          AllocationStatus.RISK_FLAGGED.name().equals(alloc.getAllocationStatus())
              && AllocationStatus.CONSUMED.name().equals(alloc.getPriorStatus());
      InvoiceEntity invoice = invoicesById.get(alloc.getInvoiceId());
      if (invoice != null) {
        if (wasConsumed) {
          invoice.setConsumedGross(nonNegativeSubtract(invoice.getConsumedGross(), alloc.getAllocatedGross()));
          invoice.setConsumedNet(nonNegativeSubtract(invoice.getConsumedNet(), alloc.getAllocatedNet()));
          invoice.setConsumedTax(nonNegativeSubtract(invoice.getConsumedTax(), alloc.getAllocatedTax()));
        } else {
          invoice.setReservedGross(nonNegativeSubtract(invoice.getReservedGross(), alloc.getAllocatedGross()));
          invoice.setReservedNet(nonNegativeSubtract(invoice.getReservedNet(), alloc.getAllocatedNet()));
          invoice.setReservedTax(nonNegativeSubtract(invoice.getReservedTax(), alloc.getAllocatedTax()));
        }
        invoice.setUsageStatus(InvoiceViewMapper.deriveUsageStatus(invoice).name());
        invoice.setUpdatedAt(now);
        invoice.setUpdatedBy(actorId);
        invoiceRepository.save(invoice);
      }
      if (alloc.getInvoiceLineId() != null) {
        InvoiceLineEntity line = linesById.get(alloc.getInvoiceLineId());
        if (line != null) {
          if (wasConsumed) {
            line.setConsumedGross(nonNegativeSubtract(line.getConsumedGross(), alloc.getAllocatedGross()));
            line.setConsumedNet(nonNegativeSubtract(line.getConsumedNet(), alloc.getAllocatedNet()));
            line.setConsumedTax(nonNegativeSubtract(line.getConsumedTax(), alloc.getAllocatedTax()));
          } else {
            line.setReservedGross(nonNegativeSubtract(line.getReservedGross(), alloc.getAllocatedGross()));
            line.setReservedNet(nonNegativeSubtract(line.getReservedNet(), alloc.getAllocatedNet()));
            line.setReservedTax(nonNegativeSubtract(line.getReservedTax(), alloc.getAllocatedTax()));
          }
          line.setUpdatedAt(now);
          lineRepository.save(line);
        }
      }

      String before = alloc.getAllocationStatus();
      String wfId = trimToNull(command.workflowInstanceId());
      if (wfId != null && trimToNull(alloc.getWorkflowInstanceId()) == null) {
        alloc.setWorkflowInstanceId(wfId);
      }
      alloc.setPriorStatus(before);
      alloc.setAllocationStatus(AllocationStatus.RELEASED.name());
      alloc.setReason(reason);
      alloc.setUpdatedAt(now);
      alloc.setUpdatedBy(actorId);
      allocationRepository.save(alloc);

      recordEvent(
          alloc,
          "RELEASE",
          actorId,
          alloc.getAllocatedGross().negate(),
          alloc.getAllocatedNet().negate(),
          alloc.getAllocatedTax().negate(),
          before,
          AllocationStatus.RELEASED.name(),
          reason,
          now);
    }
    return toRelease.size();
  }

  @Override
  public InvoiceComplianceReport prePaymentReverify(
      final String tenantId, final String actorId, final String sourceRecordId) {
    return verificationService.reverifyForSourceRecord(tenantId, actorId, sourceRecordId);
  }

  @Override
  @Transactional(readOnly = true)
  public long countActiveReservations(final String tenantId) {
    if (tenantId == null || tenantId.isBlank()) {
      return 0L;
    }
    return allocationRepository.countByTenantIdAndAllocationStatus(
        tenantId.trim(), AllocationStatus.RESERVED.name());
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceTraceabilityView traceByInvoice(final String invoiceId) {
    ActorScope actor = actorAccess.requireTenantActor();
    InvoiceEntity invoice =
        invoiceRepository
            .findByTenantIdAndIdAndDeletedAtIsNull(actor.tenantId(), invoiceId)
            .orElseThrow(() -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票"));
    List<InvoiceShareGrantEntity> activeGrants =
        shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
            actor.tenantId(), invoiceId, InvoiceAccessPolicy.GRANT_ACTIVE);
    if (!accessPolicy.canView(actor, invoice, activeGrants)) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权查看该发票的去向溯源");
    }

    List<InvoiceLineEntity> lines = lineRepository.findByInvoiceIdOrderByLineNoAsc(invoiceId);
    InvoiceComplianceRuleEntity rule =
        tenantDefaults.readComplianceRuleOrDefault(actor.tenantId());
    List<InvoiceAccountingEntity> entities =
        tenantDefaults.readEntitiesOrFallback(actor.tenantId());
    InvoiceComplianceReport report =
        complianceEngine.evaluate(invoice, lines, entities, rule, null);

    List<InvoiceAllocationEntity> allAllocations =
        allocationRepository.findByTenantIdAndInvoiceIdOrderByCreatedAtAsc(
            actor.tenantId(), invoiceId);
    List<AllocationView> allocViews =
        allAllocations.stream().map(viewMapper::toAllocationView).toList();
    List<AllocationEventView> eventViews =
        eventRepository.findByInvoiceIdOrderByCreatedAtAsc(invoiceId).stream()
            .map(viewMapper::toAllocationEventView)
            .toList();

    BigDecimal reservedTotal = InvoiceAllocationCalculator.scaleMoney(invoice.getReservedGross());
    BigDecimal consumedTotal = InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedGross());
    BigDecimal releasedTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    int activeAllocCount = 0;
    for (InvoiceAllocationEntity alloc : allAllocations) {
      if (AllocationStatus.RELEASED.name().equals(alloc.getAllocationStatus())) {
        releasedTotal = releasedTotal.add(InvoiceAllocationCalculator.scaleMoney(alloc.getAllocatedGross()));
      } else {
        activeAllocCount++;
      }
    }
    BigDecimal availableTotal = InvoiceViewMapper.availableGross(invoice);
    BigDecimal totalAmount = InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount());
    boolean balanced =
        consumedTotal.add(reservedTotal).add(availableTotal).compareTo(totalAmount) == 0;
    String summary =
        "已核销 ¥"
            + consumedTotal.toPlainString()
            + " + 审批中 ¥"
            + reservedTotal.toPlainString()
            + " + 剩余 ¥"
            + availableTotal.toPlainString()
            + " = 票面 ¥"
            + totalAmount.toPlainString()
            + (balanced ? "（账目平衡）" : "（待核对）");

    boolean canManage = accessPolicy.canManage(actor, invoice);
    InvoiceView invoiceView =
        viewMapper.toInvoiceView(
            invoice,
            lines,
            report,
            activeGrants.size(),
            activeAllocCount,
            canManage && activeAllocCount == 0,
            canManage);
    return new InvoiceTraceabilityView(
        invoiceView,
        allocViews,
        eventViews,
        reservedTotal,
        consumedTotal,
        releasedTotal,
        availableTotal,
        balanced,
        summary);
  }

  @Override
  @Transactional(readOnly = true)
  public List<AllocationView> traceBySourceRecord(final String sourceRecordId) {
    ActorScope actor = actorAccess.requireTenantActor();
    if (sourceRecordId == null || sourceRecordId.isBlank()) {
      return List.of();
    }
    List<InvoiceAllocationEntity> rows =
        allocationRepository.findByTenantIdAndSourceRecordIdOrderByCreatedAtAsc(
            actor.tenantId(), sourceRecordId.trim());
    if (rows.isEmpty()) {
      return List.of();
    }
    if (actorAccess.canViewPool(actor)
        || rows.stream().anyMatch(r -> actor.userId().equals(r.getClaimantUserId()))) {
      return rows.stream().map(viewMapper::toAllocationView).toList();
    }
    Set<String> linkedInvoiceIds =
        rows.stream()
            .map(InvoiceAllocationEntity::getInvoiceId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    Map<String, InvoiceEntity> invoicesById = loadInvoicesReadOnly(actor.tenantId(), linkedInvoiceIds);
    Set<String> ownedInvoiceIds = new LinkedHashSet<>();
    for (InvoiceEntity inv : invoicesById.values()) {
      if (accessPolicy.isOwner(actor, inv)) {
        ownedInvoiceIds.add(inv.getId());
      }
    }
    if (ownedInvoiceIds.isEmpty()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权查看该业务单据关联的发票分摊记录");
    }
    return rows.stream()
        .filter(r -> ownedInvoiceIds.contains(r.getInvoiceId()))
        .map(viewMapper::toAllocationView)
        .toList();
  }

  private AllocationCalculationResult computeItemAllocation(
      final ActorScope actor,
      final InvoiceEntity invoice,
      final AllocationLineRequest item,
      final SplitMode resolvedMode,
      final Map<String, InvoiceLineEntity> linesById,
      final List<InvoiceShareGrantEntity> activeGrants,
      final List<InvoiceAllocationEntity> existingActive,
      final TaxpayerType taxpayerType,
      final BudgetBasis effectiveBasis,
      final Map<String, RunningBucket> invoiceBuckets,
      final Map<String, RunningBucket> lineBuckets,
      final Map<String, BigDecimal> actorClaimRunning) {
    RunningBucket invBucket =
        invoiceBuckets.computeIfAbsent(
            invoice.getId(),
            k ->
                new RunningBucket(
                    InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount()),
                    InvoiceAllocationCalculator.scaleMoney(invoice.getAmountExclTax()),
                    InvoiceAllocationCalculator.scaleMoney(invoice.getTaxAmount()),
                    InvoiceAllocationCalculator.scaleMoney(invoice.getReservedGross())
                        .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedGross())),
                    InvoiceAllocationCalculator.scaleMoney(invoice.getReservedNet())
                        .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedNet())),
                    InvoiceAllocationCalculator.scaleMoney(invoice.getReservedTax())
                        .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedTax()))));

    InvoiceCategory category =
        InvoiceViewMapper.parseEnum(
            InvoiceCategory.class, invoice.getInvoiceCategory(), InvoiceCategory.OTHER);

    AllocationCalculationResult result;
    if (resolvedMode == SplitMode.BY_LINE) {
      InvoiceLineEntity line = linesById.get(item.invoiceLineId());
      if (line == null || !invoice.getId().equals(line.getInvoiceId())) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票商品明细行：" + item.invoiceLineId());
      }
      RunningBucket lineBucket =
          lineBuckets.computeIfAbsent(
              line.getId(),
              k ->
                  new RunningBucket(
                      InvoiceAllocationCalculator.scaleMoney(line.getLineGross()),
                      InvoiceAllocationCalculator.scaleMoney(line.getLineNet()),
                      InvoiceAllocationCalculator.scaleMoney(line.getLineTax()),
                      InvoiceAllocationCalculator.scaleMoney(line.getReservedGross())
                          .add(InvoiceAllocationCalculator.scaleMoney(line.getConsumedGross())),
                      InvoiceAllocationCalculator.scaleMoney(line.getReservedNet())
                          .add(InvoiceAllocationCalculator.scaleMoney(line.getConsumedNet())),
                      InvoiceAllocationCalculator.scaleMoney(line.getReservedTax())
                          .add(InvoiceAllocationCalculator.scaleMoney(line.getConsumedTax()))));
      result =
          calculator.calculate(
              new CalculationInput(
                  invoice.getId(),
                  line.getId(),
                  SplitMode.BY_LINE,
                  category,
                  taxpayerType,
                  effectiveBasis,
                  line.isDeductibleDefault(),
                  item.taxDeductibleOverride(),
                  line.getTaxRate(),
                  lineBucket.totalGross,
                  lineBucket.totalNet,
                  lineBucket.totalTax,
                  lineBucket.usedGross,
                  lineBucket.usedNet,
                  lineBucket.usedTax,
                  item.requestedGross()));
      if (result.allocatedGross().compareTo(invBucket.remainingGross()) > 0) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_QUOTA_EXCEEDED,
            "发票剩余可用额度 ¥"
                + invBucket.remainingGross().toPlainString()
                + "，不足本次申领 ¥"
                + result.allocatedGross().toPlainString());
      }
      lineBucket.addUsed(result.allocatedGross(), result.allocatedNet(), result.allocatedTax());
    } else {
      boolean defaultDeductible =
          InvoiceAllocationCalculator.isCategoryDeductibleEligible(category);
      result =
          calculator.calculate(
              new CalculationInput(
                  invoice.getId(),
                  null,
                  resolvedMode,
                  category,
                  taxpayerType,
                  effectiveBasis,
                  defaultDeductible,
                  item.taxDeductibleOverride(),
                  null,
                  invBucket.totalGross,
                  invBucket.totalNet,
                  invBucket.totalTax,
                  invBucket.usedGross,
                  invBucket.usedNet,
                  invBucket.usedTax,
                  item.requestedGross()));
    }

    // Enforce optional cross-user maxShareGross cap.
    BigDecimal shareCap = accessPolicy.resolveShareCap(actor, invoice, activeGrants);
    if (shareCap != null) {
      BigDecimal priorActorUsed =
          actorClaimRunning.computeIfAbsent(
              invoice.getId(),
              k ->
                  existingActive.stream()
                      .filter(a -> actor.userId().equals(a.getClaimantUserId()))
                      .map(a -> InvoiceAllocationCalculator.scaleMoney(a.getAllocatedGross()))
                      .reduce(InvoiceAllocationCalculator.ZERO_MONEY, BigDecimal::add));
      BigDecimal newActorUsed = priorActorUsed.add(result.allocatedGross());
      if (newActorUsed.compareTo(shareCap) > 0) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_SHARE_LIMIT_EXCEEDED,
            "超出持票人授权的共享使用上限 ¥"
                + shareCap.toPlainString()
                + "（累计申领 ¥"
                + newActorUsed.toPlainString()
                + "）",
            Map.of(
                "invoiceId", invoice.getId(),
                "maxShareGross", shareCap.toPlainString(),
                "attemptedTotal", newActorUsed.toPlainString()));
      }
      actorClaimRunning.put(invoice.getId(), newActorUsed);
    }

    invBucket.addUsed(result.allocatedGross(), result.allocatedNet(), result.allocatedTax());
    return result;
  }

  private SplitMode resolveAndCheckSplitMode(
      final InvoiceEntity invoice,
      final AllocationLineRequest item,
      final List<InvoiceAllocationEntity> existingActive,
      final Map<String, SplitMode> commandActiveModes) {
    SplitMode requested;
    if (item.invoiceLineId() != null && !item.invoiceLineId().isBlank()) {
      requested = SplitMode.BY_LINE;
    } else if (item.splitMode() == SplitMode.BY_LINE) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "按明细行分拆（BY_LINE）必须指定 invoiceLineId");
    } else if (item.splitMode() == SplitMode.BY_AMOUNT) {
      requested = SplitMode.BY_AMOUNT;
    } else {
      BigDecimal total = InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount());
      BigDecimal req = item.requestedGross();
      requested =
          req != null && InvoiceAllocationCalculator.scaleMoney(req).compareTo(total) < 0
              ? SplitMode.BY_AMOUNT
              : SplitMode.FULL;
    }

    SplitMode existingMode = commandActiveModes.get(invoice.getId());
    if (existingMode == null) {
      for (InvoiceAllocationEntity alloc : existingActive) {
        SplitMode mode = InvoiceViewMapper.parseEnum(SplitMode.class, alloc.getSplitMode(), SplitMode.FULL);
        if (mode == SplitMode.BY_LINE || mode == SplitMode.BY_AMOUNT) {
          existingMode = mode;
          break;
        }
      }
    }

    if (existingMode == SplitMode.BY_LINE && requested != SplitMode.BY_LINE) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_SPLIT_MODE_CONFLICT,
          "该发票已采用按明细行（BY_LINE）分拆占用，后续复用须继续按明细行认领",
          Map.of("invoiceId", invoice.getId(), "existingMode", "BY_LINE", "requestedMode", requested.name()));
    }
    if (existingMode == SplitMode.BY_AMOUNT && requested == SplitMode.BY_LINE) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_SPLIT_MODE_CONFLICT,
          "该发票已采用按金额（BY_AMOUNT）分拆占用，不可混用按明细行认领模式",
          Map.of("invoiceId", invoice.getId(), "existingMode", "BY_AMOUNT", "requestedMode", "BY_LINE"));
    }

    if (requested == SplitMode.BY_LINE || requested == SplitMode.BY_AMOUNT) {
      commandActiveModes.put(invoice.getId(), requested);
    }
    return requested;
  }

  private ReserveAllocationsReceipt buildReceipt(
      final String tenantId,
      final String cmdKey,
      final boolean replay,
      final List<InvoiceAllocationEntity> allocations,
      final Map<String, InvoiceEntity> knownInvoices,
      final Map<String, InvoiceLineEntity> knownLines) {
    Set<String> invoiceIds =
        allocations.stream()
            .map(InvoiceAllocationEntity::getInvoiceId)
            .collect(Collectors.toCollection(TreeSet::new));
    Map<String, InvoiceEntity> invoicesById =
        knownInvoices != null ? knownInvoices : loadInvoicesReadOnly(tenantId, invoiceIds);
    Map<String, InvoiceLineEntity> linesById =
        knownLines != null
            ? knownLines
            : lineRepository.findByInvoiceIdInOrderByInvoiceIdAscLineNoAsc(invoiceIds).stream()
                .collect(Collectors.toMap(InvoiceLineEntity::getId, l -> l));

    List<AllocationView> views = new ArrayList<>();
    BigDecimal grossTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal netTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal taxTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal deductibleTotal = InvoiceAllocationCalculator.ZERO_MONEY;
    BigDecimal expenseBookTotal = InvoiceAllocationCalculator.ZERO_MONEY;

    for (InvoiceAllocationEntity alloc : allocations) {
      AllocationView view = viewMapper.toAllocationView(alloc);
      views.add(view);
      grossTotal = grossTotal.add(view.allocatedGross());
      netTotal = netTotal.add(view.allocatedNet());
      taxTotal = taxTotal.add(view.allocatedTax());
      deductibleTotal = deductibleTotal.add(view.deductibleTaxAmount());
      expenseBookTotal = expenseBookTotal.add(view.expenseBookAmount());
    }

    Map<String, Object> fieldSnapshot =
        viewMapper.buildFieldInvoiceSnapshot(
            views,
            invoicesById,
            linesById,
            grossTotal,
            netTotal,
            taxTotal,
            deductibleTotal,
            expenseBookTotal);

    return new ReserveAllocationsReceipt(
        cmdKey,
        replay,
        views,
        grossTotal,
        netTotal,
        taxTotal,
        deductibleTotal,
        expenseBookTotal,
        fieldSnapshot);
  }

  private void recordEvent(
      final InvoiceAllocationEntity alloc,
      final String eventType,
      final String actorUserId,
      final BigDecimal deltaGross,
      final BigDecimal deltaNet,
      final BigDecimal deltaTax,
      final String beforeStatus,
      final String afterStatus,
      final String reason,
      final Instant now) {
    InvoiceAllocationEventEntity event = new InvoiceAllocationEventEntity();
    event.setId(UUID.randomUUID().toString());
    event.setTenantId(alloc.getTenantId());
    event.setAllocationId(alloc.getId());
    event.setInvoiceId(alloc.getInvoiceId());
    event.setEventType(eventType);
    event.setActorUserId(actorUserId);
    event.setSourceRecordId(alloc.getSourceRecordId());
    event.setWorkflowInstanceId(alloc.getWorkflowInstanceId());
    event.setDeltaGross(deltaGross);
    event.setDeltaNet(deltaNet);
    event.setDeltaTax(deltaTax);
    event.setBeforeStatus(beforeStatus);
    event.setAfterStatus(afterStatus);
    event.setSnapshotJson(jsonSupport.toJson(viewMapper.toAllocationView(alloc)));
    event.setReason(reason);
    event.setCreatedAt(now);
    eventRepository.save(event);
  }

  private List<InvoiceAllocationEntity> findMatchingSettlementAllocations(
      final String tenantId, final SettleAllocationsCommand command) {
    List<InvoiceAllocationEntity> rows =
        allocationRepository.findByTenantIdAndSourceRecordIdOrderByCreatedAtAsc(
            tenantId, command.sourceRecordId().trim());
    String wfFilter = trimToNull(command.workflowInstanceId());
    if (wfFilter == null) {
      return rows;
    }
    return rows.stream()
        .filter(
            a -> {
              String existingWf = trimToNull(a.getWorkflowInstanceId());
              return existingWf == null || wfFilter.equals(existingWf);
            })
        .toList();
  }

  private Map<String, InvoiceEntity> lockInvoicesMap(
      final String tenantId, final Set<String> sortedIds) {
    Map<String, InvoiceEntity> map = new LinkedHashMap<>();
    for (InvoiceEntity inv :
        invoiceRepository.findByTenantIdAndIdInOrderByIdForUpdate(tenantId, sortedIds)) {
      map.put(inv.getId(), inv);
    }
    return map;
  }

  private Map<String, InvoiceLineEntity> lockLinesMap(final Set<String> sortedInvoiceIds) {
    Map<String, InvoiceLineEntity> map = new LinkedHashMap<>();
    for (InvoiceLineEntity line :
        lineRepository.findByInvoiceIdInOrderByIdForUpdate(sortedInvoiceIds)) {
      map.put(line.getId(), line);
    }
    return map;
  }

  private Map<String, InvoiceEntity> loadInvoicesReadOnly(
      final String tenantId, final Set<String> invoiceIds) {
    Map<String, InvoiceEntity> map = new LinkedHashMap<>();
    for (String id : invoiceIds) {
      invoiceRepository
          .findByTenantIdAndIdAndDeletedAtIsNull(tenantId, id)
          .ifPresent(inv -> map.put(inv.getId(), inv));
    }
    return map;
  }

  private static Map<String, InvoiceLineEntity> indexLines(
      final Map<String, List<InvoiceLineEntity>> grouped) {
    Map<String, InvoiceLineEntity> result = new LinkedHashMap<>();
    grouped.values().forEach(list -> list.forEach(line -> result.put(line.getId(), line)));
    return result;
  }

  private static Set<String> collectSortedInvoiceIds(final List<AllocationLineRequest> items) {
    Set<String> sorted = new TreeSet<>();
    for (AllocationLineRequest item : items) {
      if (item == null || item.invoiceId() == null || item.invoiceId().isBlank()) {
        throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "分摊条目缺少 invoiceId");
      }
      sorted.add(item.invoiceId().trim());
    }
    return sorted;
  }

  private static InvoiceEntity requireFound(
      final Map<String, InvoiceEntity> map, final String invoiceId) {
    InvoiceEntity found = map.get(invoiceId.trim());
    if (found == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票：" + invoiceId);
    }
    return found;
  }

  private static void assertInvoiceNotInvalidated(final InvoiceEntity invoice) {
    InvoiceVerifyStatus status =
        InvoiceViewMapper.parseEnum(
            InvoiceVerifyStatus.class, invoice.getVerifyStatus(), InvoiceVerifyStatus.UNVERIFIED);
    if (status == InvoiceVerifyStatus.VOIDED
        || status == InvoiceVerifyStatus.RED_FLUSHED
        || status == InvoiceVerifyStatus.PARTIAL_RED_FLUSHED
        || status == InvoiceVerifyStatus.ABNORMAL) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_RISK_BLOCKED,
          "发票当前处于异常税局状态（" + status.name() + "），禁止预占或核销",
          Map.of("invoiceId", invoice.getId(), "verifyStatus", status.name()));
    }
  }

  private static BudgetBasis resolveBudgetBasis(
      final BudgetBasis override, final InvoiceComplianceRuleEntity rule) {
    if (override != null) {
      return override;
    }
    return InvoiceViewMapper.parseEnum(
        BudgetBasis.class, rule.getDefaultBudgetBasis(), BudgetBasis.GROSS);
  }

  private static void validateReserveCommand(final ReserveAllocationsCommand command) {
    if (command == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "预占命令不能为空");
    }
    if (trimToNull(command.idempotencyKey()) == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "预占命令必须提供 idempotencyKey");
    }
    if (trimToNull(command.sourceRecordId()) == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "预占命令必须提供 sourceRecordId");
    }
    if (command.items() == null || command.items().isEmpty()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "预占命令至少需要包含一条发票分摊项");
    }
  }

  private static void validateSettleCommand(final SettleAllocationsCommand command) {
    if (command == null
        || trimToNull(command.tenantId()) == null
        || trimToNull(command.actorId()) == null
        || trimToNull(command.sourceRecordId()) == null) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "核销/释放命令必须提供 tenantId、actorId 与 sourceRecordId");
    }
  }

  private static BigDecimal nonNegativeSubtract(final BigDecimal current, final BigDecimal delta) {
    BigDecimal result =
        InvoiceAllocationCalculator.scaleMoney(current)
            .subtract(InvoiceAllocationCalculator.scaleMoney(delta));
    return result.signum() < 0 ? InvoiceAllocationCalculator.ZERO_MONEY : result;
  }

  private static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static final class RunningBucket {
    private final BigDecimal totalGross;
    private final BigDecimal totalNet;
    private final BigDecimal totalTax;
    private BigDecimal usedGross;
    private BigDecimal usedNet;
    private BigDecimal usedTax;

    private RunningBucket(
        final BigDecimal totalGross,
        final BigDecimal totalNet,
        final BigDecimal totalTax,
        final BigDecimal usedGross,
        final BigDecimal usedNet,
        final BigDecimal usedTax) {
      this.totalGross = totalGross;
      this.totalNet = totalNet;
      this.totalTax = totalTax;
      this.usedGross = usedGross;
      this.usedNet = usedNet;
      this.usedTax = usedTax;
    }

    private BigDecimal remainingGross() {
      return totalGross.subtract(usedGross);
    }

    private void addUsed(
        final BigDecimal gross, final BigDecimal net, final BigDecimal tax) {
      this.usedGross = this.usedGross.add(gross);
      this.usedNet = this.usedNet.add(net);
      this.usedTax = this.usedTax.add(tax);
    }
  }
}
