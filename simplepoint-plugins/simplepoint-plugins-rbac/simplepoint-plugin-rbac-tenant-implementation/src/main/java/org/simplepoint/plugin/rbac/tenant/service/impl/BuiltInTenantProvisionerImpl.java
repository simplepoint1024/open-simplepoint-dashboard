package org.simplepoint.plugin.rbac.tenant.service.impl;

import static org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes.AI_APPLICATION;
import static org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes.APP_APPLICATION;
import static org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes.CORE_APPLICATION;
import static org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes.ORGANIZATION_PACKAGE;
import static org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes.SCHEDULER_APPLICATION;
import static org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes.STORAGE_APPLICATION;
import static org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes.WORKFLOW_APPLICATION;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.simplepoint.plugin.rbac.tenant.api.entity.Application;
import org.simplepoint.plugin.rbac.tenant.api.entity.ApplicationResourceRelevance;
import org.simplepoint.plugin.rbac.tenant.api.entity.PackageApplicationRelevance;
import org.simplepoint.plugin.rbac.tenant.api.repository.ApplicationRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.ApplicationResourceRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.PackageApplicationRelevanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.PackageRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.BuiltInTenantProvisioner;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains built-in application membership; catalog registration never creates tenant role grants.
 */
@Service
public class BuiltInTenantProvisionerImpl implements BuiltInTenantProvisioner {

  private final ApplicationRepository applicationRepository;
  private final ApplicationResourceRelevanceRepository applicationResourceRelevanceRepository;
  private final BuiltInTenantResourcePreparation preparation;
  private final PackageRepository packageRepository;
  private final PackageApplicationRelevanceRepository packageApplicationRelevanceRepository;

  /** Creates the provisioner without optional upgrade package linking (used by unit tests). */
  public BuiltInTenantProvisionerImpl(
      ApplicationRepository applicationRepository,
      ApplicationResourceRelevanceRepository applicationResourceRelevanceRepository,
      BuiltInTenantResourcePreparation preparation) {
    this(applicationRepository, applicationResourceRelevanceRepository, preparation, null, null);
  }

