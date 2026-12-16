package org.simplepoint.plugin.attendance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.BatchRosterCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterAssignmentInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.SchedulingMode;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.entity.AttendanceAdjustmentEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceDailyLedgerEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePeriodLockEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceShiftEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;

/** Verifies monthly multi-shift rosters, batch saves, reminder dispatch, punch audit, and CSV export. */
class AttendanceRosterAndReminderExportTest {

  private static final String TENANT_ID = "tenant-roster";
  private static final String WORKSPACE = "TENANT:" + TENANT_ID;
  private static final String ADMIN_ID = "admin-1";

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

    setActor(ADMIN_ID, TENANT_ID, "dept-hq", true, "ALL", Set.of(), false);

    when(repository.saveRoster(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.saveDailyLedger(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.findPeriodLock(anyString(), anyString())).thenReturn(Optional.empty());
    when(repository.findGroups(anyString())).thenReturn(List.of());
    when(repository.findShifts(anyString())).thenReturn(List.of());
    when(repository.findRoster(anyString(), anyString(), anyString())).thenReturn(Optional.empty());
    when(repository.findRostersByDateRange(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(repository.findPunchesByDate(anyString(), anyString(), anyString())).thenReturn(List.of());
    when(repository.findActiveAdjustmentsByUserDate(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(repository.findDailyLedger(anyString(), anyString(), anyString()))
        .thenReturn(Optional.empty());
    when(calendars.listActiveCalendars(anyString())).thenReturn(List.of());
    when(contacts.listActiveMembers(anyString())).thenReturn(List.of());
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void monthlyRosterBuildsCalendarAndExplicitOverridesWithGroupAndOrgFilters() {
    final AttendanceServiceImpl service = newService("2026-02-15T02:00:00Z");

    AttendanceShiftEntity dayShift = shift("s-day", "DAY", "白班", "#1677ff");
    AttendanceShiftEntity nightShift = shift("s-night", "NIGHT", "夜班", "#722ed1");
    when(repository.findShifts(WORKSPACE)).thenReturn(List.of(dayShift, nightShift));

    AttendanceGroupEntity opsGroup = group("grp-ops", "运维班组", "s-day", false, "[\"dept-ops\"]", "[]", "[]");
    opsGroup.setWorkCalendarCode("CN_2026");
    AttendanceGroupEntity defaultGroup = group("grp-default", "标准组", "s-day", true, "[]", "[]", "[]");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(opsGroup, defaultGroup));

    when(calendars.listActiveCalendars(TENANT_ID))
        .thenReturn(
            List.of(
                new WorkCalendarSnapshot(
                    "CN_2026",
                    "中国法定日历",
                    Set.of("SATURDAY", "SUNDAY"),
                    List.of("2026-02-17"),
                    List.of("2026-02-14"))));

    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                new MemberSnapshot("u-ops", "陈运维", null, null, null, null, "dept-ops", "运维部", null),
                new MemberSnapshot("u-fin", null, "财务小李", null, null, null, "dept-fin", "财务部", null)));

    // Explicit overrides for u-ops:
    // 2026-02-16 (Monday) -> restDay=true
    // 2026-02-17 (Holiday) -> nightShift override
    // 2026-02-18 (Wednesday) -> unknown shiftId falls back to defaultShift
    AttendanceRosterEntity restOverride = roster("u-ops", "2026-02-16", null, true, "调休");
    AttendanceRosterEntity nightOverride = roster("u-ops", "2026-02-17", "s-night", false, "春节值班");
    AttendanceRosterEntity fallbackOverride = roster("u-ops", "2026-02-18", "deleted-shift", false, "回退测试");
    when(repository.findRostersByDateRange(WORKSPACE, "2026-02-01", "2026-02-28"))
        .thenReturn(List.of(restOverride, nightOverride, fallbackOverride));

    AttendancePeriodLockEntity locked = new AttendancePeriodLockEntity();
    locked.setYearMonth("2026-02");
    locked.setStatus(PeriodLockStatus.LOCKED.name());
    when(repository.findPeriodLock(WORKSPACE, "2026-02")).thenReturn(Optional.of(locked));

    // Filter by groupId=grp-ops returns only u-ops across 28 days of Feb 2026
    var rosterView = service.monthlyRoster("2026-02", null, "grp-ops");
    assertThat(rosterView.yearMonth()).isEqualTo("2026-02");
    assertThat(rosterView.dates()).hasSize(28);
    assertThat(rosterView.shifts()).hasSize(2);
    assertThat(rosterView.lockStatus()).isEqualTo(PeriodLockStatus.LOCKED);
    assertThat(rosterView.rows()).hasSize(1);

    var opsRow = rosterView.rows().get(0);
    assertThat(opsRow.userId()).isEqualTo("u-ops");
    assertThat(opsRow.userName()).isEqualTo("陈运维");
    assertThat(opsRow.groupId()).isEqualTo("grp-ops");

    // Feb 14 (Saturday makeup workday) -> default shift, not rest
    var feb14 = opsRow.days().get(13);
    assertThat(feb14.calendarDayType()).isEqualTo(DayType.MAKEUP_WORKDAY);
    assertThat(feb14.restDay()).isFalse();
    assertThat(feb14.shiftId()).isEqualTo("s-day");
    assertThat(feb14.explicitOverride()).isFalse();

    // Feb 15 (Sunday weekend) -> rest day
    var feb15 = opsRow.days().get(14);
    assertThat(feb15.calendarDayType()).isEqualTo(DayType.WEEKEND);
    assertThat(feb15.restDay()).isTrue();
    assertThat(feb15.shiftName()).isEqualTo("休");
    assertThat(feb15.shiftColor()).isEqualTo("#d9d9d9");

    // Feb 16 -> explicit rest override
    var feb16 = opsRow.days().get(15);
    assertThat(feb16.restDay()).isTrue();
    assertThat(feb16.explicitOverride()).isTrue();
    assertThat(feb16.remark()).isEqualTo("调休");

    // Feb 17 -> holiday overridden with night shift
    var feb17 = opsRow.days().get(16);
    assertThat(feb17.calendarDayType()).isEqualTo(DayType.HOLIDAY);
    assertThat(feb17.restDay()).isFalse();
    assertThat(feb17.shiftId()).isEqualTo("s-night");
    assertThat(feb17.shiftColor()).isEqualTo("#722ed1");
    assertThat(feb17.explicitOverride()).isTrue();

    // Feb 18 -> unknown shiftId falls back to defaultShift
    var feb18 = opsRow.days().get(17);
    assertThat(feb18.shiftId()).isEqualTo("s-day");
    assertThat(feb18.explicitOverride()).isTrue();

    // Leap year February produces 29 days, and directory exceptions gracefully fall back
    when(contacts.listActiveMembers(TENANT_ID)).thenThrow(new RuntimeException("directory down"));
    when(calendars.listActiveCalendars(TENANT_ID)).thenThrow(new RuntimeException("cal down"));
    var leapView = service.monthlyRoster("2024-02", null, null);
    assertThat(leapView.dates()).hasSize(29);
    assertThat(leapView.rows()).hasSize(1);
    assertThat(leapView.rows().get(0).userId()).isEqualTo(ADMIN_ID);
  }

  @Test
  void saveRostersBatchValidatesLimitsShiftExistencePeriodLockAndUpsertsExisting() {
    final AttendanceServiceImpl service = newService("2026-05-10T02:00:00Z");

    // Empty / null command
    assertThatThrownBy(() -> service.saveRostersBatch(null))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_ROSTER_EMPTY");
    assertThatThrownBy(() -> service.saveRostersBatch(new BatchRosterCommand("grp-1", List.of())))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_ROSTER_EMPTY");

    // Exceeding 2000 records
    List<RosterAssignmentInput> oversized = new ArrayList<>();
    for (int i = 0; i < 2001; i++) {
      oversized.add(new RosterAssignmentInput("u-" + i, "2026-05-10", null, true, null));
    }
    assertThatThrownBy(() -> service.saveRostersBatch(new BatchRosterCommand("grp-1", oversized)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_ROSTER_TOO_LARGE");

    // Missing userId or date
    assertThatThrownBy(
            () ->
                service.saveRostersBatch(
                    new BatchRosterCommand(
                        "grp-1", List.of(new RosterAssignmentInput("  ", "2026-05-10", null, true, null)))))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_ROSTER_INVALID");

    // Malformed date
    assertThatThrownBy(
            () ->
                service.saveRostersBatch(
                    new BatchRosterCommand(
                        "grp-1", List.of(new RosterAssignmentInput("u-1", "2026/05/10", null, true, null)))))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_DATE");

    // Nonexistent shift when restDay=false
    AttendanceShiftEntity validShift = shift("s-1", "S1", "早班", "#1677ff");
    when(repository.findShifts(WORKSPACE)).thenReturn(List.of(validShift));
    assertThatThrownBy(
            () ->
                service.saveRostersBatch(
                    new BatchRosterCommand(
                        "grp-1",
                        List.of(new RosterAssignmentInput("u-1", "2026-05-10", "no-such-shift", false, null)))))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_SHIFT_NOT_FOUND");

    // Cross-month batch rejected when second month is locked
    AttendancePeriodLockEntity juneLocked = new AttendancePeriodLockEntity();
    juneLocked.setYearMonth("2026-06");
    juneLocked.setStatus(PeriodLockStatus.LOCKED.name());
    when(repository.findPeriodLock(WORKSPACE, "2026-06")).thenReturn(Optional.of(juneLocked));
    assertThatThrownBy(
            () ->
                service.saveRostersBatch(
                    new BatchRosterCommand(
                        "grp-1",
                        List.of(
                            new RosterAssignmentInput("u-1", "2026-05-31", "s-1", false, "五月底"),
                            new RosterAssignmentInput("u-1", "2026-06-01", "s-1", false, "六月初")))))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_PERIOD_LOCKED");

    // Valid batch: updates existing roster and inserts new rest-day roster (clearing shiftId), settles both
    clearInvocations(repository);
    AttendanceRosterEntity existing = roster("u-1", "2026-05-11", "old-shift", false, "旧备注");
    existing.setId("roster-existing");
    when(repository.findRoster(WORKSPACE, "u-1", "2026-05-11")).thenReturn(Optional.of(existing));

    int savedCount =
        service.saveRostersBatch(
            new BatchRosterCommand(
                "grp-1",
                List.of(
                    new RosterAssignmentInput("u-1", "2026-05-11", "s-1", false, "改为早班"),
                    new RosterAssignmentInput("u-2", "2026-05-11", "s-1", true, "排班休息"))));
    assertThat(savedCount).isEqualTo(2);

    ArgumentCaptor<AttendanceRosterEntity> captor =
        ArgumentCaptor.forClass(AttendanceRosterEntity.class);
    verify(repository, times(2)).saveRoster(captor.capture());
    assertThat(captor.getAllValues().get(0).getId()).isEqualTo("roster-existing");
    assertThat(captor.getAllValues().get(0).getShiftId()).isEqualTo("s-1");
    assertThat(captor.getAllValues().get(1).isRestDay()).isTrue();
    assertThat(captor.getAllValues().get(1).getShiftId()).isNull();
    verify(repository, times(2)).saveDailyLedger(any());
  }

  @Test
  void dispatchRemindersEnforcesExclusionsRestDaysExcusesAndDeterministicDedupKeys() {
    // 2026-05-11 is a Monday
    final AttendanceServiceImpl service = newService("2026-05-11T09:00:00Z");

    AttendanceGroupEntity grp = group("grp-1", "研发组", null, true, "[]", "[]", "[\"u-excluded\"]");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(grp));

    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                member("u-excluded", "豁免高管", "dept-hq"),
                member("u-rest", "调休员工", "dept-hq"),
                member("u-leave", "请假员工", "dept-hq"),
                member("u-trip", "出差员工", "dept-hq"),
                member("u-no-in", "未打上班卡", "dept-hq"),
                member("u-no-out", "未打下班卡", "dept-hq"),
                member("u-complete", "已完卡", "dept-hq")));

    // u-rest has explicit roster restDay=true -> skipped
    when(repository.findRoster(WORKSPACE, "u-rest", "2026-05-11"))
        .thenReturn(Optional.of(roster("u-rest", "2026-05-11", null, true, "休")));

    // u-leave has active LEAVE -> excused
    AttendanceAdjustmentEntity leaveAdj = new AttendanceAdjustmentEntity();
    leaveAdj.setAdjustmentType(AdjustmentType.LEAVE.name());
    when(repository.findActiveAdjustmentsByUserDate(WORKSPACE, "u-leave", "2026-05-11"))
        .thenReturn(List.of(leaveAdj));

    // u-trip has active BUSINESS_TRIP -> excused
    AttendanceAdjustmentEntity tripAdj = new AttendanceAdjustmentEntity();
    tripAdj.setAdjustmentType(AdjustmentType.BUSINESS_TRIP.name());
    when(repository.findActiveAdjustmentsByUserDate(WORKSPACE, "u-trip", "2026-05-11"))
        .thenReturn(List.of(tripAdj));

    // u-no-in has active OVERTIME (NOT excused) and zero punches -> sends :IN reminder (HIGH)
    AttendanceAdjustmentEntity otAdj = new AttendanceAdjustmentEntity();
    otAdj.setAdjustmentType(AdjustmentType.OVERTIME.name());
    when(repository.findActiveAdjustmentsByUserDate(WORKSPACE, "u-no-in", "2026-05-11"))
        .thenReturn(List.of(otAdj));

    // u-no-out has CHECK_IN only -> sends :OUT reminder (NORMAL)
    AttendancePunchEntity onlyIn =
        punch(
            "p-in",
            "u-no-out",
            "2026-05-11",
            PunchType.CHECK_IN,
            PunchResultStatus.NORMAL,
            "2026-05-11T01:00:00Z",
            false,
            false);
    when(repository.findPunchesByDate(WORKSPACE, "u-no-out", "2026-05-11"))
        .thenReturn(List.of(onlyIn));

    // u-complete has both CHECK_IN and CHECK_OUT -> sends nothing
    AttendancePunchEntity completeIn =
        punch(
            "p-c1",
            "u-complete",
            "2026-05-11",
            PunchType.CHECK_IN,
            PunchResultStatus.NORMAL,
            "2026-05-11T01:00:00Z",
            false,
            false);
    AttendancePunchEntity completeOut =
        punch(
            "p-c2",
            "u-complete",
            "2026-05-11",
            PunchType.CHECK_OUT,
            PunchResultStatus.NORMAL,
            "2026-05-11T10:05:00Z",
            false,
            false);
    when(repository.findPunchesByDate(WORKSPACE, "u-complete", "2026-05-11"))
        .thenReturn(List.of(completeIn, completeOut));

    var result = service.dispatchReminders(null);
    assertThat(result.workDate()).isEqualTo("2026-05-11");
    // 7 members - 1 excluded = 6 checked
    assertThat(result.checkedUsers()).isEqualTo(6);
    assertThat(result.remindersSent()).isEqualTo(2);

    ArgumentCaptor<NotificationDeliveryCommand> cmdCaptor =
        ArgumentCaptor.forClass(NotificationDeliveryCommand.class);
    verify(notifications, times(2)).deliver(cmdCaptor.capture());

    NotificationDeliveryCommand inReminder = cmdCaptor.getAllValues().get(0);
    assertThat(inReminder.targetUserId()).isEqualTo("u-no-in");
    assertThat(inReminder.externalKey())
        .isEqualTo("attendance-reminder:" + WORKSPACE + ":2026-05-11:u-no-in:IN");
    assertThat(inReminder.priority()).isEqualTo(NotificationPriority.HIGH);

    NotificationDeliveryCommand outReminder = cmdCaptor.getAllValues().get(1);
    assertThat(outReminder.targetUserId()).isEqualTo("u-no-out");
    assertThat(outReminder.externalKey())
        .isEqualTo("attendance-reminder:" + WORKSPACE + ":2026-05-11:u-no-out:OUT");
    assertThat(outReminder.priority()).isEqualTo(NotificationPriority.NORMAL);

    // Weekend date skips all notifications
    var weekendRes = service.dispatchReminders("2026-05-16");
    assertThat(weekendRes.checkedUsers()).isEqualTo(6);
    assertThat(weekendRes.remindersSent()).isEqualTo(0);

    // Null NotificationDeliveryService counts checkedUsers safely without throwing
    AttendanceServiceImpl noNotifyService =
        new AttendanceServiceImpl(
            repository,
            Clock.fixed(Instant.parse("2026-05-11T09:00:00Z"), ZoneOffset.UTC),
            calendars,
            contacts,
            null);
    when(contacts.listActiveMembers(TENANT_ID)).thenReturn(List.of());
    var fallbackRes = noNotifyService.dispatchReminders("2026-05-11");
    assertThat(fallbackRes.checkedUsers()).isEqualTo(1);
    assertThat(fallbackRes.remindersSent()).isEqualTo(0);
    verify(notifications, times(2)).deliver(any());
  }

  @Test
  void listPunchesAuditValidatesRangeAppliesFiltersSortingAndPaginationBounds() {
    final AttendanceServiceImpl service = newService("2026-05-15T10:00:00Z");

    // End before start -> 400
    assertThatThrownBy(
            () -> service.listPunchesAudit("2026-05-15", "2026-05-10", null, null, false, 0, 50))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_RANGE");

    // Span > 62 days -> 400
    assertThatThrownBy(
            () -> service.listPunchesAudit("2026-01-01", "2026-05-01", null, null, false, 0, 50))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_RANGE");

    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                member("u-1", "张三", "dept-a"),
                member("u-2", "李四", "dept-b")));
    AttendanceGroupEntity grp = group("grp-1", "总部", null, true, "[]", "[]", "[]");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(grp));

