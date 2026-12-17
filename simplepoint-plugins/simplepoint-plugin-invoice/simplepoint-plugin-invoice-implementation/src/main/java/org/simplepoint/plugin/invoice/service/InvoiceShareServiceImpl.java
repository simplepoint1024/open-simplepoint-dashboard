package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateShareGrantRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareGrantView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareTargetType;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceShareGrantRepository;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages cross-user, department, and enterprise-pool sharing grants for physical invoices.
 *
 * <p>Revoking a share grant immediately blocks new claims by the former grantee while preserving
 * all existing {@code RESERVED} and {@code CONSUMED} allocations for financial audit integrity.
 */
@Service
public class InvoiceShareServiceImpl {

  private static final String TENANT_POOL_TARGET_ID = "*";

  private final InvoiceRepository invoiceRepository;
  private final InvoiceShareGrantRepository shareGrantRepository;
  private final InvoiceTenantDefaults tenantDefaults;
  private final InvoiceAccessPolicy accessPolicy;
  private final InvoiceActorAccess actorAccess;
  private final InvoiceViewMapper viewMapper;
  private final Clock clock;

  /** Creates the share service using the system UTC clock. */
  @Autowired
  public InvoiceShareServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper) {
    this(
        invoiceRepository,
        shareGrantRepository,
        tenantDefaults,
        accessPolicy,
        actorAccess,
        viewMapper,
        Clock.systemUTC());
  }

  InvoiceShareServiceImpl(
      final InvoiceRepository invoiceRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final Clock clock) {
    this.invoiceRepository = invoiceRepository;
    this.shareGrantRepository = shareGrantRepository;
    this.tenantDefaults = tenantDefaults;
    this.accessPolicy = accessPolicy;
    this.actorAccess = actorAccess;
    this.viewMapper = viewMapper;
    this.clock = clock;
  }

  /** Lists all share grants (active and revoked) on an invoice accessible by {@code actor}. */
  @Transactional(readOnly = true)
  public List<ShareGrantView> listShares(final ActorScope actor, final String invoiceId) {
    InvoiceEntity invoice = requireInvoice(actor.tenantId(), invoiceId);
    List<InvoiceShareGrantEntity> allGrants =
        shareGrantRepository.findByTenantIdAndInvoiceIdOrderByGrantedAtDesc(
            actor.tenantId(), invoiceId);
    List<InvoiceShareGrantEntity> activeGrants =
        allGrants.stream()
            .filter(g -> InvoiceAccessPolicy.GRANT_ACTIVE.equals(g.getGrantStatus()))
            .toList();
    if (!accessPolicy.canView(actor, invoice, activeGrants)) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_ACCESS_DENIED, "无权查看该发票的共享记录");
    }
    return allGrants.stream().map(viewMapper::toShareGrantView).toList();
  }

  /** Creates or updates an active share grant for a user, department, or the enterprise pool. */
  @Transactional
  public ShareGrantView createShare(
      final ActorScope actor, final String invoiceId, final CreateShareGrantRequest request) {
    if (request == null || request.grantTargetType() == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "共享目标类型不能为空");
    }
    InvoiceComplianceRuleEntity rule =
        tenantDefaults.ensureComplianceRule(actor.tenantId(), actor.userId());
    if (!rule.isAllowCrossUserShare()) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_SHARE_DISABLED);
    }

    InvoiceEntity invoice = requireInvoice(actor.tenantId(), invoiceId);
    if (!accessPolicy.canManage(actor, invoice)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "仅持票人本人或租户管理员可发起发票共享");
    }

    ShareTargetType targetType = request.grantTargetType();
    if (targetType == ShareTargetType.TENANT_POOL && !actorAccess.canManagePool(actor)) {
      throw new AccessDeniedException("仅企业收票池管理员可将发票归入企业收票池");
    }
    String targetId =
        targetType == ShareTargetType.TENANT_POOL
            ? TENANT_POOL_TARGET_ID
            : trimToNull(request.grantTargetId());
    if (targetId == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "共享目标对象标识不能为空");
    }
    if (targetType == ShareTargetType.USER && targetId.equals(invoice.getOwnerUserId())) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "无需向持票人本人重复共享");
    }
    BigDecimal cap = request.maxShareGross();
    if (cap != null) {
      cap = InvoiceAllocationCalculator.scaleMoney(cap);
      if (cap.signum() <= 0) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_INVALID_REQUEST, "共享使用额度上限必须大于 0.00");
      }
      if (cap.compareTo(InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount())) > 0) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_INVALID_REQUEST, "共享使用额度上限不可超过票面总额");
      }
    }

    Instant now = clock.instant();
    List<InvoiceShareGrantEntity> existingActive =
        shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
            actor.tenantId(), invoiceId, InvoiceAccessPolicy.GRANT_ACTIVE);
    InvoiceShareGrantEntity grant =
        existingActive.stream()
            .filter(
                g ->
                    targetType.name().equals(g.getGrantTargetType())
                        && targetId.equals(g.getGrantTargetId()))
            .findFirst()
            .orElse(null);

    if (grant == null) {
      grant = new InvoiceShareGrantEntity();
      grant.setId(UUID.randomUUID().toString());
      grant.setTenantId(actor.tenantId());
      grant.setInvoiceId(invoiceId);
      grant.setGrantTargetType(targetType.name());
      grant.setGrantTargetId(targetId);
      grant.setGrantStatus(InvoiceAccessPolicy.GRANT_ACTIVE);
      grant.setGrantedBy(actor.userId());
      grant.setGrantedAt(now);
    }
    grant.setGrantTargetName(trimToNull(request.grantTargetName()));
    grant.setMaxShareGross(cap);
    final InvoiceShareGrantEntity saved = shareGrantRepository.save(grant);

    if (targetType == ShareTargetType.TENANT_POOL) {
      invoice.setOwnershipScope(OwnershipScope.ENTERPRISE_POOL.name());
    } else if (OwnershipScope.PRIVATE.name().equals(invoice.getOwnershipScope())) {
      invoice.setOwnershipScope(OwnershipScope.SHARED.name());
    }
    invoice.setUpdatedAt(now);
    invoice.setUpdatedBy(actor.userId());
    invoiceRepository.save(invoice);

    return viewMapper.toShareGrantView(saved);
  }

  /**
   * Revokes an active share grant while leaving all already-submitted {@code RESERVED} and
   * {@code CONSUMED} allocations untouched.
   */
  @Transactional
  public void revokeShare(final ActorScope actor, final String invoiceId, final String grantId) {
    InvoiceEntity invoice = requireInvoice(actor.tenantId(), invoiceId);
    if (!accessPolicy.canManage(actor, invoice)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "仅持票人本人或租户管理员可撤回发票共享");
    }
    InvoiceShareGrantEntity grant =
        shareGrantRepository
            .findByTenantIdAndId(actor.tenantId(), grantId)
            .filter(g -> invoiceId.equals(g.getInvoiceId()))
            .orElseThrow(
                () -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的共享授权记录"));

    Instant now = clock.instant();
    if (!InvoiceAccessPolicy.GRANT_REVOKED.equals(grant.getGrantStatus())) {
      grant.setGrantStatus(InvoiceAccessPolicy.GRANT_REVOKED);
      grant.setRevokedBy(actor.userId());
      grant.setRevokedAt(now);
      shareGrantRepository.save(grant);
    }

    List<InvoiceShareGrantEntity> remainingActive =
        shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
            actor.tenantId(), invoiceId, InvoiceAccessPolicy.GRANT_ACTIVE);
    boolean hasPoolGrant =
        remainingActive.stream()
            .anyMatch(g -> ShareTargetType.TENANT_POOL.name().equals(g.getGrantTargetType()));
    if (ShareTargetType.TENANT_POOL.name().equals(grant.getGrantTargetType()) && !hasPoolGrant) {
      invoice.setOwnershipScope(
          remainingActive.isEmpty()
              ? OwnershipScope.PRIVATE.name()
              : OwnershipScope.SHARED.name());
    } else if (remainingActive.isEmpty()
        && OwnershipScope.SHARED.name().equals(invoice.getOwnershipScope())) {
      invoice.setOwnershipScope(OwnershipScope.PRIVATE.name());
    }
    invoice.setUpdatedAt(now);
    invoice.setUpdatedBy(actor.userId());
    invoiceRepository.save(invoice);
  }

  private InvoiceEntity requireInvoice(final String tenantId, final String invoiceId) {
    return invoiceRepository
        .findByTenantIdAndIdAndDeletedAtIsNull(tenantId, invoiceId)
        .orElseThrow(() -> new InvoiceException(InvoiceErrorCode.INVOICE_NOT_FOUND, "未找到指定的发票"));
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
