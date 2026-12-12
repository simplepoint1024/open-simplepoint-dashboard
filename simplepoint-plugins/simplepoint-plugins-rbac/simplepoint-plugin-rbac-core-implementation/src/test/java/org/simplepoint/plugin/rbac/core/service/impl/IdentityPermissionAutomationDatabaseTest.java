package org.simplepoint.plugin.rbac.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.auditing.logging.api.pojo.command.ResourceGrantLogRecordCommand;
import org.simplepoint.plugin.auditing.logging.api.service.ResourceGrantLogRemoteService;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationOperation;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationSource;
import org.simplepoint.plugin.rbac.core.entity.PermissionAutomationLedgerEntity;
import org.simplepoint.plugin.rbac.core.service.configuration.IdentityPermissionAutomationProperties;
import org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes;
import org.simplepoint.plugin.rbac.tenant.api.entity.Organization;
import org.simplepoint.plugin.rbac.tenant.api.entity.Tenant;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantType;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantUserRelevance;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.security.entity.Role;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.entity.UserRoleRelevance;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;

class IdentityPermissionAutomationDatabaseTest {

  private SessionFactory factory;
  private Session session;
  private IdentityPermissionAutomationServiceImpl service;
  private final List<String> refreshedTenants = new ArrayList<>();
  private final List<ResourceGrantLogRecordCommand> grantLogs = new ArrayList<>();

  private Tenant tenantA;
  private Tenant tenantB;
  private Organization orgEng;
  private Organization orgFin;
  private User owner;
  private User candidate;
  private Role roleDev;
  private Role rolePm;
  private Role roleFin;
  private Role roleExtra;
  private Role roleTenantAdmin;
  private Role roleOtherTenant;

  @BeforeEach
  void setup() {
    var registry =
        new StandardServiceRegistryBuilder()
            .applySetting("hibernate.connection.url", "jdbc:h2:mem:perm-auto-" + UUID.randomUUID())
            .applySetting("hibernate.connection.driver_class", "org.h2.Driver")
            .applySetting("hibernate.hbm2ddl.auto", "create-drop")
            .applySetting("hibernate.hbm2ddl.halt_on_error", true)
            .applySetting(
                "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl")
            .build();
    factory =
        new MetadataSources(registry)
            .addAnnotatedClass(User.class)
            .addAnnotatedClass(Role.class)
            .addAnnotatedClass(UserRoleRelevance.class)
            .addAnnotatedClass(Tenant.class)
            .addAnnotatedClass(Organization.class)
            .addAnnotatedClass(TenantUserRelevance.class)
            .addAnnotatedClass(PermissionAutomationLedgerEntity.class)
            .buildMetadata()
            .buildSessionFactory();
    session = factory.openSession();
    session.beginTransaction();

    refreshedTenants.clear();
    grantLogs.clear();
    ResourceAuthorizationVersionService versions =
        new ResourceAuthorizationVersionService() {
          @Override
          public void refreshTenant(String tenantId) {
            refreshedTenants.add(tenantId);
          }

          @Override
          public void refreshTenants(java.util.Collection<String> tenantIds) {
            if (tenantIds != null) {
              refreshedTenants.addAll(tenantIds);
            }
          }
        };
    ResourceGrantLogRemoteService audit = grantLogs::add;
    service =
        new IdentityPermissionAutomationServiceImpl(
            session, versions, audit, new IdentityPermissionAutomationProperties());

    owner = persistUser("owner-1", "租户负责人", "owner@example.com", false);
    candidate = persistUser("user-new", "新员工小王", "wang@example.com", false);

    tenantA = persistTenant("tenant-a", "租户A", owner.getId(), TenantType.ORGANIZATION);
    tenantB = persistTenant("tenant-b", "租户B", owner.getId(), TenantType.ORGANIZATION);

    orgEng = persistOrg("org-eng", tenantA.getId(), "研发部");
    orgFin = persistOrg("org-fin", tenantA.getId(), "财务部");

    roleDev = persistRole("role-dev", tenantA.getId(), "研发工程师", "ROLE_DEV");
    rolePm = persistRole("role-pm", tenantA.getId(), "项目协作", "ROLE_PM");
    roleFin = persistRole("role-fin", tenantA.getId(), "财务专员", "ROLE_FIN");
    roleExtra = persistRole("role-extra", tenantA.getId(), "行政联络", "ROLE_EXTRA");
    roleTenantAdmin =
        persistRole("role-admin", tenantA.getId(), "租户管理员", BuiltInTenantCodes.ADMIN_ROLE_AUTHORITY);
    roleOtherTenant = persistRole("role-b", tenantB.getId(), "租户B角色", "ROLE_B");

    flushAndClear();
    authenticate("simplepoint-module-app-form-deployment-0123456789abcdef0123456789abcdef");
  }

