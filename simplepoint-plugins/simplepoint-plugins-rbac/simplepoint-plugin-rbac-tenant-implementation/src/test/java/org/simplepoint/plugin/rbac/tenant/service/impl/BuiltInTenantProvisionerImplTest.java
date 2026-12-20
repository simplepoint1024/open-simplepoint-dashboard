package org.simplepoint.plugin.rbac.tenant.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes;
import org.simplepoint.plugin.rbac.tenant.api.entity.Application;
import org.simplepoint.plugin.rbac.tenant.api.entity.ApplicationResourceRelevance;
import org.simplepoint.plugin.rbac.tenant.api.entity.Package;
import org.simplepoint.plugin.rbac.tenant.api.entity.PackageApplicationRelevance;
import org.simplepoint.plugin.rbac.tenant.api.repository.ApplicationRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.ApplicationResourceRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.PackageApplicationRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.PackageRepository;

class BuiltInTenantProvisionerImplTest {

  private ApplicationRepository applicationRepository;
  private ApplicationResourceRelevanceRepository applicationResourceRepository;
  private BuiltInTenantProvisionerImpl provisioner;
  private BuiltInTenantResourcePreparation preparation;

  @BeforeEach
  void setUp() {
    applicationRepository = mock(ApplicationRepository.class);
    applicationResourceRepository = mock(ApplicationResourceRelevanceRepository.class);
    preparation = mock(BuiltInTenantResourcePreparation.class);
    provisioner =
        new BuiltInTenantProvisionerImpl(
            applicationRepository, applicationResourceRepository, preparation);
    when(applicationRepository.findAll(anyMap()))
        .thenAnswer(
            invocation -> {
              Map<String, String> attributes = invocation.getArgument(0);
              Application application = new Application();
              application.setId("app-" + attributes.get("code"));
              application.setCode(attributes.get("code"));
              return List.of(application);
            });
    when(applicationResourceRepository.authorized(any())).thenReturn(List.of());
  }

