package org.simplepoint.plugin.attendance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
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
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.SchedulingMode;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.entity.AttendanceDailyLedgerEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceShiftEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * Verifies all 7 platform-table CollectionQuery paged endpoints and effective capability checks.
 */
class AttendancePagedQueryTest {

  private static final String TENANT_ID = "tenant-paged";
  private static final String WORKSPACE = "TENANT:" + TENANT_ID;

  private AttendanceRepository repository;
  private WorkCalendarDirectory calendars;
  private ContactsDirectory contacts;
  private AttendanceServiceImpl service;

  @BeforeEach
  void setUp() {
    repository = mock(AttendanceRepository.class);
    calendars = mock(WorkCalendarDirectory.class);
    contacts = mock(ContactsDirectory.class);
    service =
        new AttendanceServiceImpl(
            repository,
            Clock.fixed(Instant.parse("2026-05-20T06:00:00Z"), ZoneOffset.UTC),
            calendars,
            contacts,
            null);

    setContext(
        "user-admin",
        AuthorizationScopeType.TENANT,
        TENANT_ID,
        false,
        Set.of("attendance.groups.manage", "attendance.team.view", "attendance.period.lock"));

    when(repository.findPeriodLock(anyString(), anyString())).thenReturn(Optional.empty());
    when(repository.findRostersByDateRange(anyString(), anyString(), anyString()))
        .thenReturn(List.of());
    when(calendars.listActiveCalendars(anyString())).thenReturn(List.of());
    when(contacts.listActiveMembers(anyString())).thenReturn(List.of());
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void capabilitiesEnforceEffectiveTenantAuthoritiesWithoutGlobalBypass() {
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of());

    // Super admin flag in TENANT scope without explicit grants must NOT claim manage/view/lock.
    setContext("root-in-tenant", AuthorizationScopeType.TENANT, TENANT_ID, true, Set.of());
    var tenantNoGrants = service.capabilities();
    assertThat(tenantNoGrants.canManageGroups()).isFalse();
    assertThat(tenantNoGrants.canViewTeam()).isFalse();
    assertThat(tenantNoGrants.canLockPeriod()).isFalse();

    // SYSTEM super admin receives full capabilities.
    setContext("sys-root", AuthorizationScopeType.SYSTEM, null, true, Set.of());
    when(repository.findGroups("SYSTEM:__system__")).thenReturn(List.of());
    var systemRoot = service.capabilities();
    assertThat(systemRoot.canManageGroups()).isTrue();
    assertThat(systemRoot.canViewTeam()).isTrue();
    assertThat(systemRoot.canLockPeriod()).isTrue();

    // PLATFORM super admin receives full capabilities.
    setContext("plat-root", AuthorizationScopeType.PLATFORM, null, true, Set.of());
    when(repository.findGroups("PLATFORM:__platform__")).thenReturn(List.of());
    var platformRoot = service.capabilities();
    assertThat(platformRoot.canManageGroups()).isTrue();
    assertThat(platformRoot.canViewTeam()).isTrue();
    assertThat(platformRoot.canLockPeriod()).isTrue();
  }