  @AfterEach
  void cleanup() {
    SecurityContextHolder.clearContext();
    if (session != null) {
      if (session.getTransaction().isActive()) {
        session.getTransaction().rollback();
      }
      session.close();
    }
    if (factory != null) {
      factory.close();
    }
  }

  @Test
  void onboardingAutoJoinsTenantBindsOrgGrantsRolesAndIsIdempotent() {
    var cmd =
        new PermissionAutomationCommand(
            "op-onboard-1",
            tenantA.getId(),
            PermissionAutomationOperation.GRANT_ROLES,
            candidate.getId(),
            List.of(roleDev.getId(), rolePm.getId()),
            List.of(),
            true,
            orgEng.getId(),
            false,
            owner.getId(),
            source("onboard"));

    var first = service.execute(cmd);
    assertThat(first.status()).isEqualTo("APPLIED");
    assertThat(first.membershipCreated()).isTrue();
    assertThat(first.organizationUpdated()).isTrue();
    assertThat(first.organizationId()).isEqualTo(orgEng.getId());
    assertThat(first.grantedRoleIds()).containsExactlyInAnyOrder(roleDev.getId(), rolePm.getId());
    assertThat(first.effectiveRoleIds()).containsExactlyInAnyOrder(roleDev.getId(), rolePm.getId());
    assertThat(refreshedTenants).containsExactly(tenantA.getId());
    assertThat(grantLogs).hasSize(1);

    // Exact replay returns REPLAYED without duplicating mutations or audit entries.
    var replay = service.execute(cmd);
    assertThat(replay.status()).isEqualTo("REPLAYED");
    assertThat(replay.membershipCreated()).isTrue();
    assertThat(grantLogs).hasSize(1);

    // Conflicting payload under the same operationId is rejected.
    var conflicting =
        new PermissionAutomationCommand(
            "op-onboard-1",
            tenantA.getId(),
            PermissionAutomationOperation.GRANT_ROLES,
            candidate.getId(),
            List.of(roleFin.getId()),
            List.of(),
            true,
            orgEng.getId(),
            false,
            owner.getId(),
            source("onboard"));
    assertThatThrownBy(() -> service.execute(conflicting))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void transferDiffReplacesOnlyPositionRolesWhilePreservingUnrelatedRoles() {
    // Onboard with roleDev + rolePm + manually held roleExtra.
    service.execute(
        new PermissionAutomationCommand(
            "op-init-1",
            tenantA.getId(),
            PermissionAutomationOperation.GRANT_ROLES,
            candidate.getId(),
            List.of(roleDev.getId(), rolePm.getId(), roleExtra.getId()),
            List.of(),
            true,
            orgEng.getId(),
            false,
            owner.getId(),
            source("init")));

    // Transfer from Old Position (roleDev, rolePm) -> New Position (roleFin, rolePm) and orgFin.
    var transfer =
        service.execute(
            new PermissionAutomationCommand(
                "op-transfer-1",
                tenantA.getId(),
                PermissionAutomationOperation.REPLACE_ROLES,
                candidate.getId(),
                List.of(roleFin.getId(), rolePm.getId()),
                List.of(roleDev.getId(), rolePm.getId()),
                false,
                orgFin.getId(),
                false,
                owner.getId(),
                source("transfer")));

    assertThat(transfer.status()).isEqualTo("APPLIED");
    assertThat(transfer.revokedRoleIds()).containsExactly(roleDev.getId());
    assertThat(transfer.grantedRoleIds()).containsExactly(roleFin.getId());
    assertThat(transfer.effectiveRoleIds())
        .containsExactlyInAnyOrder(rolePm.getId(), roleExtra.getId(), roleFin.getId());
    assertThat(transfer.organizationUpdated()).isTrue();
    assertThat(transfer.organizationId()).isEqualTo(orgFin.getId());
  }

  @Test
  void offboardingRevokesAllTenantRolesAndDetachesOnlyCurrentTenantKeepingGlobalAccountIntact() {
    // Join both tenantA and tenantB.
    service.execute(
        new PermissionAutomationCommand(
            "op-join-a",
            tenantA.getId(),
            PermissionAutomationOperation.GRANT_ROLES,
            candidate.getId(),
            List.of(roleDev.getId(), roleExtra.getId()),
            List.of(),
            true,
            orgEng.getId(),
            false,
            owner.getId(),
            source("join-a")));
    service.execute(
        new PermissionAutomationCommand(
            "op-join-b",
            tenantB.getId(),
            PermissionAutomationOperation.GRANT_ROLES,
            candidate.getId(),
            List.of(roleOtherTenant.getId()),
            List.of(),
            true,
            null,
            false,
            owner.getId(),
            source("join-b")));

    // Offboard from tenantA only.
    var offboard =
        service.execute(
            new PermissionAutomationCommand(
                "op-offboard-a",
                tenantA.getId(),
                PermissionAutomationOperation.OFFBOARD_TENANT_MEMBER,
                candidate.getId(),
                List.of(),
                List.of(),
                false,
                null,
                false,
                owner.getId(),
                source("offboard")));

    assertThat(offboard.status()).isEqualTo("APPLIED");
    assertThat(offboard.membershipRemoved()).isTrue();
    assertThat(offboard.revokedRoleIds())
        .containsExactlyInAnyOrder(roleDev.getId(), roleExtra.getId());
    assertThat(offboard.effectiveRoleIds()).isEmpty();

    // Global account remains active & untouched; tenantB membership/role remains intact!
    var inspectA = service.inspectCandidate(tenantA.getId(), candidate.getId());
    assertThat(inspectA.accountExists()).isTrue();
    assertThat(inspectA.accountEnabled()).isTrue();
    assertThat(inspectA.tenantMember()).isFalse();
    assertThat(inspectA.currentRoles()).isEmpty();

    var inspectB = service.inspectCandidate(tenantB.getId(), candidate.getId());
    assertThat(inspectB.tenantMember()).isTrue();
    assertThat(inspectB.currentRoles()).extracting(r -> r.id()).containsExactly(roleOtherTenant.getId());

    // Re-hiring the offboarded user back into tenantA works seamlessly.
    var rehire =
        service.execute(
            new PermissionAutomationCommand(
                "op-rehire-a",
                tenantA.getId(),
                PermissionAutomationOperation.GRANT_ROLES,
                candidate.getId(),
                List.of(roleFin.getId()),
                List.of(),
                true,
                orgFin.getId(),
                false,
                owner.getId(),
                source("rehire")));
    assertThat(rehire.membershipCreated()).isTrue();
    assertThat(rehire.effectiveRoleIds()).containsExactly(roleFin.getId());
  }

  @Test
  void enforcesGuardrailsForOwnerAdminRolesCrossTenantAndUntrustedCaller() {
    // Cannot offboard tenant owner.
    assertThatThrownBy(
            () ->
                service.execute(
                    new PermissionAutomationCommand(
                        "op-owner-offboard",
                        tenantA.getId(),
                        PermissionAutomationOperation.OFFBOARD_TENANT_MEMBER,
                        owner.getId(),
                        List.of(),
                        List.of(),
                        false,
                        null,
                        false,
                        owner.getId(),
                        source("offboard"))))
        .isInstanceOf(AccessDeniedException.class);

    // Cannot grant protected tenant admin role by default.
    assertThatThrownBy(
            () ->
                service.execute(
                    new PermissionAutomationCommand(
                        "op-admin-grant",
                        tenantA.getId(),
                        PermissionAutomationOperation.GRANT_ROLES,
                        candidate.getId(),
                        List.of(roleTenantAdmin.getId()),
                        List.of(),
                        true,
                        null,
                        false,
                        owner.getId(),
                        source("grant"))))
        .isInstanceOf(AccessDeniedException.class);

    // Cannot grant role from another tenant.
    assertThatThrownBy(
            () ->
                service.execute(
                    new PermissionAutomationCommand(
                        "op-cross-tenant",
                        tenantA.getId(),
                        PermissionAutomationOperation.GRANT_ROLES,
                        candidate.getId(),
                        List.of(roleOtherTenant.getId()),
                        List.of(),
                        true,
                        null,
                        false,
                        owner.getId(),
                        source("grant"))))
        .isInstanceOf(IllegalArgumentException.class);

    // Non-member fails when ensureTenantMembership is false.
    assertThatThrownBy(
            () ->
                service.execute(
                    new PermissionAutomationCommand(
                        "op-no-auto-join",
                        tenantA.getId(),
                        PermissionAutomationOperation.GRANT_ROLES,
                        candidate.getId(),
                        List.of(roleDev.getId()),
                        List.of(),
                        false,
                        null,
                        false,
                        owner.getId(),
                        source("grant"))))
        .isInstanceOf(IllegalArgumentException.class);

    // Validation reports invalid & blocked admin roles cleanly.
    var validation =
        service.validateRoles(
            tenantA.getId(),
            List.of(roleDev.getId(), roleTenantAdmin.getId(), roleOtherTenant.getId()),
            false);
    assertThat(validation.valid()).isFalse();
    assertThat(validation.validRoles()).extracting(r -> r.id()).containsExactly(roleDev.getId());
    assertThat(validation.blockedAdminRoleIds()).containsExactly(roleTenantAdmin.getId());
    assertThat(validation.invalidRoleIds()).containsExactly(roleOtherTenant.getId());

    // Untrusted service caller is rejected.
    authenticate("simplepoint-module-ai-runtime");
    assertThatThrownBy(() -> service.inspectCandidate(tenantA.getId(), candidate.getId()))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void ledgerQueryResolvesUsersRolesOrganizationsAndEnforcesTenantIsolation() {
    authenticate("simplepoint-service-app");
    service.execute(
        new PermissionAutomationCommand(
            "op-ledger-onboard",
            tenantA.getId(),
            PermissionAutomationOperation.GRANT_ROLES,
            candidate.getId(),
            List.of(roleDev.getId(), rolePm.getId()),
            List.of(),
            true,
            orgEng.getId(),
            false,
            owner.getId(),
            source("onboard_step")));
    session.flush();

    var ledgerService = new PermissionAutomationLedgerServiceImpl(session);
    try {
      AuthorizationContext tenantCtx = new AuthorizationContext();
      tenantCtx.setUserId(owner.getId());
      tenantCtx.setScopeType(AuthorizationScopeType.TENANT);
      tenantCtx.setAttributes(Map.of("X-Tenant-Id", tenantA.getId()));
      RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, tenantCtx);

      var page =
          ledgerService.listCurrentTenant(
              Map.of("operation", "GRANT_ROLES", "keyword", "新员工小王"), PageRequest.of(0, 20));
      assertThat(page.getTotalElements()).isEqualTo(1L);
      var row = page.getContent().get(0);
      assertThat(row.operationId()).isEqualTo("op-ledger-onboard");
      assertThat(row.targetUserName()).isEqualTo("新员工小王");
      assertThat(row.targetUserEmail()).isEqualTo("wang@example.com");
      assertThat(row.actorName()).isEqualTo("租户负责人");
      assertThat(row.organizationName()).isEqualTo("研发部");
      assertThat(row.membershipCreated()).isTrue();
      assertThat(row.grantedRoles()).extracting(r -> r.roleName()).containsExactlyInAnyOrder("研发工程师", "项目协作");
      assertThat(row.sourceApplicationId()).isEqualTo("app-hr");
      assertThat(row.sourcePageId()).isEqualTo("page-hr");

      // Different tenant sees zero rows from tenantA.
      AuthorizationContext otherTenantCtx = new AuthorizationContext();
      otherTenantCtx.setUserId(owner.getId());
      otherTenantCtx.setScopeType(AuthorizationScopeType.TENANT);
      otherTenantCtx.setAttributes(Map.of("X-Tenant-Id", tenantB.getId()));
      RequestContextHolder.setContext(
          RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, otherTenantCtx);
      assertThat(ledgerService.listCurrentTenant(Map.of(), PageRequest.of(0, 20)).getTotalElements())
          .isZero();

      // Platform scope is rejected cleanly.
      AuthorizationContext platformCtx = new AuthorizationContext();
      platformCtx.setUserId(owner.getId());
      platformCtx.setScopeType(AuthorizationScopeType.PLATFORM);
      RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, platformCtx);
      assertThatThrownBy(() -> ledgerService.listCurrentTenant(Map.of(), PageRequest.of(0, 20)))
          .isInstanceOf(AccessDeniedException.class);
    } finally {
      RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    }
  }

