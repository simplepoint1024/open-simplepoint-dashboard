package org.simplepoint.plugin.rbac.tenant.service.impl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Tuple;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes;
import org.simplepoint.plugin.rbac.tenant.api.entity.Package;
import org.simplepoint.plugin.rbac.tenant.api.entity.Tenant;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantPackageInstance;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantPackageInstance.Acquisition;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantPackageInstance.State;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantPackageResourceDefinition;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResource;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResourceKey;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResourceSetup;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantType;
import org.simplepoint.plugin.rbac.tenant.api.error.TenantPackageException;
import org.simplepoint.plugin.rbac.tenant.api.error.TenantResourceSetupException;
import org.simplepoint.plugin.rbac.tenant.api.error.TenantResourceSetupException.Code;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.plugin.rbac.tenant.service.properties.BuiltInTenantBootstrapProperties;
import org.simplepoint.security.ResourceScopePolicy;
import org.simplepoint.security.entity.Resource;
import org.simplepoint.security.entity.ResourceScopeType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Idempotently synchronizes baseline resources and the built-in {@code simplepoint-standard}
 * package entitlements for the ready sample organization without overwriting manual disables,
 * tenant display overrides, or reviving revoked role grants.
 */
@Service
public class BuiltInSampleOrganizationEntitlementSynchronizer {

  private static final int BATCH_SIZE = 100;
  private static final int MAX_DEPTH = 128;
  private static final String FALLBACK_ACTOR = "system-bootstrap";

  private final EntityManager em;
  private final BuiltInTenantBootstrapProperties properties;
  private final ResourceAuthorizationVersionService authorization;
  private final Clock clock;

  /** Uses the owning identity module's persistence binding and a UTC server clock. */
  @Autowired
  public BuiltInSampleOrganizationEntitlementSynchronizer(
      final EntityManager em,
      final BuiltInTenantBootstrapProperties properties,
      final ResourceAuthorizationVersionService authorization) {
    this(em, properties, authorization, Clock.systemUTC());
  }

  BuiltInSampleOrganizationEntitlementSynchronizer(
      final EntityManager em,
      final BuiltInTenantBootstrapProperties properties,
      final ResourceAuthorizationVersionService authorization,
      final Clock clock) {
    this.em = em;
    this.properties = properties;
    this.authorization = authorization;
    this.clock = clock;
  }

  /** Summary of newly added baseline and standard-package entitlements. */
  public record SyncResult(int baselineAdded, int packageAdded) {
    public static final SyncResult SKIPPED = new SyncResult(0, 0);

    /** Returns the total number of newly synchronized resource entries. */
    public int totalAdded() {
      return baselineAdded + packageAdded;
    }
  }

  /**
   * Synchronizes the ready sample organization under the source catalog boundary and a pessimistic
   * tenant write lock.
   *
   * @return counts of newly added baseline and package resources
   */
  @Transactional(rollbackFor = Exception.class)
  public SyncResult synchronize() {
    if (RequestContextHolder.getRequestAttributes() != null
        || AuthorizationContextHolder.getContext() != null
        || SecurityContextHolder.getContext().getAuthentication() != null) {
      throw new AccessDeniedException(
          "Sample organization entitlement synchronization is unavailable in request contexts");
    }
    if (!properties.isEnabled() || !properties.isSyncStandardPackage()) {
      return SyncResult.SKIPPED;
    }
    String organizationName = properties.getOrganizationName();
    if (!hasText(organizationName)) {
      return SyncResult.SKIPPED;
    }

    TenantResourceSourceBoundary.enter(
        em, () -> new TenantResourceSetupException(Code.RESOURCE_UNAVAILABLE));

    List<Tenant> tenants =
        em.createQuery(
                "select t from Tenant t where t.name = :name and t.tenantType = :type"
                    + " and t.deletedAt is null order by t.id",
                Tenant.class)
            .setParameter("name", organizationName.trim())
            .setParameter("type", TenantType.ORGANIZATION)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .setMaxResults(1)
            .getResultList();
    if (tenants.isEmpty()) {
      return SyncResult.SKIPPED;
    }
    Tenant tenant = tenants.getFirst();
    String tenantId = tenant.getId();
    TenantResourceSetup setup = em.find(TenantResourceSetup.class, tenantId);
    if (setup == null || setup.getState() != TenantResourceSetup.State.READY) {
      return SyncResult.SKIPPED;
    }

    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    int baselineAdded = synchronizeBaseline(tenantId, now);
    int packageAdded = synchronizeStandardPackage(tenant, now);
    if (baselineAdded > 0 || packageAdded > 0) {
      em.flush();
      authorization.refreshTenant(tenantId);
    }
    return new SyncResult(baselineAdded, packageAdded);
  }

