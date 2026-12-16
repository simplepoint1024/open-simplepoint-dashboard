package org.simplepoint.plugin.rbac.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.rbac.core.api.pojo.command.SystemAccountCommand;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.security.entity.PlatformSecurityAudit;
import org.simplepoint.security.entity.PlatformSecurityState;
import org.simplepoint.security.entity.SystemIdentity;
import org.simplepoint.security.entity.SystemRole;
import org.simplepoint.security.entity.User;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

class SystemAccountDatabaseTest {
  SessionFactory factory;
  Session em;
  SystemAccountServiceImpl accounts;
  ResourceAuthorizationVersionService versions = mock(ResourceAuthorizationVersionService.class);
  PlatformStepUpService stepUp = mock(PlatformStepUpService.class);
  TenantRepository tenants = mock(TenantRepository.class);
  User root;
  User opsUser;

  @BeforeEach
  void setup() {
    var registry =
        new StandardServiceRegistryBuilder()
            .applySetting(
                "hibernate.connection.url",
                "jdbc:h2:mem:sys-accounts-" + UUID.randomUUID() + ";LOCK_TIMEOUT=5000")
            .applySetting("hibernate.connection.driver_class", "org.h2.Driver")
            .applySetting("hibernate.hbm2ddl.auto", "create-drop")
            .applySetting(
                "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
            .build();
    factory =
        new MetadataSources(registry)
            .addAnnotatedClass(User.class)
            .addAnnotatedClass(SystemIdentity.class)
            .addAnnotatedClass(PlatformSecurityState.class)
            .addAnnotatedClass(PlatformSecurityAudit.class)
            .buildMetadata()
            .buildSessionFactory();
    em = factory.openSession();
    em.beginTransaction();
    PlatformSecurityState state = new PlatformSecurityState();
    state.setId("platform");
    em.persist(state);
    root = user("root", true);
    opsUser = user("ops", false);
    em.flush();
    when(tenants.getTenantsByUserId(opsUser.getId())).thenReturn(Set.of());
    accounts =
        new SystemAccountServiceImpl(
            em, stepUp, tenants, versions, mock(DetailsProviderService.class));
    context(root.getId(), AuthorizationScopeType.SYSTEM);
  }

  @AfterEach
  void cleanup() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    if (em != null) {
      if (em.getTransaction().isActive()) {
        em.getTransaction().rollback();
      }
      em.close();
    }
    if (factory != null) {
      factory.close();
    }
  }

  User user(String name, boolean superAdmin) {
    User user = new User();
    user.setName(name);
    user.setEmail(name + "@example.com");
    user.setSuperAdmin(superAdmin);
    user.setPassword("hashed-secret");
    em.persist(user);
    return user;
  }

  void context(String id, AuthorizationScopeType scope) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(id);
    ctx.setScopeType(scope);
    ctx.setActorRole(AuthorizationActorRole.SYSTEM_ADMIN);
    ctx.setIsAdministrator(true);
    ctx.setResources(new HashSet<>(Set.of("system.accounts.view", "system.audit.view")));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  @Test
  void assignSystemRolesPersistsAndWritesAuditExcludingSecrets() {
    SystemAccountCommand cmd = new SystemAccountCommand();
    cmd.setRevision(0L);
    cmd.setReason("Grant SRE operations role");
    cmd.setRoles(Set.of(SystemRole.SRE_OPS));
    cmd.setConfirmationPassword("do-not-log-this");

    var updated = accounts.assignIdentity(opsUser.getId(), cmd);
    em.flush();
    em.clear();

    assertThat(updated.roles()).containsExactly(SystemRole.SRE_OPS);
    assertThat(updated.superAdmin()).isFalse();
    assertThat(updated.revision()).isEqualTo(1L);

    var page = accounts.list(Map.of(), PageRequest.of(0, 20));
    assertThat(page.getContent())
        .anySatisfy(
            row -> {
              assertThat(row.id()).isEqualTo(opsUser.getId());
              assertThat(row.roles()).containsExactly(SystemRole.SRE_OPS);
            });

    var audits = accounts.audit(Map.of(), PageRequest.of(0, 20));
    assertThat(audits.getContent()).hasSize(1);
    PlatformSecurityAudit entry = audits.getContent().getFirst();
    assertThat(entry.getAction()).isEqualTo("SYSTEM_IDENTITY_CHANGED");
    assertThat(entry.getAfterState()).contains("SRE_OPS");
    assertThat(entry.getAfterState()).doesNotContain("do-not-log-this");
    assertThat(entry.getReason()).isEqualTo("Grant SRE operations role");
  }

  @Test
  void rejectsPlatformScopeCaller() {
    context(root.getId(), AuthorizationScopeType.PLATFORM);
    assertThatThrownBy(() -> accounts.list(Map.of(), PageRequest.of(0, 10)))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> accounts.capabilities()).isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void rejectsStaleRevision() {
    SystemAccountCommand cmd = new SystemAccountCommand();
    cmd.setRevision(99L);
    cmd.setReason("stale write");
    cmd.setRoles(Set.of(SystemRole.SECURITY_AUDITOR));
    assertThatThrownBy(() -> accounts.assignIdentity(opsUser.getId(), cmd))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  void delegatedSecurityAuditorCanReadAuditButCannotAssignRoles() {
    SystemAccountCommand grant = new SystemAccountCommand();
    grant.setRevision(0L);
    grant.setReason("Delegate security auditor");
    grant.setRoles(Set.of(SystemRole.SECURITY_AUDITOR));
    accounts.assignIdentity(opsUser.getId(), grant);
    em.flush();

    context(opsUser.getId(), AuthorizationScopeType.SYSTEM);
    assertThat(accounts.audit(Map.of(), PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1L);

    SystemAccountCommand forbidden = new SystemAccountCommand();
    forbidden.setRevision(1L);
    forbidden.setReason("Attempt escalation");
    forbidden.setRoles(Set.of(SystemRole.SYSTEM_ADMIN));
    assertThatThrownBy(() -> accounts.assignIdentity(opsUser.getId(), forbidden))
        .isInstanceOf(AccessDeniedException.class);
  }
}
