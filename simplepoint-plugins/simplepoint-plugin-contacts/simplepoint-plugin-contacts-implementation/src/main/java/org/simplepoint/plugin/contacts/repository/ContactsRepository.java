package org.simplepoint.plugin.contacts.repository;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.contacts.api.entity.ContactFavoriteEntity;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Module-owned JPA repository for member work profiles, external contacts, and favorites. */
@Repository
public class ContactsRepository {

  private final EntityManager entityManager;

  /** Uses the transaction-bound entity manager supplied by the contacts persistence plan. */
  public ContactsRepository(final EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  /** Lists all tenant-scoped member profiles for a given tenant. */
  @Transactional(readOnly = true)
  public List<ContactMemberProfileEntity> findProfilesByTenant(final String tenantId) {
    return entityManager
        .createQuery(
            "select p from ContactMemberProfileEntity p where p.tenantId = :tenantId",
            ContactMemberProfileEntity.class)
        .setParameter("tenantId", tenantId)
        .getResultList();
  }

  /** Finds a single member's tenant-scoped work profile. */
  @Transactional(readOnly = true)
  public Optional<ContactMemberProfileEntity> findProfile(
      final String tenantId, final String userId) {
    List<ContactMemberProfileEntity> rows =
        entityManager
            .createQuery(
                "select p from ContactMemberProfileEntity p"
                    + " where p.tenantId = :tenantId and p.userId = :userId",
                ContactMemberProfileEntity.class)
            .setParameter("tenantId", tenantId)
            .setParameter("userId", userId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Inserts or updates a member's tenant-scoped work profile. */
  @Transactional
  public ContactMemberProfileEntity saveProfile(final ContactMemberProfileEntity entity) {
    return entityManager.merge(entity);
  }

  /** Removes a member's tenant-scoped work profile on offboarding. */
  @Transactional
  public int deleteProfile(final String tenantId, final String userId) {
    return entityManager
        .createQuery(
            "delete from ContactMemberProfileEntity p where p.tenantId = :tenantId"
                + " and p.userId = :userId")
        .setParameter("tenantId", tenantId)
        .setParameter("userId", userId)
        .executeUpdate();
  }

  /** Lists nondeleted external contacts visible to {@code userId} within {@code workspace}. */
  @Transactional(readOnly = true)
  public List<ExternalContactEntity> findAccessibleExternalContacts(
      final String workspace, final String userId, final boolean includeShared) {
    String jpql =
        includeShared
            ? "select e from ExternalContactEntity e where e.workspace = :workspace"
                + " and e.deletedAt is null"
                + " and (e.scopeType = 'SHARED' or e.ownerUserId = :userId)"
                + " order by e.createdAt desc, e.id desc"
            : "select e from ExternalContactEntity e where e.workspace = :workspace"
                + " and e.deletedAt is null and e.ownerUserId = :userId"
                + " and e.scopeType = 'PERSONAL'"
                + " order by e.createdAt desc, e.id desc";
    return entityManager
        .createQuery(jpql, ExternalContactEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .getResultList();
  }

  /** Finds a nondeleted external contact by id within {@code workspace}. */
  @Transactional(readOnly = true)
  public Optional<ExternalContactEntity> findExternalContact(
      final String workspace, final String id) {
    List<ExternalContactEntity> rows =
        entityManager
            .createQuery(
                "select e from ExternalContactEntity e where e.workspace = :workspace"
                    + " and e.id = :id and e.deletedAt is null",
                ExternalContactEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("id", id)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Persists a new or modified external contact. */
  @Transactional
  public ExternalContactEntity saveExternalContact(final ExternalContactEntity entity) {
    return entityManager.merge(entity);
  }

  /** Soft-deletes an external contact and removes any favorites referencing it in this workspace. */
  @Transactional
  public void softDeleteExternalContact(
      final String workspace, final String id, final String actorUserId, final Instant now) {
    Optional<ExternalContactEntity> found = findExternalContact(workspace, id);
    if (found.isEmpty()) {
      return;
    }
    ExternalContactEntity entity = found.get();
    entity.setDeletedAt(now);
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actorUserId);
    entityManager.merge(entity);
    entityManager
        .createQuery(
            "delete from ContactFavoriteEntity f where f.workspace = :workspace"
                + " and f.targetType = 'EXTERNAL' and f.targetId = :targetId")
        .setParameter("workspace", workspace)
        .setParameter("targetId", id)
        .executeUpdate();
  }

  /** Lists all favorites for one user in one workspace ordered newest first. */
  @Transactional(readOnly = true)
  public List<ContactFavoriteEntity> findFavorites(final String workspace, final String userId) {
    return entityManager
        .createQuery(
            "select f from ContactFavoriteEntity f where f.workspace = :workspace"
                + " and f.ownerUserId = :userId order by f.createdAt desc, f.id desc",
            ContactFavoriteEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .getResultList();
  }

  /** Finds one specific favorite record if present. */
  @Transactional(readOnly = true)
  public Optional<ContactFavoriteEntity> findFavorite(
      final String workspace,
      final String userId,
      final String targetType,
      final String targetId) {
    List<ContactFavoriteEntity> rows =
        entityManager
            .createQuery(
                "select f from ContactFavoriteEntity f where f.workspace = :workspace"
                    + " and f.ownerUserId = :userId and f.targetType = :targetType"
                    + " and f.targetId = :targetId",
                ContactFavoriteEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setParameter("targetType", targetType)
            .setParameter("targetId", targetId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Adds a favorite idempotently for one user and target. */
  @Transactional
  public void upsertFavorite(final ContactFavoriteEntity entity) {
    Optional<ContactFavoriteEntity> existing =
        findFavorite(
            entity.getWorkspace(),
            entity.getOwnerUserId(),
            entity.getTargetType(),
            entity.getTargetId());
    if (existing.isEmpty()) {
      entityManager.persist(entity);
    }
  }

  /** Removes a favorite bookmark idempotently. */
  @Transactional
  public void deleteFavorite(
      final String workspace,
      final String userId,
      final String targetType,
      final String targetId) {
    entityManager
        .createQuery(
            "delete from ContactFavoriteEntity f where f.workspace = :workspace"
                + " and f.ownerUserId = :userId and f.targetType = :targetType"
                + " and f.targetId = :targetId")
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .setParameter("targetType", targetType)
        .setParameter("targetId", targetId)
        .executeUpdate();
  }
}