    // Same timestamp tie-break on id desc, plus suspected mock and fieldWork filtering
    AttendancePunchEntity p1 =
        punch(
            "p-01",
            "u-1",
            "2026-05-15",
            PunchType.CHECK_IN,
            PunchResultStatus.NORMAL,
            "2026-05-15T01:00:00Z",
            false,
            false);
    AttendancePunchEntity p2 =
        punch(
            "p-02",
            "u-1",
            "2026-05-15",
            PunchType.CHECK_OUT,
            PunchResultStatus.SUSPECTED_MOCK,
            "2026-05-15T09:00:00Z",
            false,
            true);
    p2.setCoordinateSystem(CoordinateSystem.WGS84.name());
    AttendancePunchEntity p3 =
        punch(
            "p-03",
            "u-2",
            "2026-05-15",
            PunchType.CHECK_IN,
            PunchResultStatus.OUTSIDE_FIELD,
            "2026-05-15T09:00:00Z",
            true,
            false);
    when(repository.findPunchesByDateRange(WORKSPACE, "2026-05-09", "2026-05-15"))
        .thenReturn(List.of(p1, p2, p3));

    // Default dates (2026-05-09 .. 2026-05-15), negative page -> 0, size > 500 -> 500
    var allPage = service.listPunchesAudit(null, null, null, null, false, -3, 999);
    assertThat(allPage.page()).isEqualTo(0);
    assertThat(allPage.size()).isEqualTo(500);
    assertThat(allPage.totalElements()).isEqualTo(3);
    // Ordered by punchedAt desc, then id desc -> p-03, p-02, p-01
    assertThat(allPage.content().stream().map(v -> v.id()).toList())
        .containsExactly("p-03", "p-02", "p-01");
    assertThat(allPage.content().get(1).coordinateSystem()).isEqualTo(CoordinateSystem.WGS84);
    assertThat(allPage.content().get(1).groupName()).isEqualTo("总部");

