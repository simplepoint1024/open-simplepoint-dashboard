package org.simplepoint.plugin.attendance.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.attendance.api.entity.AttendanceAdjustmentEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceDailyLedgerEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePeriodLockEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceShiftEntity;
import org.springframework.stereotype.Repository;

/** Workspace-scoped JPA repository for attendance policies, shifts, rosters, punches, and ledgers. */
@Repository
public class AttendanceRepository {

  private final EntityManager entityManager;

  /** Uses the transaction-bound entity manager supplied by the owning module persistence plan. */
  public AttendanceRepository(final EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  // --- Groups ---

  /** Lists all attendance groups in {@code workspace}. */
  public List<AttendanceGroupEntity> findGroups(final String workspace) {
    return entityManager
        .createQuery(
            "select g from AttendanceGroupEntity g where g.workspace = :workspace"
                + " order by g.defaultGroup desc, g.createdAt asc",
            AttendanceGroupEntity.class)
        .setParameter("workspace", workspace)
        .getResultList();
  }

  /** Finds one attendance group by id within {@code workspace}. */
  public Optional<AttendanceGroupEntity> findGroup(final String workspace, final String id) {
    List<AttendanceGroupEntity> rows =
        entityManager
            .createQuery(
                "select g from AttendanceGroupEntity g where g.workspace = :workspace"
                    + " and g.id = :id",
                AttendanceGroupEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("id", id)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Persists or merges an attendance group entity. */
  public AttendanceGroupEntity saveGroup(final AttendanceGroupEntity entity) {
    return entityManager.merge(entity);
  }

  /** Removes an attendance group entity. */
  public void deleteGroup(final AttendanceGroupEntity entity) {
    entityManager.remove(entityManager.contains(entity) ? entity : entityManager.merge(entity));
  }

  // --- Shifts ---

  /** Lists all shift templates in {@code workspace}. */
  public List<AttendanceShiftEntity> findShifts(final String workspace) {
    return entityManager
        .createQuery(
            "select s from AttendanceShiftEntity s where s.workspace = :workspace"
                + " order by s.enabled desc, s.createdAt asc",
            AttendanceShiftEntity.class)
        .setParameter("workspace", workspace)
        .getResultList();
  }

  /** Finds one shift template by id within {@code workspace}. */
  public Optional<AttendanceShiftEntity> findShift(final String workspace, final String id) {
    List<AttendanceShiftEntity> rows =
        entityManager
            .createQuery(
                "select s from AttendanceShiftEntity s where s.workspace = :workspace"
                    + " and s.id = :id",
                AttendanceShiftEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("id", id)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Finds one shift template by unique code within {@code workspace}. */
  public Optional<AttendanceShiftEntity> findShiftByCode(
      final String workspace, final String code) {
    List<AttendanceShiftEntity> rows =
        entityManager
            .createQuery(
                "select s from AttendanceShiftEntity s where s.workspace = :workspace"
                    + " and s.code = :code",
                AttendanceShiftEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("code", code)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Saves or updates a shift template. */
  public AttendanceShiftEntity saveShift(final AttendanceShiftEntity entity) {
    return entityManager.merge(entity);
  }

  /** Deletes a shift template. */
  public void deleteShift(final AttendanceShiftEntity entity) {
    entityManager.remove(entityManager.contains(entity) ? entity : entityManager.merge(entity));
  }

  // --- Rosters ---

  /** Finds a user's per-day roster assignment for a single date. */
  public Optional<AttendanceRosterEntity> findRoster(
      final String workspace, final String userId, final String workDate) {
    List<AttendanceRosterEntity> rows =
        entityManager
            .createQuery(
                "select r from AttendanceRosterEntity r where r.workspace = :workspace"
                    + " and r.userId = :userId and r.workDate = :workDate",
                AttendanceRosterEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setParameter("workDate", workDate)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Lists all roster entries in {@code workspace} within inclusive date bounds. */
  public List<AttendanceRosterEntity> findRostersByDateRange(
      final String workspace, final String startDate, final String endDate) {
    return entityManager
        .createQuery(
            "select r from AttendanceRosterEntity r where r.workspace = :workspace"
                + " and r.workDate >= :startDate and r.workDate <= :endDate"
                + " order by r.workDate asc, r.userId asc",
            AttendanceRosterEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("startDate", startDate)
        .setParameter("endDate", endDate)
        .getResultList();
  }

  /** Persists or updates a roster entry. */
  public AttendanceRosterEntity saveRoster(final AttendanceRosterEntity entity) {
    return entityManager.merge(entity);
  }

  /** Deletes future roster entries for an offboarded user starting from {@code fromDate}. */
  public int deleteFutureRosters(
      final String workspace, final String userId, final String fromDate) {
    return entityManager
        .createQuery(
            "delete from AttendanceRosterEntity r where r.workspace = :workspace"
                + " and r.userId = :userId and r.workDate >= :fromDate")
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .setParameter("fromDate", fromDate)
        .executeUpdate();
  }

  // --- Punches ---

  /** Finds an existing punch by idempotency key for the same user and workspace. */
  public Optional<AttendancePunchEntity> findPunchByIdempotencyKey(
      final String workspace, final String userId, final String idempotencyKey) {
    List<AttendancePunchEntity> rows =
        entityManager
            .createQuery(
                "select p from AttendancePunchEntity p where p.workspace = :workspace"
                    + " and p.userId = :userId and p.idempotencyKey = :key",
                AttendancePunchEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setParameter("key", idempotencyKey)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Checks whether a replay nonce has already been consumed for the same user and workspace. */
  public boolean existsByNonce(
      final String workspace, final String userId, final String nonce) {
    Long count =
        entityManager
            .createQuery(
                "select count(p) from AttendancePunchEntity p where p.workspace = :workspace"
                    + " and p.userId = :userId and p.nonce = :nonce",
                Long.class)
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setParameter("nonce", nonce)
            .getSingleResult();
    return count != null && count > 0L;
  }

  /** Lists all punch records for one user on a specific {@code yyyy-MM-dd} work date. */
  public List<AttendancePunchEntity> findPunchesByDate(
      final String workspace, final String userId, final String workDate) {
    return entityManager
        .createQuery(
            "select p from AttendancePunchEntity p where p.workspace = :workspace"
                + " and p.userId = :userId and p.workDate = :workDate order by p.punchedAt asc",
            AttendancePunchEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .setParameter("workDate", workDate)
        .getResultList();
  }

  /** Lists all punch records for one user within a {@code yyyy-MM} month prefix. */
  public List<AttendancePunchEntity> findPunchesByMonth(
      final String workspace, final String userId, final String yearMonthPrefix) {
    return entityManager
        .createQuery(
            "select p from AttendancePunchEntity p where p.workspace = :workspace"
                + " and p.userId = :userId and p.workDate like :prefix"
                + " order by p.punchedAt desc",
            AttendancePunchEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .setParameter("prefix", yearMonthPrefix + "%")
        .getResultList();
  }

  /** Lists all punches in {@code workspace} within inclusive date bounds. */
  public List<AttendancePunchEntity> findPunchesByDateRange(
      final String workspace, final String startDate, final String endDate) {
    return entityManager
        .createQuery(
            "select p from AttendancePunchEntity p where p.workspace = :workspace"
                + " and p.workDate >= :startDate and p.workDate <= :endDate"
                + " order by p.workDate asc, p.punchedAt asc",
            AttendancePunchEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("startDate", startDate)
        .setParameter("endDate", endDate)
        .getResultList();
  }

  /** Persists a new immutable attendance punch record. */
  public AttendancePunchEntity savePunch(final AttendancePunchEntity entity) {
    entityManager.persist(entity);
    return entity;
  }

  // --- Adjustments ---

  /** Finds an adjustment by unique operationId. */
  public Optional<AttendanceAdjustmentEntity> findAdjustmentByOperationId(
      final String workspace, final String operationId) {
    List<AttendanceAdjustmentEntity> rows =
        entityManager
            .createQuery(
                "select a from AttendanceAdjustmentEntity a where a.workspace = :workspace"
                    + " and a.operationId = :operationId",
                AttendanceAdjustmentEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("operationId", operationId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Lists adjustments matching a sourceId (e.g., original leave record ID). */
  public List<AttendanceAdjustmentEntity> findAdjustmentsBySourceId(
      final String workspace, final String sourceId) {
    return entityManager
        .createQuery(
            "select a from AttendanceAdjustmentEntity a where a.workspace = :workspace"
                + " and a.sourceId = :sourceId order by a.workDate asc",
            AttendanceAdjustmentEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("sourceId", sourceId)
        .getResultList();
  }

  /** Lists active adjustments for one user on a specific date. */
  public List<AttendanceAdjustmentEntity> findActiveAdjustmentsByUserDate(
      final String workspace, final String userId, final String workDate) {
    return entityManager
        .createQuery(
            "select a from AttendanceAdjustmentEntity a where a.workspace = :workspace"
                + " and a.userId = :userId and a.workDate = :workDate and a.status = 'ACTIVE'"
                + " order by a.createdAt asc",
            AttendanceAdjustmentEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .setParameter("workDate", workDate)
        .getResultList();
  }

  /** Lists adjustments in {@code workspace} for a month, optionally filtered by user. */
  public List<AttendanceAdjustmentEntity> findAdjustmentsByMonth(
      final String workspace, final String yearMonthPrefix, final String userId) {
    String hql =
        "select a from AttendanceAdjustmentEntity a where a.workspace = :workspace"
            + " and a.workDate like :prefix"
            + (userId != null ? " and a.userId = :userId" : "")
            + " order by a.workDate desc, a.createdAt desc";
    TypedQuery<AttendanceAdjustmentEntity> q =
        entityManager
            .createQuery(hql, AttendanceAdjustmentEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("prefix", yearMonthPrefix + "%");
    if (userId != null) {
      q.setParameter("userId", userId);
    }
    return q.getResultList();
  }

  /** Lists active adjustments across {@code workspace} within inclusive date bounds. */
  public List<AttendanceAdjustmentEntity> findActiveAdjustmentsByDateRange(
      final String workspace, final String startDate, final String endDate) {
    return entityManager
        .createQuery(
            "select a from AttendanceAdjustmentEntity a where a.workspace = :workspace"
                + " and a.status = 'ACTIVE' and a.workDate >= :startDate and a.workDate <= :endDate"
                + " order by a.workDate asc, a.createdAt asc",
            AttendanceAdjustmentEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("startDate", startDate)
        .setParameter("endDate", endDate)
        .getResultList();
  }

  /** Persists or updates an adjustment record. */
  public AttendanceAdjustmentEntity saveAdjustment(final AttendanceAdjustmentEntity entity) {
    return entityManager.merge(entity);
  }

  // --- Daily Ledger ---

  /** Finds one daily ledger entry for a user and work date. */
  public Optional<AttendanceDailyLedgerEntity> findDailyLedger(
      final String workspace, final String userId, final String workDate) {
    List<AttendanceDailyLedgerEntity> rows =
        entityManager
            .createQuery(
                "select d from AttendanceDailyLedgerEntity d where d.workspace = :workspace"
                    + " and d.userId = :userId and d.workDate = :workDate",
                AttendanceDailyLedgerEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("userId", userId)
            .setParameter("workDate", workDate)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Lists daily ledgers for one user within a {@code yyyy-MM} month prefix. */
  public List<AttendanceDailyLedgerEntity> findDailyLedgersByUserMonth(
      final String workspace, final String userId, final String yearMonthPrefix) {
    return entityManager
        .createQuery(
            "select d from AttendanceDailyLedgerEntity d where d.workspace = :workspace"
                + " and d.userId = :userId and d.workDate like :prefix order by d.workDate desc",
            AttendanceDailyLedgerEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("userId", userId)
        .setParameter("prefix", yearMonthPrefix + "%")
        .getResultList();
  }

  /** Lists daily ledgers across {@code workspace} within inclusive date bounds. */
  public List<AttendanceDailyLedgerEntity> findDailyLedgersByDateRange(
      final String workspace, final String startDate, final String endDate) {
    return entityManager
        .createQuery(
            "select d from AttendanceDailyLedgerEntity d where d.workspace = :workspace"
                + " and d.workDate >= :startDate and d.workDate <= :endDate"
                + " order by d.workDate desc, d.userId asc",
            AttendanceDailyLedgerEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("startDate", startDate)
        .setParameter("endDate", endDate)
        .getResultList();
  }

  /** Persists or updates a daily ledger row. */
  public AttendanceDailyLedgerEntity saveDailyLedger(final AttendanceDailyLedgerEntity entity) {
    return entityManager.merge(entity);
  }

  // --- Period Locks ---

  /** Finds a monthly period lock record. */
  public Optional<AttendancePeriodLockEntity> findPeriodLock(
      final String workspace, final String yearMonth) {
    List<AttendancePeriodLockEntity> rows =
        entityManager
            .createQuery(
                "select l from AttendancePeriodLockEntity l where l.workspace = :workspace"
                    + " and l.yearMonth = :yearMonth",
                AttendancePeriodLockEntity.class)
            .setParameter("workspace", workspace)
            .setParameter("yearMonth", yearMonth)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Persists or updates a monthly period lock record. */
  public AttendancePeriodLockEntity savePeriodLock(final AttendancePeriodLockEntity entity) {
    return entityManager.merge(entity);
  }

  /** Lists all distinct workspaces that have configured attendance groups for scheduled settlement. */
  public List<String> findDistinctWorkspaces() {
    return entityManager
        .createQuery("select distinct g.workspace from AttendanceGroupEntity g", String.class)
        .getResultList();
  }
}
