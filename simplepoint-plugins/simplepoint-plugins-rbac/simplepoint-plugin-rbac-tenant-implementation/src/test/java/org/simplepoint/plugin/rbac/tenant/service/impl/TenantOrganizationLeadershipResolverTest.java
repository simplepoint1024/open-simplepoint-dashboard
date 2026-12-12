package org.simplepoint.plugin.rbac.tenant.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.rbac.tenant.api.entity.Organization;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantUserRelevance;
import org.simplepoint.plugin.rbac.tenant.api.repository.OrganizationRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantUserRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantService;
import org.simplepoint.plugin.rbac.tenant.api.vo.OrganizationLeadershipVo;

class TenantOrganizationLeadershipResolverTest {

  @Test
  void resolvesDirectParentAndTopLeadersUpHierarchy() {
    final TenantUserRelevanceRepository memberships = mock(TenantUserRelevanceRepository.class);
    final OrganizationRepository organizations = mock(OrganizationRepository.class);
    final TenantService tenants = mock(TenantService.class);

    TenantUserRelevance rel = new TenantUserRelevance();
    rel.setTenantId("t1");
    rel.setUserId("emp-1");
    rel.setOrgId("dept-rd");
    rel.setEnabled(true);
    when(memberships.findByTenantIdAndUserIdAndDeletedAtIsNull("t1", "emp-1"))
        .thenReturn(Optional.of(rel));

    Organization rd = org("dept-rd", "dept-hq", "mgr-rd");
    Organization hq = org("dept-hq", null, "director-hq");
    when(organizations.findByIdAndTenantId("dept-rd", "t1")).thenReturn(Optional.of(rd));
    when(organizations.findByIdAndTenantId("dept-hq", "t1")).thenReturn(Optional.of(hq));
    when(tenants.resolveActiveMemberIds(eq("t1"), anyCollection()))
        .thenReturn(List.of("mgr-rd", "director-hq"));

    TenantOrganizationLeadershipResolver resolver =
        new TenantOrganizationLeadershipResolver(memberships, organizations, tenants);

    OrganizationLeadershipVo result = resolver.resolve("t1", "emp-1");
    assertThat(result.departmentId()).isEqualTo("dept-rd");
    assertThat(result.directLeaderId()).isEqualTo("mgr-rd");
    assertThat(result.parentLeaderId()).isEqualTo("director-hq");
    assertThat(result.topLeaderId()).isEqualTo("director-hq");
  }

  @Test
  void skipsSelfWhenDepartmentLeaderSubmitsOwnRequest() {
    final TenantUserRelevanceRepository memberships = mock(TenantUserRelevanceRepository.class);
    final OrganizationRepository organizations = mock(OrganizationRepository.class);
    final TenantService tenants = mock(TenantService.class);

    TenantUserRelevance rel = new TenantUserRelevance();
    rel.setTenantId("t1");
    rel.setUserId("mgr-rd");
    rel.setOrgId("dept-rd");
    rel.setEnabled(true);
    when(memberships.findByTenantIdAndUserIdAndDeletedAtIsNull("t1", "mgr-rd"))
        .thenReturn(Optional.of(rel));

    Organization rd = org("dept-rd", "dept-hq", "mgr-rd");
    Organization hq = org("dept-hq", null, "director-hq");
    when(organizations.findByIdAndTenantId("dept-rd", "t1")).thenReturn(Optional.of(rd));
    when(organizations.findByIdAndTenantId("dept-hq", "t1")).thenReturn(Optional.of(hq));
    when(tenants.resolveActiveMemberIds(eq("t1"), anyCollection()))
        .thenReturn(List.of("director-hq"));

    TenantOrganizationLeadershipResolver resolver =
        new TenantOrganizationLeadershipResolver(memberships, organizations, tenants);

    OrganizationLeadershipVo result = resolver.resolve("t1", "mgr-rd");
    assertThat(result.departmentId()).isEqualTo("dept-rd");
    assertThat(result.directLeaderId()).isEqualTo("director-hq");
    assertThat(result.parentLeaderId()).isNull();
    assertThat(result.topLeaderId()).isEqualTo("director-hq");
  }

  @Test
  void handlesMissingDepartmentAndCyclesSafely() {
    final TenantUserRelevanceRepository memberships = mock(TenantUserRelevanceRepository.class);
    final OrganizationRepository organizations = mock(OrganizationRepository.class);
    final TenantService tenants = mock(TenantService.class);

    when(memberships.findByTenantIdAndUserIdAndDeletedAtIsNull("t1", "admin"))
        .thenReturn(Optional.empty());

    TenantOrganizationLeadershipResolver resolver =
        new TenantOrganizationLeadershipResolver(memberships, organizations, tenants);
    assertThat(resolver.resolve("t1", "admin")).isEqualTo(OrganizationLeadershipVo.empty());

    TenantUserRelevance rel = new TenantUserRelevance();
    rel.setTenantId("t1");
    rel.setUserId("u-cycle");
    rel.setOrgId("org-a");
    rel.setEnabled(true);
    when(memberships.findByTenantIdAndUserIdAndDeletedAtIsNull("t1", "u-cycle"))
        .thenReturn(Optional.of(rel));
    when(organizations.findByIdAndTenantId("org-a", "t1"))
        .thenReturn(Optional.of(org("org-a", "org-b", null)));
    when(organizations.findByIdAndTenantId("org-b", "t1"))
        .thenReturn(Optional.of(org("org-b", "org-a", "leader-b")));
    when(tenants.resolveActiveMemberIds(eq("t1"), anyCollection()))
        .thenReturn(List.of("leader-b"));

    OrganizationLeadershipVo cyclic = resolver.resolve("t1", "u-cycle");
    assertThat(cyclic.directLeaderId()).isEqualTo("leader-b");
  }

  private static Organization org(final String id, final String parentId, final String leaderId) {
    Organization org = new Organization();
    org.setId(id);
    org.setParentId(parentId);
    org.setLeaderId(leaderId);
    org.setEnabled(true);
    return org;
  }
}
