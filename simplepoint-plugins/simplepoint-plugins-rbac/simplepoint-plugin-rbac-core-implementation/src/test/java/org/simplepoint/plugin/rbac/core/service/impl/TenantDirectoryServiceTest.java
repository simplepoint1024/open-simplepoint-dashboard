package org.simplepoint.plugin.rbac.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.TenantDirectoryItem;
import org.simplepoint.plugin.rbac.tenant.api.entity.Tenant;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantType;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

class TenantDirectoryServiceTest {

  @Test
  @SuppressWarnings("unchecked")
  void publishedAppPageMemberCanSearchTenantUsersWhileUnprivilegedOrNonMemberIsRejected() {
    final EntityManager em = mock(EntityManager.class);
    Tenant tenant = new Tenant();
    tenant.setId("tenant-1");
    tenant.setOwnerId("owner-1");
    tenant.setTenantType(TenantType.ORGANIZATION);
    when(em.find(Tenant.class, "tenant-1")).thenReturn(tenant);

    TypedQuery<Long> membershipQuery = mock(TypedQuery.class);
    TypedQuery<TenantDirectoryItem> dataQuery = mock(TypedQuery.class);
    TypedQuery<Long> countQuery = mock(TypedQuery.class);
    when(em.createQuery(anyString(), eq(Long.class)))
        .thenReturn(membershipQuery, countQuery, membershipQuery);
    when(em.createQuery(anyString(), eq(TenantDirectoryItem.class))).thenReturn(dataQuery);
    when(membershipQuery.setParameter(anyString(), org.mockito.ArgumentMatchers.any()))
        .thenReturn(membershipQuery);
    when(membershipQuery.getSingleResult()).thenReturn(1L, 0L);
    when(dataQuery.setParameter(anyString(), org.mockito.ArgumentMatchers.any()))
        .thenReturn(dataQuery);
    when(dataQuery.setFirstResult(0)).thenReturn(dataQuery);
    when(dataQuery.setMaxResults(20)).thenReturn(dataQuery);
    when(dataQuery.getResultList())
        .thenReturn(List.of(new TenantDirectoryItem("u-2", "李四", "u-2")));
    when(countQuery.setParameter(anyString(), org.mockito.ArgumentMatchers.any()))
        .thenReturn(countQuery);
    when(countQuery.getSingleResult()).thenReturn(1L);

    TenantDirectoryService service = new TenantDirectoryService(em);

    // Ordinary employee with only a published APP page grant can pick tenant users.
    AuthorizationContext appMember = new AuthorizationContext();
    appMember.setScopeType(AuthorizationScopeType.TENANT);
    appMember.setUserId("u-1");
    appMember.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    appMember.setResources(Set.of("app.runtime.page.leave1234", "app.runtime.page.leave1234.records.create"));

    // User with no directory or published app page permissions is still denied.
    AuthorizationContext unprivileged = new AuthorizationContext();
    unprivileged.setScopeType(AuthorizationScopeType.TENANT);
    unprivileged.setUserId("u-9");
    unprivileged.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    unprivileged.setResources(Set.of("personal.todo.view"));

    // Non-member of the tenant is denied even if carrying an app runtime page grant.
    AuthorizationContext nonMember = new AuthorizationContext();
    nonMember.setScopeType(AuthorizationScopeType.TENANT);
    nonMember.setUserId("u-outsider");
    nonMember.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    nonMember.setResources(Set.of("app.runtime.page.leave1234"));

    try (MockedStatic<AuthorizationContextHolder> holder =
        mockStatic(AuthorizationContextHolder.class)) {
      holder.when(AuthorizationContextHolder::getContext).thenReturn(appMember);
      var page = service.users("李", PageRequest.of(0, 20));
      assertThat(page.getContent()).hasSize(1);
      assertThat(page.getContent().getFirst().name()).isEqualTo("李四");

      holder.when(AuthorizationContextHolder::getContext).thenReturn(unprivileged);
      assertThatThrownBy(() -> service.users("", PageRequest.of(0, 20)))
          .isInstanceOf(AccessDeniedException.class);

      holder.when(AuthorizationContextHolder::getContext).thenReturn(nonMember);
      assertThatThrownBy(() -> service.users("", PageRequest.of(0, 20)))
          .isInstanceOf(AccessDeniedException.class);
    }
  }
}