  @Test
  void queryShiftsAndGroupsPageFilterSortPaginateAndRejectInvalidFields() {
    AttendanceShiftEntity s1 =
        shift(
            "s-1",
            "DAY",
            "标准白班",
            ShiftType.FIXED,
            5,
            true,
            Instant.parse("2026-05-01T00:00:00Z"));
    AttendanceShiftEntity s2 =
        shift(
            "s-2",
            "FLEX",
            "研发弹性班",
            ShiftType.FLEXIBLE,
            15,
            true,
            Instant.parse("2026-05-05T00:00:00Z"));
    AttendanceShiftEntity s3 =
        shift(
            "s-3",
            "NIGHT",
            "运维夜班",
            ShiftType.OVERNIGHT,
            10,
            false,
            Instant.parse("2026-05-10T00:00:00Z"));
    when(repository.findShifts(WORKSPACE)).thenReturn(List.of(s1, s2, s3));

    // Default order is createdAt DESC -> s-3, s-2, s-1
    var allShifts = service.queryShiftsPage(Map.of(), PageRequest.of(0, 2));
    assertThat(allShifts.getTotalElements()).isEqualTo(3);
    assertThat(allShifts.getContent().stream().map(v -> v.id()).toList())
        .containsExactly("s-3", "s-2");

    // Filter by shiftType and enabled
    var flexOnly =
        service.queryShiftsPage(
            Map.of("shiftType", "equals:FLEXIBLE", "enabled", "equals:true"),
            PageRequest.of(0, 50, Sort.by(Sort.Direction.ASC, "graceMinutes")));
    assertThat(flexOnly.getTotalElements()).isEqualTo(1);
    assertThat(flexOnly.getContent().get(0).code()).isEqualTo("FLEX");

    // Non-queryable field rejected
    assertThatThrownBy(
            () -> service.queryShiftsPage(Map.of("color", "equals:#1677ff"), PageRequest.of(0, 50)))
        .isInstanceOf(InvalidQueryException.class);

    // Groups resolve defaultShiftName and filter by schedulingMode / defaultShiftName
    AttendanceGroupEntity g1 =
        group("g-1", "研发组", "s-2", SchedulingMode.FIXED, true, Instant.parse("2026-05-02T00:00:00Z"));
    AttendanceGroupEntity g2 =
        group("g-2", "客服轮班组", "s-3", SchedulingMode.ROSTER, false, Instant.parse("2026-05-08T00:00:00Z"));
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(g1, g2));

    var rosterGroups =
        service.queryGroupsPage(
            Map.of("schedulingMode", "equals:ROSTER", "defaultShiftName", "like:夜班"),
            PageRequest.of(0, 50));
    assertThat(rosterGroups.getTotalElements()).isEqualTo(1);
    assertThat(rosterGroups.getContent().get(0).defaultShiftName()).isEqualTo("运维夜班");