  private int synchronizeBaseline(final String tenantId, final Instant now) {
    Set<String> baselineIds;
    try {
      baselineIds = new TenantResourceDistributionPolicy(em).baseline(TenantType.ORGANIZATION);
    } catch (TenantResourceSetupException unavailable) {
      return 0;
    }
    if (baselineIds.isEmpty()) {
      return 0;
    }

    Map<String, Optional<TenantResourceFlags>> existing =
        loadTenantResourceFlags(tenantId, baselineIds);
    Map<String, Resource> resourceCache = new HashMap<>();
    Set<String> missingBaseline = new LinkedHashSet<>();
    for (String id : baselineIds) {
      TenantResourceFlags current = loadTenantFlags(tenantId, id, existing);
      if (current != null && (current.formallyOffline() || current.managed())) {
        continue;
      }
      if (current == null || !current.baselineEntitled()) {
        if (isAvailableTenantHierarchy(tenantId, id, resourceCache, existing)) {
          missingBaseline.add(id);
        }
      }
    }
    if (missingBaseline.isEmpty()) {
      return 0;
    }

    var importer = new TenantResourcePlatformImporter(em);
    List<String> acceptedIds = new ArrayList<>();
    var plan =
        prepareResilient(importer, tenantId, missingBaseline, now, baselineIds, false, acceptedIds);
    if (plan == null) {
      return 0;
    }
    importer.apply(plan);
    em.flush();
    return plan.changes().size();
  }