  private PermissionAutomationSource source(String step) {
    return new PermissionAutomationSource(
        "app-form", "app-hr", "page-hr", "form-hr", 1, "rec-1", "sub-1", 1, step, "pos-1", "test");
  }

  private User persistUser(String id, String name, String email, boolean superAdmin) {
    User user = new User();
    user.setId(id);
    user.setName(name);
    user.setEmail(email);
    user.setEnabled(true);
    user.setSuperAdmin(superAdmin);
    user.setAuthorizationVersion(0L);
    session.persist(user);
    return user;
  }

  private Tenant persistTenant(String id, String name, String ownerId, TenantType type) {
    Tenant tenant = new Tenant();
    tenant.setId(id);
    tenant.setName(name);
    tenant.setOwnerId(ownerId);
    tenant.setTenantType(type);
    tenant.setAuthorizationVersion(0L);
    session.persist(tenant);
    return tenant;
  }

  private Organization persistOrg(String id, String tenantId, String name) {
    Organization org = new Organization();
    org.setId(id);
    org.setTenantId(tenantId);
    org.setCode(id);
    org.setName(name);
    org.setEnabled(true);
    session.persist(org);
    return org;
  }

  private Role persistRole(String id, String tenantId, String name, String authority) {
    Role role = new Role();
    role.setId(id);
    role.setTenantId(tenantId);
    role.setRoleName(name);
    role.setAuthority(authority);
    session.persist(role);
    return role;
  }

  private void flushAndClear() {
    session.flush();
    session.clear();
  }

  private static void authenticate(String clientId) {
    var principal =
        new DefaultOAuth2AuthenticatedPrincipal(
            clientId,
            Map.of("client_id", clientId, "grant_type", "client_credentials"),
            List.of());
    var token = new TestingAuthenticationToken(principal, "", "SCOPE_service-router.invoke");
    token.setAuthenticated(true);
    SecurityContextHolder.getContext().setAuthentication(token);
  }
}