    // Out-of-range filter excludes p-01, retains p-03 (fieldWork) and p-02 (mockDetected)
    var flagged = service.listPunchesAudit(null, null, null, null, true, 0, 1);
    assertThat(flagged.totalElements()).isEqualTo(2);
    assertThat(flagged.content()).hasSize(1);
    assertThat(flagged.content().get(0).id()).isEqualTo("p-03");

    // Out-of-bounds page returns empty content with preserved totalElements
    var emptyPage = service.listPunchesAudit(null, null, "u-1", null, false, 10, 0);
    assertThat(emptyPage.size()).isEqualTo(50);
    assertThat(emptyPage.totalElements()).isEqualTo(2);
    assertThat(emptyPage.content()).isEmpty();

    // Org filter restricts to dept-b (u-2)
    var secondDeptPage = service.listPunchesAudit(null, null, null, "dept-b", false, 0, 50);
    assertThat(secondDeptPage.totalElements()).isEqualTo(1);
    assertThat(secondDeptPage.content().get(0).userId()).isEqualTo("u-2");
  }

  @Test
  void csvExportEscapesAllFormulaPrefixesQuotesSpecialCharsAndRespectsKeywordFilter() {
    // Unit-check every formula-injection trigger and RFC-4180 escaping in csvCell
    assertThat(AttendanceReminderAndExportSupport.csvCell(null)).isEmpty();
    assertThat(AttendanceReminderAndExportSupport.csvCell("")).isEmpty();
    assertThat(AttendanceReminderAndExportSupport.csvCell("=CMD()")).isEqualTo("'=CMD()");
    assertThat(AttendanceReminderAndExportSupport.csvCell("+1+2")).isEqualTo("'+1+2");
    assertThat(AttendanceReminderAndExportSupport.csvCell("-SUM(A1)")).isEqualTo("'-SUM(A1)");
    assertThat(AttendanceReminderAndExportSupport.csvCell("@risk")).isEqualTo("'@risk");
    assertThat(AttendanceReminderAndExportSupport.csvCell("\tTab")).isEqualTo("'\tTab");
    assertThat(AttendanceReminderAndExportSupport.csvCell("\rCR")).isEqualTo("\"\'\rCR\"");
    assertThat(AttendanceReminderAndExportSupport.csvCell("A, \"B\"\nC"))
        .isEqualTo("\"A, \"\"B\"\"\nC\"");
    assertThat(AttendanceReminderAndExportSupport.csvCell("普通姓名")).isEqualTo("普通姓名");

    final AttendanceServiceImpl service = newService("2026-05-20T02:00:00Z");
    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                new MemberSnapshot("u-1", "-恶意\"注入\",甲", null, null, null, null, "dept-a", "@财务,组", null),
                new MemberSnapshot("u-2", "普通员工", null, null, null, null, "dept-b", "研发部", null)));

    AttendanceDailyLedgerEntity ledger = new AttendanceDailyLedgerEntity();
    ledger.setUserId("u-1");
    ledger.setWorkDate("2026-05-11");
    ledger.setDayType(DayType.WORKDAY.name());
    ledger.setStatus(DailyStatus.NORMAL.name());
    ledger.setWorkMinutes(480);
    ledger.setOvertimeMinutes(90);
    ledger.setLeaveDays(BigDecimal.ZERO);
    ledger.setTripDays(BigDecimal.ZERO);
    when(repository.findDailyLedgersByDateRange(WORKSPACE, "2026-05-01", "2026-05-31"))
        .thenReturn(List.of(ledger));

    String csv = service.exportTeamMonthlyCsv("2026-05", null, "财务");
    assertThat(csv).startsWith("\uFEFF月份,员工姓名,部门,考勤组");
    assertThat(csv).contains("\"'-恶意\"\"注入\"\",甲\"");
    assertThat(csv).contains("\"'@财务,组\"");
    assertThat(csv).contains(",8.00,1.50,0\r\n");
    assertThat(csv).doesNotContain("普通员工");
    verify(notifications, never()).deliver(any());
  }

  private AttendanceServiceImpl newService(final String instantIso) {
    return new AttendanceServiceImpl(
        repository,
        Clock.fixed(Instant.parse(instantIso), ZoneOffset.UTC),
        calendars,
        contacts,
        notifications);
  }

  private static void setActor(
      final String userId,
      final String tenantId,
      final String orgId,
      final boolean admin,
      final String dataScopeType,
      final Set<String> deptIds,
      final boolean includeSelf) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(admin);
    ctx.setDataScopeType(dataScopeType);
    ctx.setDeptIds(deptIds);
    ctx.setDataScopeIncludeSelf(includeSelf);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-Org-Dept-Id", orgId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static AttendanceShiftEntity shift(
      final String id, final String code, final String name, final String color) {
    AttendanceShiftEntity entity = new AttendanceShiftEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setCode(code);
    entity.setName(name);
    entity.setShiftType(ShiftType.FIXED.name());
    entity.setStartTime("09:00");
    entity.setEndTime("18:00");
    entity.setBreakMinutes(60);
    entity.setStandardWorkMinutes(480);
    entity.setGraceMinutes(5);
    entity.setColor(color);
    entity.setEnabled(true);
    return entity;
  }

  private static AttendanceGroupEntity group(
      final String id,
      final String name,
      final String defaultShiftId,
      final boolean defaultGroup,
      final String deptIdsJson,
      final String memberIdsJson,
      final String excludedIdsJson) {
    AttendanceGroupEntity entity = new AttendanceGroupEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setName(name);
    entity.setTimeZone("Asia/Shanghai");
    entity.setShiftStartTime("09:00");
    entity.setShiftEndTime("18:00");
    entity.setGraceMinutes(5);
    entity.setDefaultShiftId(defaultShiftId);
    entity.setSchedulingMode(SchedulingMode.ROSTER.name());
    entity.setGeofencesJson("[]");
    entity.setWifiWhitelistJson("[]");
    entity.setDepartmentIdsJson(deptIdsJson);
    entity.setMemberUserIdsJson(memberIdsJson);
    entity.setExcludedUserIdsJson(excludedIdsJson);
    entity.setDefaultGroup(defaultGroup);
    return entity;
  }

  private static AttendanceRosterEntity roster(
      final String userId,
      final String workDate,
      final String shiftId,
      final boolean restDay,
      final String remark) {
    AttendanceRosterEntity entity = new AttendanceRosterEntity();
    entity.setWorkspace(WORKSPACE);
    entity.setUserId(userId);
    entity.setWorkDate(workDate);
    entity.setShiftId(shiftId);
    entity.setRestDay(restDay);
    entity.setRemark(remark);
    return entity;
  }

  private static MemberSnapshot member(final String userId, final String name, final String orgId) {
    return new MemberSnapshot(userId, name, null, null, null, null, orgId, "部门-" + orgId, null);
  }

  private static AttendancePunchEntity punch(
      final String id,
      final String userId,
      final String workDate,
      final PunchType type,
      final PunchResultStatus status,
      final String punchedAtIso,
      final boolean fieldWork,
      final boolean mockDetected) {
    AttendancePunchEntity entity = new AttendancePunchEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setUserId(userId);
    entity.setGroupId("grp-1");
    entity.setWorkDate(workDate);
    entity.setPunchType(type.name());
    entity.setStatus(status.name());
    entity.setPunchedAt(Instant.parse(punchedAtIso));
    entity.setFieldWork(fieldWork);
    entity.setMockDetected(mockDetected);
    return entity;
  }
}
