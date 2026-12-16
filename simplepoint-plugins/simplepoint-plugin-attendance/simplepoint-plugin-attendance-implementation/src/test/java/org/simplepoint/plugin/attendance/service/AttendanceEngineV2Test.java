package org.simplepoint.plugin.attendance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceCancelAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceLockPeriodCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceMemberSyncCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncAction;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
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
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;

class AttendanceEngineV2Test {

  private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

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

    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-1");
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(true);
    ctx.setAttributes(Map.of("X-Tenant-Id", "tenant-1", "X-Org-Dept-Id", "dept-rd"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);

    when(repository.saveDailyLedger(any())).thenAnswer(i -> i.getArgument(0));
    when(repository.saveAdjustment(any())).thenAnswer(i -> i.getArgument(0));
    when(repository.saveGroup(any())).thenAnswer(i -> i.getArgument(0));
    when(repository.savePeriodLock(any())).thenAnswer(i -> i.getArgument(0));
    when(repository.findPeriodLock(anyString(), anyString())).thenReturn(Optional.empty());
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void calendarHolidayAndMakeupWorkdayAndRosterRestOverride() {
    var cal =
        new WorkCalendarSnapshot(
            "CN_DEFAULT",
            "中国法定节假日",
            Set.of("SATURDAY", "SUNDAY"),
            List.of("2026-10-01"),
            List.of("2026-10-10"));
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 10, 1), cal))
        .isEqualTo(DayType.HOLIDAY);
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 10, 10), cal))
        .isEqualTo(DayType.MAKEUP_WORKDAY);
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 10, 11), cal))
        .isEqualTo(DayType.WEEKEND);

    AttendanceRosterEntity restRoster = new AttendanceRosterEntity();
    restRoster.setRestDay(true);
    assertThat(
            AttendanceLedgerCalculator.resolveDayType(LocalDate.of(2026, 10, 12), cal, restRoster))
        .isEqualTo(DayType.REST_DAY);

    AttendanceRosterEntity nightShiftRoster = new AttendanceRosterEntity();
    nightShiftRoster.setRestDay(false);
    nightShiftRoster.setShiftId("shift-night");
    assertThat(
            AttendanceLedgerCalculator.resolveDayType(
                LocalDate.of(2026, 10, 11), cal, nightShiftRoster))
        .isEqualTo(DayType.WORKDAY);
  }

  @Test
  void flexibleAndOvernightShiftEvaluation() {
    ShiftView flexShift =
        new ShiftView(
            "s-flex",
            "FLEX",
            "研发弹性班",
            ShiftType.FLEXIBLE,
            "09:30",
            "18:30",
            false,
            "12:00",
            "13:00",
            60,
            480,
            5,
            0,
            60,
            "#1677ff",
            true);
    LocalDate day = LocalDate.of(2026, 12, 14);
    // 10:25 arrival is inside [09:30 + 60m flex + 5m grace] -> NORMAL
    Instant checkIn = Instant.parse("2026-12-14T02:25:00Z"); // 10:25 Asia/Shanghai
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day, flexShift, SHANGHAI, PunchType.CHECK_IN, checkIn, null))
        .isEqualTo(PunchResultStatus.NORMAL);
    // Leaving at 18:30 after arriving 10:25 (only 8h05m < 9h span) -> EARLY_LEAVE
    Instant earlyOut = Instant.parse("2026-12-14T10:30:00Z"); // 18:30
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day, flexShift, SHANGHAI, PunchType.CHECK_OUT, earlyOut, checkIn))
        .isEqualTo(PunchResultStatus.EARLY_LEAVE);
    // Leaving at 19:26 after arriving 10:25 (9h01m >= 9h span) -> NORMAL
    Instant normalOut = Instant.parse("2026-12-14T11:26:00Z"); // 19:26
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day, flexShift, SHANGHAI, PunchType.CHECK_OUT, normalOut, checkIn))
        .isEqualTo(PunchResultStatus.NORMAL);

    // Overnight shift 22:00 -> next day 06:00
    ShiftView nightShift =
        new ShiftView(
            "s-night",
            "NIGHT",
            "夜班",
            ShiftType.OVERNIGHT,
            "22:00",
            "06:00",
            true,
            null,
            null,
            0,
            480,
            10,
            0,
            0,
            "#722ed1",
            true);
    Instant nightIn = Instant.parse("2026-12-14T14:05:00Z"); // 22:05
    Instant nightOut = Instant.parse("2026-12-14T22:05:00Z"); // next day 06:05
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day, nightShift, SHANGHAI, PunchType.CHECK_IN, nightIn, null))
        .isEqualTo(PunchResultStatus.NORMAL);
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day, nightShift, SHANGHAI, PunchType.CHECK_OUT, nightOut, nightIn))
        .isEqualTo(PunchResultStatus.NORMAL);
  }

  @Test
  void makeupPunchAndLeaveAndOvertimeSettlement() {
    ShiftView std =
        new ShiftView(
            "s-std",
            "STD",
            "标准白班",
            ShiftType.FIXED,
            "09:00",
            "18:00",
            false,
            "12:00",
            "13:00",
            60,
            480,
            5,
            0,
            0,
            "#1677ff",
            true);
    LocalDate day = LocalDate.of(2026, 12, 10);
    Instant now = Instant.parse("2026-12-14T04:00:00Z");

    // 1. Missing check-in -> MISSING_IN abnormal
    AttendancePunchEntity onlyOut = new AttendancePunchEntity();
    onlyOut.setPunchType(PunchType.CHECK_OUT.name());
    onlyOut.setPunchedAt(Instant.parse("2026-12-10T10:10:00Z")); // 18:10
    var missing =
        AttendanceLedgerCalculator.settle(day, SHANGHAI, now, DayType.WORKDAY, std, List.of(onlyOut), List.of());
    assertThat(missing.status()).isEqualTo(DailyStatus.MISSING_IN);
    assertThat(missing.abnormal()).isTrue();
    assertThat(missing.missingPunchCount()).isEqualTo(1);

    // 2. Approved MAKEUP_IN (09:00) resolves anomaly -> NORMAL
    AttendanceAdjustmentEntity makeup = new AttendanceAdjustmentEntity();
    makeup.setAdjustmentType(AdjustmentType.MAKEUP_IN.name());
    makeup.setEffectiveTime("09:00");
    var fixed =
        AttendanceLedgerCalculator.settle(
            day, SHANGHAI, now, DayType.WORKDAY, std, List.of(onlyOut), List.of(makeup));
    assertThat(fixed.status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(fixed.abnormal()).isFalse();
    assertThat(fixed.workMinutes()).isEqualTo(490);

    // 3. Approved full-day LEAVE overrides absent -> LEAVE, not abnormal
    AttendanceAdjustmentEntity leave = new AttendanceAdjustmentEntity();
    leave.setAdjustmentType(AdjustmentType.LEAVE.name());
    leave.setLeaveType("ANNUAL");
    leave.setDurationDays(BigDecimal.ONE);
    var onLeave =
        AttendanceLedgerCalculator.settle(
            day, SHANGHAI, now, DayType.WORKDAY, std, List.of(), List.of(leave));
    assertThat(onLeave.status()).isEqualTo(DailyStatus.LEAVE);
    assertThat(onLeave.abnormal()).isFalse();
    assertThat(onLeave.leaveDays()).isEqualByComparingTo("1");

    // 4. Weekend OVERTIME records overtime minutes -> OVERTIME, not abnormal
    AttendanceAdjustmentEntity ot = new AttendanceAdjustmentEntity();
    ot.setAdjustmentType(AdjustmentType.OVERTIME.name());
    ot.setDurationHours(new BigDecimal("4.5"));
    var overtime =
        AttendanceLedgerCalculator.settle(
            LocalDate.of(2026, 12, 12), SHANGHAI, now, DayType.WEEKEND, std, List.of(), List.of(ot));
    assertThat(overtime.status()).isEqualTo(DailyStatus.OVERTIME);
    assertThat(overtime.overtimeMinutes()).isEqualTo(270);
    assertThat(overtime.abnormal()).isFalse();
  }

  @Test
  void lockedPeriodBlocksPunchAndAdjustmentAndMemberSyncOffboardsCleanly() {
    Instant now = Instant.parse("2026-12-14T01:05:00Z"); // 09:05 Shanghai
    final AttendanceServiceImpl service =
        new AttendanceServiceImpl(repository, Clock.fixed(now, SHANGHAI), calendars, contacts, notifications);

    AttendancePeriodLockEntity locked = new AttendancePeriodLockEntity();
    locked.setYearMonth("2026-12");
    locked.setStatus("LOCKED");
    when(repository.findPeriodLock("TENANT:tenant-1", "2026-12")).thenReturn(Optional.of(locked));
    when(repository.findPunchByIdempotencyKey(anyString(), anyString(), anyString()))
        .thenReturn(Optional.empty());
    when(repository.findGroups("TENANT:tenant-1")).thenReturn(List.of());
    when(repository.findShifts("TENANT:tenant-1")).thenReturn(List.of());

    PunchCommand punch =
        new PunchCommand(
            "idem-lock-1",
            "nonce-1",
            PunchType.CHECK_IN,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            false,
            false,
            null,
            null,
            "dev-1");
    assertThatThrownBy(() -> service.punch(punch))
        .isInstanceOf(AttendanceException.class)
        .hasMessageContaining("月结锁账");

    AttendanceAdjustmentCommand adjCmd =
        new AttendanceAdjustmentCommand(
            "tenant-1",
            "admin",
            "user-1",
            "2026-12-14",
            "2026-12-14",
            AdjustmentType.LEAVE,
            "ANNUAL",
            null,
            BigDecimal.ONE,
            null,
            "APP_FORM",
            "rec-1",
            "op-1",
            "年假");
    assertThatThrownBy(() -> service.executeAutomationUpsertAdjustment(adjCmd))
        .isInstanceOf(AttendanceException.class)
        .hasMessageContaining("月结锁账");

    // Offboarding removes user from attendance groups and future rosters
    AttendanceGroupEntity group = new AttendanceGroupEntity();
    group.setId("grp-1");
    group.setWorkspace("TENANT:tenant-1");
    group.setName("研发弹性组");
    group.setMemberUserIdsJson("[\"user-1\",\"user-2\"]");
    when(repository.findGroups("TENANT:tenant-1")).thenReturn(List.of(group));
    when(repository.deleteFutureRosters("TENANT:tenant-1", "user-1", "2026-12-15")).thenReturn(12);

    var receipt =
        service.executeAutomationSyncMember(
            new AttendanceMemberSyncCommand(
                "tenant-1", "admin", "user-1", MemberSyncAction.REMOVE_FROM_ALL, null, "2026-12-15"));
    assertThat(receipt.removedFutureRosters()).isEqualTo(12);
    assertThat(group.getMemberUserIdsJson()).doesNotContain("user-1").contains("user-2");

    // Reminder dispatch sends notification to un-punched active member
    when(repository.findPeriodLock("TENANT:tenant-1", "2026-12")).thenReturn(Optional.empty());
    when(contacts.listActiveMembers("tenant-1"))
        .thenReturn(
            List.of(
                new MemberSnapshot(
                    "user-2", "张敏", null, null, null, null, "dept-rd", "研发部", null)));
    when(repository.findPunchesByDate("TENANT:tenant-1", "user-2", "2026-12-14"))
        .thenReturn(List.of());
    when(repository.findActiveAdjustmentsByUserDate("TENANT:tenant-1", "user-2", "2026-12-14"))
        .thenReturn(List.of());
    when(repository.findRoster("TENANT:tenant-1", "user-2", "2026-12-14"))
        .thenReturn(Optional.empty());
    when(calendars.listActiveCalendars("tenant-1")).thenReturn(List.of());

    var rem = service.dispatchReminders("2026-12-14");
    assertThat(rem.remindersSent()).isEqualTo(1);
    verify(notifications).deliver(any());

    // Cancel adjustment idempotency check
    AttendanceAdjustmentEntity existingAdj = new AttendanceAdjustmentEntity();
    existingAdj.setId("adj-1");
    existingAdj.setWorkspace("TENANT:tenant-1");
    existingAdj.setUserId("user-2");
    existingAdj.setWorkDate("2026-12-14");
    existingAdj.setAdjustmentType(AdjustmentType.LEAVE.name());
    existingAdj.setStatus("ACTIVE");
    existingAdj.setSourceId("leave-rec-1");
    when(repository.findAdjustmentsBySourceId("TENANT:tenant-1", "leave-rec-1"))
        .thenReturn(List.of(existingAdj));
    when(repository.findDailyLedger("TENANT:tenant-1", "user-2", "2026-12-14"))
        .thenReturn(Optional.of(new AttendanceDailyLedgerEntity()));
    var cancelReceipt =
        service.executeAutomationCancelAdjustment(
            new AttendanceCancelAdjustmentCommand(
                "tenant-1", "admin", null, "leave-rec-1", "员工销假"));
    assertThat(cancelReceipt.affectedDays()).isEqualTo(1);
    assertThat(existingAdj.getStatus()).isEqualTo("CANCELLED");

    // Lock period via automation port
    when(repository.findDailyLedgersByDateRange(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    var lockReceipt =
        service.executeAutomationLockPeriod(
            new AttendanceLockPeriodCommand("tenant-1", "admin", "2026-12", "sub-1"));
    assertThat(lockReceipt.status()).isEqualTo("LOCKED");
  }

  @Test
  void punchesAuditFiltersOutOfRangeAndTeamCsvNeutralizesFormulaInjection() {
    final AttendanceServiceImpl service =
        new AttendanceServiceImpl(
            repository,
            Clock.fixed(Instant.parse("2026-12-14T10:00:00Z"), SHANGHAI),
            calendars,
            contacts,
            notifications);

    when(contacts.listActiveMembers("tenant-1"))
        .thenReturn(
            List.of(
                new MemberSnapshot(
                    "user-1", "=HYPERLINK(\"http://evil\")", null, null, null, null, "dept-rd",
                    "+研发部", null)));
    when(repository.findGroups("TENANT:tenant-1")).thenReturn(List.of());

    AttendancePunchEntity normal = new AttendancePunchEntity();
    normal.setId("p-1");
    normal.setWorkspace("TENANT:tenant-1");
    normal.setUserId("user-1");
    normal.setWorkDate("2026-12-14");
    normal.setPunchType(PunchType.CHECK_IN.name());
    normal.setStatus(PunchResultStatus.NORMAL.name());
    normal.setPunchedAt(Instant.parse("2026-12-14T01:00:00Z"));
    normal.setFieldWork(false);
    normal.setMockDetected(false);

    AttendancePunchEntity outside = new AttendancePunchEntity();
    outside.setId("p-2");
    outside.setWorkspace("TENANT:tenant-1");
    outside.setUserId("user-1");
    outside.setWorkDate("2026-12-14");
    outside.setPunchType(PunchType.CHECK_OUT.name());
    outside.setStatus(PunchResultStatus.OUTSIDE_FIELD.name());
    outside.setPunchedAt(Instant.parse("2026-12-14T09:30:00Z"));
    outside.setFieldWork(true);
    outside.setFieldWorkReason("客户现场拜访");
    outside.setMockDetected(false);
    outside.setDeviceId("ios-device-01");

    when(repository.findPunchesByDateRange("TENANT:tenant-1", "2026-12-14", "2026-12-14"))
        .thenReturn(List.of(normal, outside));

    var allPunches = service.listPunchesAudit("2026-12-14", "2026-12-14", null, null, false, 0, 50);
    assertThat(allPunches.totalElements()).isEqualTo(2);
    assertThat(allPunches.content().get(0).id()).isEqualTo("p-2");

    var flaggedOnly = service.listPunchesAudit("2026-12-14", "2026-12-14", null, null, true, 0, 50);
    assertThat(flaggedOnly.totalElements()).isEqualTo(1);
    assertThat(flaggedOnly.content().get(0).deviceId()).isEqualTo("ios-device-01");

    when(repository.findDailyLedgersByDateRange("TENANT:tenant-1", "2026-12-01", "2026-12-31"))
        .thenReturn(List.of());
    String csv = service.exportTeamMonthlyCsv("2026-12", null, null);
    assertThat(csv).startsWith("\uFEFF月份,员工姓名");
    assertThat(csv).contains("'=HYPERLINK(");
    assertThat(csv).contains("'+研发部");
  }
}
