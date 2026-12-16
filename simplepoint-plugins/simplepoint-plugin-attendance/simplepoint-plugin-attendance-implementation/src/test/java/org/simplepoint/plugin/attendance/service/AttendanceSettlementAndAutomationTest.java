package org.simplepoint.plugin.attendance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceCancelAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceLockPeriodCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceMemberSyncCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncAction;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RecalculateCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.SchedulingMode;
import org.simplepoint.plugin.attendance.api.entity.AttendanceAdjustmentEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceDailyLedgerEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePeriodLockEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;

/**
 * Verifies daily ledger settlement/recalculation, adjustments, period locking, team monthly
 * rollups, trusted automation port, nightly scheduler, data-scope rules, and workspace isolation.
 */
class AttendanceSettlementAndAutomationTest {

  private static final String TENANT_ID = "tenant-settle";
  private static final String WORKSPACE = "TENANT:" + TENANT_ID;
  private static final String ACTOR_ID = "hr-admin";

  private AttendanceRepository repository;
  private WorkCalendarDirectory calendars;
  private ContactsDirectory contacts;
  private NotificationDeliveryService notifications;

  @BeforeEach
  void setUp() {
    repository = mock(AttendanceRepository.class);
    calendars = mock(WorkCalendarDirectory.class);
    contacts = mock(ContactsDirectory.class);
    notifications = mock(NotificationDeliveryService.class);

    setTenantActor(ACTOR_ID, TENANT_ID, "dept-hr", true, "ALL", Set.of(), false, Set.of());

    when(repository.saveDailyLedger(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.saveAdjustment(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.saveGroup(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.savePeriodLock(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.findPeriodLock(anyString(), anyString())).thenReturn(Optional.empty());
    when(repository.findGroups(anyString())).thenReturn(List.of());
    when(repository.findShifts(anyString())).thenReturn(List.of());
    when(repository.findRoster(anyString(), anyString(), anyString())).thenReturn(Optional.empty());
    when(repository.findPunchesByDate(anyString(), anyString(), anyString())).thenReturn(List.of());
    when(repository.findActiveAdjustmentsByUserDate(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(repository.findDailyLedger(anyString(), anyString(), anyString()))
        .thenReturn(Optional.empty());
    when(repository.findPunchesByDateRange(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(repository.findRostersByDateRange(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(repository.findActiveAdjustmentsByDateRange(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(repository.findDailyLedgersByDateRange(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(calendars.listActiveCalendars(anyString())).thenReturn(List.of());
    when(contacts.listActiveMembers(anyString())).thenReturn(List.of());
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void listAndRecalculateDailyLedgersValidateRangeFilterStatusAndDiscoverUsers() {
    final AttendanceServiceImpl service = newService("2026-05-15T06:00:00Z");

    // Invalid ranges
    assertThatThrownBy(
            () ->
                service.listDailyLedgers(
                    "2026-05-20", "2026-05-10", null, null, null, false, 0, 50))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_RANGE");

    assertThatThrownBy(
            () ->
                service.recalculateDailyLedgers(
                    new RecalculateCommand("2026-01-01", "2026-05-01", null)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_RANGE");

    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                member("u-1", "王一", "dept-rd"),
                member("u-2", "赵二", "dept-sales")));
    AttendanceGroupEntity grp = group("grp-1", "研发组", true, "[]");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(grp));

    AttendanceDailyLedgerEntity l1 =
        ledger("l-1", "u-1", "grp-1", "2026-05-11", DayType.WORKDAY, DailyStatus.NORMAL, 0, 0, 480, 0, false);
    AttendanceDailyLedgerEntity l2 =
        ledger("l-2", "u-1", "grp-1", "2026-05-12", DayType.WORKDAY, DailyStatus.LATE, 15, 0, 465, 0, true);
    AttendanceDailyLedgerEntity l3 =
        ledger("l-3", "u-2", "grp-1", "2026-05-12", DayType.WORKDAY, DailyStatus.ABSENT, 0, 0, 0, 0, true);
    when(repository.findDailyLedgersByDateRange(WORKSPACE, "2026-05-01", "2026-05-15"))
        .thenReturn(List.of(l1, l2, l3));

    // Default dates (May 1 .. May 15), abnormalOnly=true, orgId=dept-rd -> only l2
    var abnormalRd =
        service.listDailyLedgers(null, null, null, "dept-rd", null, true, 0, 10);
    assertThat(abnormalRd.totalElements()).isEqualTo(1);
    assertThat(abnormalRd.content().get(0).id()).isEqualTo("l-2");
    assertThat(abnormalRd.content().get(0).groupName()).isEqualTo("研发组");

    // Status filter LATE
    var lateOnly =
        service.listDailyLedgers("2026-05-01", "2026-05-15", "u-1", null, DailyStatus.LATE, false, -1, 0);
    assertThat(lateOnly.page()).isEqualTo(0);
    assertThat(lateOnly.size()).isEqualTo(50);
    assertThat(lateOnly.totalElements()).isEqualTo(1);

    // Recalculate with explicit userIds (ignores blanks, settles 2 days x 1 user = 2)
    int explicitCount =
        service.recalculateDailyLedgers(
            new RecalculateCommand("2026-05-11", "2026-05-12", List.of("u-1", "   ")));
    assertThat(explicitCount).isEqualTo(2);

    // Recalculate with null userIds discovers union from contacts + punches + rosters + adjustments
    AttendancePunchEntity extraPunch = new AttendancePunchEntity();
    extraPunch.setUserId("u-punch-only");
    when(repository.findPunchesByDateRange(WORKSPACE, "2026-05-11", "2026-05-11"))
        .thenReturn(List.of(extraPunch));
    AttendanceRosterEntity extraRoster = new AttendanceRosterEntity();
    extraRoster.setUserId("u-roster-only");
    when(repository.findRostersByDateRange(WORKSPACE, "2026-05-11", "2026-05-11"))
        .thenReturn(List.of(extraRoster));
    AttendanceAdjustmentEntity extraAdj = new AttendanceAdjustmentEntity();
    extraAdj.setUserId("u-adj-only");
    when(repository.findActiveAdjustmentsByDateRange(WORKSPACE, "2026-05-11", "2026-05-11"))
        .thenReturn(List.of(extraAdj));

    int discoveredCount =
        service.recalculateDailyLedgers(new RecalculateCommand("2026-05-11", "2026-05-11", null));
    // u-1, u-2, u-punch-only, u-roster-only, u-adj-only = 5 users x 1 day
    assertThat(discoveredCount).isEqualTo(5);
  }

  @Test
  void applyCancelAndListAdjustmentsSplitMultiDayDurationsCheckCrossMonthLocksAndStayIdempotent() {
    final AttendanceServiceImpl service = newService("2026-05-15T06:00:00Z");

    // Validation failures
    assertThatThrownBy(() -> service.applyAdjustment(null))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_ADJUSTMENT_INVALID");
    assertThatThrownBy(
            () ->
                service.applyAdjustment(
                    new AdjustmentInput(
                        "u-1", "2026-05-15", "2026-05-10", AdjustmentType.LEAVE, "ANNUAL", null,
                        BigDecimal.ONE, null, null, null, null, null)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_RANGE");

    // Multi-day adjustment spanning May 31 -> June 1 fails if June is locked
    AttendancePeriodLockEntity juneLock = new AttendancePeriodLockEntity();
    juneLock.setYearMonth("2026-06");
    juneLock.setStatus(PeriodLockStatus.LOCKED.name());
    when(repository.findPeriodLock(WORKSPACE, "2026-06")).thenReturn(Optional.of(juneLock));
    assertThatThrownBy(
            () ->
                service.applyAdjustment(
                    new AdjustmentInput(
                        "u-1", "2026-05-31", "2026-06-01", AdjustmentType.LEAVE, "ANNUAL", null,
                        new BigDecimal("2"), null, "MANUAL", "src-1", "op-cross", "跨月年假")))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_PERIOD_LOCKED");

    // 2-day leave splits durationDays=3 -> 1.50 capped to 1.00 per day, uses baseOp:yyyy-MM-dd
    when(repository.findAdjustmentByOperationId(eq(WORKSPACE), anyString()))
        .thenReturn(Optional.empty());
    var twoDayLeave =
        service.applyAdjustment(
            new AdjustmentInput(
                "u-1", "2026-05-11", "2026-05-12", AdjustmentType.LEAVE, "ANNUAL", null,
                new BigDecimal("3"), null, null, "leave-rec-1", "op-leave", "年假两天"));
    assertThat(twoDayLeave).hasSize(2);
    assertThat(twoDayLeave.get(0).operationId()).isEqualTo("op-leave:2026-05-11");
    assertThat(twoDayLeave.get(1).operationId()).isEqualTo("op-leave:2026-05-12");
    assertThat(twoDayLeave.get(0).durationDays()).isEqualByComparingTo("1.00");
    assertThat(twoDayLeave.get(0).sourceType()).isEqualTo("MANUAL");

    // Multi-day OVERTIME splits durationHours evenly and sets durationDays=null
    var twoDayOt =
        service.applyAdjustment(
            new AdjustmentInput(
                "u-1", "2026-05-13", "2026-05-14", AdjustmentType.OVERTIME, null,
                new BigDecimal("5"), new BigDecimal("1"), null, "APP_FORM", "ot-1", "op-ot", "项目上线"));
    assertThat(twoDayOt).hasSize(2);
    assertThat(twoDayOt.get(0).durationHours()).isEqualByComparingTo("2.50");
    assertThat(twoDayOt.get(0).durationDays()).isNull();

    // Idempotent single-day upsert updates existing entity by operationId
    AttendanceAdjustmentEntity existingAdj = new AttendanceAdjustmentEntity();
    existingAdj.setId("adj-existing");
    existingAdj.setWorkspace(WORKSPACE);
    existingAdj.setOperationId("op-single");
    existingAdj.setUserId("u-1");
    existingAdj.setWorkDate("2026-05-15");
    existingAdj.setAdjustmentType(AdjustmentType.MAKEUP_IN.name());
    existingAdj.setStatus(AdjustmentStatus.ACTIVE.name());
    when(repository.findAdjustmentByOperationId(WORKSPACE, "op-single"))
        .thenReturn(Optional.of(existingAdj));

    var updatedMakeup =
        service.applyAdjustment(
            new AdjustmentInput(
                "u-1", "2026-05-15", null, AdjustmentType.MAKEUP_IN, null, null, null, "09:00",
                "MANUAL", null, "op-single", "忘记打卡"));
    assertThat(updatedMakeup).hasSize(1);
    assertThat(updatedMakeup.get(0).id()).isEqualTo("adj-existing");

    // Cancel by operationId: appends reason, sets CANCELLED, skips on second call
    int cancelledFirst = service.cancelAdjustment("op-single", null, "误操作撤销");
    assertThat(cancelledFirst).isEqualTo(1);
    assertThat(existingAdj.getStatus()).isEqualTo(AdjustmentStatus.CANCELLED.name());
    assertThat(existingAdj.getRemark()).contains("销假/冲销：误操作撤销");

    int cancelledSecond = service.cancelAdjustment("op-single", null, "重复撤销");
    assertThat(cancelledSecond).isEqualTo(0);

    // Cancel returns 0 when neither operationId nor sourceId matches
    assertThat(service.cancelAdjustment("nonexistent", null, "n/a")).isEqualTo(0);

    // Cancel rejected when adjustment's month is locked
    AttendanceAdjustmentEntity juneAdj = new AttendanceAdjustmentEntity();
    juneAdj.setId("adj-june");
    juneAdj.setWorkspace(WORKSPACE);
    juneAdj.setUserId("u-1");
    juneAdj.setWorkDate("2026-06-02");
    juneAdj.setAdjustmentType(AdjustmentType.LEAVE.name());
    juneAdj.setStatus(AdjustmentStatus.ACTIVE.name());
    when(repository.findAdjustmentsBySourceId(WORKSPACE, "src-june"))
        .thenReturn(List.of(juneAdj));
    assertThatThrownBy(() -> service.cancelAdjustment(null, "src-june", "销假"))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_PERIOD_LOCKED");

    // listAdjustments respects user scope and filters cleanly
    when(repository.findAdjustmentsByMonth(WORKSPACE, "2026-05", "u-1"))
        .thenReturn(List.of(existingAdj));
    var listed = service.listAdjustments("2026-05", "u-1");
    assertThat(listed).hasSize(1);
    assertThat(listed.get(0).status()).isEqualTo(AdjustmentStatus.CANCELLED);
  }

  @Test
  void teamMonthlyRollupAndPeriodLockUnlockEnforceSnapshotAndAuditReason() {
    final AttendanceServiceImpl service = newService("2026-05-31T10:00:00Z");

    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                member("u-1", "Alice", "dept-rd"),
                member("u-2", "Bob", "dept-ops")));

    final AttendanceDailyLedgerEntity normalDay =
        ledger("d1", "u-1", "grp-1", "2026-05-11", DayType.WORKDAY, DailyStatus.NORMAL, 0, 0, 480, 60, false);
    final AttendanceDailyLedgerEntity lateEarlyDay =
        ledger("d2", "u-1", "grp-1", "2026-05-12", DayType.WORKDAY, DailyStatus.LATE_AND_EARLY, 20, 15, 420, 0, true);
    AttendanceDailyLedgerEntity absentDay =
        ledger("d3", "u-1", "grp-1", "2026-05-13", DayType.MAKEUP_WORKDAY, DailyStatus.ABSENT, 0, 0, 0, 0, true);
    absentDay.setMissingPunchCount(2);
    AttendanceDailyLedgerEntity leaveDay =
        ledger("d4", "u-1", "grp-1", "2026-05-14", DayType.WORKDAY, DailyStatus.LEAVE, 0, 0, 0, 0, false);
    leaveDay.setLeaveDays(BigDecimal.ONE);
    AttendanceDailyLedgerEntity tripDay =
        ledger("d5", "u-1", "grp-1", "2026-05-15", DayType.WORKDAY, DailyStatus.BUSINESS_TRIP, 0, 0, 480, 0, false);
    tripDay.setTripDays(BigDecimal.ONE);
    tripDay.setFieldWorkCount(1);

    when(repository.findDailyLedgersByDateRange(WORKSPACE, "2026-05-01", "2026-05-31"))
        .thenReturn(List.of(normalDay, lateEarlyDay, absentDay, leaveDay, tripDay));

    var summary = service.teamMonthlySummary("2026-05", null, null);
    assertThat(summary.yearMonth()).isEqualTo("2026-05");
    assertThat(summary.lock().status()).isEqualTo(PeriodLockStatus.OPEN);
    // Both Alice (with 5 ledgers) and Bob (0 ledgers) included, sorted alphabetically
    assertThat(summary.rows()).hasSize(2);
    var alice = summary.rows().get(0);
    assertThat(alice.userName()).isEqualTo("Alice");
    assertThat(alice.scheduledWorkDays()).isEqualTo(5);
    assertThat(alice.actualWorkDays()).isEqualTo(3);
    assertThat(alice.normalDays()).isEqualTo(2);
    assertThat(alice.lateCount()).isEqualTo(1);
    assertThat(alice.lateMinutes()).isEqualTo(20);
    assertThat(alice.earlyLeaveCount()).isEqualTo(1);
    assertThat(alice.earlyLeaveMinutes()).isEqualTo(15);
    assertThat(alice.missingPunchCount()).isEqualTo(2);
    assertThat(alice.absentDays()).isEqualTo(1);
    assertThat(alice.leaveDays()).isEqualByComparingTo("1.00");
    assertThat(alice.tripDays()).isEqualByComparingTo("1.00");
    assertThat(alice.fieldWorkCount()).isEqualTo(1);
    // 480 + 420 + 480 = 1380 min = 23.00 h; 60 min OT = 1.00 h
    assertThat(alice.workHours()).isEqualByComparingTo("23.00");
    assertThat(alice.overtimeHours()).isEqualByComparingTo("1.00");
    assertThat(alice.abnormalDays()).isEqualTo(2);

    var bob = summary.rows().get(1);
    assertThat(bob.userName()).isEqualTo("Bob");
    assertThat(bob.scheduledWorkDays()).isEqualTo(0);

    // Period lock/unlock lifecycle
    assertThat(service.getPeriodLock("2026-05").status()).isEqualTo(PeriodLockStatus.OPEN);

    // Unlock requires non-blank reason
    assertThatThrownBy(() -> service.unlockPeriod("2026-05", "   "))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_UNLOCK_REASON_REQUIRED");

    // Unlock when no lock entity exists returns OPEN without saving
    var openUnlock = service.unlockPeriod("2026-05", "核对确认");
    assertThat(openUnlock.status()).isEqualTo(PeriodLockStatus.OPEN);
    verify(repository, never()).savePeriodLock(any());

    // Lock period persists LOCKED entity with snapshot JSON
    ArgumentCaptor<AttendancePeriodLockEntity> lockCaptor =
        ArgumentCaptor.forClass(AttendancePeriodLockEntity.class);
    var lockedView = service.lockPeriod("2026-05", "sub-payroll-01");
    assertThat(lockedView.status()).isEqualTo(PeriodLockStatus.LOCKED);
    assertThat(lockedView.lockedBy()).isEqualTo(ACTOR_ID);
    assertThat(lockedView.sourceSubmissionId()).isEqualTo("sub-payroll-01");
    verify(repository).savePeriodLock(lockCaptor.capture());
    AttendancePeriodLockEntity persistedLock = lockCaptor.getValue();
    assertThat(persistedLock.getSnapshotJson()).contains("Alice").contains("Bob");

    // Reopen locked period stores audit reason
    when(repository.findPeriodLock(WORKSPACE, "2026-05")).thenReturn(Optional.of(persistedLock));
    var reopened = service.unlockPeriod("2026-05", "补录病假单");
    assertThat(reopened.status()).isEqualTo(PeriodLockStatus.OPEN);
    assertThat(reopened.unlockReason()).isEqualTo("补录病假单");

    // Re-locking existing entity reuses its id and clears unlockReason
    var relocked = service.lockPeriod("2026-05", "sub-payroll-02");
    assertThat(relocked.status()).isEqualTo(PeriodLockStatus.LOCKED);
    assertThat(relocked.unlockReason()).isNull();
    assertThat(relocked.sourceSubmissionId()).isEqualTo("sub-payroll-02");
  }

  @Test
  void automationPortCoversMemberJoinTransferAutoGroupCreationAndContextFreeRollup() {
    final AttendanceServiceImpl service = newService("2026-05-15T06:00:00Z");
    final AttendanceAutomationPortImpl port = new AttendanceAutomationPortImpl(service);

    // Clear user AuthorizationContext to verify trusted automation port runs without user session
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);

    // Invalid automation commands rejected cleanly
    assertThatThrownBy(() -> port.upsertAdjustment(null))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_AUTOMATION_INVALID");
    assertThatThrownBy(() -> port.cancelAdjustment(new AttendanceCancelAdjustmentCommand(" ", "sys", null, null, null)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_AUTOMATION_INVALID");
    assertThatThrownBy(() -> port.syncMember(new AttendanceMemberSyncCommand(TENANT_ID, "sys", "u-1", null, null, null)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_MEMBER_SYNC_INVALID");
    assertThatThrownBy(() -> port.lockPeriod(new AttendanceLockPeriodCommand(TENANT_ID, "sys", "  ", null)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_LOCK_INVALID");

    // 1. JOIN_DEFAULT_OR_GROUP when workspace has NO groups auto-creates default standard group
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of());
    var autoCreatedReceipt =
        port.syncMember(
            new AttendanceMemberSyncCommand(
                TENANT_ID, "hr-sync", "u-new", MemberSyncAction.JOIN_DEFAULT_OR_GROUP, null, null));
    assertThat(autoCreatedReceipt.userId()).isEqualTo("u-new");
    assertThat(autoCreatedReceipt.groupId()).isNotBlank();
    assertThat(autoCreatedReceipt.action()).isEqualTo("JOIN_DEFAULT_OR_GROUP");

    ArgumentCaptor<AttendanceGroupEntity> groupCaptor =
        ArgumentCaptor.forClass(AttendanceGroupEntity.class);
    verify(repository).saveGroup(groupCaptor.capture());
    assertThat(groupCaptor.getValue().getName()).isEqualTo("默认标准考勤组");
    assertThat(groupCaptor.getValue().isDefaultGroup()).isTrue();
    assertThat(groupCaptor.getValue().getMemberUserIdsJson()).contains("u-new");

    // 2. JOIN_DEFAULT_OR_GROUP targeting grp-b removes user from grp-a so membership is unambiguous
    AttendanceGroupEntity grpA = group("grp-a", "A组", true, "[\"u-move\",\"u-stay\"]");
    AttendanceGroupEntity grpB = group("grp-b", "B组", false, "[]");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(grpA, grpB));
    when(repository.findGroup(WORKSPACE, "grp-b")).thenReturn(Optional.of(grpB));

    var transferReceipt =
        port.syncMember(
            new AttendanceMemberSyncCommand(
                TENANT_ID, "hr-sync", "u-move", MemberSyncAction.JOIN_DEFAULT_OR_GROUP, "grp-b", null));
    assertThat(transferReceipt.groupId()).isEqualTo("grp-b");
    assertThat(grpA.getMemberUserIdsJson()).doesNotContain("u-move").contains("u-stay");
    assertThat(grpB.getMemberUserIdsJson()).contains("u-move");

    // 3. REMOVE_FROM_ALL with null effectiveDate defaults to today (2026-05-15)
    when(repository.deleteFutureRosters(WORKSPACE, "u-move", "2026-05-15")).thenReturn(4);
    var offboardReceipt =
        port.syncMember(
            new AttendanceMemberSyncCommand(
                TENANT_ID, "hr-sync", "u-move", MemberSyncAction.REMOVE_FROM_ALL, null, null));
    assertThat(offboardReceipt.removedFutureRosters()).isEqualTo(4);
    assertThat(grpB.getMemberUserIdsJson()).doesNotContain("u-move");

    // 4. Upsert & cancel NOOP & lock & monthlyTeamRollup via AutomationPortImpl
    when(repository.findAdjustmentByOperationId(WORKSPACE, "auto-op-1")).thenReturn(Optional.empty());
    var upsertRes =
        port.upsertAdjustment(
            new AttendanceAdjustmentCommand(
                TENANT_ID, null, "u-stay", "2026-05-14", "2026-05-14", AdjustmentType.BUSINESS_TRIP,
                null, null, BigDecimal.ONE, null, null, "trip-1", "auto-op-1", "上海出差"));
    assertThat(upsertRes.status()).isEqualTo("APPLIED");
    assertThat(upsertRes.affectedDays()).isEqualTo(1);

    when(repository.findAdjustmentsBySourceId(WORKSPACE, "unknown-src")).thenReturn(List.of());
    var noopCancel =
        port.cancelAdjustment(
            new AttendanceCancelAdjustmentCommand(TENANT_ID, null, null, "unknown-src", "撤销"));
    assertThat(noopCancel.status()).isEqualTo("NOOP");
    assertThat(noopCancel.affectedDays()).isEqualTo(0);

    var lockRes =
        port.lockPeriod(new AttendanceLockPeriodCommand(TENANT_ID, null, "2026-05", "sub-auto"));
    assertThat(lockRes.status()).isEqualTo("LOCKED");

    when(contacts.listActiveMembers(TENANT_ID)).thenReturn(List.of(member("u-stay", "陈留任", "dept-rd")));
    var rollup = port.monthlyTeamRollup(TENANT_ID, "2026-05");
    assertThat(rollup).hasSize(1);
    assertThat(rollup.get(0).userId()).isEqualTo("u-stay");
  }

  @Test
  void nightlySchedulerRespectsEnabledFlagSkipsNonTenantAndLockedWorkspacesAndSwallowsErrors() {
    // 2026-05-15 01:15 Asia/Shanghai = 2026-05-14T17:15:00Z -> yesterday is 2026-05-14
    final AttendanceServiceImpl service = newService("2026-05-14T17:15:00Z");

    // Disabled scheduler does not invoke repository at all
    AttendanceAutoSettlementScheduler disabledScheduler =
        new AttendanceAutoSettlementScheduler(service, false);
    disabledScheduler.settleYesterday();
    verify(repository, never()).findDistinctWorkspaces();

    // Active workspaces include null, PLATFORM, blank tenant, locked tenant, and unlocked tenant
    when(repository.findDistinctWorkspaces())
        .thenReturn(
            List.of(
                "PLATFORM:__platform__",
                "SYSTEM:__system__",
                "TENANT:   ",
                "TENANT:tenant-locked",
                "TENANT:tenant-open"));

    AttendancePeriodLockEntity locked = new AttendancePeriodLockEntity();
    locked.setStatus(PeriodLockStatus.LOCKED.name());
    when(repository.findPeriodLock("TENANT:tenant-locked", "2026-05"))
        .thenReturn(Optional.of(locked));
    when(contacts.listActiveMembers("tenant-open"))
        .thenReturn(List.of(member("u-open-1", "开放租户员工", "dept-1")));

    AttendanceAutoSettlementScheduler enabledScheduler =
        new AttendanceAutoSettlementScheduler(service, true);
    enabledScheduler.settleYesterday();

    // Only TENANT:tenant-open for 2026-05-14 was settled
    verify(repository, times(1)).saveDailyLedger(any());
    verify(contacts, never()).listActiveMembers("tenant-locked");

    // RuntimeException inside nightly settlement is logged and swallowed cleanly
    when(repository.findDistinctWorkspaces()).thenThrow(new IllegalStateException("db blip"));
    enabledScheduler.settleYesterday();
  }

  @Test
  void capabilitiesFailClosedAuthDataScopeAndWorkspaceTenantIsolationAreEnforced() {
    final AttendanceServiceImpl service = newService("2026-05-15T06:00:00Z");

    // 1. Fail-closed when AuthorizationContext is absent, incomplete, or missing X-Tenant-Id
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    assertThatThrownBy(service::capabilities).isInstanceOf(AccessDeniedException.class);

    AuthorizationContext missingTenant = new AuthorizationContext();
    missingTenant.setUserId("u-1");
    missingTenant.setScopeType(AuthorizationScopeType.TENANT);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, missingTenant);
    assertThatThrownBy(service::capabilities).isInstanceOf(AccessDeniedException.class);

    // 2. Capabilities derive accurately from admin flag and fine-grained resource grants
    setTenantActor("u-plain", TENANT_ID, "dept-a", false, "SELF", Set.of(), false, Set.of());
    var plainCaps = service.capabilities();
    assertThat(plainCaps.canManageGroups()).isFalse();
    assertThat(plainCaps.canViewTeam()).isFalse();
    assertThat(plainCaps.canLockPeriod()).isFalse();
    assertThat(plainCaps.tenantId()).isEqualTo(TENANT_ID);

    setTenantActor(
        "u-mgr", TENANT_ID, "dept-a", false, "DEPT", Set.of("dept-a"), false,
        Set.of("attendance.groups.manage"));
    var mgrCaps = service.capabilities();
    assertThat(mgrCaps.canManageGroups()).isTrue();
    assertThat(mgrCaps.canViewTeam()).isTrue();
    assertThat(mgrCaps.canLockPeriod()).isFalse();

    setTenantActor(
        "u-locker", TENANT_ID, "dept-a", false, "ALL", Set.of(), false,
        Set.of("attendance.period.lock"));
    var lockCaps = service.capabilities();
    assertThat(lockCaps.canManageGroups()).isFalse();
    assertThat(lockCaps.canViewTeam()).isFalse();
    assertThat(lockCaps.canLockPeriod()).isTrue();

    // 3. Data-scope isolation (SELF, DEPT without self, DEPT with self, DEPT with empty deptIds)
    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                member("u-self", "自己", "dept-other"),
                member("u-dept-a", "部门A成员", "dept-a"),
                member("u-dept-b", "部门B成员", "dept-b")));
    AttendanceDailyLedgerEntity selfLedger =
        ledger("ls", "u-self", "grp-1", "2026-05-11", DayType.WORKDAY, DailyStatus.NORMAL, 0, 0, 480, 0, false);
    AttendanceDailyLedgerEntity deptAlphaLedger =
        ledger("la", "u-dept-a", "grp-1", "2026-05-11", DayType.WORKDAY, DailyStatus.NORMAL, 0, 0, 480, 0, false);
    AttendanceDailyLedgerEntity deptBetaLedger =
        ledger("lb", "u-dept-b", "grp-1", "2026-05-11", DayType.WORKDAY, DailyStatus.NORMAL, 0, 0, 480, 0, false);
    when(repository.findDailyLedgersByDateRange(WORKSPACE, "2026-05-11", "2026-05-11"))
        .thenReturn(List.of(selfLedger, deptAlphaLedger, deptBetaLedger));

    // SELF sees only own row
    setTenantActor("u-self", TENANT_ID, "dept-other", false, "SELF", Set.of("dept-a"), false, Set.of());
    assertThat(
            service.listDailyLedgers("2026-05-11", "2026-05-11", null, null, null, false, 0, 50)
                .content()
                .stream()
                .map(v -> v.userId())
                .toList())
        .containsExactly("u-self");

    // DEPT without includeSelf sees only dept-a (NOT u-self in dept-other, NOT dept-b)
    setTenantActor("u-self", TENANT_ID, "dept-other", false, "DEPT", Set.of("dept-a"), false, Set.of());
    assertThat(
            service.listDailyLedgers("2026-05-11", "2026-05-11", null, null, null, false, 0, 50)
                .content()
                .stream()
                .map(v -> v.userId())
                .toList())
        .containsExactly("u-dept-a");

    // DEPT with includeSelf=true sees u-self + dept-a
    setTenantActor("u-self", TENANT_ID, "dept-other", false, "DEPT", Set.of("dept-a"), true, Set.of());
    assertThat(
            service.listDailyLedgers("2026-05-11", "2026-05-11", null, null, null, false, 0, 50)
                .content()
                .stream()
                .map(v -> v.userId())
                .toList())
        .containsExactlyInAnyOrder("u-self", "u-dept-a");

    // DEPT with empty deptIds falls back safely to self only
    setTenantActor("u-self", TENANT_ID, "dept-other", false, "DEPT", Set.of(), false, Set.of());
    assertThat(
            service.listDailyLedgers("2026-05-11", "2026-05-11", null, null, null, false, 0, 50)
                .content()
                .stream()
                .map(v -> v.userId())
                .toList())
        .containsExactly("u-self");

    // 4. Tenant workspace isolation: tenant-b queries TENANT:tenant-b, never TENANT:tenant-settle
    setTenantActor("u-b", "tenant-b", "dept-x", true, "ALL", Set.of(), false, Set.of());
    service.listShifts();
    verify(repository).findShifts("TENANT:tenant-b");

    // 5. PLATFORM & SYSTEM scope workspace naming; PLATFORM never calls remote tenant directories
    WorkCalendarDirectory isolatedCalendars = mock(WorkCalendarDirectory.class);
    ContactsDirectory isolatedContacts = mock(ContactsDirectory.class);
    final AttendanceServiceImpl isolatedService =
        new AttendanceServiceImpl(
            repository,
            Clock.fixed(Instant.parse("2026-05-15T06:00:00Z"), ZoneOffset.UTC),
            isolatedCalendars,
            isolatedContacts,
            null);

    AuthorizationContext platformCtx = new AuthorizationContext();
    platformCtx.setUserId("plat-admin");
    platformCtx.setScopeType(AuthorizationScopeType.PLATFORM);
    platformCtx.setIsAdministrator(true);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, platformCtx);
    assertThat(isolatedService.capabilities().tenantId()).isEqualTo("__platform__");
    isolatedService.teamMonthlySummary("2026-05", null, null);
    verify(repository).findDailyLedgersByDateRange("PLATFORM:__platform__", "2026-05-01", "2026-05-31");
    verify(isolatedContacts, never()).listActiveMembers(anyString());
    verifyNoInteractions(isolatedCalendars);

    AuthorizationContext systemCtx = new AuthorizationContext();
    systemCtx.setUserId("sys-user");
    systemCtx.setScopeType(AuthorizationScopeType.SYSTEM);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, systemCtx);
    isolatedService.listGroups();
    verify(repository).findGroups("SYSTEM:__system__");

    // 6. Verify 1-arg and @Autowired ObjectProvider constructors initialize cleanly
    AttendanceServiceImpl singleArg = new AttendanceServiceImpl(repository);
    assertThat(singleArg.listGroups()).isEmpty();

    @SuppressWarnings("unchecked")
    ObjectProvider<WorkCalendarDirectory> calProvider = mock(ObjectProvider.class);
    when(calProvider.getIfAvailable()).thenReturn(calendars);
    AttendanceServiceImpl springWired =
        new AttendanceServiceImpl(repository, calProvider, null, null);
    assertThat(springWired.listShifts()).isEmpty();
  }

  private AttendanceServiceImpl newService(final String instantIso) {
    return new AttendanceServiceImpl(
        repository,
        Clock.fixed(Instant.parse(instantIso), ZoneOffset.UTC),
        calendars,
        contacts,
        notifications);
  }

  private static void setTenantActor(
      final String userId,
      final String tenantId,
      final String orgId,
      final boolean admin,
      final String dataScopeType,
      final Set<String> deptIds,
      final boolean includeSelf,
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(admin);
    ctx.setDataScopeType(dataScopeType);
    ctx.setDeptIds(deptIds);
    ctx.setDataScopeIncludeSelf(includeSelf);
    ctx.setResources(resources);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-Org-Dept-Id", orgId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static MemberSnapshot member(final String userId, final String name, final String orgId) {
    return new MemberSnapshot(userId, name, null, null, null, null, orgId, "部门-" + orgId, null);
  }

  private static AttendanceGroupEntity group(
      final String id, final String name, final boolean defaultGroup, final String memberIdsJson) {
    AttendanceGroupEntity entity = new AttendanceGroupEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setName(name);
    entity.setTimeZone("Asia/Shanghai");
    entity.setShiftStartTime("09:00");
    entity.setShiftEndTime("18:00");
    entity.setGraceMinutes(5);
    entity.setSchedulingMode(SchedulingMode.FIXED.name());
    entity.setGeofencesJson("[]");
    entity.setWifiWhitelistJson("[]");
    entity.setDepartmentIdsJson("[]");
    entity.setMemberUserIdsJson(memberIdsJson);
    entity.setExcludedUserIdsJson("[]");
    entity.setDefaultGroup(defaultGroup);
    return entity;
  }

  private static AttendanceDailyLedgerEntity ledger(
      final String id,
      final String userId,
      final String groupId,
      final String workDate,
      final DayType dayType,
      final DailyStatus status,
      final int lateMinutes,
      final int earlyLeaveMinutes,
      final int workMinutes,
      final int overtimeMinutes,
      final boolean abnormal) {
    AttendanceDailyLedgerEntity entity = new AttendanceDailyLedgerEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setUserId(userId);
    entity.setGroupId(groupId);
    entity.setWorkDate(workDate);
    entity.setDayType(dayType.name());
    entity.setStatus(status.name());
    entity.setLateMinutes(lateMinutes);
    entity.setEarlyLeaveMinutes(earlyLeaveMinutes);
    entity.setWorkMinutes(workMinutes);
    entity.setOvertimeMinutes(overtimeMinutes);
    entity.setLeaveDays(BigDecimal.ZERO);
    entity.setTripDays(BigDecimal.ZERO);
    entity.setAbnormal(abnormal);
    return entity;
  }
}
