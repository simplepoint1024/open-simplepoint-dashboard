package org.simplepoint.plugin.invoice.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateManualInvoiceRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateShareGrantRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceFilePayload;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceWalletSummaryView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareGrantView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UploadParseResult;
import org.simplepoint.plugin.invoice.api.service.InvoiceWalletService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Authenticated REST endpoints for personal/shared/enterprise invoice wallet ingestion, lookup,
 * maintenance, platform table schemas, and cross-user sharing grants mounted under
 * {@code /common/invoice}.
 */
@RestController
@RequestMapping("/invoice")
@DomainDataAuthorization
@PreAuthorize("isAuthenticated()")
@Tag(name = "发票票夹与共享", description = "发票上传解析、手动录入、个人/共享/企业池查询及跨人共享授权")
public class InvoiceWalletController {

  private final InvoiceWalletService walletService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the invoice wallet REST controller backed by the owning domain service.
   *
   * @param walletService invoice wallet domain service
   */
  public InvoiceWalletController(final InvoiceWalletService walletService) {
    this(walletService, null);
  }

  /**
   * Creates the invoice wallet REST controller with platform table schema support.
   *
   * @param walletService invoice wallet domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public InvoiceWalletController(
      final InvoiceWalletService walletService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.walletService = walletService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Uploads an XML, OFD, PDF, or image invoice file through the L1/L2/L3 parsing and dedup pipeline. */
  @PostMapping(value = "/wallet/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "上传发票原件并自动解析查重")
  public Response<UploadParseResult> upload(
      @RequestPart("file") final MultipartFile file,
      @RequestParam(name = "providerCode", required = false) final String providerCode,
      @RequestParam(name = "ownershipScope", required = false) final OwnershipScope ownershipScope,
      @RequestParam(name = "autoVerify", defaultValue = "true") final boolean autoVerify) {
    if (file == null || file.isEmpty()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "请先选择要上传的发票文件");
    }
    try {
      return Response.okay(
          walletService.uploadAndParse(
              file.getBytes(),
              file.getOriginalFilename(),
              file.getContentType(),
              providerCode,
              ownershipScope,
              autoVerify));
    } catch (IOException ex) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "读取上传的发票文件失败", ex);
    }
  }

  /** Creates a new invoice manually after deduplication and compliance evaluation. */
  @PostMapping("/wallet/manual")
  @Operation(summary = "手动录入发票")
  public Response<InvoiceView> createManual(
      @RequestBody final CreateManualInvoiceRequest request) {
    return Response.okay(walletService.createManual(request));
  }

  /** Lists invoices visible under MINE, SHARED, POOL, or ALL scope with server filtering and sorting. */
  @GetMapping("/wallet")
  @Operation(summary = "分页查询我的票夹、同事共享或企业收票池")
  public Response<InvoicePageView<InvoiceView>> listWallet(
      @RequestParam(name = "scope", defaultValue = "MINE") final String scope,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "availableOnly", required = false) final Boolean availableOnly,
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    Page<InvoiceView> page =
        walletService.queryWalletPage(scope, keyword, availableOnly, filters, pageable);
    return Response.okay(InvoiceTableSchemaSupport.toPageView(page));
  }

  /** Queries wallet invoices using the Spring Data {@link Page} platform table contract. */
  @GetMapping("/wallet/page")
  @Operation(summary = "按平台表格契约分页查询我的票夹")
  public Response<Page<InvoiceView>> walletPage(
      @RequestParam(name = "scope", defaultValue = "MINE") final String scope,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "availableOnly", required = false) final Boolean availableOnly,
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        walletService.queryWalletPage(scope, keyword, availableOnly, filters, pageable),
        InvoiceView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for the wallet table. */
  @GetMapping({"/wallet/schema", "/wallet/page/schema"})
  @Operation(summary = "查询我的票夹表格结构与操作权限")
  public Response<Map<String, Object>> walletSchema() {
    InvoiceCapabilitiesView caps = walletService.capabilities();
    if (!caps.canUploadWallet() && !caps.canEditWallet()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_SCOPE_UNSUPPORTED, "当前工作空间不支持访问个人票夹");
    }
    return Response.okay(
        InvoiceTableSchemaSupport.schema(
            schemas, InvoiceView.class, button -> allowWalletButton(button.key(), caps)));
  }

  /** Lists enterprise pool / finance invoices with server filtering, sorting, and pagination. */
  @GetMapping("/pool")
  @Operation(summary = "分页查询企业收票池与财务台账")
  public Response<InvoicePageView<InvoiceView>> listPool(
      @RequestParam(name = "scope", defaultValue = "ALL") final String scope,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "availableOnly", required = false) final Boolean availableOnly,
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    Page<InvoiceView> page =
        walletService.queryPoolPage(scope, keyword, availableOnly, filters, pageable);
    return Response.okay(InvoiceTableSchemaSupport.toPageView(page));
  }

  /** Queries enterprise pool invoices using the Spring Data {@link Page} platform table contract. */
  @GetMapping("/pool/page")
  @Operation(summary = "按平台表格契约分页查询企业收票池")
  public Response<Page<InvoiceView>> poolPage(
      @RequestParam(name = "scope", defaultValue = "ALL") final String scope,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "availableOnly", required = false) final Boolean availableOnly,
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        walletService.queryPoolPage(scope, keyword, availableOnly, filters, pageable),
        InvoiceView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for the enterprise pool. */
  @GetMapping({"/pool/schema", "/pool/page/schema"})
  @Operation(summary = "查询企业收票池表格结构与操作权限")
  public Response<Map<String, Object>> poolSchema() {
    InvoiceCapabilitiesView caps = walletService.capabilities();
    if (!caps.canViewPool()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少查看企业收票池的权限");
    }
    return Response.okay(
        InvoiceTableSchemaSupport.schema(
            schemas, InvoiceView.class, button -> allowPoolButton(button.key(), caps)));
  }

  /** Returns summary counters for the current actor's invoice wallet and shared pool. */
  @GetMapping("/wallet/summary")
  @Operation(summary = "查询当前用户票夹汇总统计")
  public Response<InvoiceWalletSummaryView> walletSummary() {
    return Response.okay(walletService.walletSummary());
  }

  /** Retrieves full invoice details, line items, and live compliance report. */
  @GetMapping("/wallet/{id}")
  @Operation(summary = "查询发票详情")
  public Response<InvoiceView> getInvoice(@PathVariable("id") final String id) {
    return Response.okay(walletService.getInvoice(id));
  }

  /**
   * Streams the original uploaded invoice document (PDF/image inline preview or safe download)
   * after enforcing tenant and owner/share/pool visibility rules.
   */
  @GetMapping("/wallet/{id}/file")
  @Operation(summary = "预览或下载发票原件")
  public ResponseEntity<byte[]> downloadInvoiceFile(
      @PathVariable("id") final String id,
      @RequestParam(name = "download", defaultValue = "false") final boolean download) {
    InvoiceFilePayload file = walletService.loadInvoiceFile(id);
    boolean inline = !download && file.inlinePreviewable();
    ContentDisposition disposition =
        (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
            .filename(file.fileName(), StandardCharsets.UTF_8)
            .build();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(file.contentType()))
        .contentLength(file.fileSize())
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .header("X-Content-Type-Options", "nosniff")
        .cacheControl(CacheControl.noStore())
        .body(file.contentBytes());
  }

  /** Updates an unused invoice owned by the current actor or tenant administrator. */
  @PutMapping("/wallet/{id}")
  @Operation(summary = "编辑未使用的发票")
  public Response<InvoiceView> updateInvoice(
      @PathVariable("id") final String id,
      @RequestBody final CreateManualInvoiceRequest request) {
    return Response.okay(walletService.updateInvoice(id, request));
  }

  /** Soft-deletes an unused invoice and frees its deduplication fingerprint. */
  @DeleteMapping("/wallet/{id}")
  @Operation(summary = "删除未使用的发票")
  public Response<Void> deleteInvoice(@PathVariable("id") final String id) {
    walletService.deleteInvoice(id);
    return Response.okay(null);
  }

  /** Lists active and historical sharing grants on an invoice. */
  @GetMapping("/{id}/shares")
  @Operation(summary = "查询发票共享授权列表")
  public Response<List<ShareGrantView>> listShares(@PathVariable("id") final String id) {
    return Response.okay(walletService.listShares(id));
  }

  /** Creates a cross-user, department, or enterprise-pool share grant on an invoice. */
  @PostMapping("/{id}/shares")
  @Operation(summary = "共享发票给同事、部门或企业收票池")
  public Response<ShareGrantView> createShare(
      @PathVariable("id") final String id, @RequestBody final CreateShareGrantRequest request) {
    return Response.okay(walletService.createShare(id, request));
  }

  /** Revokes an active share grant while preserving existing submitted allocations. */
  @DeleteMapping("/{id}/shares/{grantId}")
  @Operation(summary = "撤回发票共享授权")
  public Response<Void> revokeShare(
      @PathVariable("id") final String id, @PathVariable("grantId") final String grantId) {
    walletService.revokeShare(id, grantId);
    return Response.okay(null);
  }

  private static boolean allowWalletButton(final String key, final InvoiceCapabilitiesView caps) {
    return switch (key) {
      case "upload", "add" -> caps.canUploadWallet();
      case "edit", "delete" -> caps.canEditWallet();
      case "share" -> caps.canShareWallet();
      case "verify" -> caps.canUploadWallet() || caps.canVerify();
      case "trace" -> true;
      default -> false;
    };
  }

  private static boolean allowPoolButton(final String key, final InvoiceCapabilitiesView caps) {
    return switch (key) {
      case "upload", "add", "edit", "delete" -> caps.canManagePool();
      case "verify" -> caps.canVerify();
      case "trace" -> caps.canViewPool();
      default -> false;
    };
  }
}