    // Non-scalar geofences rejected
    assertThatThrownBy(
            () -> service.queryGroupsPage(Map.of("geofences", "is:not:null"), PageRequest.of(0, 50)))
        .isInstanceOf(InvalidQueryException.class);
  }

  @Test
  void queryDailyPunchesTeamMonthlyRostersAndMyMonthlyPagesSupportFullFiltersAndSorting() {
    when(contacts.listActiveMembers(TENANT_ID))
        .thenReturn(
            List.of(
                new MemberSnapshot("u-1", "张三", null, null, null, null, "dept-rd", "研发部", null),
                new MemberSnapshot("u-2", "李四", null, null, null, null, "dept-ops", "运维部", null)));
    AttendanceGroupEntity g1 =
        group("g-1", "研发考勤组", null, SchedulingMode.FIXED, true, Instant.parse("2026-05-01T00:00:00Z"));
    when(repository.findGroups(WORKSPACE)).thenReturn(List.of(g1));
    when(repository.findShifts(WORKSPACE)).thenReturn(List.of());

    // Daily ledgers including previously missing statuses (MISSING_IN, EARLY_LEAVE, LATE_AND_EARLY, FIELD_WORK, REST)
    AttendanceDailyLedgerEntity missingInLedger =
        ledger("d-1", "u-1", "2026-05-11", DailyStatus.MISSING_IN, true, 0, 480);
    AttendanceDailyLedgerEntity earlyLedger =
        ledger("d-2", "u-1", "2026-05-12", DailyStatus.EARLY_LEAVE, true, 0, 450);
    AttendanceDailyLedgerEntity lateEarlyLedger =
        ledger("d-3", "u-2", "2026-05-13", DailyStatus.LATE_AND_EARLY, true, 15, 420);
    AttendanceDailyLedgerEntity fieldLedger =
        ledger("d-4", "u-2", "2026-05-14", DailyStatus.FIELD_WORK, false, 0, 480);
    AttendanceDailyLedgerEntity restLedger =
        ledger("d-5", "u-1", "2026-05-16", DailyStatus.REST, false, 0, 0);
    when(repository.findDailyLedgersByDateRange(WORKSPACE, "2026-05-01", "2026-05-31"))
        .thenReturn(
            List.of(missingInLedger, earlyLedger, lateEarlyLedger, fieldLedger, restLedger));

    // Month period param is stripped; status filter accepts all DailyStatus values
    var missingInPage =
        service.queryDailyPage(
            null,
            null,
            "2026-05",
            null,
            Map.of("month", "2026-05", "status", "in:MISSING_IN,LATE_AND_EARLY,FIELD_WORK,REST"),
            PageRequest.of(0, 50));
    assertThat(missingInPage.getTotalElements()).isEqualTo(4);
    assertThat(missingInPage.getContent().get(0).workDate()).isEqualTo("2026-05-16");

    // Personal monthly ledger page
    when(repository.findDailyLedgersByUserMonth(WORKSPACE, "user-admin", "2026-05"))
        .thenReturn(List.of(missingInLedger, restLedger));
    var myPage =
        service.queryMyMonthlyPage(
            "2026-05", Map.of("month", "2026-05", "status", "equals:REST"), PageRequest.of(0, 50));
    assertThat(myPage.getTotalElements()).isEqualTo(1);
    assertThat(myPage.getContent().get(0).status()).isEqualTo(DailyStatus.REST);

    // Punches audit page supports outOfRange, punchType, orgName, deviceId
    AttendancePunchEntity normalPunch =
        punch("p-1", "u-1", "2026-05-12", PunchType.CHECK_IN, PunchResultStatus.NORMAL,
            Instant.parse("2026-05-12T01:00:00Z"), false, false, "ios-1");
    AttendancePunchEntity flaggedPunch =
        punch("p-2", "u-2", "2026-05-12", PunchType.CHECK_OUT, PunchResultStatus.OUTSIDE_FIELD,
            Instant.parse("2026-05-12T09:30:00Z"), true, false, "android-9");
    when(repository.findPunchesByDateRange(WORKSPACE, "2026-05-01", "2026-05-31"))
        .thenReturn(List.of(normalPunch, flaggedPunch));

    var flaggedPunches =
        service.queryPunchesPage(
            null,
            null,
            "2026-05",
            null,
            Map.of("outOfRange", "equals:true", "orgName", "like:运维"),
            PageRequest.of(0, 50));
    assertThat(flaggedPunches.getTotalElements()).isEqualTo(1);
    assertThat(flaggedPunches.getContent().get(0).id()).isEqualTo("p-2");
    assertThat(flaggedPunches.getContent().get(0).outOfRange()).isTrue();

    // Team monthly rollup page filters and sorts cleanly, exposing stable id()
    var teamPage =
        service.queryTeamMonthlyPage(
            "2026-05",
            null,
            Map.of("abnormalDays", "than:equal:greater:1"),
            PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "abnormalDays")));
    assertThat(teamPage.getTotalElements()).isEqualTo(2);
    assertThat(teamPage.getContent().get(0).userId()).isEqualTo("u-1");
    assertThat(teamPage.getContent().get(0).id()).isEqualTo("u-1");

    // Rosters page filters by orgName and rejects collection field 'days'
    var rostersPage =
        service.queryRostersPage(
            "2026-05", null, null, Map.of("orgName", "like:研发"), PageRequest.of(0, 50));
    assertThat(rostersPage.getTotalElements()).isEqualTo(1);
    assertThat(rostersPage.getContent().get(0).userName()).isEqualTo("张三");
    assertThat(rostersPage.getContent().get(0).id()).isEqualTo("u-1");
    assertThat(rostersPage.getContent().get(0).days()).hasSize(31);

    assertThatThrownBy(
            () ->
                service.queryRostersPage(
                    "2026-05", null, null, Map.of("days", "is:not:null"), PageRequest.of(0, 50)))
        .isInstanceOf(InvalidQueryException.class);
  }

  private static void setContext(
      final String userId,
      final AuthorizationScopeType scope,
      final String tenantId,
      final boolean admin,
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(scope);
    ctx.setIsAdministrator(admin);
    ctx.setResources(resources);
    if (tenantId != null) {
      ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    }
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static AttendanceShiftEntity shift(
      final String id,
      final String code,
      final String name,
      final ShiftType type,
      final int grace,
      final boolean enabled,
      final Instant createdAt) {
    AttendanceShiftEntity entity = new AttendanceShiftEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setCode(code);
    entity.setName(name);
    entity.setShiftType(type.name());
    entity.setStartTime("09:00");
    entity.setEndTime("18:00");
    entity.setBreakMinutes(60);
    entity.setStandardWorkMinutes(480);
    entity.setGraceMinutes(grace);
    entity.setColor("#1677ff");
    entity.setEnabled(enabled);
    entity.setCreatedAt(createdAt);
    entity.setUpdatedAt(createdAt);
    return entity;
  }

  private static AttendanceGroupEntity group(
      final String id,
      final String name,
      final String defaultShiftId,
      final SchedulingMode mode,
      final boolean defaultGroup,
      final Instant createdAt) {
    AttendanceGroupEntity entity = new AttendanceGroupEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setName(name);
    entity.setTimeZone("Asia/Shanghai");
    entity.setShiftStartTime("09:00");
    entity.setShiftEndTime("18:00");
    entity.setGraceMinutes(5);
    entity.setDefaultShiftId(defaultShiftId);
    entity.setSchedulingMode(mode.name());
    entity.setAllowFieldWork(true);
    entity.setRejectMockLocation(true);
    entity.setGeofencesJson("[]");
    entity.setWifiWhitelistJson("[]");
    entity.setDepartmentIdsJson("[]");
    entity.setMemberUserIdsJson("[]");
    entity.setExcludedUserIdsJson("[]");
    entity.setDefaultGroup(defaultGroup);
    entity.setCreatedAt(createdAt);
    entity.setUpdatedAt(createdAt);
    return entity;
  }

  private static AttendanceDailyLedgerEntity ledger(
      final String id,
      final String userId,
      final String workDate,
      final DailyStatus status,
      final boolean abnormal,
      final int lateMinutes,
      final int workMinutes) {
    AttendanceDailyLedgerEntity entity = new AttendanceDailyLedgerEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setUserId(userId);
    entity.setGroupId("g-1");
    entity.setWorkDate(workDate);
    entity.setDayType(DayType.WORKDAY.name());
    entity.setStatus(status.name());
    entity.setLateMinutes(lateMinutes);
    entity.setWorkMinutes(workMinutes);
    entity.setLeaveDays(BigDecimal.ZERO);
    entity.setTripDays(BigDecimal.ZERO);
    entity.setAbnormal(abnormal);
    return entity;
  }

  private static AttendancePunchEntity punch(
      final String id,
      final String userId,
      final String workDate,
      final PunchType type,
      final PunchResultStatus status,
      final Instant punchedAt,
      final boolean fieldWork,
      final boolean mockDetected,
      final String deviceId) {
    AttendancePunchEntity entity = new AttendancePunchEntity();
    entity.setId(id);
    entity.setWorkspace(WORKSPACE);
    entity.setUserId(userId);
    entity.setGroupId("g-1");
    entity.setWorkDate(workDate);
    entity.setPunchType(type.name());
    entity.setStatus(status.name());
    entity.setPunchedAt(punchedAt);
    entity.setFieldWork(fieldWork);
    entity.setMockDetected(mockDetected);
    entity.setDeviceId(deviceId);
    return entity;
  }
}
