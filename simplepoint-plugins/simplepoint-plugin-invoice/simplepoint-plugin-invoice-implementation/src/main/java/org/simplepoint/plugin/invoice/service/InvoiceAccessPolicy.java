package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.util.List;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareTargetType;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.springframework.stereotype.Component;

/**
 * Evaluates owner, active cross-user/department share grant, enterprise pool, and finance-reviewer
 * visibility and claim quota ceilings for physical invoices.
 */
@Component
public class InvoiceAccessPolicy {

  /** Active share grant status marker. */
  public static final String GRANT_ACTIVE = "ACTIVE";

  /** Revoked share grant status marker. */
  public static final String GRANT_REVOKED = "REVOKED";

  /** Returns whether the actor can view this invoice. */
  public boolean canView(
      final ActorScope actor,
      final InvoiceEntity invoice,
      final List<InvoiceShareGrantEntity> activeGrants) {
    if (actor == null || invoice == null || !actor.tenantId().equals(invoice.getTenantId())) {
      return false;
    }
    if (isOwner(actor, invoice) || InvoiceActorAccess.hasPoolViewAuthority(actor)) {
      return true;
    }
    if (OwnershipScope.ENTERPRISE_POOL.name().equals(invoice.getOwnershipScope())) {
      return true;
    }
    return findMatchingGrant(actor, activeGrants) != null;
  }

  /**
   * Returns whether the actor is permitted to claim/allocate quota from this invoice.
   *
   * <p>Unlike {@link #canView}, a finance reviewer cannot claim another colleague's private
   * invoice unless they own it, hold an active share grant, or the invoice is in the enterprise
   * pool.
   */
  public boolean canAllocate(
      final ActorScope actor,
      final InvoiceEntity invoice,
      final List<InvoiceShareGrantEntity> activeGrants) {
    if (actor == null || invoice == null || !actor.tenantId().equals(invoice.getTenantId())) {
      return false;
    }
    if (isOwner(actor, invoice)) {
      return true;
    }
    if (OwnershipScope.ENTERPRISE_POOL.name().equals(invoice.getOwnershipScope())) {
      return true;
    }
    return findMatchingGrant(actor, activeGrants) != null;
  }

  /** Returns whether the actor can edit, delete, or share this invoice. */
  public boolean canManage(final ActorScope actor, final InvoiceEntity invoice) {
    if (actor == null || invoice == null || !actor.tenantId().equals(invoice.getTenantId())) {
      return false;
    }
    return isOwner(actor, invoice) || actor.elevated();
  }

  /** Returns whether the actor is the direct owner of the invoice. */
  public boolean isOwner(final ActorScope actor, final InvoiceEntity invoice) {
    return actor != null
        && invoice != null
        && actor.userId() != null
        && actor.userId().equals(invoice.getOwnerUserId());
  }

  /**
   * Resolves the most generous active share grant applicable to the actor on an invoice, or
   * {@code null} if none matches.
   *
   * <p>Preference order: {@code TENANT_POOL} or uncapped grant, then the matching grant with the
   * highest {@code maxShareGross}.
   */
  public InvoiceShareGrantEntity findMatchingGrant(
      final ActorScope actor, final List<InvoiceShareGrantEntity> activeGrants) {
    if (actor == null || activeGrants == null || activeGrants.isEmpty()) {
      return null;
    }
    InvoiceShareGrantEntity best = null;
    for (InvoiceShareGrantEntity grant : activeGrants) {
      if (!GRANT_ACTIVE.equals(grant.getGrantStatus())) {
        continue;
      }
      if (!matchesGrant(actor, grant)) {
        continue;
      }
      if (grant.getMaxShareGross() == null) {
        return grant;
      }
      if (best == null || grant.getMaxShareGross().compareTo(best.getMaxShareGross()) > 0) {
        best = grant;
      }
    }
    return best;
  }

  /**
   * Returns the effective share cap for a non-owner claimant, or {@code null} when uncapped
   * (owner, enterprise pool without cap, or uncapped share grant).
   */
  public BigDecimal resolveShareCap(
      final ActorScope actor,
      final InvoiceEntity invoice,
      final List<InvoiceShareGrantEntity> activeGrants) {
    if (isOwner(actor, invoice)
        || OwnershipScope.ENTERPRISE_POOL.name().equals(invoice.getOwnershipScope())) {
      return null;
    }
    InvoiceShareGrantEntity grant = findMatchingGrant(actor, activeGrants);
    return grant == null ? null : grant.getMaxShareGross();
  }

  private static boolean matchesGrant(
      final ActorScope actor, final InvoiceShareGrantEntity grant) {
    String targetType = grant.getGrantTargetType();
    if (ShareTargetType.TENANT_POOL.name().equals(targetType)) {
      return true;
    }
    if (ShareTargetType.USER.name().equals(targetType)) {
      return actor.userId() != null && actor.userId().equals(grant.getGrantTargetId());
    }
    if (ShareTargetType.DEPARTMENT.name().equals(targetType)) {
      return actor.departmentIds() != null
          && actor.departmentIds().contains(grant.getGrantTargetId());
    }
    return false;
  }
}