  private int synchronizeStandardPackage(final Tenant tenant, final Instant now) {
    List<Package> packages =
        em.createQuery(
                "select p from Package p where p.code = :code"
                    + " and p.deletedAt is null and p.enabled = true",
                Package.class)
            .setParameter("code", BuiltInTenantCodes.ORGANIZATION_PACKAGE)
            .setMaxResults(1)
            .getResultList();
    if (packages.isEmpty()) {
      return 0;
    }
    Package standardPackage = packages.getFirst();

    List<Resource> candidates =
        em.createQuery(
                "select distinct r from Resource r, PackageApplicationRelevance pa,"
                    + " ApplicationResourceRelevance ar, Application a"
                    + " where pa.packageCode = :code"
                    + " and pa.applicationCode = ar.applicationCode"
                    + " and ar.resourceCode = r.code"
                    + " and a.code = pa.applicationCode"
                    + " and a.deletedAt is null and a.enabled = true"
                    + " and pa.deletedAt is null and ar.deletedAt is null"
                    + " and r.deletedAt is null and (r.disabled = false or r.disabled is null)"
                    + " and r.type not in ('GROUP','MODULE')"
                    + " order by r.id",
                Resource.class)
            .setParameter("code", standardPackage.getCode())
            .setMaxResults(TenantPackageReceipts.MAX_RESOURCES + 1)
            .getResultList();
    if (candidates.isEmpty() || candidates.size() > TenantPackageReceipts.MAX_RESOURCES) {
      return 0;
    }

    String tenantId = tenant.getId();
    List<String> candidateIds = candidates.stream().map(Resource::getId).toList();
    Map<String, Optional<TenantResourceFlags>> existingTenantRows =
        loadTenantResourceFlags(tenantId, candidateIds);
    Map<String, Resource> resourceCache = new HashMap<>();
    candidates.forEach(resource -> resourceCache.put(resource.getId(), resource));

    List<Resource> eligible = new ArrayList<>();
    for (Resource candidate : candidates) {
      if (!ResourceScopePolicy.effectiveScopes(candidate.getScopeTypes())
          .contains(ResourceScopeType.TENANT)) {
        continue;
      }
      TenantResourceFlags current = loadTenantFlags(tenantId, candidate.getId(), existingTenantRows);
      if (current != null && (current.formallyOffline() || current.managed())) {
        continue;
      }
      if (!isAvailableTenantHierarchy(
          tenantId, candidate.getId(), resourceCache, existingTenantRows)) {
        continue;
      }
      eligible.add(candidate);
    }
    if (eligible.isEmpty()) {
      return 0;
    }

    List<TenantPackageInstance> instances =
        em.createQuery(
                "select i from TenantPackageInstance i where i.tenantId = :tenant"
                    + " and i.packageCode = :code order by i.assignedAt desc, i.id desc",
                TenantPackageInstance.class)
            .setParameter("tenant", tenantId)
            .setParameter("code", standardPackage.getCode())
            .getResultList();

    if (instances.isEmpty()) {
      return createActiveStandardInstance(tenant, standardPackage, eligible, now);
    }

    TenantPackageInstance activeInstance =
        instances.stream()
            .filter(
                instance ->
                    instance.getState() == State.ACTIVE
                        && instance.getRevokedAt() == null
                        && instance.getDurationDays() == null
                        && (instance.getAcquisition() == Acquisition.ASSIGNED
                            || instance.getAcquisition() == Acquisition.LEGACY_PACKAGE))
            .findFirst()
            .orElse(null);
    if (activeInstance == null) {
      // Respect explicit admin lifecycle choices (e.g., revoked or timed instances).
      return 0;
    }

    return supplementActiveInstance(tenant, activeInstance, eligible, now);
  }

  private int createActiveStandardInstance(
      final Tenant tenant,
      final Package standardPackage,
      final List<Resource> eligible,
      final Instant now) {
    String tenantId = tenant.getId();
    List<String> candidateIds = eligible.stream().map(Resource::getId).sorted().toList();

    var importer = new TenantResourcePlatformImporter(em);
    List<String> acceptedIds = new ArrayList<>();
    var plan = prepareResilient(importer, tenantId, candidateIds, now, null, true, acceptedIds);
    if (plan == null || acceptedIds.isEmpty()) {
      return 0;
    }
    importer.apply(plan);

    Set<String> acceptedSet = new HashSet<>(acceptedIds);
    var definitions = new LinkedHashMap<String, TenantPackageResourceDefinition>();
    for (Resource resource : eligible) {
      if (acceptedSet.contains(resource.getId())) {
        definitions.put(
            resource.getId(),
            new TenantPackageResourceDefinition(resource.getCode(), resource.getName()));
      }
    }
    final String actor = resolveActor(tenant);
    var instance = new TenantPackageInstance();
    instance.setId(UUID.randomUUID().toString());
    instance.setTenantId(tenantId);
    instance.setPackageCode(standardPackage.getCode());
    instance.setPackageName(standardPackage.getName());
    instance.setDurationDays(null);
    instance.setAcquisition(Acquisition.ASSIGNED);
    instance.setState(State.ACTIVE);
    instance.setAssignedAt(now);
    instance.setAssignedBy(actor);
    instance.setActivatedAt(now);
    instance.setActivatedBy(actor);
    instance.setResources(definitions);
    em.persist(instance);
    em.flush();

    var credits = new TenantResourceCreditIssuer(em);
    List<String> resourceIds = definitions.keySet().stream().sorted().toList();
    for (String resourceId : resourceIds) {
      credits.credit(instance, resourceId, now, actor);
    }
    em.flush();
    return resourceIds.size();
  }