  @Test
  void commonCatalogIsSplitBetweenCoreAndStorageApplications() {
    provisioner.provisionApplicationResources(
        "common",
        Set.of("dashboard.view", "storage.objects.view"),
        Set.of("dashboard.view", "storage.objects.view"));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Iterable<ApplicationResourceRelevance>> captor =
        ArgumentCaptor.forClass(Iterable.class);
    verify(applicationResourceRepository, org.mockito.Mockito.times(2)).saveAll(captor.capture());
    List<ApplicationResourceRelevance> saved = new ArrayList<>();
    captor.getAllValues().forEach(items -> items.forEach(saved::add));
    assertThat(saved)
        .extracting(
            ApplicationResourceRelevance::getApplicationCode,
            ApplicationResourceRelevance::getResourceCode)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple(
                BuiltInTenantCodes.CORE_APPLICATION, "dashboard.view"),
            org.assertj.core.groups.Tuple.tuple(
                BuiltInTenantCodes.STORAGE_APPLICATION, "storage.objects.view"));
  }

  @Test
  void applicationWorkbenchResourcesBelongToTheirOwnApplication() {
    provisioner.provisionApplicationResources(
        "app",
        Set.of("app.workbench.view", "app.workbench.forms.publish"),
        Set.of());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Iterable<ApplicationResourceRelevance>> captor =
        ArgumentCaptor.forClass(Iterable.class);
    verify(applicationResourceRepository).saveAll(captor.capture());
    List<ApplicationResourceRelevance> saved = new ArrayList<>();
    captor.getValue().forEach(saved::add);
    assertThat(saved)
        .extracting(ApplicationResourceRelevance::getApplicationCode)
        .containsOnly(BuiltInTenantCodes.APP_APPLICATION);
    assertThat(saved)
        .extracting(ApplicationResourceRelevance::getResourceCode)
        .containsExactlyInAnyOrder(
            "app.workbench.view", "app.workbench.forms.publish");
  }

  @Test
  void dnaRuntimeResourcesBelongToTheApplicationWorkbench() {
    provisioner.provisionApplicationResources(
        "dna",
        Set.of("dna.runtime.models.view", "dna.runtime.models.retry", "dna.data-sources.view"),
        Set.of());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Iterable<ApplicationResourceRelevance>> captor =
        ArgumentCaptor.forClass(Iterable.class);
    verify(applicationResourceRepository).saveAll(captor.capture());
    List<ApplicationResourceRelevance> saved = new ArrayList<>();
    captor.getValue().forEach(saved::add);
    assertThat(saved)
        .extracting(ApplicationResourceRelevance::getApplicationCode)
        .containsOnly(BuiltInTenantCodes.APP_APPLICATION);
    assertThat(saved)
        .extracting(ApplicationResourceRelevance::getResourceCode)
        .containsExactlyInAnyOrder("dna.runtime.models.view", "dna.runtime.models.retry");
  }

  @Test
  void existingApplicationResourcesAreNotDuplicated() {
    when(applicationResourceRepository.authorized(BuiltInTenantCodes.AI_APPLICATION))
        .thenReturn(List.of("ai.knowledge-bases.view"));

    provisioner.provisionApplicationResources("ai", Set.of("ai.knowledge-bases.view"), Set.of());

    verify(applicationResourceRepository, never()).saveAll(any());
  }

  @Test
  void unrelatedDeclarationsDoNotCompletePendingTenants() {
    provisioner.provisionApplicationResources("app", Set.of("app.workbench.view"), Set.of());
    verify(preparation, never()).completePending();
  }

  @Test
  void emptyCommonDeclarationStillValidatesPendingReadiness() {
    provisioner.provisionApplicationResources("common", Set.of(), Set.of());
    verify(applicationResourceRepository, never()).saveAll(any());
    verify(preparation).completePending();
  }

  @Test
  void commonRegistrationRechecksPendingPreparationEvenWhenMembershipsAlreadyExist() {
    when(applicationResourceRepository.authorized(BuiltInTenantCodes.CORE_APPLICATION))
        .thenReturn(List.of("dashboard.view"));
    provisioner.provisionApplicationResources("common", Set.of("dashboard.view"), Set.of());
    verify(applicationResourceRepository, never()).saveAll(any());
    verify(preparation).completePending();
  }

  @Test
  void schedulerUpgradeEnsuresApplicationAndStandardPackageLinkIdempotently() {
    final PackageRepository packageRepository = mock(PackageRepository.class);
    final PackageApplicationRelevanceRepository packageAppRepo =
        mock(PackageApplicationRelevanceRepository.class);
    var standardPkg = new Package();
    standardPkg.setId("pkg-std");
    standardPkg.setCode(BuiltInTenantCodes.ORGANIZATION_PACKAGE);
    when(packageRepository.findAll(Map.of("code", BuiltInTenantCodes.ORGANIZATION_PACKAGE)))
        .thenReturn(List.of(standardPkg));
    when(packageAppRepo.authorized(BuiltInTenantCodes.ORGANIZATION_PACKAGE))
        .thenReturn(List.of(BuiltInTenantCodes.CORE_APPLICATION));

    var createdApps = new ArrayList<Application>();
    when(applicationRepository.findAll(Map.of("code", BuiltInTenantCodes.SCHEDULER_APPLICATION)))
        .thenAnswer(inv -> List.copyOf(createdApps));
    when(applicationRepository.save(any(Application.class)))
        .thenAnswer(
            inv -> {
              Application app = inv.getArgument(0);
              app.setId("app-scheduler");
              createdApps.add(app);
              return app;
            });

    var upgradeProvisioner =
        new BuiltInTenantProvisionerImpl(
            applicationRepository,
            applicationResourceRepository,
            preparation,
            packageRepository,
            packageAppRepo);
    upgradeProvisioner.provisionApplicationResources(
        "scheduler", Set.of("scheduler.jobs.view", "scheduler.jobs.control"), Set.of());

    assertThat(createdApps).hasSize(1);
    assertThat(createdApps.get(0).getCode()).isEqualTo(BuiltInTenantCodes.SCHEDULER_APPLICATION);
    verify(packageAppRepo).saveAll(any());
    verify(applicationResourceRepository).saveAll(any());
  }

  @Test
  void aiPersonalResourcesAreAlsoLinkedToCoreApplicationForPersonalWorkspaces() {
    provisioner.provisionApplicationResources(
        "ai", Set.of("ai.assistant.view", "ai.workbench.view"), Set.of("ai.assistant.view"));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Iterable<ApplicationResourceRelevance>> captor =
        ArgumentCaptor.forClass(Iterable.class);
    verify(applicationResourceRepository, org.mockito.Mockito.times(2)).saveAll(captor.capture());
    List<ApplicationResourceRelevance> saved = new ArrayList<>();
    captor.getAllValues().forEach(items -> items.forEach(saved::add));
    assertThat(saved)
        .extracting(
            ApplicationResourceRelevance::getApplicationCode,
            ApplicationResourceRelevance::getResourceCode)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple(
                BuiltInTenantCodes.AI_APPLICATION, "ai.assistant.view"),
            org.assertj.core.groups.Tuple.tuple(
                BuiltInTenantCodes.AI_APPLICATION, "ai.workbench.view"),
            org.assertj.core.groups.Tuple.tuple(
                BuiltInTenantCodes.CORE_APPLICATION, "ai.assistant.view"));
  }
}
