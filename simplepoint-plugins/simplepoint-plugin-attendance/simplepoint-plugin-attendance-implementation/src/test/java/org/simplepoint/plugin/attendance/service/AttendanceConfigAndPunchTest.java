package org.simplepoint.plugin.attendance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.GeofenceSite;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.SchedulingMode;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.WifiWhitelistEntry;
import org.simplepoint.plugin.attendance.api.GeoCoordinateNormalizer;
import org.simplepoint.plugin.attendance.api.entity.AttendanceDailyLedgerEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePeriodLockEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceShiftEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;

/** Verifies shift/group CRUD validation, deletion guards, group resolution, punch policies, and geo utils. */
class AttendanceConfigAndPunchTest {

  private static final String TENANT_ID = "tenant-alpha";
  private static final String WORKSPACE = "TENANT:" + TENANT_ID;
  private static final String USER_ID = "user-01";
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

    setTenantActor(USER_ID, TENANT_ID, "dept-eng", true, Set.of());

    when(repository.saveShift(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.saveGroup(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.savePunch(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.saveDailyLedger(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.findPeriodLock(anyString(), anyString())).thenReturn(Optional.empty());
    when(repository.findShifts(anyString())).thenReturn(List.of());
    when(repository.findGroups(anyString())).thenReturn(List.of());
    when(repository.findRoster(anyString(), anyString(), anyString())).thenReturn(Optional.empty());
    when(repository.findPunchesByDate(anyString(), anyString(), anyString())).thenReturn(List.of());
    when(repository.findActiveAdjustmentsByUserDate(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(repository.findDailyLedger(anyString(), anyString(), anyString()))
        .thenReturn(Optional.empty());
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void saveShiftValidatesNormalizesClampsAndDetectsCodeConflict() {
    final AttendanceServiceImpl service = newService("2026-05-10T01:00:00Z");

    assertThatThrownBy(() -> service.saveShift(null))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_SHIFT_INVALID");
    assertThatThrownBy(
            () ->
                service.saveShift(
                    new ShiftInput(
                        null, "   ", "白班", ShiftType.FIXED, "09:00", "18:00", null, null, null,
                        null, null, null, null, null, null, null)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_SHIFT_INVALID");

    // Overnight shift detected automatically when end <= start, with clamped values
    when(repository.findShiftByCode(WORKSPACE, "NIGHT_A")).thenReturn(Optional.empty());
    var night =
        service.saveShift(
            new ShiftInput(
                null,
                " night_a ",
                " 夜班A ",
                ShiftType.FIXED,
                "22:00",
                "06:00",
                false,
                "02:00",
                "02:30",
                999,
                0,
                -10,
                500,
                600,
                null,
                null));
    assertThat(night.code()).isEqualTo("NIGHT_A");
    assertThat(night.name()).isEqualTo("夜班A");
    assertThat(night.crossDay()).isTrue();
    assertThat(night.breakMinutes()).isEqualTo(240);
    // 8h span (480m) - 240m break = 240m standard work
    assertThat(night.standardWorkMinutes()).isEqualTo(240);
    assertThat(night.graceMinutes()).isEqualTo(0);
    assertThat(night.earlyGraceMinutes()).isEqualTo(120);
    assertThat(night.flexMinutes()).isEqualTo(240);
    assertThat(night.color()).isEqualTo("#1677ff");
    assertThat(night.enabled()).isTrue();

    // Conflicting code on another shift id -> 409
    AttendanceShiftEntity existing = new AttendanceShiftEntity();
    existing.setId("shift-existing");
    existing.setWorkspace(WORKSPACE);
    existing.setCode("NIGHT_A");
    existing.setName("已有夜班");
    existing.setShiftType("OVERNIGHT");
    when(repository.findShiftByCode(WORKSPACE, "NIGHT_A")).thenReturn(Optional.of(existing));

    assertThatThrownBy(
            () ->
                service.saveShift(
                    new ShiftInput(
                        null, "night_a", "重复编码", ShiftType.OVERNIGHT, "22:00", "06:00", true,
                        null, null, 0, 480, 5, 0, 0, "#722ed1", true)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).httpStatus())
        .isEqualTo(409);

    // Updating same shift id with its own code succeeds and caps standardWorkMinutes at 1440
    when(repository.findShift(WORKSPACE, "shift-existing")).thenReturn(Optional.of(existing));
    var updated =
        service.saveShift(
            new ShiftInput(
                "shift-existing",
                "NIGHT_A",
                "更新夜班",
                ShiftType.OVERNIGHT,
                "22:00",
                "06:00",
                true,
                null,
                null,
                0,
                5000,
                15,
                10,
                0,
                "#531dab",
                false));
    assertThat(updated.id()).isEqualTo("shift-existing");
    assertThat(updated.name()).isEqualTo("更新夜班");
    assertThat(updated.standardWorkMinutes()).isEqualTo(1440);
    assertThat(updated.enabled()).isFalse();
  }

  @Test
  void deleteShiftRejectsNotFoundAndInUseAndDeletesUnused() {
    final AttendanceServiceImpl service = newService("2026-05-10T01:00:00Z");

    when(repository.findShift(WORKSPACE, "missing")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.deleteShift("missing"))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).httpStatus())
        .isEqualTo(404);

    AttendanceShiftEntity shift = new AttendanceShiftEntity();
    shift.setId("shift-1");
    shift.setWorkspace(WORKSPACE);
    when(repository.findShift(WORKSPACE, "shift-1")).thenReturn(Optional.of(shift));

    AttendanceGroupEntity referencingGroup = new AttendanceGroupEntity();
    referencingGroup.setId("grp-1");
    referencingGroup.setDefaultShiftId("shift-1");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(referencingGroup));

    assertThatThrownBy(() -> service.deleteShift("shift-1"))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_SHIFT_IN_USE");
    verify(repository, never()).deleteShift(any());

    // Once unreferenced, deletion succeeds
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of());
    service.deleteShift("shift-1");
    verify(repository).deleteShift(shift);
  }

  @Test
  void saveGroupValidatesGeofencesWifisLinkedShiftAndDemotesPreviousDefault() {
    final AttendanceServiceImpl service = newService("2026-05-10T01:00:00Z");

    assertThatThrownBy(() -> service.saveGroup(null))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_GROUP_INVALID");

    // Nonexistent defaultShiftId rejected
    when(repository.findShift(WORKSPACE, "bad-shift")).thenReturn(Optional.empty());
    assertThatThrownBy(
            () ->
                service.saveGroup(
                    new AttendanceGroupInput(
                        null, "测试组", "Asia/Shanghai", null, null, 5, true, false, true, List.of(),
                        List.of(), null, "bad-shift", SchedulingMode.FIXED, List.of(), List.of(),
                        List.of(), false, 10, 15)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_SHIFT_NOT_FOUND");

    // Too many geofence sites (>20) rejected
    List<GeofenceSite> tooManySites = new ArrayList<>();
    for (int i = 0; i < 21; i++) {
      tooManySites.add(new GeofenceSite("s" + i, "Site " + i, 39.9, 116.4, 100, CoordinateSystem.GCJ02));
    }
    assertThatThrownBy(
            () ->
                service.saveGroup(
                    new AttendanceGroupInput(
                        null, "超限围栏组", "Asia/Shanghai", "09:00", "18:00", 5, true, false, true,
                        tooManySites, List.of())))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_TOO_MANY_SITES");

    // Invalid geofence radius (<50) rejected
    assertThatThrownBy(
            () ->
                service.saveGroup(
                    new AttendanceGroupInput(
                        null, "小半径组", "Asia/Shanghai", "09:00", "18:00", 5, true, false, true,
                        List.of(new GeofenceSite("s1", "总部", 39.9, 116.4, 20, CoordinateSystem.GCJ02)),
                        List.of())))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_SITE");

    // Invalid geofence latitude (>90) rejected
    assertThatThrownBy(
            () ->
                service.saveGroup(
                    new AttendanceGroupInput(
                        null, "非法纬度组", "Asia/Shanghai", "09:00", "18:00", 5, true, false, true,
                        List.of(new GeofenceSite("s1", "总部", 95.0, 116.4, 100, CoordinateSystem.GCJ02)),
                        List.of())))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_SITE");

    // Valid save inherits linked shift times, sanitizes lists, defaults invalid TZ, demotes old default
    AttendanceShiftEntity linkedShift = new AttendanceShiftEntity();
    linkedShift.setId("shift-flex");
    linkedShift.setCode("FLEX");
    linkedShift.setName("弹性班");
    linkedShift.setShiftType(ShiftType.FLEXIBLE.name());
    linkedShift.setStartTime("10:00");
    linkedShift.setEndTime("19:00");
    linkedShift.setBreakMinutes(60);
    linkedShift.setStandardWorkMinutes(480);
    linkedShift.setColor("#1677ff");
    linkedShift.setEnabled(true);
    when(repository.findShift(WORKSPACE, "shift-flex")).thenReturn(Optional.of(linkedShift));

    AttendanceGroupEntity oldDefault = new AttendanceGroupEntity();
    oldDefault.setId("grp-old");
    oldDefault.setWorkspace(WORKSPACE);
    oldDefault.setName("旧默认组");
    oldDefault.setDefaultGroup(true);
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(oldDefault));

    String oversizedId = "x".repeat(70);
    var saved =
        service.saveGroup(
            new AttendanceGroupInput(
                null,
                "研发新默认组",
                "Invalid/Timezone",
                null,
                null,
                200,
                true,
                true,
                true,
                List.of(new GeofenceSite(null, null, 39.9, 116.4, 200, null)),
                List.of(
                    new WifiWhitelistEntry(null, "  ABCDEF1234  "),
                    new WifiWhitelistEntry("Ignored", "   ")),
                "CN_STD",
                "shift-flex",
                SchedulingMode.ROSTER,
                List.of("dept-1", "dept-1", " ", oversizedId),
                List.of("u1", "u2", "u1"),
                List.of("u9"),
                true,
                300,
                -5));

    assertThat(oldDefault.isDefaultGroup()).isFalse();
    verify(repository).saveGroup(oldDefault);
    assertThat(saved.timeZone()).isEqualTo("Asia/Shanghai");
    assertThat(saved.shiftStartTime()).isEqualTo("10:00");
    assertThat(saved.shiftEndTime()).isEqualTo("19:00");
    assertThat(saved.graceMinutes()).isEqualTo(120);
    assertThat(saved.geofences()).hasSize(1);
    assertThat(saved.geofences().get(0).name()).isEqualTo("办公地点");
    assertThat(saved.geofences().get(0).coordinateSystem()).isEqualTo(CoordinateSystem.GCJ02);
    assertThat(saved.wifiWhitelist()).hasSize(1);
    assertThat(saved.wifiWhitelist().get(0).ssid()).isEqualTo("Corporate Wi-Fi");
    assertThat(saved.wifiWhitelist().get(0).bssidHash()).isEqualTo("abcdef1234");
    assertThat(saved.departmentIds()).containsExactly("dept-1");
    assertThat(saved.memberUserIds()).containsExactly("u1", "u2");
    assertThat(saved.excludedUserIds()).containsExactly("u9");
    assertThat(saved.defaultGroup()).isTrue();
    assertThat(saved.reminderBeforeMinutes()).isEqualTo(120);
    assertThat(saved.reminderAfterMinutes()).isEqualTo(0);

    // Delete group: 404 for unknown, succeeds for existing
    when(repository.findGroup(WORKSPACE, "missing-grp")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.deleteGroup("missing-grp"))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).httpStatus())
        .isEqualTo(404);

    when(repository.findGroup(WORKSPACE, "grp-old")).thenReturn(Optional.of(oldDefault));
    service.deleteGroup("grp-old");
    verify(repository).deleteGroup(oldDefault);
  }

  @Test
  void groupResolutionHonorsMemberOverDepartmentOverDefaultAndExclusions() {
    AttendanceGroupEntity defaultGrp = groupEntity("grp-default", "默认组", true, "[]", "[]", "[]");
    AttendanceGroupEntity deptGrp =
        groupEntity("grp-dept", "研发部门组", false, "[\"dept-eng\"]", "[]", "[\"u-excluded\"]");
    AttendanceGroupEntity memberGrp =
        groupEntity("grp-member", "高管组", false, "[]", "[\"u-vip\",\"u-excluded\"]", "[\"u-excluded\"]");

    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(defaultGrp, deptGrp, memberGrp));
    when(contacts.findActiveMember(TENANT_ID, "u-dept-lookup"))
        .thenReturn(
            Optional.of(
                new MemberSnapshot(
                    "u-dept-lookup", "林工", null, null, null, null, "dept-eng", "研发部", null)));

    final AttendanceServiceImpl service = newService("2026-05-10T01:00:00Z");

    // 1. Explicit member wins over department
    setTenantActor("u-vip", TENANT_ID, "dept-eng", false, Set.of());
    assertThat(service.today().group().id()).isEqualTo("grp-member");

    // 2. Excluded from member & dept groups falls through to default group
    setTenantActor("u-excluded", TENANT_ID, "dept-eng", false, Set.of());
    assertThat(service.today().group().id()).isEqualTo("grp-default");

    // 3. No X-Org-Dept-Id header triggers ContactsDirectory fallback -> matches dept group
    setTenantActor("u-dept-lookup", TENANT_ID, null, false, Set.of());
    assertThat(service.today().group().id()).isEqualTo("grp-dept");

    // 4. Unmatched user falls back to default group
    setTenantActor("u-other", TENANT_ID, "dept-sales", false, Set.of());
    assertThat(service.today().group().id()).isEqualTo("grp-default");
  }

  @Test
  void punchValidatesIdempotencyCoordinatesMockFieldWorkAndOvernightCheckoutAttribution() {
    // 2026-05-01 06:10 Asia/Shanghai = 2026-04-30T22:10:00Z
    final AttendanceServiceImpl service = newService("2026-04-30T22:10:00Z");

    // Invalid command / idempotency key
    assertThatThrownBy(() -> service.punch(null))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_COMMAND");
    assertThatThrownBy(() -> service.punch(basicPunch("   ", null, PunchType.CHECK_IN)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_IDEMPOTENCY_REQUIRED");
    assertThatThrownBy(() -> service.punch(basicPunch("k".repeat(129), null, PunchType.CHECK_IN)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_IDEMPOTENCY_REQUIRED");

    // Duplicate idempotencyKey returns existing punch without re-persisting
    AttendancePunchEntity prevPunch = new AttendancePunchEntity();
    prevPunch.setId("punch-existing");
    prevPunch.setWorkDate("2026-05-01");
    prevPunch.setPunchType(PunchType.CHECK_IN.name());
    prevPunch.setStatus(PunchResultStatus.NORMAL.name());
    prevPunch.setPunchedAt(Instant.parse("2026-04-30T22:00:00Z"));
    when(repository.findPunchByIdempotencyKey(WORKSPACE, USER_ID, "idem-dup"))
        .thenReturn(Optional.of(prevPunch));

    var idempotent = service.punch(basicPunch("idem-dup", "n-1", PunchType.CHECK_IN));
    assertThat(idempotent.id()).isEqualTo("punch-existing");
    verify(repository, never()).savePunch(any());

    when(repository.findPunchByIdempotencyKey(eq(WORKSPACE), eq(USER_ID), anyString()))
        .thenReturn(Optional.empty());
    when(repository.existsByNonce(eq(WORKSPACE), eq(USER_ID), anyString())).thenReturn(false);

    // Invalid coordinates (missing longitude, NaN, missing CRS)
    assertThatThrownBy(
            () ->
                service.punch(
                    new PunchCommand(
                        "idem-coord-1", null, PunchType.CHECK_IN, 39.9, null, 10.0,
                        CoordinateSystem.WGS84, null, null, null, null, false, false, null, null,
                        "dev")))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_COORDINATES");
    assertThatThrownBy(
            () ->
                service.punch(
                    new PunchCommand(
                        "idem-coord-2", null, PunchType.CHECK_IN, Double.NaN, 116.4, 10.0,
                        CoordinateSystem.WGS84, null, null, null, null, false, false, null, null,
                        "dev")))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_COORDINATES");
    assertThatThrownBy(
            () ->
                service.punch(
                    new PunchCommand(
                        "idem-coord-3", null, PunchType.CHECK_IN, 39.9, 116.4, 10.0, null, null,
                        null, null, null, false, false, null, null, "dev")))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_CRS_REQUIRED");

    // Mock location when rejectMockLocation=false records SUSPECTED_MOCK instead of throwing
    AttendanceGroupEntity lenientGroup = groupEntity("grp-lenient", "宽松组", true, "[]", "[]", "[]");
    lenientGroup.setRejectMockLocation(false);
    lenientGroup.setAllowFieldWork(false);
    lenientGroup.setGeofencesJson(
        "[{\"siteId\":\"s1\",\"name\":\"北京\",\"latitude\":39.9,\"longitude\":116.4,\"radiusMeters\":100,\"coordinateSystem\":\"GCJ02\"}]");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(lenientGroup));

    var mockPunch =
        service.punch(
            new PunchCommand(
                "idem-mock", null, PunchType.CHECK_IN, 31.2, 121.5, 10.0, CoordinateSystem.GCJ02,
                null, null, null, null, true, false, null, null, "dev"));
    assertThat(mockPunch.status()).isEqualTo(PunchResultStatus.SUSPECTED_MOCK);

    // Outside geofence when allowFieldWork=false rejected
    assertThatThrownBy(
            () ->
                service.punch(
                    new PunchCommand(
                        "idem-nofield", null, PunchType.CHECK_IN, 31.2, 121.5, 10.0,
                        CoordinateSystem.GCJ02, null, null, null, null, false, true, "拜访",
                        "photo-1", "dev")))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_OUTSIDE_GEOFENCE");

    // Field work missing reason or required photo rejected
    lenientGroup.setAllowFieldWork(true);
    lenientGroup.setRequireFieldWorkPhoto(true);
    assertThatThrownBy(
            () ->
                service.punch(
                    new PunchCommand(
                        "idem-noreason", null, PunchType.CHECK_IN, 31.2, 121.5, 10.0,
                        CoordinateSystem.GCJ02, null, null, null, null, false, true, "  ",
                        "photo-1", "dev")))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_FIELD_REASON_REQUIRED");
    assertThatThrownBy(
            () ->
                service.punch(
                    new PunchCommand(
                        "idem-nophoto", null, PunchType.CHECK_IN, 31.2, 121.5, 10.0,
                        CoordinateSystem.GCJ02, null, null, null, null, false, true, "客户现场",
                        null, "dev")))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_FIELD_PHOTO_REQUIRED");

    // Overnight shift early-morning CHECK_OUT (06:10 on May 1) attributes to yesterday (Apr 30)
    AttendanceShiftEntity nightShift = new AttendanceShiftEntity();
    nightShift.setId("shift-night");
    nightShift.setCode("NIGHT");
    nightShift.setName("夜班");
    nightShift.setShiftType(ShiftType.OVERNIGHT.name());
    nightShift.setStartTime("22:00");
    nightShift.setEndTime("06:00");
    nightShift.setCrossDay(true);
    nightShift.setBreakMinutes(0);
    nightShift.setStandardWorkMinutes(480);
    nightShift.setGraceMinutes(10);
    nightShift.setColor("#722ed1");
    nightShift.setEnabled(true);
    when(repository.findShifts(WORKSPACE)).thenReturn(List.of(nightShift));

    AttendanceRosterEntity yesterdayRoster = new AttendanceRosterEntity();
    yesterdayRoster.setUserId(USER_ID);
    yesterdayRoster.setWorkDate("2026-04-30");
    yesterdayRoster.setShiftId("shift-night");
    yesterdayRoster.setRestDay(false);
    when(repository.findRoster(WORKSPACE, USER_ID, "2026-04-30"))
        .thenReturn(Optional.of(yesterdayRoster));

    lenientGroup.setGeofencesJson("[]");
    lenientGroup.setWifiWhitelistJson("[]");
    var nightOut = service.punch(basicPunch("idem-night-out", "nonce-n1", PunchType.CHECK_OUT));
    assertThat(nightOut.workDate()).isEqualTo("2026-04-30");
    assertThat(nightOut.status()).isEqualTo(PunchResultStatus.NORMAL);

    // And if April is locked, May 1 06:10 overnight checkout is rejected because workDate is 2026-04-30
    AttendancePeriodLockEntity aprilLocked = new AttendancePeriodLockEntity();
    aprilLocked.setYearMonth("2026-04");
    aprilLocked.setStatus(PeriodLockStatus.LOCKED.name());
    when(repository.findPeriodLock(WORKSPACE, "2026-04")).thenReturn(Optional.of(aprilLocked));

    assertThatThrownBy(
            () -> service.punch(basicPunch("idem-night-locked", "nonce-n2", PunchType.CHECK_OUT)))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_PERIOD_LOCKED");
  }

  @Test
  void todayServerTimeAndMonthlyAggregatePunchesLedgersAndLockStatus() {
    // 2026-05-12 18:10 Asia/Shanghai = 2026-05-12T10:10:00Z
    final AttendanceServiceImpl service = newService("2026-05-12T10:10:00Z");

    AttendanceGroupEntity grp = groupEntity("grp-1", "上海总部", true, "[]", "[]", "[]");
    grp.setWorkCalendarCode("CN_2026");
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(grp));
    when(calendars.listActiveCalendars(TENANT_ID))
        .thenReturn(
            List.of(
                new WorkCalendarSnapshot(
                    "CN_2026", "中国日历", Set.of("SATURDAY", "SUNDAY"), List.of(), List.of())));

    AttendancePunchEntity in = punchEntity("p1", "2026-05-12", PunchType.CHECK_IN, PunchResultStatus.NORMAL, "2026-05-12T00:58:00Z");
    AttendancePunchEntity out1 = punchEntity("p2", "2026-05-12", PunchType.CHECK_OUT, PunchResultStatus.EARLY_LEAVE, "2026-05-12T09:00:00Z");
    AttendancePunchEntity out2 = punchEntity("p3", "2026-05-12", PunchType.CHECK_OUT, PunchResultStatus.NORMAL, "2026-05-12T10:05:00Z");
    when(repository.findPunchesByDate(WORKSPACE, USER_ID, "2026-05-12"))
        .thenReturn(List.of(in, out1, out2));

    var serverTime = service.serverTime();
    assertThat(serverTime.timeZone()).isEqualTo("Asia/Shanghai");
    assertThat(serverTime.epochMillis())
        .isEqualTo(Instant.parse("2026-05-12T10:10:00Z").toEpochMilli());

    var today = service.today();
    assertThat(today.workDate()).isEqualTo("2026-05-12");
    assertThat(today.dayType()).isEqualTo(DayType.WORKDAY);
    assertThat(today.checkIn().id()).isEqualTo("p1");
    assertThat(today.checkOut().id()).isEqualTo("p3");
    assertThat(today.dailySummary().status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(today.dailySummary().workMinutes()).isEqualTo(487);

    // Monthly summary counts NORMAL, LATE, EARLY_LEAVE, OUTSIDE_FIELD and reflects lock status
    AttendancePunchEntity late = punchEntity("p4", "2026-05-11", PunchType.CHECK_IN, PunchResultStatus.LATE, "2026-05-11T01:20:00Z");
    AttendancePunchEntity field = punchEntity("p5", "2026-05-10", PunchType.CHECK_IN, PunchResultStatus.OUTSIDE_FIELD, "2026-05-10T01:00:00Z");
    when(repository.findPunchesByMonth(WORKSPACE, USER_ID, "2026-05"))
        .thenReturn(List.of(in, out1, out2, late, field));

    AttendanceDailyLedgerEntity ledger = new AttendanceDailyLedgerEntity();
    ledger.setId("l1");
    ledger.setUserId(USER_ID);
    ledger.setGroupId("grp-1");
    ledger.setWorkDate("2026-05-12");
    ledger.setDayType(DayType.WORKDAY.name());
    ledger.setStatus(DailyStatus.NORMAL.name());
    ledger.setLeaveDays(BigDecimal.ZERO);
    ledger.setTripDays(BigDecimal.ZERO);
    when(repository.findDailyLedgersByUserMonth(WORKSPACE, USER_ID, "2026-05"))
        .thenReturn(List.of(ledger));

    AttendancePeriodLockEntity locked = new AttendancePeriodLockEntity();
    locked.setYearMonth("2026-05");
    locked.setStatus(PeriodLockStatus.LOCKED.name());
    when(repository.findPeriodLock(WORKSPACE, "2026-05")).thenReturn(Optional.of(locked));

    var monthly = service.monthly(null);
    assertThat(monthly.yearMonth()).isEqualTo("2026-05");
    assertThat(monthly.punchedDays()).isEqualTo(3);
    assertThat(monthly.normalCount()).isEqualTo(2);
    assertThat(monthly.lateCount()).isEqualTo(1);
    assertThat(monthly.earlyLeaveCount()).isEqualTo(1);
    assertThat(monthly.fieldWorkCount()).isEqualTo(1);
    assertThat(monthly.dailyLedgers()).hasSize(1);
    assertThat(monthly.dailyLedgers().get(0).groupName()).isEqualTo("上海总部");
    assertThat(monthly.periodLockStatus()).isEqualTo(PeriodLockStatus.LOCKED);

    assertThatThrownBy(() -> service.monthly("2026/05"))
        .isInstanceOf(AttendanceException.class)
        .extracting(ex -> ((AttendanceException) ex).code())
        .isEqualTo("ATTENDANCE_INVALID_MONTH");
  }

  @Test
  void geoCoordinateNormalizerHandlesRoundTripPassThroughDistanceAndBssidHashing() {
    // Round-trip WGS84 -> GCJ02 -> WGS84 in Beijing is sub-meter accurate
    double wgsLat = 39.908722;
    double wgsLng = 116.397499;
    var gcj = GeoCoordinateNormalizer.wgs84ToGcj02(wgsLat, wgsLng);
    assertThat(gcj.latitude()).isNotEqualTo(wgsLat);
    var backToWgs = GeoCoordinateNormalizer.gcj02ToWgs84(gcj.latitude(), gcj.longitude());
    double roundTripErr =
        GeoCoordinateNormalizer.distanceMeters(
            wgsLat,
            wgsLng,
            CoordinateSystem.WGS84,
            backToWgs.latitude(),
            backToWgs.longitude(),
            CoordinateSystem.WGS84);
    assertThat(roundTripErr).isLessThan(1.0);

    // Coordinates outside China pass through unchanged
    var london = GeoCoordinateNormalizer.wgs84ToGcj02(51.5074, -0.1278);
    assertThat(london.latitude()).isEqualTo(51.5074);
    assertThat(london.longitude()).isEqualTo(-0.1278);
    var londonBack = GeoCoordinateNormalizer.gcj02ToWgs84(51.5074, -0.1278);
    assertThat(londonBack.latitude()).isEqualTo(51.5074);

    // Same-system normalization is identity and zero distance
    var same =
        GeoCoordinateNormalizer.normalize(
            wgsLat, wgsLng, CoordinateSystem.WGS84, CoordinateSystem.WGS84);
    assertThat(same.latitude()).isEqualTo(wgsLat);
    assertThat(
            GeoCoordinateNormalizer.distanceMeters(
                wgsLat, wgsLng, CoordinateSystem.WGS84, wgsLat, wgsLng, CoordinateSystem.WGS84))
        .isEqualTo(0.0);

    // BSSID hashing canonicalizes separators & case and returns empty for null/blank
    assertThat(GeoCoordinateNormalizer.hashBssid(null)).isEmpty();
    assertThat(GeoCoordinateNormalizer.hashBssid("   ")).isEmpty();
    String h1 = GeoCoordinateNormalizer.hashBssid("AA-BB-CC-DD-EE-FF");
    String h2 = GeoCoordinateNormalizer.hashBssid(" aa:bb:cc:dd:ee:ff ");
    assertThat(h1).isEqualTo(h2).hasSize(64);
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
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(admin);
    ctx.setResources(resources);
    if (orgId != null) {
      ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-Org-Dept-Id", orgId));
    } else {
      ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    }
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static AttendanceGroupEntity groupEntity(
      final String id,
      final String name,
      final boolean defaultGroup,
      final String deptIdsJson,
      final String memberIdsJson,
      final String excludedIdsJson) {
    AttendanceGroupEntity entity = new AttendanceGroupEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setName(name);
    entity.setTimeZone(SHANGHAI.getId());
    entity.setShiftStartTime("09:00");
    entity.setShiftEndTime("18:00");
    entity.setGraceMinutes(5);
    entity.setAllowFieldWork(true);
    entity.setRequireFieldWorkPhoto(false);
    entity.setRejectMockLocation(true);
    entity.setGeofencesJson("[]");
    entity.setWifiWhitelistJson("[]");
    entity.setSchedulingMode(SchedulingMode.FIXED.name());
    entity.setDepartmentIdsJson(deptIdsJson);
    entity.setMemberUserIdsJson(memberIdsJson);
    entity.setExcludedUserIdsJson(excludedIdsJson);
    entity.setDefaultGroup(defaultGroup);
    return entity;
  }

  private static PunchCommand basicPunch(
      final String idempotencyKey, final String nonce, final PunchType type) {
    return new PunchCommand(
        idempotencyKey, nonce, type, null, null, null, null, null, null, null, null, false, false,
        null, null, "dev-01");
  }

  private static AttendancePunchEntity punchEntity(
      final String id,
      final String workDate,
      final PunchType type,
      final PunchResultStatus status,
      final String punchedAtIso) {
    AttendancePunchEntity entity = new AttendancePunchEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setUserId(USER_ID);
    entity.setGroupId("grp-1");
    entity.setWorkDate(workDate);
    entity.setPunchType(type.name());
    entity.setStatus(status.name());
    entity.setPunchedAt(Instant.parse(punchedAtIso));
    return entity;
  }
}