  private int supplementActiveInstance(
      final Tenant tenant,
      final TenantPackageInstance instance,
      final List<Resource> eligible,
      final Instant now) {
    String tenantId = tenant.getId();
    Set<String> existingIds =
        new HashSet<>(
            em.createQuery(
                    "select d.resourceId from TenantPackageResourceDefinition d"
                        + " where d.instanceId = :instanceId",
                    String.class)
                .setParameter("instanceId", instance.getId())
                .getResultList());
    existingIds.addAll(
        em.createQuery(
                "select c.resourceId from TenantResourceCredit c"
                    + " where c.tenantId = :tenant and c.instanceId = :instanceId",
                String.class)
            .setParameter("tenant", tenantId)
            .setParameter("instanceId", instance.getId())
            .getResultList());

    List<Resource> missing =
        eligible.stream().filter(resource -> !existingIds.contains(resource.getId())).toList();
    if (missing.isEmpty()) {
      return 0;
    }
    if (existingIds.size() + missing.size() > TenantPackageReceipts.MAX_RESOURCES) {
      return 0;
    }

    Instant creditTime =
        instance.getActivatedAt() != null && now.isBefore(instance.getActivatedAt())
            ? instance.getActivatedAt()
            : now;
    List<String> missingIds = missing.stream().map(Resource::getId).sorted().toList();

    var importer = new TenantResourcePlatformImporter(em);
    List<String> acceptedIds = new ArrayList<>();
    var plan =
        prepareResilient(importer, tenantId, missingIds, creditTime, null, true, acceptedIds);
    if (plan == null || acceptedIds.isEmpty()) {
      return 0;
    }
    importer.apply(plan);

    Set<String> acceptedSet = new HashSet<>(acceptedIds);
    List<String> importedIds = acceptedIds.stream().sorted().toList();
    for (Resource resource : missing) {
      if (!acceptedSet.contains(resource.getId())) {
        continue;
      }
      var definition = new TenantPackageResourceDefinition(resource.getCode(), resource.getName());
      definition.setInstanceId(instance.getId());
      definition.setResourceId(resource.getId());
      definition.setSupplemental(true);
      em.persist(definition);
    }
    em.flush();

    final String actor = resolveActor(tenant);
    var credits = new TenantResourceCreditIssuer(em);
    for (String resourceId : importedIds) {
      credits.credit(instance, resourceId, creditTime, actor);
    }
    em.flush();
    return importedIds.size();
  }

  private TenantResourcePlatformImporter.@Nullable Plan prepareResilient(
      final TenantResourcePlatformImporter importer,
      final String tenantId,
      final Collection<String> candidateIds,
      final Instant now,
      final @Nullable Set<String> baselineIds,
      final boolean strict,
      final List<String> acceptedIdsOut) {
    if (candidateIds.isEmpty()) {
      return null;
    }
    try {
      var plan = importer.prepare(tenantId, candidateIds, now, false, baselineIds, strict);
      acceptedIdsOut.addAll(candidateIds);
      return plan;
    } catch (TenantPackageException batchConflict) {
      List<String> valid = new ArrayList<>();
      for (String candidateId : candidateIds) {
        try {
          importer.prepare(tenantId, List.of(candidateId), now, false, baselineIds, strict);
          valid.add(candidateId);
        } catch (TenantPackageException ignored) {
          // Skip individual unavailable/conflicting candidate without aborting sibling resources.
        }
      }
      if (valid.isEmpty()) {
        return null;
      }
      acceptedIdsOut.addAll(valid);
      return importer.prepare(tenantId, valid, now, false, baselineIds, strict);
    }
  }

