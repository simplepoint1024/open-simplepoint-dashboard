package org.simplepoint.plugin.portal.repository;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalNavDirectoryEntity;
import org.simplepoint.plugin.portal.api.entity.PortalNavStateEntity;
import org.simplepoint.plugin.portal.api.entity.PortalPersonalOverlayEntity;
import org.simplepoint.plugin.portal.api.entity.PortalRevisionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalUserPreferenceEntity;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Module-owned JPA repository for portal definitions, personal overlays, and switcher preferences. */
@Repository
public class PortalRepository {

  private final EntityManager entityManager;

  /** Uses the transaction-bound entity manager supplied by the portal persistence plan. */
  public PortalRepository(final EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  /** Lists all non-deleted portal definitions in a workspace/scope ordered by priority DESC, code ASC. */
  @Transactional(readOnly = true)
  public List<PortalDefinitionEntity> findDefinitionsByTenantAndScope(
      final String tenantId, final String scopeType) {
    return entityManager
        .createQuery(
            "select p from PortalDefinitionEntity p"
                + " where p.tenantId = :tenantId and p.scopeType = :scopeType and p.deletedAt is null"
                + " order by p.priority desc, p.code asc, p.id asc",
            PortalDefinitionEntity.class)
        .setParameter("tenantId", tenantId)
        .setParameter("scopeType", scopeType)
        .getResultList();
  }

  /** Lists all published non-deleted portal definitions in a workspace/scope ordered by priority DESC, code ASC. */
  @Transactional(readOnly = true)
  public List<PortalDefinitionEntity> findPublishedDefinitionsByTenantAndScope(
      final String tenantId, final String scopeType) {
    return entityManager
        .createQuery(
            "select p from PortalDefinitionEntity p"
                + " where p.tenantId = :tenantId and p.scopeType = :scopeType"
                + " and p.status = 'PUBLISHED' and p.deletedAt is null"
                + " order by p.priority desc, p.code asc, p.id asc",
            PortalDefinitionEntity.class)
        .setParameter("tenantId", tenantId)
        .setParameter("scopeType", scopeType)
        .getResultList();
  }

  /** Lists all non-deleted portal definitions in a tenant ordered by priority DESC, code ASC. */
  @Transactional(readOnly = true)
  public List<PortalDefinitionEntity> findDefinitionsByTenant(final String tenantId) {
    return entityManager
        .createQuery(
            "select p from PortalDefinitionEntity p"
                + " where p.tenantId = :tenantId and p.deletedAt is null"
                + " order by p.priority desc, p.code asc, p.id asc",
            PortalDefinitionEntity.class)
        .setParameter("tenantId", tenantId)
        .getResultList();
  }

  /** Lists all published non-deleted portal definitions in a tenant ordered by priority DESC, code ASC. */
  @Transactional(readOnly = true)
  public List<PortalDefinitionEntity> findPublishedDefinitionsByTenant(final String tenantId) {
    return entityManager
        .createQuery(
            "select p from PortalDefinitionEntity p"
                + " where p.tenantId = :tenantId and p.status = 'PUBLISHED'"
                + " and p.deletedAt is null"
                + " order by p.priority desc, p.code asc, p.id asc",
            PortalDefinitionEntity.class)
        .setParameter("tenantId", tenantId)
        .getResultList();
  }

  /** Finds a non-deleted portal definition by tenant and id. */
  @Transactional(readOnly = true)
  public Optional<PortalDefinitionEntity> findDefinition(final String tenantId, final String id) {
    List<PortalDefinitionEntity> rows =
        entityManager
            .createQuery(
                "select p from PortalDefinitionEntity p"
                    + " where p.tenantId = :tenantId and p.id = :id and p.deletedAt is null",
                PortalDefinitionEntity.class)
            .setParameter("tenantId", tenantId)
            .setParameter("id", id)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Finds a non-deleted portal definition by tenant and code (case-insensitive check). */
  @Transactional(readOnly = true)
  public Optional<PortalDefinitionEntity> findDefinitionByCode(
      final String tenantId, final String code) {
    List<PortalDefinitionEntity> rows =
        entityManager
            .createQuery(
                "select p from PortalDefinitionEntity p"
                    + " where p.tenantId = :tenantId and lower(p.code) = lower(:code)"
                    + " and p.deletedAt is null",
                PortalDefinitionEntity.class)
            .setParameter("tenantId", tenantId)
            .setParameter("code", code)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Counts all non-deleted portal definitions in one tenant. */
  @Transactional(readOnly = true)
  public long countDefinitionsByTenant(final String tenantId) {
    return entityManager
        .createQuery(
            "select count(p) from PortalDefinitionEntity p"
                + " where p.tenantId = :tenantId and p.deletedAt is null",
            Long.class)
        .setParameter("tenantId", tenantId)
        .getSingleResult();
  }

  /** Persists a new or modified portal definition. */
  @Transactional
  public PortalDefinitionEntity saveDefinition(final PortalDefinitionEntity entity) {
    PortalDefinitionEntity saved = entityManager.merge(entity);
    entityManager.flush();
    return saved;
  }

  /** Soft-deletes a portal definition and clears associated overlays and preferred portal references. */
  @Transactional
  public void softDeleteDefinition(
      final String tenantId, final String id, final String actorUserId, final Instant now) {
    Optional<PortalDefinitionEntity> found = findDefinition(tenantId, id);
    if (found.isEmpty()) {
      return;
    }
    PortalDefinitionEntity entity = found.get();
    entity.setDeletedAt(now);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actorUserId);
    entity.setStatus("ARCHIVED");
    // Free up the logical code for reuse after soft delete.
    String archivedCode = entity.getCode() + "__del_" + entity.getId().substring(0, Math.min(8, entity.getId().length()));
    if (archivedCode.length() > 64) {
      archivedCode = archivedCode.substring(0, 64);
    }
    entity.setCode(archivedCode);
    entityManager.merge(entity);

    entityManager
        .createQuery(
            "delete from PortalPersonalOverlayEntity o"
                + " where o.tenantId = :tenantId and o.portalId = :portalId")
        .setParameter("tenantId", tenantId)
        .setParameter("portalId", id)
        .executeUpdate();

    entityManager
        .createQuery(
            "update PortalUserPreferenceEntity p set p.preferredPortalId = null, p.updatedAt = :now"
                + " where p.tenantId = :tenantId and p.preferredPortalId = :portalId")
        .setParameter("now", now)
        .setParameter("tenantId", tenantId)
        .setParameter("portalId", id)
        .executeUpdate();
    entityManager.flush();
  }

  /** Finds one user's personal overlay for a specific portal inside a workspace. */
  @Transactional(readOnly = true)
  public Optional<PortalPersonalOverlayEntity> findOverlay(
      final String workspace, final String userId, final String portalId) {
    List<PortalPersonalOverlayEntity> rows =
        entityManager
            .createQuery(
                "select o from PortalPersonalOverlayEntity o"
                    + " where o.workspace = :workspace and o.userId = :userId"
                    + " and o.portalId = :portalId",
                PortalPersonalOverlayEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setParameter("portalId", portalId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Inserts or updates a user's personal overlay for a portal. */
  @Transactional
  public PortalPersonalOverlayEntity saveOverlay(final PortalPersonalOverlayEntity entity) {
    PortalPersonalOverlayEntity saved = entityManager.merge(entity);
    entityManager.flush();
    return saved;
  }

  /** Deletes a user's personal overlay for a portal (reset to portal default). */
  @Transactional
  public int deleteOverlay(final String workspace, final String userId, final String portalId) {
    int count =
        entityManager
            .createQuery(
                "delete from PortalPersonalOverlayEntity o"
                    + " where o.workspace = :workspace and o.userId = :userId"
                    + " and o.portalId = :portalId")
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setParameter("portalId", portalId)
            .executeUpdate();
    entityManager.flush();
    return count;
  }

  /** Finds one user's portal switcher preference for the given workspace. */
  @Transactional(readOnly = true)
  public Optional<PortalUserPreferenceEntity> findUserPreference(
      final String workspace, final String userId) {
    List<PortalUserPreferenceEntity> rows =
        entityManager
            .createQuery(
                "select p from PortalUserPreferenceEntity p"
                    + " where p.workspace = :workspace and p.userId = :userId",
                PortalUserPreferenceEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Persists a user's portal switcher preference for the given workspace. */
  @Transactional
  public PortalUserPreferenceEntity saveUserPreference(final PortalUserPreferenceEntity entity) {
    PortalUserPreferenceEntity saved = entityManager.merge(entity);
    entityManager.flush();
    return saved;
  }

  /** Lists published revision snapshots for a portal ordered by revisionNumber DESC (bounded). */
  @Transactional(readOnly = true)
  public List<PortalRevisionEntity> findRevisions(final String tenantId, final String portalId) {
    return entityManager
        .createQuery(
            "select r from PortalRevisionEntity r"
                + " where r.tenantId = :tenantId and r.portalId = :portalId"
                + " order by r.revisionNumber desc",
            PortalRevisionEntity.class)
        .setParameter("tenantId", tenantId)
        .setParameter("portalId", portalId)
        .setMaxResults(100)
        .getResultList();
  }

  /** Finds a specific published revision snapshot scoped by tenant and portal. */
  @Transactional(readOnly = true)
  public Optional<PortalRevisionEntity> findRevision(
      final String tenantId, final String portalId, final String revisionId) {
    List<PortalRevisionEntity> rows =
        entityManager
            .createQuery(
                "select r from PortalRevisionEntity r"
                    + " where r.tenantId = :tenantId and r.portalId = :portalId and r.id = :id",
                PortalRevisionEntity.class)
            .setParameter("tenantId", tenantId)
            .setParameter("portalId", portalId)
            .setParameter("id", revisionId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Persists a new immutable published revision snapshot. */
  @Transactional
  public PortalRevisionEntity saveRevision(final PortalRevisionEntity entity) {
    PortalRevisionEntity saved = entityManager.merge(entity);
    entityManager.flush();
    return saved;
  }

  /** Lists custom portal navigation directories in one tenant ordered by sortOrder ASC, code ASC. */
  @Transactional(readOnly = true)
  public List<PortalNavDirectoryEntity> findNavDirectories(final String tenantId) {
    return entityManager
        .createQuery(
            "select d from PortalNavDirectoryEntity d"
                + " where d.tenantId = :tenantId"
                + " order by d.sortOrder asc, d.code asc, d.id asc",
            PortalNavDirectoryEntity.class)
        .setParameter("tenantId", tenantId)
        .getResultList();
  }

  /** Replaces a tenant's custom portal navigation directories atomically inside the current transaction. */
  @Transactional
  public List<PortalNavDirectoryEntity> replaceNavDirectories(
      final String tenantId, final List<PortalNavDirectoryEntity> directories) {
    entityManager
        .createQuery("delete from PortalNavDirectoryEntity d where d.tenantId = :tenantId")
        .setParameter("tenantId", tenantId)
        .executeUpdate();
    entityManager.flush();
    List<PortalNavDirectoryEntity> saved = new java.util.ArrayList<>(directories.size());
    for (PortalNavDirectoryEntity dir : directories) {
      saved.add(entityManager.merge(dir));
    }
    entityManager.flush();
    return saved;
  }

  /** Finds a tenant's portal navigation sync state. */
  @Transactional(readOnly = true)
  public Optional<PortalNavStateEntity> findNavState(final String tenantId) {
    return Optional.ofNullable(entityManager.find(PortalNavStateEntity.class, tenantId));
  }

  /** Saves a tenant's portal navigation sync state. */
  @Transactional
  public PortalNavStateEntity saveNavState(final PortalNavStateEntity state) {
    PortalNavStateEntity saved = entityManager.merge(state);
    entityManager.flush();
    return saved;
  }
}