  /** Creates the provisioner with idempotent built-in upgrade catalog support. */
  @Autowired
  public BuiltInTenantProvisionerImpl(
      ApplicationRepository applicationRepository,
      ApplicationResourceRelevanceRepository applicationResourceRelevanceRepository,
      BuiltInTenantResourcePreparation preparation,
      @Autowired(required = false) PackageRepository packageRepository,
      @Autowired(required = false)
          PackageApplicationRelevanceRepository packageApplicationRelevanceRepository) {
    this.applicationRepository = applicationRepository;
    this.applicationResourceRelevanceRepository = applicationResourceRelevanceRepository;
    this.preparation = preparation;
    this.packageRepository = packageRepository;
    this.packageApplicationRelevanceRepository = packageApplicationRelevanceRepository;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void provisionApplicationResources(
      String resourceOwner,
      Collection<String> tenantResourceCodes,
      Collection<String> personalResourceCodes) {
    String owner = normalizeOwner(resourceOwner);
    if (owner == null) {
      return;
    }
    Set<String> tenantCodes = normalizeCodes(tenantResourceCodes);
    Set<String> personalCodes = normalizeCodes(personalResourceCodes);
    if ("common".equals(owner)) {
      provisionApplicationResources(
          STORAGE_APPLICATION,
          selectByPrefix(tenantCodes, "storage."),
          selectByPrefix(personalCodes, "storage."));
      provisionApplicationResources(
          CORE_APPLICATION,
          excludePrefix(tenantCodes, "storage."),
          excludePrefix(personalCodes, "storage."));
      // Even an empty authoritative declaration must validate pending readiness instead of silently
      // skipping it.
      preparation.completePending();
      return;
    }
    if ("ai".equals(owner)) {
      provisionApplicationResources(AI_APPLICATION, tenantCodes, personalCodes);
      if (!personalCodes.isEmpty()) {
        provisionApplicationResources(CORE_APPLICATION, Set.of(), personalCodes);
      }
      return;
    }
    if ("app".equals(owner)) {
      provisionApplicationResources(APP_APPLICATION, tenantCodes, personalCodes);
      return;
    }
    if ("workflow".equals(owner)) {
      provisionApplicationResources(WORKFLOW_APPLICATION, tenantCodes, personalCodes);
      return;
    }
    if ("scheduler".equals(owner)) {
      ensureUpgradedSchedulerCatalog();
      provisionApplicationResources(SCHEDULER_APPLICATION, tenantCodes, personalCodes);
      return;
    }
    if ("dna".equals(owner)) {
      provisionApplicationResources(
          APP_APPLICATION, selectByPrefix(tenantCodes, "dna.runtime."), Set.of());
    }
  }

  private void provisionApplicationResources(
      String applicationCode, Set<String> tenantCodes, Set<String> personalCodes) {
    if (!existsApplication(applicationCode)) {
      return;
    }
    Set<String> allCodes = new LinkedHashSet<>(tenantCodes);
    allCodes.addAll(personalCodes);
    Set<String> existing =
        normalizeCodes(applicationResourceRelevanceRepository.authorized(applicationCode));
    allCodes.removeAll(existing);
    if (!allCodes.isEmpty()) {
      List<ApplicationResourceRelevance> relations =
          allCodes.stream()
              .map(
                  code -> {
                    ApplicationResourceRelevance relevance = new ApplicationResourceRelevance();
                    relevance.setApplicationCode(applicationCode);
                    relevance.setResourceCode(code);
                    return relevance;
                  })
              .toList();
      applicationResourceRelevanceRepository.saveAll(relations);
    }
  }

  private boolean existsApplication(String code) {
    return !applicationRepository.findAll(Map.of("code", code)).isEmpty();
  }

  /**
   * Idempotently ensures the built-in Scheduler application and its standard-package membership
   * exist when upgrading a pre-existing installation that ran bootstrap before Scheduler was added.
   * Never alters existing tenant role grants or tenant owner authorization decisions.
   */
  private void ensureUpgradedSchedulerCatalog() {
    if (packageRepository == null || packageApplicationRelevanceRepository == null) {
      return;
    }
    if (packageRepository.findAll(Map.of("code", ORGANIZATION_PACKAGE)).isEmpty()) {
      return;
    }
    if (!existsApplication(SCHEDULER_APPLICATION)) {
      Application application = new Application();
      application.setCode(SCHEDULER_APPLICATION);
      application.setName("SimplePoint 调度中心");
      application.setDescription("平台与租户级定时任务调度中心");
      application.setHomepage("/scheduler/jobs");
      application.setSort(60);
      application.setEnabled(Boolean.TRUE);
      applicationRepository.save(application);
    }
    Set<String> existingApps =
        normalizeCodes(packageApplicationRelevanceRepository.authorized(ORGANIZATION_PACKAGE));
    if (!existingApps.contains(SCHEDULER_APPLICATION)) {
      PackageApplicationRelevance link = new PackageApplicationRelevance();
      link.setPackageCode(ORGANIZATION_PACKAGE);
      link.setApplicationCode(SCHEDULER_APPLICATION);
      packageApplicationRelevanceRepository.saveAll(List.of(link));
    }
  }

  private static Set<String> selectByPrefix(Set<String> codes, String prefix) {
    return codes.stream()
        .filter(code -> code.startsWith(prefix))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static Set<String> excludePrefix(Set<String> codes, String prefix) {
    return codes.stream()
        .filter(code -> !code.startsWith(prefix))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static Set<String> normalizeCodes(Collection<String> codes) {
    if (codes == null || codes.isEmpty()) {
      return new LinkedHashSet<>();
    }
    return codes.stream()
        .filter(Objects::nonNull)
        .map(String::trim)
        .filter(BuiltInTenantProvisionerImpl::hasText)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static String normalizeOwner(String owner) {
    return hasText(owner) ? owner.trim().toLowerCase(Locale.ROOT) : null;
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }
}