  private Map<String, Optional<TenantResourceFlags>> loadTenantResourceFlags(
      final String tenantId, final Collection<String> ids) {
    List<String> unique = new ArrayList<>(new HashSet<>(ids));
    Map<String, Optional<TenantResourceFlags>> result = new HashMap<>();
    for (String id : unique) {
      result.put(id, Optional.empty());
    }
    for (int offset = 0; offset < unique.size(); offset += BATCH_SIZE) {
      List<String> batch = unique.subList(offset, Math.min(offset + BATCH_SIZE, unique.size()));
      List<Tuple> rows =
          em.createQuery(
                  "select r.id as id, r.baselineEntitled as baselineEntitled,"
                      + " r.formallyOffline as formallyOffline, r.managedOwner as managedOwner,"
                      + " r.platformResourceId as platformResourceId, r.code as code"
                      + " from TenantResource r where r.tenantId = :tenant and r.id in :ids",
                  Tuple.class)
              .setParameter("tenant", tenantId)
              .setParameter("ids", batch)
              .getResultList();
      for (Tuple row : rows) {
        String id = row.get("id", String.class);
        boolean baselineEntitled = Boolean.TRUE.equals(row.get("baselineEntitled", Boolean.class));
        boolean formallyOffline = Boolean.TRUE.equals(row.get("formallyOffline", Boolean.class));
        boolean managed = hasText(row.get("managedOwner", String.class));
        String platformResourceId = row.get("platformResourceId", String.class);
        String code = row.get("code", String.class);
        result.put(
            id,
            Optional.of(
                new TenantResourceFlags(
                    baselineEntitled, formallyOffline, managed, platformResourceId, code)));
      }
    }
    return result;
  }

  private @Nullable TenantResourceFlags loadTenantFlags(
      final String tenantId,
      final String resourceId,
      final Map<String, Optional<TenantResourceFlags>> cache) {
    Optional<TenantResourceFlags> cached = cache.get(resourceId);
    if (cached != null) {
      return cached.orElse(null);
    }
    TenantResource row = em.find(TenantResource.class, new TenantResourceKey(tenantId, resourceId));
    Optional<TenantResourceFlags> loaded =
        row == null
            ? Optional.empty()
            : Optional.of(
                new TenantResourceFlags(
                    row.isBaselineEntitled(),
                    row.isFormallyOffline(),
                    row.isManaged(),
                    row.getPlatformResourceId(),
                    row.getCode()));
    cache.put(resourceId, loaded);
    return loaded.orElse(null);
  }

  private boolean isAvailableTenantHierarchy(
      final String tenantId,
      final String resourceId,
      final Map<String, Resource> resourceCache,
      final Map<String, Optional<TenantResourceFlags>> tenantFlagsCache) {
    Set<String> visited = new HashSet<>();
    String cursor = resourceId;
    while (cursor != null) {
      if (!visited.add(cursor) || visited.size() > MAX_DEPTH) {
        return false;
      }
      Resource current = loadResource(cursor, resourceCache);
      if (current == null
          || current.getDeletedAt() != null
          || Boolean.TRUE.equals(current.getDisabled())
          || !ResourceScopePolicy.effectiveScopes(current.getScopeTypes())
              .contains(ResourceScopeType.TENANT)) {
        return false;
      }
      TenantResourceFlags flags = loadTenantFlags(tenantId, cursor, tenantFlagsCache);
      if (flags != null
          && (flags.formallyOffline()
              || flags.managed()
              || !cursor.equals(flags.platformResourceId())
              || !Objects.equals(flags.code(), current.getCode()))) {
        return false;
      }
      cursor = current.getParentId();
    }
    return true;
  }

  private Resource loadResource(final String id, final Map<String, Resource> cache) {
    if (cache.containsKey(id)) {
      return cache.get(id);
    }
    Resource loaded = em.find(Resource.class, id);
    cache.put(id, loaded);
    return loaded;
  }

  private static String resolveActor(final Tenant tenant) {
    String ownerId = tenant.getOwnerId();
    if (hasText(ownerId) && ownerId.trim().length() <= 36) {
      return ownerId.trim();
    }
    return FALLBACK_ACTOR;
  }

  private static boolean hasText(final String value) {
    return value != null && !value.isBlank();
  }

  private record TenantResourceFlags(
      boolean baselineEntitled,
      boolean formallyOffline,
      boolean managed,
      @Nullable String platformResourceId,
      @Nullable String code) {}
}
