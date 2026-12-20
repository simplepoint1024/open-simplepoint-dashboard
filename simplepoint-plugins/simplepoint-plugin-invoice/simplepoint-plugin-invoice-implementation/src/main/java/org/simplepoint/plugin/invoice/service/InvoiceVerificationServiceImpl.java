package org.simplepoint.plugin.invoice.service;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEventEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceLineEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceRiskAlertEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceVerificationEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ResolveRiskAlertRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyInvoiceRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;
import org.simplepoint.plugin.invoice.api.service.InvoiceVerificationService;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationOutcome;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationRequest;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationEventRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceLineRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRiskAlertRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceShareGrantRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceVerificationRepository;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry.ResolvedVerificationProvider;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.AuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.AuditIdentityRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Implements two-stage invoice authenticity verification (initial + pre-payment/manual reverify),
 * authoritative backfill, red-flush/void cross-workflow risk cascading, and risk alert ticket
 * management. All outbound verification provider calls run strictly outside database transactions
 * and {@code FOR UPDATE} row locks.
 */
@Service
public class InvoiceVerificationServiceImpl
    implements InvoiceVerificationService, InvoiceVerificationOperations {

  private static final List<String> ACTIVE_STATUSES =
      List.of(AllocationStatus.RESERVED.name(), AllocationStatus.CONSUMED.name());

  private static final Set<String> RISK_EXCLUDED_PARAMS =
      Set.of("page", "size", "sort", "invoiceNo");

  private static final Set<String> RISK_BARE_LIKE_FIELDS = Set.of("title", "invoiceId");

  private final InvoiceRepository invoiceRepository;
  private final InvoiceLineRepository lineRepository;
  private final InvoiceAllocationRepository allocationRepository;
  private final InvoiceAllocationEventRepository eventRepository;
  private final InvoiceVerificationRepository verificationRepository;
  private final InvoiceRiskAlertRepository riskAlertRepository;
  private final InvoiceShareGrantRepository shareGrantRepository;
  private final InvoiceProviderRegistry providerRegistry;
  private final InvoiceTenantDefaults tenantDefaults;
  private final InvoiceComplianceEngine complianceEngine;
  private final InvoiceAccessPolicy accessPolicy;
  private final InvoiceActorAccess actorAccess;
  private final InvoiceViewMapper viewMapper;
  private final InvoiceJsonSupport jsonSupport;
  private final @Nullable PlatformTransactionManager transactionManager;
  private final @Nullable AuditIdentityDirectory auditIdentityDirectory;
  private final Clock clock;

  /** Creates the verification service using the system UTC clock and Spring transaction manager. */
  @Autowired
  public InvoiceVerificationServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceAllocationEventRepository eventRepository,
      final InvoiceVerificationRepository verificationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceProviderRegistry providerRegistry,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final ObjectProvider<PlatformTransactionManager> transactionManagerProvider,
      final ObjectProvider<AuditIdentityDirectory> auditIdentityDirectoryProvider) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        eventRepository,
        verificationRepository,
        riskAlertRepository,
        shareGrantRepository,
        providerRegistry,
        tenantDefaults,
        complianceEngine,
        accessPolicy,
        actorAccess,
        viewMapper,
        jsonSupport,
        transactionManagerProvider == null ? null : transactionManagerProvider.getIfAvailable(),
        auditIdentityDirectoryProvider == null
            ? null
            : auditIdentityDirectoryProvider.getIfAvailable(),
        Clock.systemUTC());
  }

  InvoiceVerificationServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceAllocationEventRepository eventRepository,
      final InvoiceVerificationRepository verificationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceProviderRegistry providerRegistry,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final Clock clock) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        eventRepository,
        verificationRepository,
        riskAlertRepository,
        shareGrantRepository,
        providerRegistry,
        tenantDefaults,
        complianceEngine,
        accessPolicy,
        actorAccess,
        viewMapper,
        jsonSupport,
        (PlatformTransactionManager) null,
        (AuditIdentityDirectory) null,
        clock);
  }

  InvoiceVerificationServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceAllocationEventRepository eventRepository,
      final InvoiceVerificationRepository verificationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceProviderRegistry providerRegistry,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        eventRepository,
        verificationRepository,
        riskAlertRepository,
        shareGrantRepository,
        providerRegistry,
        tenantDefaults,
        complianceEngine,
        accessPolicy,
        actorAccess,
        viewMapper,
        jsonSupport,
        transactionManager,
        null,
        clock);
  }

  InvoiceVerificationServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceAllocationEventRepository eventRepository,
      final InvoiceVerificationRepository verificationRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceProviderRegistry providerRegistry,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final @Nullable PlatformTransactionManager transactionManager,
      final @Nullable AuditIdentityDirectory auditIdentityDirectory,
      final Clock clock) {
    this.invoiceRepository = invoiceRepository;
    this.lineRepository = lineRepository;
    this.allocationRepository = allocationRepository;
    this.eventRepository = eventRepository;
    this.verificationRepository = verificationRepository;
    this.riskAlertRepository = riskAlertRepository;
    this.shareGrantRepository = shareGrantRepository;
    this.providerRegistry = providerRegistry;
    this.tenantDefaults = tenantDefaults;
    this.complianceEngine = complianceEngine;
    this.accessPolicy = accessPolicy;
    this.actorAccess = actorAccess;
    this.viewMapper = viewMapper;
    this.jsonSupport = jsonSupport;
    this.transactionManager = transactionManager;
    this.auditIdentityDirectory = auditIdentityDirectory;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public VerificationView verifyInvoice(
      final String invoiceId, final VerifyInvoiceRequest request) {
    ActorScope actor = actorAccess.requireTenantActor();
    VerifyStage stage =
        request == null || request.stage() == null ? VerifyStage.MANUAL : request.stage();
    String providerCode = request == null ? null : request.providerCode();

    // 1. Short read transaction: authorize caller, snapshot invoice fields, and resolve provider.
    VerificationCallPlan plan =
        inReadTx(
            () -> {
              InvoiceEntity invoice =
                  invoiceRepository
                      .findByTenantIdAndIdAndDeletedAtIsNull(actor.tenantId(), invoiceId)
                      .orElseThrow(
                          () ->
                              new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票"));
              List<InvoiceShareGrantEntity> activeGrants =
                  shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
                      actor.tenantId(), invoiceId, InvoiceAccessPolicy.GRANT_ACTIVE);
              boolean owner = accessPolicy.isOwner(actor, invoice);
              if (!owner
                  && (!accessPolicy.canView(actor, invoice, activeGrants)
                      || !actorAccess.canVerify(actor))) {
                throw new InvoiceException(
                    InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权对该发票发起真伪查验");
              }
              return buildCallPlan(invoice, stage, providerCode);
            });

    // 2. External verification call runs completely outside any DB transaction or row lock.
    InvoiceVerificationOutcome outcome =
        plan.resolved().spi().verify(plan.spiRequest(), plan.resolved().config());

    // 3. Short write transaction: lock row, re-validate identity/amounts, persist & cascade risk.
    return inWriteTx(
        () ->
            persistVerificationOutcome(
                    actor.tenantId(), invoiceId, actor.userId(), stage, plan, outcome)
                .orElseThrow(
                    () -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票")));
  }

  @Override
  public Optional<VerificationView> verifyById(
      final String tenantId,
      final String invoiceId,
      final String actorUserId,
      final VerifyStage stage,
      final String explicitProviderCode) {
    Optional<VerificationCallPlan> planOpt =
        inReadTx(
            () ->
                invoiceRepository
                    .findByTenantIdAndIdAndDeletedAtIsNull(tenantId, invoiceId)
                    .map(inv -> buildCallPlan(inv, stage, explicitProviderCode)));
    if (planOpt.isEmpty()) {
      return Optional.empty();
    }
    VerificationCallPlan plan = planOpt.get();
    InvoiceVerificationOutcome outcome =
        plan.resolved().spi().verify(plan.spiRequest(), plan.resolved().config());
    return inWriteTx(
        () ->
            persistVerificationOutcome(tenantId, invoiceId, actorUserId, stage, plan, outcome));
  }

  @Override
  public InvoiceComplianceReport reverifyRecord(final String sourceRecordId) {
    ActorScope actor = actorAccess.requireTenantActor();
    if (sourceRecordId == null || sourceRecordId.isBlank()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "业务单据标识不能为空");
    }
    String trimmedRecordId = sourceRecordId.trim();
    if (!actorAccess.canVerify(actor)) {
      boolean authorized =
          Boolean.TRUE.equals(
              inReadTx(
                  () -> {
                    List<InvoiceAllocationEntity> rows =
                        allocationRepository.findByTenantIdAndSourceRecordIdOrderByCreatedAtAsc(
                            actor.tenantId(), trimmedRecordId);
                    if (rows.isEmpty()) {
                      return false;
                    }
                    if (rows.stream().anyMatch(r -> actor.userId().equals(r.getClaimantUserId()))) {
                      return true;
                    }
                    Set<String> linkedIds =
                        rows.stream()
                            .map(InvoiceAllocationEntity::getInvoiceId)
                            .collect(Collectors.toCollection(LinkedHashSet::new));
                    boolean hasAnyInvoice = false;
                    for (String linkedId : linkedIds) {
                      Optional<InvoiceEntity> invOpt =
                          invoiceRepository.findByTenantIdAndIdAndDeletedAtIsNull(
                              actor.tenantId(), linkedId);
                      if (invOpt.isPresent()) {
                        hasAnyInvoice = true;
                        if (!accessPolicy.isOwner(actor, invOpt.get())) {
                          return false;
                        }
                      }
                    }
                    return hasAnyInvoice;
                  }));
      if (!authorized) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权对该业务单据关联发票发起复验");
      }
    }
    return reverifyForSourceRecord(actor.tenantId(), actor.userId(), trimmedRecordId);
  }

  @Override
  public InvoiceComplianceReport reverifyForSourceRecord(
      final String tenantId, final String actorUserId, final String sourceRecordId) {
    if (sourceRecordId == null || sourceRecordId.isBlank()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "业务单据标识不能为空");
    }
    String trimmedRecordId = sourceRecordId.trim();
    Set<String> invoiceIds =
        inReadTx(
            () -> {
              List<InvoiceAllocationEntity> recordAllocations =
                  allocationRepository.findByTenantIdAndSourceRecordIdOrderByCreatedAtAsc(
                      tenantId, trimmedRecordId);
              Set<String> ids = new TreeSet<>();
              for (InvoiceAllocationEntity alloc : recordAllocations) {
                if (AllocationStatus.RESERVED.name().equals(alloc.getAllocationStatus())
                    || AllocationStatus.RISK_FLAGGED.name().equals(alloc.getAllocationStatus())) {
                  ids.add(alloc.getInvoiceId());
                }
              }
              return ids;
            });
    if (invoiceIds == null || invoiceIds.isEmpty()) {
      return new InvoiceComplianceReport("PASS", List.of());
    }

    // Verify each distinct invoice outside any outer transaction or row lock.
    for (String invoiceId : invoiceIds) {
      verifyById(tenantId, invoiceId, actorUserId, VerifyStage.PRE_PAYMENT, null);
    }

    return inReadTx(
        () -> {
          List<InvoiceEntity> invoices = new ArrayList<>();
          for (String invoiceId : invoiceIds) {
            invoiceRepository
                .findByTenantIdAndIdAndDeletedAtIsNull(tenantId, invoiceId)
                .ifPresent(invoices::add);
          }
          Map<String, List<InvoiceLineEntity>> linesByInvoice =
              lineRepository.findByInvoiceIdInOrderByInvoiceIdAscLineNoAsc(invoiceIds).stream()
                  .collect(Collectors.groupingBy(InvoiceLineEntity::getInvoiceId));
          InvoiceComplianceRuleEntity rule = tenantDefaults.readComplianceRuleOrDefault(tenantId);
          List<InvoiceAccountingEntity> entities = tenantDefaults.readEntitiesOrFallback(tenantId);
          List<InvoiceComplianceReport> reports = new ArrayList<>();
          for (InvoiceEntity invoice : invoices) {
            reports.add(
                complianceEngine.evaluate(
                    invoice,
                    linesByInvoice.getOrDefault(invoice.getId(), List.of()),
                    entities,
                    rule,
                    null));
          }
          return complianceEngine.merge(reports);
        });
  }

  @Override
  @Transactional(readOnly = true)
  public List<VerificationView> listVerifications(final String invoiceId) {
    ActorScope actor = actorAccess.requireTenantActor();
    InvoiceEntity invoice =
        invoiceRepository
            .findByTenantIdAndIdAndDeletedAtIsNull(actor.tenantId(), invoiceId)
            .orElseThrow(
                () -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票"));
    List<InvoiceShareGrantEntity> activeGrants =
        shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
            actor.tenantId(), invoiceId, InvoiceAccessPolicy.GRANT_ACTIVE);
    if (!accessPolicy.canView(actor, invoice, activeGrants)) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权查看该发票的验真记录");
    }
    return verificationRepository
        .findByTenantIdAndInvoiceIdOrderByVerifiedAtDesc(actor.tenantId(), invoiceId)
        .stream()
        .map(viewMapper::toVerificationView)
        .toList();
  }

  @Override
  public InvoicePageView<RiskAlertView> listRiskAlerts(
      final RiskAlertStatus status,
      final RiskAlertType alertType,
      final int page,
      final int size) {
    ActorScope actor = actorAccess.requireRisksViewer();
    Specification<InvoiceRiskAlertEntity> baseSpec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          predicates.add(cb.equal(root.get("tenantId"), actor.tenantId()));
          if (status != null) {
            predicates.add(cb.equal(root.get("status"), status.name()));
          }
          if (alertType != null) {
            predicates.add(cb.equal(root.get("alertType"), alertType.name()));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };
    Page<RiskAlertView> views =
        inReadTx(
            () ->
                InvoiceTableQuerySupport.executeJpaPage(
                        riskAlertRepository,
                        RiskAlertView.class,
                        Map.of(),
                        InvoiceTableQuerySupport.boundedPageable(page, size),
                        baseSpec,
                        null,
                        List.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
                    .map(viewMapper::toRiskAlertView));
    return InvoiceTableQuerySupport.toPageView(enrichRiskAlerts(actor.tenantId(), views));
  }

  @Override
  public Page<RiskAlertView> queryRiskAlertsPage(
      final String invoiceNo, final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = actorAccess.requireRisksViewer();
    String effectiveInvoiceNo = trimToNull(invoiceNo);
    if (effectiveInvoiceNo == null && filters != null) {
      effectiveInvoiceNo = trimToNull(filters.get("invoiceNo"));
    }
    Map<String, String> preparedFilters =
        InvoiceTableQuerySupport.prepareFilters(
            filters, RISK_EXCLUDED_PARAMS, Map.of(), RISK_BARE_LIKE_FIELDS);

    Specification<InvoiceRiskAlertEntity> baseSpec =
        buildRiskAlertBaseSpec(actor.tenantId(), effectiveInvoiceNo);
    Page<RiskAlertView> views =
        inReadTx(
            () ->
                InvoiceTableQuerySupport.executeJpaPage(
                        riskAlertRepository,
                        RiskAlertView.class,
                        preparedFilters,
                        pageable,
                        baseSpec,
                        null,
                        List.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
                    .map(viewMapper::toRiskAlertView));
    return enrichRiskAlerts(actor.tenantId(), views);
  }

  private Page<RiskAlertView> enrichRiskAlerts(
      final String tenantId, final Page<RiskAlertView> page) {
    if (page == null || page.isEmpty()) {
      return page;
    }
    String resolvedByAccess = FieldPermissionPolicy.access(RiskAlertView.class, "resolvedBy");
    boolean resolveUsers =
        auditIdentityDirectory != null
            && !FieldPermissionPolicy.hidden(resolvedByAccess)
            && !"MASKED".equals(resolvedByAccess);
    String invoiceIdAccess = FieldPermissionPolicy.access(RiskAlertView.class, "invoiceId");
    boolean resolveInvoices =
        !FieldPermissionPolicy.hidden(invoiceIdAccess) && !"MASKED".equals(invoiceIdAccess);

    Set<String> userIds = new LinkedHashSet<>();
    Set<String> invoiceIds = new LinkedHashSet<>();
    for (RiskAlertView row : page.getContent()) {
      if (resolveUsers) {
        String resolvedBy = trimToNull(row.resolvedBy());
        if (resolvedBy != null
            && resolvedBy.length() <= 64
            && !"***".equals(resolvedBy)
            && userIds.size() < 100) {
          userIds.add(resolvedBy);
        }
      }
      if (resolveInvoices) {
        String invId = trimToNull(row.invoiceId());
        if (invId != null && invId.length() <= 64 && !"***".equals(invId) && invoiceIds.size() < 100) {
          invoiceIds.add(invId);
        }
        String relInvId = trimToNull(row.relatedInvoiceId());
        if (relInvId != null && relInvId.length() <= 64 && !"***".equals(relInvId) && invoiceIds.size() < 100) {
          invoiceIds.add(relInvId);
        }
      }
    }
    if (userIds.isEmpty() && invoiceIds.isEmpty()) {
      return page;
    }
    Map<String, String> userMap = Map.of();
    if (!userIds.isEmpty()) {
      try {
        AuditIdentityLabels labels =
            auditIdentityDirectory.resolve(
                new AuditIdentityRequest(tenantId, false, userIds, Set.of()));
        userMap = labels == null ? Map.of() : labels.users();
      } catch (RuntimeException ignored) {
        userMap = Map.of();
      }
    }
    Map<String, String> invoiceMap = new java.util.LinkedHashMap<>();
    if (!invoiceIds.isEmpty()) {
      try {
        for (InvoiceEntity inv : invoiceRepository.findAllById(invoiceIds)) {
          if (inv != null && Objects.equals(tenantId, inv.getTenantId())) {
            String no = trimToNull(inv.getInvoiceNo());
            String seller = trimToNull(inv.getSellerName());
            String label =
                no != null && seller != null
                    ? no + " · " + seller
                    : (no != null ? no : seller);
            if (label != null) {
              invoiceMap.put(inv.getId(), label);
            }
          }
        }
      } catch (RuntimeException ignored) {
        // Keep best-effort enrichment non-fatal.
      }
    }
    Map<String, String> finalUserMap = userMap;
    List<RiskAlertView> enriched =
        page.getContent().stream()
            .map(
                row -> {
                  Map<String, ReferenceLabel> labels = new java.util.LinkedHashMap<>();
                  if (row.displayLabels() != null) {
                    labels.putAll(row.displayLabels());
                  }
                  if (resolveUsers) {
                    String resolvedBy = trimToNull(row.resolvedBy());
                    if (resolvedBy != null) {
                      labels.put(
                          "resolvedBy",
                          ReferenceLabel.of(resolvedBy, finalUserMap.get(resolvedBy)));
                    }
                  }
                  if (resolveInvoices) {
                    String invId = trimToNull(row.invoiceId());
                    if (invId != null && invoiceMap.containsKey(invId)) {
                      labels.put("invoiceId", ReferenceLabel.of(invId, invoiceMap.get(invId)));
                    }
                    String relInvId = trimToNull(row.relatedInvoiceId());
                    if (relInvId != null && invoiceMap.containsKey(relInvId)) {
                      labels.put(
                          "relatedInvoiceId", ReferenceLabel.of(relInvId, invoiceMap.get(relInvId)));
                    }
                  }
                  if (labels.isEmpty()) {
                    return row;
                  }
                  return new RiskAlertView(
                      row.id(),
                      row.tenantId(),
                      row.invoiceId(),
                      row.alertType(),
                      row.severity(),
                      row.status(),
                      row.title(),
                      row.description(),
                      row.relatedInvoiceId(),
                      row.affectedRecordIds(),
                      row.affectedAllocationIds(),
                      row.resolutionNote(),
                      row.resolvedBy(),
                      row.resolvedAt(),
                      row.createdAt(),
                      row.updatedAt(),
                      Map.copyOf(labels));
                })
            .toList();
    return new PageImpl<>(enriched, page.getPageable(), page.getTotalElements());
  }

  @Override
  @Transactional
  public RiskAlertView resolveRiskAlert(
      final String alertId, final ResolveRiskAlertRequest request) {
    ActorScope actor = actorAccess.requireRisksManager();
    InvoiceRiskAlertEntity alert =
        riskAlertRepository
            .findByTenantIdAndId(actor.tenantId(), alertId)
            .orElseThrow(
                () -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的风险预警工单"));
    RiskAlertStatus target =
        request == null || request.status() == null ? RiskAlertStatus.RESOLVED : request.status();
    if (target == RiskAlertStatus.OPEN) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "风险工单仅支持更新为 ACKNOWLEDGED 或 RESOLVED");
    }
    Instant now = clock.instant();
    alert.setStatus(target.name());
    if (request != null && request.resolutionNote() != null) {
      alert.setResolutionNote(request.resolutionNote().trim());
    }
    if (target == RiskAlertStatus.RESOLVED) {
      alert.setResolvedBy(actor.userId());
      alert.setResolvedAt(now);
    }
    alert.setUpdatedAt(now);
    return viewMapper.toRiskAlertView(riskAlertRepository.save(alert));
  }

  @Override
  public InvoiceCapabilitiesView capabilities() {
    return actorAccess.capabilities();
  }

  @Override
  public InvoiceRiskAlertEntity createRiskAlert(
      final String tenantId,
      final String invoiceId,
      final RiskAlertType alertType,
      final String severity,
      final String title,
      final String description,
      final String relatedInvoiceId,
      final List<String> affectedRecordIds,
      final List<String> affectedAllocationIds) {
    Instant now = clock.instant();
    var existingOpt =
        riskAlertRepository
            .findFirstByTenantIdAndInvoiceIdAndAlertTypeAndStatusOrderByCreatedAtDesc(
                tenantId, invoiceId, alertType.name(), RiskAlertStatus.OPEN.name());
    if (existingOpt.isPresent()) {
      InvoiceRiskAlertEntity existing = existingOpt.get();
      existing.setSeverity(severity);
      existing.setTitle(title);
      existing.setDescription(description);
      if (relatedInvoiceId != null && !relatedInvoiceId.isBlank()) {
        existing.setRelatedInvoiceId(relatedInvoiceId);
      }
      Set<String> mergedRecords =
          new LinkedHashSet<>(jsonSupport.parseStringList(existing.getAffectedRecordIdsJson()));
      if (affectedRecordIds != null) {
        mergedRecords.addAll(affectedRecordIds);
      }
      Set<String> mergedAllocations =
          new LinkedHashSet<>(jsonSupport.parseStringList(existing.getAffectedAllocationIdsJson()));
      if (affectedAllocationIds != null) {
        mergedAllocations.addAll(affectedAllocationIds);
      }
      existing.setAffectedRecordIdsJson(jsonSupport.toJson(new ArrayList<>(mergedRecords)));
      existing.setAffectedAllocationIdsJson(jsonSupport.toJson(new ArrayList<>(mergedAllocations)));
      existing.setUpdatedAt(now);
      return riskAlertRepository.save(existing);
    }

    InvoiceRiskAlertEntity alert = new InvoiceRiskAlertEntity();
    alert.setId(UUID.randomUUID().toString());
    alert.setTenantId(tenantId);
    alert.setInvoiceId(invoiceId);
    alert.setAlertType(alertType.name());
    alert.setSeverity(severity);
    alert.setStatus(RiskAlertStatus.OPEN.name());
    alert.setTitle(title);
    alert.setDescription(description);
    alert.setRelatedInvoiceId(relatedInvoiceId);
    alert.setAffectedRecordIdsJson(jsonSupport.toJson(affectedRecordIds));
    alert.setAffectedAllocationIdsJson(jsonSupport.toJson(affectedAllocationIds));
    alert.setCreatedAt(now);
    alert.setUpdatedAt(now);
    return riskAlertRepository.save(alert);
  }

  private VerificationCallPlan buildCallPlan(
      final InvoiceEntity invoice,
      final VerifyStage stage,
      final @Nullable String explicitProviderCode) {
    ResolvedVerificationProvider resolved =
        providerRegistry.resolveVerification(invoice.getTenantId(), explicitProviderCode);
    InvoiceVerificationRequest spiRequest =
        new InvoiceVerificationRequest(
            invoice.getId(),
            InvoiceViewMapper.parseEnum(
                InvoiceCategory.class, invoice.getInvoiceCategory(), InvoiceCategory.OTHER),
            invoice.getInvoiceNo(),
            invoice.getInvoiceCode(),
            invoice.getCheckCode(),
            invoice.getIssueDate(),
            InvoiceAllocationCalculator.scaleMoney(invoice.getAmountExclTax()),
            InvoiceAllocationCalculator.scaleMoney(invoice.getTaxAmount()),
            InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount()),
            invoice.getBuyerName(),
            invoice.getBuyerTaxNo(),
            invoice.getSellerName(),
            invoice.getSellerTaxNo(),
            stage);
    return new VerificationCallPlan(resolved, spiRequest);
  }

  private Optional<VerificationView> persistVerificationOutcome(
      final String tenantId,
      final String invoiceId,
      final String actorUserId,
      final VerifyStage stage,
      final VerificationCallPlan plan,
      final InvoiceVerificationOutcome outcome) {
    List<InvoiceEntity> locked =
        invoiceRepository.findByTenantIdAndIdInOrderByIdForUpdate(tenantId, List.of(invoiceId));
    if (locked.isEmpty()) {
      return Optional.empty();
    }
    InvoiceEntity invoice = locked.get(0);
    assertUnchangedSinceSnapshot(invoice, plan.spiRequest());

    Instant now = clock.instant();
    InvoiceVerificationEntity record = new InvoiceVerificationEntity();
    record.setId(UUID.randomUUID().toString());
    record.setTenantId(invoice.getTenantId());
    record.setInvoiceId(invoice.getId());
    record.setVerifyStage(stage.name());
    record.setProviderId(plan.resolved().config().providerId());
    record.setProviderCode(plan.resolved().config().providerCode());
    record.setProviderType(plan.resolved().config().providerType());
    record.setVerifyStatus(outcome.verifyStatus().name());
    record.setProviderStatus(outcome.providerStatus());
    record.setSandbox(outcome.sandbox());
    record.setMessage(outcome.message());
    record.setRawPayloadJson(outcome.rawPayloadJson());
    record.setVerifiedBy(actorUserId);
    record.setVerifiedAt(now);
    final InvoiceVerificationEntity saved = verificationRepository.save(record);

    invoice.setVerifyStatus(outcome.verifyStatus().name());
    invoice.setLastVerifiedAt(now);
    backfillAuthoritativeFieldsIfUnused(invoice, outcome);
    invoice.setUpdatedAt(now);
    invoice.setUpdatedBy(actorUserId);
    invoiceRepository.save(invoice);

    if (isRiskInvalidStatus(outcome.verifyStatus())) {
      cascadeInvalidInvoiceRisk(invoice, outcome, actorUserId, now);
    }
    return Optional.of(viewMapper.toVerificationView(saved));
  }

  private static void assertUnchangedSinceSnapshot(
      final InvoiceEntity current, final InvoiceVerificationRequest snapshot) {
    boolean changed =
        !Objects.equals(trimToNull(current.getInvoiceNo()), trimToNull(snapshot.invoiceNo()))
            || !Objects.equals(
                trimToNull(current.getInvoiceCode()), trimToNull(snapshot.invoiceCode()))
            || !Objects.equals(current.getIssueDate(), snapshot.issueDate())
            || InvoiceAllocationCalculator.scaleMoney(current.getTotalAmount())
                    .compareTo(InvoiceAllocationCalculator.scaleMoney(snapshot.totalAmount()))
                != 0
            || InvoiceAllocationCalculator.scaleMoney(current.getAmountExclTax())
                    .compareTo(InvoiceAllocationCalculator.scaleMoney(snapshot.amountExclTax()))
                != 0
            || InvoiceAllocationCalculator.scaleMoney(current.getTaxAmount())
                    .compareTo(InvoiceAllocationCalculator.scaleMoney(snapshot.taxAmount()))
                != 0;
    if (changed) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_CONFLICT, "发票核心票面信息在查验期间已变更，请刷新后重新查验");
    }
  }

  private static Specification<InvoiceRiskAlertEntity> buildRiskAlertBaseSpec(
      final String tenantId, final @Nullable String rawInvoiceNo) {
    return (root, query, cb) -> {
      Predicate tenantPred = cb.equal(root.get("tenantId"), tenantId);
      if (rawInvoiceNo == null || rawInvoiceNo.isBlank()) {
        return tenantPred;
      }
      boolean exact = false;
      String token = rawInvoiceNo.trim();
      if (token.startsWith("equals:")) {
        exact = true;
        token = token.substring("equals:".length()).trim();
      } else if (token.startsWith("like:")) {
        token = token.substring("like:".length()).trim();
      }
      if (token.isEmpty()) {
        return tenantPred;
      }

      Subquery<String> matchedInvoiceSub = query.subquery(String.class);
      Root<InvoiceEntity> matchedInv = matchedInvoiceSub.from(InvoiceEntity.class);
      matchedInvoiceSub.select(matchedInv.get("id"));
      Predicate invoiceNoMatch =
          exact
              ? cb.equal(
                  cb.lower(cb.trim(matchedInv.get("invoiceNo"))),
                  token.toLowerCase(Locale.ROOT))
              : cb.like(
                  cb.lower(matchedInv.get("invoiceNo")),
                  InvoiceTableQuerySupport.containsLikePattern(token),
                  InvoiceTableQuerySupport.likeEscapeChar());
      matchedInvoiceSub.where(
          cb.equal(matchedInv.get("tenantId"), tenantId),
          cb.isNull(matchedInv.get("deletedAt")),
          cb.equal(matchedInv.get("id"), root.get("invoiceId")),
          cb.isNotNull(matchedInv.get("invoiceNo")),
          invoiceNoMatch);

      if (exact) {
        return cb.and(tenantPred, cb.exists(matchedInvoiceSub));
      }

      Subquery<String> anyInvoiceNoSub = query.subquery(String.class);
      Root<InvoiceEntity> invWithNo = anyInvoiceNoSub.from(InvoiceEntity.class);
      anyInvoiceNoSub.select(invWithNo.get("id"));
      anyInvoiceNoSub.where(
          cb.equal(invWithNo.get("tenantId"), tenantId),
          cb.isNull(invWithNo.get("deletedAt")),
          cb.equal(invWithNo.get("id"), root.get("invoiceId")),
          cb.isNotNull(invWithNo.get("invoiceNo")));

      Predicate titleFallback =
          cb.and(
              cb.not(cb.exists(anyInvoiceNoSub)),
              cb.like(
                  cb.lower(root.get("title")),
                  InvoiceTableQuerySupport.containsLikePattern(token),
                  InvoiceTableQuerySupport.likeEscapeChar()));
      return cb.and(tenantPred, cb.or(cb.exists(matchedInvoiceSub), titleFallback));
    };
  }

  private void cascadeInvalidInvoiceRisk(
      final InvoiceEntity invoice,
      final InvoiceVerificationOutcome outcome,
      final String actorUserId,
      final Instant now) {
    List<InvoiceAllocationEntity> impacted =
        allocationRepository.findByInvoiceIdAndAllocationStatusIn(invoice.getId(), ACTIVE_STATUSES);

    Set<String> affectedRecordIds = new LinkedHashSet<>();
    List<String> affectedAllocationIds = new ArrayList<>();
    int flaggedReservedCount = 0;
    int impactedConsumedCount = 0;

    for (InvoiceAllocationEntity alloc : impacted) {
      affectedAllocationIds.add(alloc.getId());
      if (alloc.getSourceRecordId() != null) {
        affectedRecordIds.add(alloc.getSourceRecordId());
      }
      if (AllocationStatus.RESERVED.name().equals(alloc.getAllocationStatus())) {
        String before = alloc.getAllocationStatus();
        alloc.setPriorStatus(before);
        alloc.setAllocationStatus(AllocationStatus.RISK_FLAGGED.name());
        alloc.setReason("发票复验状态异常（" + outcome.verifyStatus().name() + "），已阻断放行");
        alloc.setUpdatedAt(now);
        alloc.setUpdatedBy(actorUserId);
        allocationRepository.save(alloc);
        flaggedReservedCount++;

        InvoiceAllocationEventEntity event = new InvoiceAllocationEventEntity();
        event.setId(UUID.randomUUID().toString());
        event.setTenantId(invoice.getTenantId());
        event.setAllocationId(alloc.getId());
        event.setInvoiceId(invoice.getId());
        event.setEventType("RED_FLUSH_MARK");
        event.setActorUserId(actorUserId);
        event.setSourceRecordId(alloc.getSourceRecordId());
        event.setWorkflowInstanceId(alloc.getWorkflowInstanceId());
        event.setDeltaGross(BigDecimal.ZERO.setScale(2));
        event.setDeltaNet(BigDecimal.ZERO.setScale(2));
        event.setDeltaTax(BigDecimal.ZERO.setScale(2));
        event.setBeforeStatus(before);
        event.setAfterStatus(AllocationStatus.RISK_FLAGGED.name());
        event.setReason(outcome.message());
        event.setCreatedAt(now);
        eventRepository.save(event);
      } else if (AllocationStatus.CONSUMED.name().equals(alloc.getAllocationStatus())) {
        impactedConsumedCount++;
      }
    }

    RiskAlertType alertType =
        switch (outcome.verifyStatus()) {
          case RED_FLUSHED -> RiskAlertType.RED_FLUSHED;
          case VOIDED -> RiskAlertType.VOIDED;
          case PARTIAL_RED_FLUSHED -> RiskAlertType.PARTIAL_RED_FLUSHED;
          default -> RiskAlertType.VERIFY_FAILED;
        };
    String title =
        "发票异常预警（"
            + alertType.name()
            + "）"
            + (invoice.getInvoiceNo() == null ? "" : " · " + invoice.getInvoiceNo());
    String description =
        outcome.message()
            + "；已阻断在途分摊 "
            + flaggedReservedCount
            + " 笔，关联已核销分摊 "
            + impactedConsumedCount
            + " 笔（共影响 "
            + affectedRecordIds.size()
            + " 条业务单据）";
    createRiskAlert(
        invoice.getTenantId(),
        invoice.getId(),
        alertType,
        "HIGH",
        title,
        description,
        null,
        new ArrayList<>(affectedRecordIds),
        affectedAllocationIds);
  }

  private void backfillAuthoritativeFieldsIfUnused(
      final InvoiceEntity invoice, final InvoiceVerificationOutcome outcome) {
    if (outcome.sandbox() || outcome.verifyStatus() != InvoiceVerifyStatus.VERIFIED) {
      return;
    }
    BigDecimal used =
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedGross())
            .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedGross()));
    if (used.signum() > 0) {
      return;
    }
    if (outcome.authoritativeBuyerName() != null) {
      invoice.setBuyerName(outcome.authoritativeBuyerName());
    }
    if (outcome.authoritativeBuyerTaxNo() != null) {
      invoice.setBuyerTaxNo(outcome.authoritativeBuyerTaxNo());
    }
    if (outcome.authoritativeSellerName() != null) {
      invoice.setSellerName(outcome.authoritativeSellerName());
    }
    if (outcome.authoritativeSellerTaxNo() != null) {
      invoice.setSellerTaxNo(outcome.authoritativeSellerTaxNo());
    }
    if (outcome.authoritativeIssueDate() != null) {
      invoice.setIssueDate(outcome.authoritativeIssueDate());
    }
    if (outcome.authoritativeTotalAmount() != null) {
      invoice.setTotalAmount(
          InvoiceAllocationCalculator.scaleMoney(outcome.authoritativeTotalAmount()));
    }
    if (outcome.authoritativeAmountExclTax() != null) {
      invoice.setAmountExclTax(
          InvoiceAllocationCalculator.scaleMoney(outcome.authoritativeAmountExclTax()));
    }
    if (outcome.authoritativeTaxAmount() != null) {
      invoice.setTaxAmount(InvoiceAllocationCalculator.scaleMoney(outcome.authoritativeTaxAmount()));
    }
  }

  private <T> T inReadTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(true);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private <T> T inWriteTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(false);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private static boolean isRiskInvalidStatus(final InvoiceVerifyStatus status) {
    return status == InvoiceVerifyStatus.RED_FLUSHED
        || status == InvoiceVerifyStatus.VOIDED
        || status == InvoiceVerifyStatus.PARTIAL_RED_FLUSHED
        || status == InvoiceVerifyStatus.ABNORMAL;
  }

  private static @Nullable String trimToNull(final @Nullable String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private record VerificationCallPlan(
      ResolvedVerificationProvider resolved, InvoiceVerificationRequest spiRequest) {}
}
