package org.simplepoint.plugin.invoice.service;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceFileEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceLineEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ComplianceCheckItem;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateManualInvoiceRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateShareGrantRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceFilePayload;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceLineInput;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceUsageStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceWalletSummaryView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareGrantView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareTargetType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UploadParseResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;
import org.simplepoint.plugin.invoice.api.service.InvoiceWalletService;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceFileRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceLineRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRiskAlertRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceShareGrantRepository;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.simplepoint.plugin.invoice.service.parser.InvoiceParsingPipeline;
import org.simplepoint.plugin.invoice.service.parser.InvoiceParsingPipeline.PipelineOutcome;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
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
 * Core invoice wallet service coordinating file upload parsing, four-tier deduplication, initial
 * verification, scoped wallet queries ({@code MINE|SHARED|POOL|ALL}), editing/deletion guards, and
 * sharing grants. All external OCR, storage inspection, and verification calls run strictly outside
 * database transactions.
 */
@Service
public class InvoiceWalletServiceImpl
    implements InvoiceWalletService, InvoiceWalletSummaryQuery {

  private static final List<String> ACTIVE_ALLOC_STATUSES =
      List.of(
          AllocationStatus.RESERVED.name(),
          AllocationStatus.CONSUMED.name(),
          AllocationStatus.RISK_FLAGGED.name());

  private static final Set<String> WALLET_EXCLUDED_PARAMS =
      Set.of("page", "size", "sort", "scope", "keyword", "availableOnly");

  private static final Map<String, String> WALLET_FILTER_ALIASES =
      Map.of("category", "invoiceCategory", "reimburseStatus", "usageStatus");

  private static final Set<String> WALLET_BARE_LIKE_FIELDS =
      Set.of("invoiceNo", "invoiceCode", "sellerName", "buyerName", "sellerTaxNo", "buyerTaxNo");

  private static final long MAX_ARCHIVED_FILE_BYTES = 10L * 1024L * 1024L;

  private static final Set<String> SAFE_INLINE_CONTENT_TYPES =
      Set.of("application/pdf", "image/png", "image/jpeg", "image/webp");

  private final InvoiceRepository invoiceRepository;
  private final InvoiceLineRepository lineRepository;
  private final InvoiceAllocationRepository allocationRepository;
  private final InvoiceShareGrantRepository shareGrantRepository;
  private final InvoiceRiskAlertRepository riskAlertRepository;
  private final @Nullable InvoiceFileRepository invoiceFileRepository;
  private final InvoiceParsingPipeline parsingPipeline;
  private final InvoiceDedupEngine dedupEngine;
  private final InvoiceComplianceEngine complianceEngine;
  private final InvoiceTenantDefaults tenantDefaults;
  private final InvoiceVerificationOperations verificationService;
  private final InvoiceShareServiceImpl shareService;
  private final InvoiceAccessPolicy accessPolicy;
  private final InvoiceActorAccess actorAccess;
  private final InvoiceViewMapper viewMapper;
  private final ObjectStorageSourceService storageSourceService;
  private final @Nullable ContactsDirectory contactsDirectory;
  private final @Nullable PlatformTransactionManager transactionManager;
  private final Clock clock;

  /** Creates the wallet service using Spring dependency injection and the system UTC clock. */
  @Autowired
  public InvoiceWalletServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final ObjectProvider<InvoiceFileRepository> invoiceFileRepositoryProvider,
      final InvoiceParsingPipeline parsingPipeline,
      final InvoiceDedupEngine dedupEngine,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationService,
      final InvoiceShareServiceImpl shareService,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final ObjectProvider<ObjectStorageSourceService> storageSourceProvider,
      final ObjectProvider<ContactsDirectory> contactsDirectoryProvider,
      final ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        shareGrantRepository,
        riskAlertRepository,
        invoiceFileRepositoryProvider == null
            ? null
            : invoiceFileRepositoryProvider.getIfAvailable(),
        parsingPipeline,
        dedupEngine,
        complianceEngine,
        tenantDefaults,
        verificationService,
        shareService,
        accessPolicy,
        actorAccess,
        viewMapper,
        storageSourceProvider == null ? null : storageSourceProvider.getIfAvailable(),
        contactsDirectoryProvider == null ? null : contactsDirectoryProvider.getIfAvailable(),
        transactionManagerProvider == null ? null : transactionManagerProvider.getIfAvailable(),
        Clock.systemUTC());
  }

  InvoiceWalletServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceParsingPipeline parsingPipeline,
      final InvoiceDedupEngine dedupEngine,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationService,
      final InvoiceShareServiceImpl shareService,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final ObjectStorageSourceService storageSourceService,
      final Clock clock) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        shareGrantRepository,
        riskAlertRepository,
        null,
        parsingPipeline,
        dedupEngine,
        complianceEngine,
        tenantDefaults,
        verificationService,
        shareService,
        accessPolicy,
        actorAccess,
        viewMapper,
        storageSourceService,
        null,
        clock);
  }

  InvoiceWalletServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceParsingPipeline parsingPipeline,
      final InvoiceDedupEngine dedupEngine,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationService,
      final InvoiceShareServiceImpl shareService,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final ObjectStorageSourceService storageSourceService,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        shareGrantRepository,
        riskAlertRepository,
        null,
        parsingPipeline,
        dedupEngine,
        complianceEngine,
        tenantDefaults,
        verificationService,
        shareService,
        accessPolicy,
        actorAccess,
        viewMapper,
        storageSourceService,
        transactionManager,
        clock);
  }

  InvoiceWalletServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final @Nullable InvoiceFileRepository invoiceFileRepository,
      final InvoiceParsingPipeline parsingPipeline,
      final InvoiceDedupEngine dedupEngine,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationService,
      final InvoiceShareServiceImpl shareService,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final ObjectStorageSourceService storageSourceService,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this(
        invoiceRepository,
        lineRepository,
        allocationRepository,
        shareGrantRepository,
        riskAlertRepository,
        invoiceFileRepository,
        parsingPipeline,
        dedupEngine,
        complianceEngine,
        tenantDefaults,
        verificationService,
        shareService,
        accessPolicy,
        actorAccess,
        viewMapper,
        storageSourceService,
        null,
        transactionManager,
        clock);
  }

  InvoiceWalletServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceLineRepository lineRepository,
      final InvoiceAllocationRepository allocationRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final @Nullable InvoiceFileRepository invoiceFileRepository,
      final InvoiceParsingPipeline parsingPipeline,
      final InvoiceDedupEngine dedupEngine,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationService,
      final InvoiceShareServiceImpl shareService,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final ObjectStorageSourceService storageSourceService,
      final @Nullable ContactsDirectory contactsDirectory,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this.invoiceRepository = invoiceRepository;
    this.lineRepository = lineRepository;
    this.allocationRepository = allocationRepository;
    this.shareGrantRepository = shareGrantRepository;
    this.riskAlertRepository = riskAlertRepository;
    this.invoiceFileRepository = invoiceFileRepository;
    this.parsingPipeline = parsingPipeline;
    this.dedupEngine = dedupEngine;
    this.complianceEngine = complianceEngine;
    this.tenantDefaults = tenantDefaults;
    this.verificationService = verificationService;
    this.shareService = shareService;
    this.accessPolicy = accessPolicy;
    this.actorAccess = actorAccess;
    this.viewMapper = viewMapper;
    this.storageSourceService = storageSourceService;
    this.contactsDirectory = contactsDirectory;
    this.transactionManager = transactionManager;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public UploadParseResult uploadAndParse(
      final byte[] bytes,
      final String filename,
      final String contentType,
      final String providerCode,
      final OwnershipScope ownershipScope,
      final boolean autoVerify) {
    ActorScope actor = actorAccess.requireTenantActor();
    OwnershipScope scope = ownershipScope == null ? OwnershipScope.PRIVATE : ownershipScope;
    enforceEnterprisePoolWritePermission(actor, scope);

    // 1. Run L1/L2 parsing (including external OCR/AI Vision RPC) outside any DB transaction.
    PipelineOutcome outcome =
        parsingPipeline.parse(actor.tenantId(), bytes, filename, contentType, providerCode);

    // 2. Persist valid parsed drafts and deduplicated original file bytes in a short write tx.
    UploadPersistBatch batch =
        inWriteTx(
            () ->
                persistParsedOutcome(
                    actor, outcome, bytes, filename, contentType, scope, autoVerify));
    if (batch.reusableSingleResult() != null) {
      return batch.reusableSingleResult();
    }

    // 3. Execute optional initial verification strictly outside DB transactions and row locks.
    List<InvoiceView> finalViews = batch.savedViews();
    if (!batch.autoVerifyInvoiceIds().isEmpty()) {
      for (String invoiceId : batch.autoVerifyInvoiceIds()) {
        verificationService.verifyById(
            actor.tenantId(), invoiceId, actor.userId(), VerifyStage.INITIAL, null);
      }
      finalViews = inReadTx(() -> reloadSavedViews(actor, batch.savedViews()));
    }

    return new UploadParseResult(
        false,
        null,
        null,
        null,
        finalViews,
        outcome.drafts(),
        outcome.fileSha256(),
        null,
        filename,
        batch.warnings());
  }

  @Override
  public InvoiceView createManual(final CreateManualInvoiceRequest request) {
    ActorScope actor = actorAccess.requireTenantActor();
    validateManualRequest(request);
    OwnershipScope scope =
        request.ownershipScope() == null ? OwnershipScope.PRIVATE : request.ownershipScope();
    enforceEnterprisePoolWritePermission(actor, scope);

    // 1. Remote storage inspection runs outside any DB transaction.
    if (request.storageObjectId() != null
        && !request.storageObjectId().isBlank()
        && storageSourceService != null) {
      storageSourceService.inspectSource(
          request.storageObjectId().trim(), actor.tenantId(), "simplepoint-invoice");
    }

    // 2. Short local write transaction persists the invoice, lines, and compliance alerts.
    boolean autoVerify = Boolean.TRUE.equals(request.autoVerify());
    InvoiceView persisted =
        inWriteTx(() -> persistManualRequest(actor, request, scope));

    // 3. Optional initial verification runs outside DB transaction, then reloads final view.
    if (autoVerify && persisted.invoiceNo() != null) {
      verificationService.verifyById(
          actor.tenantId(), persisted.id(), actor.userId(), VerifyStage.INITIAL, null);
      return inReadTx(
          () ->
              invoiceRepository
                  .findByTenantIdAndIdAndDeletedAtIsNull(actor.tenantId(), persisted.id())
                  .map(inv -> hydrateView(actor, inv))
                  .orElse(persisted));
    }
    return persisted;
  }

  @Override
  @Transactional(readOnly = true)
  public InvoicePageView<InvoiceView> listWallet(
      final String scope,
      final String keyword,
      final InvoiceUsageStatus usageStatus,
      final InvoiceVerifyStatus verifyStatus,
      final InvoiceCategory category,
      final int page,
      final int size) {
    ActorScope actor = actorAccess.requireTenantActor();
    String normalizedScope =
        scope == null || scope.isBlank() ? "MINE" : scope.trim().toUpperCase(Locale.ROOT);
    Specification<InvoiceEntity> baseSpec =
        buildScopedInvoiceSpec(
            actor, normalizedScope, keyword, null, usageStatus, verifyStatus, category);
    Page<InvoiceEntity> entityPage =
        InvoiceTableQuerySupport.executeJpaPage(
            invoiceRepository,
            InvoiceView.class,
            Map.of(),
            InvoiceTableQuerySupport.boundedPageable(page, size),
            baseSpec,
            InvoiceWalletServiceImpl::resolveComputedExpression,
            List.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    List<InvoiceView> views = hydrateBatch(actor, entityPage.getContent());
    return InvoiceTableQuerySupport.toPageView(
        new PageImpl<>(views, entityPage.getPageable(), entityPage.getTotalElements()));
  }

  @Override
  @Transactional(readOnly = true)
  public Page<InvoiceView> queryWalletPage(
      final String scope,
      final String keyword,
      final Boolean availableOnly,
      final Map<String, String> filters,
      final Pageable pageable) {
    ActorScope actor = actorAccess.requireTenantActor();
    String normalizedScope =
        scope == null || scope.isBlank() ? "MINE" : scope.trim().toUpperCase(Locale.ROOT);
    return executeScopedInvoicePage(
        actor, normalizedScope, keyword, availableOnly, filters, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<InvoiceView> queryPoolPage(
      final String scope,
      final String keyword,
      final Boolean availableOnly,
      final Map<String, String> filters,
      final Pageable pageable) {
    ActorScope actor = actorAccess.requirePoolViewer();
    String normalizedScope =
        scope == null || scope.isBlank() ? "ALL" : scope.trim().toUpperCase(Locale.ROOT);
    if (!"POOL".equals(normalizedScope) && !"ALL".equals(normalizedScope)) {
      normalizedScope = "ALL";
    }
    return executeScopedInvoicePage(
        actor, normalizedScope, keyword, availableOnly, filters, pageable);
  }

  @Override
  public InvoiceCapabilitiesView capabilities() {
    return actorAccess.capabilities();
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceView getInvoice(final String id) {
    ActorScope actor = actorAccess.requireTenantActor();
    InvoiceEntity invoice = requireInvoice(actor.tenantId(), id);
    List<InvoiceShareGrantEntity> activeGrants =
        shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
            actor.tenantId(), id, InvoiceAccessPolicy.GRANT_ACTIVE);
    if (!accessPolicy.canView(actor, invoice, activeGrants)) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权查看该发票详情");
    }
    return hydrateView(actor, invoice);
  }

  @Override
  public InvoiceFilePayload loadInvoiceFile(final String id) {
    ActorScope actor = actorAccess.requireTenantActor();
    InvoiceFileRef ref =
        inReadTx(
            () -> {
              InvoiceEntity invoice = requireInvoice(actor.tenantId(), id);
              List<InvoiceShareGrantEntity> activeGrants =
                  shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
                      actor.tenantId(), id, InvoiceAccessPolicy.GRANT_ACTIVE);
              if (!accessPolicy.canView(actor, invoice, activeGrants)) {
                throw new InvoiceException(
                    InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权查看或下载该发票原件");
              }
              return new InvoiceFileRef(
                  invoice.getTenantId(),
                  trimToNull(invoice.getStorageObjectId()),
                  trimToNull(invoice.getFileSha256()),
                  trimToNull(invoice.getFileName()));
            });

    // 1. Remote storage download runs strictly outside database transactions.
    if (ref.storageObjectId() != null && storageSourceService != null) {
      ObjectStorageSourceContent content =
          storageSourceService.downloadSource(
              ref.storageObjectId(),
              ref.tenantId(),
              "simplepoint-invoice",
              MAX_ARCHIVED_FILE_BYTES);
      if (content != null && content.content() != null && content.content().length > 0) {
        String name =
            sanitizeFilename(
                trimToNull(content.fileName()) != null
                    ? content.fileName()
                    : ref.fileName(),
                "invoice-file");
        String mime = normalizeSafeContentType(content.contentType(), name);
        return new InvoiceFilePayload(
            name,
            mime,
            content.content().length,
            content.content(),
            SAFE_INLINE_CONTENT_TYPES.contains(mime));
      }
    }

    // 2. Fallback to tenant-scoped deduplicated invoice archive table.
    if (ref.fileSha256() != null && invoiceFileRepository != null) {
      InvoiceFileEntity archived =
          inReadTx(
              () ->
                  invoiceFileRepository
                      .findByTenantIdAndFileSha256(ref.tenantId(), ref.fileSha256())
                      .orElse(null));
      if (archived != null && archived.getContentBytes().length > 0) {
        String name =
            sanitizeFilename(
                trimToNull(archived.getFileName()) != null
                    ? archived.getFileName()
                    : ref.fileName(),
                "invoice-file");
        String mime = normalizeSafeContentType(archived.getContentType(), name);
        byte[] data = archived.getContentBytes();
        return new InvoiceFilePayload(
            name, mime, data.length, data, SAFE_INLINE_CONTENT_TYPES.contains(mime));
      }
    }

    throw new InvoiceException(
        InvoiceErrorCode.INVOICE_NOT_FOUND, "该发票暂无可预览的原件文件（可能为手工录入或历史数据）");
  }

  @Override
  @Transactional
  public InvoiceView updateInvoice(final String id, final CreateManualInvoiceRequest request) {
    ActorScope actor = actorAccess.requireTenantActor();
    validateManualRequest(request);
    InvoiceEntity invoice = requireInvoice(actor.tenantId(), id);
    if (!accessPolicy.canManage(actor, invoice)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "仅持票人本人或租户管理员可修改发票信息");
    }
    if (request.ownershipScope() == OwnershipScope.ENTERPRISE_POOL
        && !OwnershipScope.ENTERPRISE_POOL.name().equals(invoice.getOwnershipScope())) {
      enforceEnterprisePoolWritePermission(actor, OwnershipScope.ENTERPRISE_POOL);
    }
    List<InvoiceAllocationEntity> activeAllocs =
        allocationRepository.findByInvoiceIdAndAllocationStatusIn(id, ACTIVE_ALLOC_STATUSES);
    if (!activeAllocs.isEmpty()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_IN_USE);
    }

    InvoiceCategory category =
        request.invoiceCategory() == null ? InvoiceCategory.OTHER : request.invoiceCategory();
    String newDedupKey =
        dedupEngine.buildDedupKey(
            category,
            request.invoiceNo(),
            request.invoiceCode(),
            request.issueDate(),
            request.totalAmount(),
            request.fileSha256() != null ? request.fileSha256() : invoice.getFileSha256());
    Optional<InvoiceEntity> duplicate = dedupEngine.checkExactDuplicate(actor, newDedupKey, id);
    if (duplicate.isPresent()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_DUPLICATE_EXISTS, "修改后的发票号码与已有发票重复");
    }

    Amounts amounts =
        normalizeAmounts(request.totalAmount(), request.amountExclTax(), request.taxAmount());
    List<InvoiceLineEntity> existingLines = lineRepository.findByInvoiceIdOrderByLineNoAsc(id);
    final boolean fiscalOrIdentityMutated =
        isFiscalOrIdentityMutated(invoice, category, request, amounts)
            || (request.lines() != null
                && isLinesMutated(existingLines, category, request.lines()));

    final Instant now = clock.instant();
    invoice.setDedupKey(newDedupKey);
    invoice.setInvoiceCategory(category.name());
    invoice.setInvoiceNo(trimToNull(request.invoiceNo()));
    invoice.setInvoiceCode(trimToNull(request.invoiceCode()));
    invoice.setCheckCode(trimToNull(request.checkCode()));
    invoice.setIssueDate(request.issueDate());
    invoice.setBuyerName(trimToNull(request.buyerName()));
    invoice.setBuyerTaxNo(trimToNull(request.buyerTaxNo()));
    invoice.setSellerName(trimToNull(request.sellerName()));
    invoice.setSellerTaxNo(trimToNull(request.sellerTaxNo()));
    invoice.setTotalAmount(amounts.gross());
    invoice.setAmountExclTax(amounts.net());
    invoice.setTaxAmount(amounts.tax());
    if (request.ownershipScope() != null) {
      invoice.setOwnershipScope(request.ownershipScope().name());
    }
    invoice.setRemark(trimToNull(request.remark()));
    if (fiscalOrIdentityMutated) {
      invoice.setVerifyStatus(InvoiceVerifyStatus.UNVERIFIED.name());
      invoice.setLastVerifiedAt(null);
    }
    invoice.setUpdatedAt(now);
    invoice.setUpdatedBy(actor.userId());
    InvoiceEntity saved = invoiceRepository.save(invoice);

    if (request.lines() != null) {
      lineRepository.deleteByInvoiceId(id);
      lineRepository.flush();
      if (!request.lines().isEmpty()) {
        saveLines(actor.tenantId(), saved, category, request.lines(), now);
      }
    }
    return hydrateView(actor, saved);
  }

  @Override
  @Transactional
  public void deleteInvoice(final String id) {
    ActorScope actor = actorAccess.requireTenantActor();
    InvoiceEntity invoice = requireInvoice(actor.tenantId(), id);
    if (!accessPolicy.canManage(actor, invoice)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "仅持票人本人或租户管理员可删除发票");
    }
    List<InvoiceAllocationEntity> activeAllocs =
        allocationRepository.findByInvoiceIdAndAllocationStatusIn(id, ACTIVE_ALLOC_STATUSES);
    if (!activeAllocs.isEmpty()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_IN_USE);
    }
    final Instant now = clock.instant();
    invoice.setDeletedAt(now);
    invoice.setRecordStatus("DISCARDED");
    // Bounded unique tombstone key (<= 68 chars, safely within varchar(160)) freeing active dedupKey.
    invoice.setDedupKey("DEL:" + invoice.getId());
    invoice.setUpdatedAt(now);
    invoice.setUpdatedBy(actor.userId());
    invoiceRepository.save(invoice);
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceWalletSummaryView walletSummary() {
    ActorScope actor = actorAccess.requireTenantActor();
    return computeWalletSummary(actor.tenantId(), actor);
  }

  /** Computes wallet summary metrics for a given tenant and actor (reused by analytics port). */
  @Override
  @Transactional(readOnly = true)
  public InvoiceWalletSummaryView computeWalletSummary(
      final String tenantId, final ActorScope actor) {
    List<InvoiceEntity> all =
        invoiceRepository.findByTenantIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(tenantId);
    Map<String, List<InvoiceShareGrantEntity>> grantsByInvoice =
        shareGrantRepository
            .findByTenantIdAndGrantStatus(tenantId, InvoiceAccessPolicy.GRANT_ACTIVE)
            .stream()
            .collect(Collectors.groupingBy(InvoiceShareGrantEntity::getInvoiceId));

    long totalOwn = 0;
    long unused = 0;
    long partial = 0;
    long full = 0;
    BigDecimal ownAvail = InvoiceAllocationCalculator.ZERO_MONEY;
    long sharedCount = 0;
    BigDecimal sharedAvail = InvoiceAllocationCalculator.ZERO_MONEY;
    long poolCount = 0;

    for (InvoiceEntity inv : all) {
      BigDecimal avail = InvoiceViewMapper.availableGross(inv);
      if (actor.userId().equals(inv.getOwnerUserId())) {
        totalOwn++;
        ownAvail = ownAvail.add(avail);
        if (InvoiceUsageStatus.UNUSED.name().equals(inv.getUsageStatus())) {
          unused++;
        } else if (InvoiceUsageStatus.PARTIALLY_USED.name().equals(inv.getUsageStatus())) {
          partial++;
        } else {
          full++;
        }
      } else {
        List<InvoiceShareGrantEntity> grants = grantsByInvoice.getOrDefault(inv.getId(), List.of());
        if (accessPolicy.findMatchingGrant(actor, grants) != null) {
          sharedCount++;
          sharedAvail = sharedAvail.add(avail);
        }
      }
      if (OwnershipScope.ENTERPRISE_POOL.name().equals(inv.getOwnershipScope())
          && avail.signum() > 0) {
        poolCount++;
      }
    }
    long openAlerts = riskAlertRepository.countByTenantIdAndStatus(tenantId, "OPEN");
    return new InvoiceWalletSummaryView(
        totalOwn,
        unused,
        partial,
        full,
        ownAvail,
        sharedCount,
        sharedAvail,
        poolCount,
        openAlerts);
  }

  @Override
  public List<ShareGrantView> listShares(final String invoiceId) {
    ActorScope actor = actorAccess.requireTenantActor();
    List<ShareGrantView> grants = shareService.listShares(actor, invoiceId);
    return enrichShareGrantNames(actor.tenantId(), grants);
  }

  @Override
  public ShareGrantView createShare(
      final String invoiceId, final CreateShareGrantRequest request) {
    ActorScope actor = actorAccess.requireTenantActor();
    CreateShareGrantRequest enriched = resolveShareTargetName(actor.tenantId(), request);
    return shareService.createShare(actor, invoiceId, enriched);
  }

  private CreateShareGrantRequest resolveShareTargetName(
      final String tenantId, final CreateShareGrantRequest request) {
    if (request == null || request.grantTargetType() == null) {
      return request;
    }
    if (request.grantTargetType() == ShareTargetType.TENANT_POOL) {
      return request;
    }
    String explicit = trimToNull(request.grantTargetName());
    if (explicit != null || contactsDirectory == null) {
      return request;
    }
    String targetId = trimToNull(request.grantTargetId());
    if (targetId == null) {
      return request;
    }
    String resolved = resolveTargetLabel(tenantId, request.grantTargetType().name(), targetId);
    if (resolved == null) {
      return request;
    }
    return new CreateShareGrantRequest(
        request.grantTargetType(), targetId, resolved, request.maxShareGross());
  }

  private List<ShareGrantView> enrichShareGrantNames(
      final String tenantId, final List<ShareGrantView> grants) {
    if (grants == null || grants.isEmpty() || contactsDirectory == null) {
      return grants;
    }
    boolean needsUser = false;
    boolean needsDept = false;
    for (ShareGrantView grant : grants) {
      if (trimToNull(grant.grantTargetName()) != null) {
        continue;
      }
      if (grant.grantTargetType() == ShareTargetType.USER) {
        needsUser = true;
      } else if (grant.grantTargetType() == ShareTargetType.DEPARTMENT) {
        needsDept = true;
      }
    }
    if (!needsUser && !needsDept) {
      return grants;
    }
    Map<String, String> deptNames = new HashMap<>();
    if (needsDept) {
      try {
        for (OrganizationNode node : contactsDirectory.listEnabledOrganizations(tenantId)) {
          if (node != null && trimToNull(node.id()) != null && trimToNull(node.name()) != null) {
            deptNames.put(node.id(), node.name().trim());
          }
        }
      } catch (RuntimeException ignored) {
        // Best-effort label enrichment outside transaction.
      }
    }
    Map<String, String> userNames = new HashMap<>();
    if (needsUser) {
      for (ShareGrantView grant : grants) {
        if (grant.grantTargetType() == ShareTargetType.USER
            && trimToNull(grant.grantTargetName()) == null
            && trimToNull(grant.grantTargetId()) != null
            && !userNames.containsKey(grant.grantTargetId())) {
          String label = resolveTargetLabel(tenantId, "USER", grant.grantTargetId());
          if (label != null) {
            userNames.put(grant.grantTargetId(), label);
          }
        }
      }
    }
    List<ShareGrantView> result = new ArrayList<>(grants.size());
    for (ShareGrantView grant : grants) {
      String targetName = trimToNull(grant.grantTargetName());
      if (targetName == null) {
        if (grant.grantTargetType() == ShareTargetType.USER) {
          targetName = userNames.get(grant.grantTargetId());
        } else if (grant.grantTargetType() == ShareTargetType.DEPARTMENT) {
          targetName = deptNames.get(grant.grantTargetId());
        }
      }
      if (targetName != null && !targetName.equals(grant.grantTargetName())) {
        result.add(
            new ShareGrantView(
                grant.id(),
                grant.invoiceId(),
                grant.grantTargetType(),
                grant.grantTargetId(),
                targetName,
                grant.maxShareGross(),
                grant.grantStatus(),
                grant.grantedBy(),
                grant.grantedAt(),
                grant.revokedBy(),
                grant.revokedAt()));
      } else {
        result.add(grant);
      }
    }
    return result;
  }

  private @Nullable String resolveTargetLabel(
      final String tenantId, final String targetType, final String targetId) {
    if (contactsDirectory == null) {
      return null;
    }
    try {
      if ("USER".equals(targetType)) {
        return contactsDirectory
            .findActiveMember(tenantId, targetId)
            .map(InvoiceWalletServiceImpl::memberDisplayName)
            .orElse(null);
      }
      if ("DEPARTMENT".equals(targetType)) {
        return contactsDirectory.listEnabledOrganizations(tenantId).stream()
            .filter(node -> node != null && targetId.equals(node.id()))
            .map(OrganizationNode::name)
            .map(InvoiceWalletServiceImpl::trimToNull)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
      }
    } catch (RuntimeException ignored) {
      // Directory lookup is best-effort display enrichment.
    }
    return null;
  }

  private static @Nullable String memberDisplayName(final MemberSnapshot snapshot) {
    if (snapshot == null) {
      return null;
    }
    String explicit = trimToNull(snapshot.explicitName());
    if (explicit != null) {
      return explicit;
    }
    String nickname = trimToNull(snapshot.nickname());
    if (nickname != null) {
      return nickname;
    }
    String email = trimToNull(snapshot.email());
    if (email != null) {
      return email;
    }
    return trimToNull(snapshot.phoneNumber());
  }

  @Override
  @Transactional
  public void revokeShare(final String invoiceId, final String grantId) {
    shareService.revokeShare(actorAccess.requireTenantActor(), invoiceId, grantId);
  }

  private Page<InvoiceView> executeScopedInvoicePage(
      final ActorScope actor,
      final String normalizedScope,
      final String keyword,
      final Boolean availableOnly,
      final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> preparedFilters =
        InvoiceTableQuerySupport.prepareFilters(
            filters, WALLET_EXCLUDED_PARAMS, WALLET_FILTER_ALIASES, WALLET_BARE_LIKE_FIELDS);
    Specification<InvoiceEntity> baseSpec =
        buildScopedInvoiceSpec(actor, normalizedScope, keyword, availableOnly, null, null, null);
    Page<InvoiceEntity> entityPage =
        InvoiceTableQuerySupport.executeJpaPage(
            invoiceRepository,
            InvoiceView.class,
            preparedFilters,
            pageable,
            baseSpec,
            InvoiceWalletServiceImpl::resolveComputedExpression,
            List.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    List<InvoiceView> hydrated = hydrateBatch(actor, entityPage.getContent());
    return new PageImpl<>(hydrated, entityPage.getPageable(), entityPage.getTotalElements());
  }

  private static Specification<InvoiceEntity> buildScopedInvoiceSpec(
      final ActorScope actor,
      final String normalizedScope,
      final @Nullable String keyword,
      final @Nullable Boolean availableOnly,
      final @Nullable InvoiceUsageStatus usageStatus,
      final @Nullable InvoiceVerifyStatus verifyStatus,
      final @Nullable InvoiceCategory category) {
    String kw = keyword == null ? null : keyword.trim();
    boolean onlyAvailable = Boolean.TRUE.equals(availableOnly);
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      predicates.add(cb.equal(root.get("tenantId"), actor.tenantId()));
      predicates.add(cb.isNull(root.get("deletedAt")));

      Predicate scopePredicate = buildScopePredicate(actor, normalizedScope, root, query, cb);
      if (scopePredicate != null) {
        predicates.add(scopePredicate);
      }
      if (onlyAvailable) {
        predicates.add(cb.greaterThan(availableGrossExpression(root, cb), BigDecimal.ZERO));
      }
      if (usageStatus != null) {
        predicates.add(cb.equal(root.get("usageStatus"), usageStatus.name()));
      }
      if (verifyStatus != null) {
        predicates.add(cb.equal(root.get("verifyStatus"), verifyStatus.name()));
      }
      if (category != null) {
        predicates.add(cb.equal(root.get("invoiceCategory"), category.name()));
      }
      if (kw != null && !kw.isEmpty()) {
        String pattern = InvoiceTableQuerySupport.containsLikePattern(kw);
        char escape = InvoiceTableQuerySupport.likeEscapeChar();
        predicates.add(
            cb.or(
                cb.like(cb.lower(root.get("invoiceNo")), pattern, escape),
                cb.like(cb.lower(root.get("invoiceCode")), pattern, escape),
                cb.like(cb.lower(root.get("sellerName")), pattern, escape),
                cb.like(cb.lower(root.get("buyerName")), pattern, escape),
                cb.like(cb.lower(root.get("remark")), pattern, escape)));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  private static @Nullable Predicate buildScopePredicate(
      final ActorScope actor,
      final String scope,
      final Root<InvoiceEntity> root,
      final CriteriaQuery<?> query,
      final CriteriaBuilder cb) {
    return switch (scope) {
      case "SHARED" ->
          cb.and(
              cb.or(
                  cb.isNull(root.get("ownerUserId")),
                  cb.notEqual(root.get("ownerUserId"), actor.userId())),
              hasMatchingActiveShareGrant(actor, root, query, cb));
      case "POOL" -> cb.equal(root.get("ownershipScope"), OwnershipScope.ENTERPRISE_POOL.name());
      case "ALL" -> {
        if (InvoiceActorAccess.hasPoolViewAuthority(actor)) {
          yield null;
        }
        yield cb.or(
            cb.equal(root.get("ownerUserId"), actor.userId()),
            cb.equal(root.get("ownershipScope"), OwnershipScope.ENTERPRISE_POOL.name()),
            hasMatchingActiveShareGrant(actor, root, query, cb));
      }
      default -> cb.equal(root.get("ownerUserId"), actor.userId());
    };
  }

  private static Predicate hasMatchingActiveShareGrant(
      final ActorScope actor,
      final Root<InvoiceEntity> root,
      final CriteriaQuery<?> query,
      final CriteriaBuilder cb) {
    Subquery<String> subquery = query.subquery(String.class);
    Root<InvoiceShareGrantEntity> grant = subquery.from(InvoiceShareGrantEntity.class);
    subquery.select(grant.get("id"));
    List<Predicate> targetMatches = new ArrayList<>();
    targetMatches.add(cb.equal(grant.get("grantTargetType"), ShareTargetType.TENANT_POOL.name()));
    if (actor.userId() != null) {
      targetMatches.add(
          cb.and(
              cb.equal(grant.get("grantTargetType"), ShareTargetType.USER.name()),
              cb.equal(grant.get("grantTargetId"), actor.userId())));
    }
    if (actor.departmentIds() != null && !actor.departmentIds().isEmpty()) {
      targetMatches.add(
          cb.and(
              cb.equal(grant.get("grantTargetType"), ShareTargetType.DEPARTMENT.name()),
              grant.get("grantTargetId").in(actor.departmentIds())));
    }
    subquery.where(
        cb.equal(grant.get("tenantId"), actor.tenantId()),
        cb.equal(grant.get("invoiceId"), root.get("id")),
        cb.equal(grant.get("grantStatus"), InvoiceAccessPolicy.GRANT_ACTIVE),
        cb.or(targetMatches.toArray(Predicate[]::new)));
    return cb.exists(subquery);
  }

  private static @Nullable Expression<?> resolveComputedExpression(
      final Root<InvoiceEntity> root,
      final CriteriaQuery<?> query,
      final CriteriaBuilder cb,
      final String field) {
    if ("availableGross".equals(field)) {
      return availableGrossExpression(root, cb);
    }
    return null;
  }

  private static Expression<BigDecimal> availableGrossExpression(
      final Root<InvoiceEntity> root, final CriteriaBuilder cb) {
    Expression<BigDecimal> total = cb.coalesce(root.get("totalAmount"), BigDecimal.ZERO);
    Expression<BigDecimal> reserved = cb.coalesce(root.get("reservedGross"), BigDecimal.ZERO);
    Expression<BigDecimal> consumed = cb.coalesce(root.get("consumedGross"), BigDecimal.ZERO);
    return cb.diff(cb.diff(total, reserved), consumed);
  }

  private UploadPersistBatch persistParsedOutcome(
      final ActorScope actor,
      final PipelineOutcome outcome,
      final byte[] bytes,
      final String filename,
      final String contentType,
      final OwnershipScope scope,
      final boolean autoVerify) {
    List<String> warnings = new ArrayList<>(outcome.warnings());
    List<InvoiceView> savedViews = new ArrayList<>();
    List<String> autoVerifyIds = new ArrayList<>();
    archiveOriginalFileIfMissing(actor, bytes, filename, contentType, outcome.fileSha256());

    for (ParsedInvoiceDraft draft : outcome.drafts()) {
      if (draft.totalAmount() == null || draft.totalAmount().signum() <= 0) {
        if (draft.confidence() != ExtractionConfidence.MANUAL) {
          warnings.add("识别结果缺少有效价税合计金额，已保留为草稿，请核对金额后手工保存");
        }
        continue;
      }
      String dedupKey =
          dedupEngine.buildDedupKey(
              draft.invoiceCategory(),
              draft.invoiceNo(),
              draft.invoiceCode(),
              draft.issueDate(),
              draft.totalAmount(),
              outcome.fileSha256());

      Optional<InvoiceEntity> reusable = dedupEngine.checkExactDuplicate(actor, dedupKey, null);
      if (reusable.isPresent()) {
        InvoiceEntity existing = reusable.get();
        if (trimToNull(existing.getFileSha256()) == null && trimToNull(outcome.fileSha256()) != null) {
          existing.setFileSha256(outcome.fileSha256());
          if (trimToNull(existing.getFileName()) == null && trimToNull(filename) != null) {
            existing.setFileName(filename.trim());
          }
          invoiceRepository.save(existing);
        }
        InvoiceView existingView = hydrateView(actor, existing);
        if (outcome.drafts().size() == 1) {
          UploadParseResult reuseResult =
              new UploadParseResult(
                  true,
                  existing.getId(),
                  existingView.availableGross(),
                  existingView,
                  List.of(),
                  outcome.drafts(),
                  outcome.fileSha256(),
                  existing.getStorageObjectId(),
                  filename,
                  warnings);
          return new UploadPersistBatch(reuseResult, List.of(), List.of(), warnings);
        }
        warnings.add("检测到多票混贴中的一张已存在票据，已引导复用：" + existing.getInvoiceNo());
        savedViews.add(existingView);
        continue;
      }

      InvoiceView created =
          persistDraft(
              actor,
              draft,
              dedupKey,
              scope,
              null,
              filename,
              outcome.fileSha256(),
              warnings);
      savedViews.add(created);
      if (autoVerify && created.invoiceNo() != null) {
        autoVerifyIds.add(created.id());
      }
    }
    return new UploadPersistBatch(null, savedViews, autoVerifyIds, warnings);
  }

  private InvoiceView persistManualRequest(
      final ActorScope actor,
      final CreateManualInvoiceRequest request,
      final OwnershipScope scope) {
    InvoiceCategory category =
        request.invoiceCategory() == null ? InvoiceCategory.OTHER : request.invoiceCategory();
    String dedupKey =
        dedupEngine.buildDedupKey(
            category,
            request.invoiceNo(),
            request.invoiceCode(),
            request.issueDate(),
            request.totalAmount(),
            request.fileSha256());

    Optional<InvoiceEntity> reusable = dedupEngine.checkExactDuplicate(actor, dedupKey, null);
    if (reusable.isPresent()) {
      InvoiceEntity existing = reusable.get();
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_SHARED_REUSE_AVAILABLE,
          "该发票已在您的可用票夹中（剩余可用 ¥"
              + InvoiceViewMapper.availableGross(existing).toPlainString()
              + "），请直接选用",
          Map.of(
              "existingInvoiceId", existing.getId(),
              "existingAvailableGross",
                  InvoiceViewMapper.availableGross(existing).toPlainString()));
    }

    Amounts amounts =
        normalizeAmounts(request.totalAmount(), request.amountExclTax(), request.taxAmount());
    ParsedInvoiceDraft draft =
        new ParsedInvoiceDraft(
            category,
            trimToNull(request.invoiceNo()),
            trimToNull(request.invoiceCode()),
            trimToNull(request.checkCode()),
            request.issueDate(),
            trimToNull(request.buyerName()),
            trimToNull(request.buyerTaxNo()),
            trimToNull(request.sellerName()),
            trimToNull(request.sellerTaxNo()),
            amounts.gross(),
            amounts.net(),
            amounts.tax(),
            request.lines(),
            ExtractionConfidence.MANUAL,
            "MANUAL_ENTRY",
            trimToNull(request.remark()),
            List.of());

    return persistDraft(
        actor,
        draft,
        dedupKey,
        scope,
        trimToNull(request.storageObjectId()),
        trimToNull(request.fileName()),
        trimToNull(request.fileSha256()),
        new ArrayList<>());
  }

  private List<InvoiceView> reloadSavedViews(
      final ActorScope actor, final List<InvoiceView> originalViews) {
    List<InvoiceView> refreshed = new ArrayList<>(originalViews.size());
    for (InvoiceView view : originalViews) {
      InvoiceView latest =
          invoiceRepository
              .findByTenantIdAndIdAndDeletedAtIsNull(actor.tenantId(), view.id())
              .map(inv -> hydrateView(actor, inv))
              .orElse(view);
      refreshed.add(latest);
    }
    return refreshed;
  }

  private InvoiceView persistDraft(
      final ActorScope actor,
      final ParsedInvoiceDraft draft,
      final String dedupKey,
      final OwnershipScope scope,
      final String storageObjectId,
      final String fileName,
      final String fileSha256,
      final List<String> warnings) {
    final Instant now = clock.instant();
    Amounts amounts =
        normalizeAmounts(draft.totalAmount(), draft.amountExclTax(), draft.taxAmount());
    InvoiceCategory category =
        draft.invoiceCategory() == null ? InvoiceCategory.OTHER : draft.invoiceCategory();

    InvoiceEntity entity = new InvoiceEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setTenantId(actor.tenantId());
    entity.setDedupKey(dedupKey);
    entity.setInvoiceCategory(category.name());
    entity.setInvoiceNo(trimToNull(draft.invoiceNo()));
    entity.setInvoiceCode(trimToNull(draft.invoiceCode()));
    entity.setCheckCode(trimToNull(draft.checkCode()));
    entity.setIssueDate(draft.issueDate());
    entity.setBuyerName(trimToNull(draft.buyerName()));
    entity.setBuyerTaxNo(trimToNull(draft.buyerTaxNo()));
    entity.setSellerName(trimToNull(draft.sellerName()));
    entity.setSellerTaxNo(trimToNull(draft.sellerTaxNo()));
    entity.setTotalAmount(amounts.gross());
    entity.setAmountExclTax(amounts.net());
    entity.setTaxAmount(amounts.tax());
    entity.setReservedGross(InvoiceAllocationCalculator.ZERO_MONEY);
    entity.setConsumedGross(InvoiceAllocationCalculator.ZERO_MONEY);
    entity.setReservedNet(InvoiceAllocationCalculator.ZERO_MONEY);
    entity.setConsumedNet(InvoiceAllocationCalculator.ZERO_MONEY);
    entity.setReservedTax(InvoiceAllocationCalculator.ZERO_MONEY);
    entity.setConsumedTax(InvoiceAllocationCalculator.ZERO_MONEY);
    entity.setUsageStatus(InvoiceUsageStatus.UNUSED.name());
    entity.setVerifyStatus(InvoiceVerifyStatus.UNVERIFIED.name());
    entity.setOwnerUserId(actor.userId());
    entity.setOwnershipScope(scope.name());
    entity.setStorageObjectId(storageObjectId);
    entity.setFileName(fileName);
    entity.setFileSha256(fileSha256);
    entity.setExtractionConfidence(
        draft.confidence() == null ? ExtractionConfidence.MANUAL.name() : draft.confidence().name());
    entity.setExtractionSource(draft.source());
    entity.setRecordStatus("ACTIVE");
    entity.setRemark(trimToNull(draft.remark()));
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actor.userId());
    entity.setUpdatedBy(actor.userId());

    InvoiceEntity saved = invoiceRepository.save(entity);
    List<InvoiceLineEntity> savedLines =
        saveLines(actor.tenantId(), saved, category, draft.lines(), now);

    // L4 fuzzy duplicate detection (warn + risk alert without blocking legitimate receipts).
    List<InvoiceEntity> fuzzyMatches = dedupEngine.findFuzzyDuplicates(actor.tenantId(), saved);
    if (!fuzzyMatches.isEmpty()) {
      InvoiceEntity firstMatch = fuzzyMatches.get(0);
      warnings.add(
          "检测到近 90 天内存在同销方、同开票日期、同金额的疑似重复票据（关联票据 ID：" + firstMatch.getId() + "）");
      verificationService.createRiskAlert(
          actor.tenantId(),
          saved.getId(),
          RiskAlertType.SUSPECTED_DUPLICATE,
          "MEDIUM",
          "疑似重复票据预警（L4 特征相似）",
          "与已有票据（ID："
              + firstMatch.getId()
              + "）的销方、开票日期（"
              + saved.getIssueDate()
              + "）及价税合计（¥"
              + saved.getTotalAmount().toPlainString()
              + "）一致，请财务人工复核",
          firstMatch.getId(),
          List.of(),
          List.of());
    }

    InvoiceComplianceRuleEntity rule =
        tenantDefaults.readComplianceRuleOrDefault(actor.tenantId());
    List<InvoiceAccountingEntity> entities =
        tenantDefaults.readEntitiesOrFallback(actor.tenantId());
    InvoiceComplianceReport report =
        complianceEngine.evaluate(saved, savedLines, entities, rule, null);
    recordComplianceRiskAlerts(actor.tenantId(), saved, report);

    return viewMapper.toInvoiceView(saved, savedLines, report, 0, 0, true, true);
  }

  private void recordComplianceRiskAlerts(
      final String tenantId,
      final InvoiceEntity invoice,
      final InvoiceComplianceReport report) {
    for (ComplianceCheckItem item : report.items()) {
      if ("PASS".equals(item.level())) {
        continue;
      }
      if ("BUYER_NAME_TAX_MATCH".equals(item.ruleCode())) {
        verificationService.createRiskAlert(
            tenantId,
            invoice.getId(),
            RiskAlertType.BUYER_MISMATCH,
            "BLOCK".equals(item.level()) ? "HIGH" : "MEDIUM",
            "购方抬头或税号不符预警",
            item.message(),
            null,
            List.of(),
            List.of());
      } else if ("SENSITIVE_GOODS_BLOCKLIST".equals(item.ruleCode())) {
        verificationService.createRiskAlert(
            tenantId,
            invoice.getId(),
            RiskAlertType.SENSITIVE_GOODS,
            "MEDIUM",
            "敏感品名合规预警",
            item.message(),
            null,
            List.of(),
            List.of());
      }
    }
  }

  private List<InvoiceLineEntity> saveLines(
      final String tenantId,
      final InvoiceEntity invoice,
      final InvoiceCategory category,
      final List<InvoiceLineInput> inputs,
      final Instant now) {
    if (inputs == null || inputs.isEmpty()) {
      return List.of();
    }
    List<InvoiceLineEntity> result = new ArrayList<>();
    int seq = 1;
    for (InvoiceLineInput input : inputs) {
      if (input == null || input.goodsName() == null || input.goodsName().isBlank()) {
        continue;
      }
      Amounts lineAmounts =
          normalizeAmounts(input.lineGross(), input.lineNet(), input.lineTax());
      BigDecimal taxRate =
          input.taxRate() == null
              ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)
              : input.taxRate().setScale(4, RoundingMode.HALF_UP);
      boolean deductibleDefault =
          input.deductibleDefault() != null
              ? input.deductibleDefault()
              : InvoiceAllocationCalculator.isGoodsNameDeductibleDefault(
                  category, input.goodsName());

      InvoiceLineEntity line = new InvoiceLineEntity();
      line.setId(UUID.randomUUID().toString());
      line.setTenantId(tenantId);
      line.setInvoiceId(invoice.getId());
      line.setLineNo(input.lineNo() == null ? seq : input.lineNo());
      line.setGoodsName(input.goodsName().trim());
      line.setSpecification(trimToNull(input.specification()));
      line.setUnit(trimToNull(input.unit()));
      line.setQuantity(input.quantity());
      line.setUnitPrice(input.unitPrice());
      line.setTaxClassCode(trimToNull(input.taxClassCode()));
      line.setTaxRate(taxRate);
      line.setDeductibleDefault(deductibleDefault);
      line.setLineNet(lineAmounts.net());
      line.setLineTax(lineAmounts.tax());
      line.setLineGross(lineAmounts.gross());
      line.setReservedGross(InvoiceAllocationCalculator.ZERO_MONEY);
      line.setConsumedGross(InvoiceAllocationCalculator.ZERO_MONEY);
      line.setReservedNet(InvoiceAllocationCalculator.ZERO_MONEY);
      line.setConsumedNet(InvoiceAllocationCalculator.ZERO_MONEY);
      line.setReservedTax(InvoiceAllocationCalculator.ZERO_MONEY);
      line.setConsumedTax(InvoiceAllocationCalculator.ZERO_MONEY);
      line.setCreatedAt(now);
      line.setUpdatedAt(now);
      result.add(lineRepository.save(line));
      seq++;
    }
    return result;
  }

  private InvoiceView hydrateView(final ActorScope actor, final InvoiceEntity invoice) {
    List<InvoiceLineEntity> lines = lineRepository.findByInvoiceIdOrderByLineNoAsc(invoice.getId());
    List<InvoiceShareGrantEntity> activeGrants =
        shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
            actor.tenantId(), invoice.getId(), InvoiceAccessPolicy.GRANT_ACTIVE);
    List<InvoiceAllocationEntity> activeAllocs =
        allocationRepository.findByInvoiceIdAndAllocationStatusIn(
            invoice.getId(), ACTIVE_ALLOC_STATUSES);
    InvoiceComplianceRuleEntity rule =
        tenantDefaults.readComplianceRuleOrDefault(actor.tenantId());
    List<InvoiceAccountingEntity> entities =
        tenantDefaults.readEntitiesOrFallback(actor.tenantId());
    InvoiceComplianceReport report =
        complianceEngine.evaluate(invoice, lines, entities, rule, null);
    boolean canManage = accessPolicy.canManage(actor, invoice);
    return viewMapper.toInvoiceView(
        invoice,
        lines,
        report,
        activeGrants.size(),
        activeAllocs.size(),
        canManage && activeAllocs.isEmpty(),
        canManage);
  }

  private List<InvoiceView> hydrateBatch(
      final ActorScope actor, final List<InvoiceEntity> invoices) {
    if (invoices.isEmpty()) {
      return List.of();
    }
    List<String> ids = invoices.stream().map(InvoiceEntity::getId).toList();
    Map<String, List<InvoiceShareGrantEntity>> grantsByInvoice =
        shareGrantRepository
            .findByTenantIdAndInvoiceIdInAndGrantStatus(
                actor.tenantId(), ids, InvoiceAccessPolicy.GRANT_ACTIVE)
            .stream()
            .collect(Collectors.groupingBy(InvoiceShareGrantEntity::getInvoiceId));
    Map<String, List<InvoiceLineEntity>> linesByInvoice =
        lineRepository.findByInvoiceIdInOrderByInvoiceIdAscLineNoAsc(ids).stream()
            .collect(Collectors.groupingBy(InvoiceLineEntity::getInvoiceId));
    Map<String, List<InvoiceAllocationEntity>> allocsByInvoice =
        allocationRepository
            .findByInvoiceIdInAndAllocationStatusIn(ids, ACTIVE_ALLOC_STATUSES)
            .stream()
            .collect(Collectors.groupingBy(InvoiceAllocationEntity::getInvoiceId));
    InvoiceComplianceRuleEntity rule =
        tenantDefaults.readComplianceRuleOrDefault(actor.tenantId());
    List<InvoiceAccountingEntity> entities =
        tenantDefaults.readEntitiesOrFallback(actor.tenantId());

    List<InvoiceView> views = new ArrayList<>();
    for (InvoiceEntity inv : invoices) {
      List<InvoiceLineEntity> lines = linesByInvoice.getOrDefault(inv.getId(), List.of());
      List<InvoiceShareGrantEntity> grants = grantsByInvoice.getOrDefault(inv.getId(), List.of());
      List<InvoiceAllocationEntity> allocs = allocsByInvoice.getOrDefault(inv.getId(), List.of());
      InvoiceComplianceReport report = complianceEngine.evaluate(inv, lines, entities, rule, null);
      boolean canManage = accessPolicy.canManage(actor, inv);
      views.add(
          viewMapper.toInvoiceView(
              inv,
              lines,
              report,
              grants.size(),
              allocs.size(),
              canManage && allocs.isEmpty(),
              canManage));
    }
    return views;
  }

  private void enforceEnterprisePoolWritePermission(
      final ActorScope actor, final OwnershipScope scope) {
    if (scope == OwnershipScope.ENTERPRISE_POOL && !actorAccess.canManagePool(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "仅企业收票池管理员可将发票归入企业收票池");
    }
  }

  private static boolean isFiscalOrIdentityMutated(
      final InvoiceEntity existing,
      final InvoiceCategory nextCategory,
      final CreateManualInvoiceRequest request,
      final Amounts nextAmounts) {
    return !Objects.equals(existing.getInvoiceCategory(), nextCategory.name())
        || !Objects.equals(trimToNull(existing.getInvoiceNo()), trimToNull(request.invoiceNo()))
        || !Objects.equals(trimToNull(existing.getInvoiceCode()), trimToNull(request.invoiceCode()))
        || !Objects.equals(trimToNull(existing.getCheckCode()), trimToNull(request.checkCode()))
        || !Objects.equals(existing.getIssueDate(), request.issueDate())
        || !Objects.equals(trimToNull(existing.getBuyerName()), trimToNull(request.buyerName()))
        || !Objects.equals(trimToNull(existing.getBuyerTaxNo()), trimToNull(request.buyerTaxNo()))
        || !Objects.equals(trimToNull(existing.getSellerName()), trimToNull(request.sellerName()))
        || !Objects.equals(trimToNull(existing.getSellerTaxNo()), trimToNull(request.sellerTaxNo()))
        || InvoiceAllocationCalculator.scaleMoney(existing.getTotalAmount())
                .compareTo(nextAmounts.gross())
            != 0
        || InvoiceAllocationCalculator.scaleMoney(existing.getAmountExclTax())
                .compareTo(nextAmounts.net())
            != 0
        || InvoiceAllocationCalculator.scaleMoney(existing.getTaxAmount())
                .compareTo(nextAmounts.tax())
            != 0;
  }

  private static boolean isLinesMutated(
      final List<InvoiceLineEntity> existingLines,
      final InvoiceCategory category,
      final List<InvoiceLineInput> requestedLines) {
    List<InvoiceLineInput> validInputs =
        requestedLines.stream()
            .filter(l -> l != null && l.goodsName() != null && !l.goodsName().isBlank())
            .toList();
    if (existingLines.size() != validInputs.size()) {
      return true;
    }
    for (int i = 0; i < existingLines.size(); i++) {
      InvoiceLineEntity existing = existingLines.get(i);
      InvoiceLineInput input = validInputs.get(i);
      Amounts nextAmounts = normalizeAmounts(input.lineGross(), input.lineNet(), input.lineTax());
      BigDecimal nextTaxRate =
          input.taxRate() == null
              ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)
              : input.taxRate().setScale(4, RoundingMode.HALF_UP);
      boolean nextDeductible =
          input.deductibleDefault() != null
              ? input.deductibleDefault()
              : InvoiceAllocationCalculator.isGoodsNameDeductibleDefault(
                  category, input.goodsName());
      if (!Objects.equals(trimToNull(existing.getGoodsName()), trimToNull(input.goodsName()))
          || !Objects.equals(
              trimToNull(existing.getSpecification()), trimToNull(input.specification()))
          || !Objects.equals(trimToNull(existing.getUnit()), trimToNull(input.unit()))
          || !decimalsEqual(existing.getQuantity(), input.quantity())
          || !decimalsEqual(existing.getUnitPrice(), input.unitPrice())
          || !Objects.equals(
              trimToNull(existing.getTaxClassCode()), trimToNull(input.taxClassCode()))
          || !decimalsEqual(existing.getTaxRate(), nextTaxRate)
          || existing.isDeductibleDefault() != nextDeductible
          || InvoiceAllocationCalculator.scaleMoney(existing.getLineNet())
                  .compareTo(nextAmounts.net())
              != 0
          || InvoiceAllocationCalculator.scaleMoney(existing.getLineTax())
                  .compareTo(nextAmounts.tax())
              != 0
          || InvoiceAllocationCalculator.scaleMoney(existing.getLineGross())
                  .compareTo(nextAmounts.gross())
              != 0) {
        return true;
      }
    }
    return false;
  }

  private static boolean decimalsEqual(
      final @Nullable BigDecimal left, final @Nullable BigDecimal right) {
    if (left == null && right == null) {
      return true;
    }
    if (left == null || right == null) {
      return false;
    }
    return left.compareTo(right) == 0;
  }

  private InvoiceEntity requireInvoice(final String tenantId, final String id) {
    return invoiceRepository
        .findByTenantIdAndIdAndDeletedAtIsNull(tenantId, id)
        .orElseThrow(
            () -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票"));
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

  private static void validateManualRequest(final CreateManualInvoiceRequest request) {
    if (request == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "发票参数不能为空");
    }
    if (request.totalAmount() == null && request.amountExclTax() == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "发票价税合计金额不能为空");
    }
    BigDecimal total =
        request.totalAmount() != null
            ? InvoiceAllocationCalculator.scaleMoney(request.totalAmount())
            : InvoiceAllocationCalculator.scaleMoney(request.amountExclTax())
                .add(InvoiceAllocationCalculator.scaleMoney(request.taxAmount()));
    if (total.signum() <= 0) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "发票价税合计金额必须大于 0");
    }
  }

  private static Amounts normalizeAmounts(
      final BigDecimal grossIn, final BigDecimal netIn, final BigDecimal taxIn) {
    BigDecimal gross = grossIn == null ? null : InvoiceAllocationCalculator.scaleMoney(grossIn);
    BigDecimal net = netIn == null ? null : InvoiceAllocationCalculator.scaleMoney(netIn);
    BigDecimal tax = taxIn == null ? null : InvoiceAllocationCalculator.scaleMoney(taxIn);
    if (gross == null && net != null && tax != null) {
      gross = net.add(tax);
    } else if (gross == null && net != null) {
      tax = InvoiceAllocationCalculator.ZERO_MONEY;
      gross = net;
    } else if (gross == null) {
      gross = InvoiceAllocationCalculator.ZERO_MONEY;
      net = InvoiceAllocationCalculator.ZERO_MONEY;
      tax = InvoiceAllocationCalculator.ZERO_MONEY;
    }
    if (net == null && tax != null) {
      net = gross.subtract(tax);
    } else if (tax == null && net != null) {
      tax = gross.subtract(net);
    } else if (net == null) {
      tax = InvoiceAllocationCalculator.ZERO_MONEY;
      net = gross;
    }
    return new Amounts(gross, net, tax);
  }

  private void archiveOriginalFileIfMissing(
      final ActorScope actor,
      final @Nullable byte[] bytes,
      final @Nullable String filename,
      final @Nullable String contentType,
      final @Nullable String fileSha256) {
    String sha = trimToNull(fileSha256);
    if (invoiceFileRepository == null
        || sha == null
        || bytes == null
        || bytes.length == 0
        || bytes.length > MAX_ARCHIVED_FILE_BYTES) {
      return;
    }
    if (invoiceFileRepository.existsByTenantIdAndFileSha256(actor.tenantId(), sha)) {
      return;
    }
    String safeName = sanitizeFilename(filename, "invoice-file");
    String safeMime = normalizeSafeContentType(contentType, safeName);
    InvoiceFileEntity fileEntity = new InvoiceFileEntity();
    fileEntity.setId(UUID.randomUUID().toString());
    fileEntity.setTenantId(actor.tenantId());
    fileEntity.setFileSha256(sha);
    fileEntity.setFileName(safeName);
    fileEntity.setContentType(safeMime);
    fileEntity.setFileSize(bytes.length);
    fileEntity.setContentBytes(bytes);
    fileEntity.setCreatedAt(clock.instant());
    fileEntity.setCreatedBy(actor.userId());
    invoiceFileRepository.save(fileEntity);
  }

  private static String sanitizeFilename(
      final @Nullable String raw, final String fallback) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return fallback;
    }
    int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
    String base = slash >= 0 ? trimmed.substring(slash + 1) : trimmed;
    StringBuilder cleaned = new StringBuilder(base.length());
    for (int i = 0; i < base.length(); i++) {
      char ch = base.charAt(i);
      if (ch >= 0x20 && ch != 0x7F && ch != '"' && ch != ';' && ch != '\r' && ch != '\n') {
        cleaned.append(ch);
      }
    }
    String result = cleaned.toString().trim();
    if (result.isEmpty()) {
      return fallback;
    }
    return result.length() > 255 ? result.substring(0, 255) : result;
  }

  private static String normalizeSafeContentType(
      final @Nullable String rawContentType, final String filename) {
    String normalized =
        rawContentType == null ? "" : rawContentType.trim().toLowerCase(Locale.ROOT);
    int semi = normalized.indexOf(';');
    if (semi >= 0) {
      normalized = normalized.substring(0, semi).trim();
    }
    if (SAFE_INLINE_CONTENT_TYPES.contains(normalized)) {
      return normalized;
    }
    if ("application/xml".equals(normalized)
        || "text/xml".equals(normalized)
        || "application/ofd".equals(normalized)
        || "application/octet-stream".equals(normalized)) {
      return normalized;
    }
    String lowerName = filename.toLowerCase(Locale.ROOT);
    if (lowerName.endsWith(".pdf")) {
      return "application/pdf";
    }
    if (lowerName.endsWith(".png")) {
      return "image/png";
    }
    if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) {
      return "image/jpeg";
    }
    if (lowerName.endsWith(".webp")) {
      return "image/webp";
    }
    if (lowerName.endsWith(".xml")) {
      return "application/xml";
    }
    if (lowerName.endsWith(".ofd")) {
      return "application/ofd";
    }
    return "application/octet-stream";
  }

  private static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private record Amounts(BigDecimal gross, BigDecimal net, BigDecimal tax) {}

  private record InvoiceFileRef(
      String tenantId,
      @Nullable String storageObjectId,
      @Nullable String fileSha256,
      @Nullable String fileName) {}

  private record UploadPersistBatch(
      @Nullable UploadParseResult reusableSingleResult,
      List<InvoiceView> savedViews,
      List<String> autoVerifyInvoiceIds,
      List<String> warnings) {}
}
