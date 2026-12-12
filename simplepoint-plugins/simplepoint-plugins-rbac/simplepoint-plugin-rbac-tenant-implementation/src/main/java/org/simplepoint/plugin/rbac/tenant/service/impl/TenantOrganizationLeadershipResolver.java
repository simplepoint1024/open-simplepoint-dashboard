package org.simplepoint.plugin.rbac.tenant.service.impl;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.simplepoint.plugin.rbac.tenant.api.entity.Organization;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantUserRelevance;
import org.simplepoint.plugin.rbac.tenant.api.repository.OrganizationRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantUserRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantService;
import org.simplepoint.plugin.rbac.tenant.api.vo.OrganizationLeadershipVo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves a tenant member's organization hierarchy leaders without exposing organization CRUD APIs
 * across module boundaries.
 */
@Service
public class TenantOrganizationLeadershipResolver {

  private static final int MAX_ORG_DEPTH = 16;

  private final TenantUserRelevanceRepository memberships;
  private final OrganizationRepository organizations;
  private final TenantService tenants;

  /** Creates the leadership resolver over tenant-owned membership and organization repositories. */
  public TenantOrganizationLeadershipResolver(
      final TenantUserRelevanceRepository memberships,
      final OrganizationRepository organizations,
      final TenantService tenants) {
    this.memberships = memberships;
    this.organizations = organizations;
    this.tenants = tenants;
  }

  /**
   * Walks from the user's active tenant organization upward (bounded depth, cycle-safe) and returns
   * only verified active tenant members excluding the user themselves to prevent self-approval.
   */
  @Transactional(readOnly = true)
  public OrganizationLeadershipVo resolve(final String tenantId, final String userId) {
    TenantUserRelevance membership =
        memberships.findByTenantIdAndUserIdAndDeletedAtIsNull(tenantId, userId).orElse(null);
    if (membership == null || Boolean.FALSE.equals(membership.getEnabled())) {
      return OrganizationLeadershipVo.empty();
    }
    String departmentId = trimToNull(membership.getOrgId());
    if (departmentId == null) {
      return OrganizationLeadershipVo.empty();
    }
    Set<String> visited = new HashSet<>();
    Set<String> candidates = new LinkedHashSet<>();
    String currentOrgId = departmentId;
    for (int depth = 0; depth < MAX_ORG_DEPTH && currentOrgId != null; depth++) {
      if (!visited.add(currentOrgId)) {
        break;
      }
      Organization org =
          organizations.findByIdAndTenantId(currentOrgId, tenantId).orElse(null);
      if (org == null || org.getDeletedAt() != null || Boolean.FALSE.equals(org.getEnabled())) {
        break;
      }
      String leaderId = trimToNull(org.getLeaderId());
      if (leaderId != null && !leaderId.equals(userId)) {
        candidates.add(leaderId);
      }
      currentOrgId = trimToNull(org.getParentId());
    }
    if (candidates.isEmpty()) {
      return new OrganizationLeadershipVo(departmentId, null, null, null);
    }
    Set<String> active = new HashSet<>(tenants.resolveActiveMemberIds(tenantId, candidates));
    List<String> leaders = new ArrayList<>();
    for (String candidate : candidates) {
      if (active.contains(candidate)) {
        leaders.add(candidate);
      }
    }
    String directLeader = leaders.isEmpty() ? null : leaders.getFirst();
    String parentLeader = leaders.size() < 2 ? null : leaders.get(1);
    String topLeader = leaders.isEmpty() ? null : leaders.getLast();
    return new OrganizationLeadershipVo(departmentId, directLeader, parentLeader, topLeader);
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
