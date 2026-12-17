package org.simplepoint.plugin.attendance.service;

import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.DEFAULT_TIME_ZONE;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.MAX_BATCH_ROSTERS;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.badRequest;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.trimMax;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.trimToNull;
import static org.simplepoint.plugin.attendance.service.AttendanceSettlementSupport.memberDisplayName;
import static org.simplepoint.plugin.attendance.service.AttendanceSettlementSupport.parseIsoDate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.BatchRosterCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.MonthlyRosterView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterAssignmentInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterCellView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterRowView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.attendance.service.AttendanceSettlementSupport.ActorScope;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Package-private collaborator managing per-day multi-shift monthly rosters, batch roster
 * persistence, and tenant work-calendar resolution.
 */
final class AttendanceRosterSupport {

  private final AttendanceRepository repository;
  private final Clock clock;
  private final WorkCalendarDirectory workCalendarDirectory;
  private final AttendanceConfigSupport configSupport;
  private final AttendanceSettlementSupport settlementSupport;

  AttendanceRosterSupport(
      final AttendanceRepository repository,
      final Clock clock,
      final WorkCalendarDirectory workCalendarDirectory,
      final AttendanceConfigSupport configSupport,
      final AttendanceSettlementSupport settlementSupport) {
    this.repository = repository;
    this.clock = clock;
    this.workCalendarDirectory = workCalendarDirectory;
    this.configSupport = configSupport;
    this.settlementSupport = settlementSupport;
  }

  MonthlyRosterView monthlyRoster(
      final ActorScope actor, final String yearMonth, final String orgId, final String groupId) {
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    final String normalizedMonth = settlementSupport.normalizeYearMonth(yearMonth, zone);
    YearMonth ym = YearMonth.parse(normalizedMonth);
    final List<String> dates = monthDates(ym);
    String startDate = dates.get(0);
    String endDate = dates.get(dates.size() - 1);

    final List<AttendanceGroupView> groups = configSupport.listGroups(actor.workspace());
    final Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(actor.workspace());
    final List<ShiftView> allShifts = new ArrayList<>(shiftsById.values());
    final Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(actor.tenantId());

    final Map<String, AttendanceRosterEntity> rosterByKey = new HashMap<>();
    for (AttendanceRosterEntity r :
        repository.findRostersByDateRange(actor.workspace(), startDate, endDate)) {
      rosterByKey.put(r.getUserId() + "|" + r.getWorkDate(), r);
    }

    List<MemberSnapshot> members = settlementSupport.loadVisibleMembers(actor, orgId);
    final String filterGroupId = trimToNull(groupId);
    List<RosterRowView> rows = new ArrayList<>();
    for (MemberSnapshot member : members) {
      AttendanceGroupView effectiveGroup =
          configSupport.resolveGroupFromList(groups, member.userId(), member.orgId());
      if (filterGroupId != null && !filterGroupId.equals(effectiveGroup.id())) {
        continue;
      }
      WorkCalendarSnapshot cal = pickCalendar(calendars, effectiveGroup.workCalendarCode());
      ShiftView defaultShift = configSupport.resolveDefaultShift(effectiveGroup, shiftsById);
      List<RosterCellView> cells = new ArrayList<>(dates.size());
      for (String d : dates) {
        LocalDate ld = LocalDate.parse(d);
        DayType calType = AttendanceLedgerCalculator.classifyCalendarDay(ld, cal);
        AttendanceRosterEntity explicit = rosterByKey.get(member.userId() + "|" + d);
        boolean isExplicit = explicit != null;
        boolean restDay;
        ShiftView cellShift;
        String remark = explicit == null ? null : explicit.getRemark();
        if (explicit != null) {
          restDay = explicit.isRestDay();
          cellShift =
              restDay
                  ? null
                  : (explicit.getShiftId() != null
                      ? shiftsById.getOrDefault(explicit.getShiftId(), defaultShift)
                      : defaultShift);
        } else {
          restDay = calType == DayType.WEEKEND || calType == DayType.HOLIDAY;
          cellShift = restDay ? null : defaultShift;
        }
        cells.add(
            new RosterCellView(
                d,
                calType,
                cellShift == null ? null : cellShift.id(),
                cellShift == null ? null : cellShift.code(),
                cellShift == null ? (restDay ? "休" : null) : cellShift.name(),
                cellShift == null ? (restDay ? "#d9d9d9" : null) : cellShift.color(),
                restDay,
                isExplicit,
                remark));
      }
      rows.add(
          new RosterRowView(
              member.userId(),
              memberDisplayName(member),
              member.orgId(),
              member.orgName(),
              effectiveGroup.id(),
              effectiveGroup.name(),
              cells));
    }

    return new MonthlyRosterView(
        normalizedMonth,
        dates,
        allShifts,
        rows,
        settlementSupport.periodLockStatus(actor.workspace(), normalizedMonth));
  }

  Page<RosterRowView> queryRostersPage(
      final ActorScope actor,
      final String yearMonth,
      final String orgId,
      final String groupId,
      final Map<String, String> filters,
      final Pageable pageable) {
    var prepared =
        CollectionQuery.prepare(
            RosterRowView.class,
            AttendanceSettlementSupport.stripParams(filters, Set.of("month", "orgId", "groupId")),
            AttendanceSettlementSupport.defaultPageable(pageable),
            Comparator.comparing(
                    RosterRowView::userName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                .thenComparing(
                    RosterRowView::userId, Comparator.nullsLast(Comparator.naturalOrder())));
    MonthlyRosterView roster = monthlyRoster(actor, yearMonth, orgId, groupId);
    return prepared.page(roster.rows());
  }

  int saveRostersBatch(final ActorScope actor, final BatchRosterCommand command) {
    if (command == null || command.assignments() == null || command.assignments().isEmpty()) {
      throw badRequest(
          "ATTENDANCE_ROSTER_EMPTY", "attendance.error.rosterEmpty", "排班明细不能为空");
    }
    if (command.assignments().size() > MAX_BATCH_ROSTERS) {
      throw badRequest(
          "ATTENDANCE_ROSTER_TOO_LARGE",
          "attendance.error.rosterTooLarge",
          "单次批量排班最多支持 2000 条记录");
    }
    final Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(actor.workspace());
    final List<AttendanceGroupView> groups = configSupport.listGroups(actor.workspace());
    final Map<String, MemberSnapshot> memberMap = settlementSupport.loadMemberMap(actor.tenantId());
    final Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(actor.tenantId());
    final Instant now = clock.instant();
    Set<String> checkedMonths = new HashSet<>();
    int saved = 0;

    for (RosterAssignmentInput item : command.assignments()) {
      if (item == null
          || trimToNull(item.userId()) == null
          || trimToNull(item.workDate()) == null) {
        throw badRequest(
            "ATTENDANCE_ROSTER_INVALID",
            "attendance.error.rosterInvalid",
            "排班项缺少员工或日期");
      }
      LocalDate workDate = parseIsoDate(item.workDate());
      String ym = YearMonth.from(workDate).toString();
      if (checkedMonths.add(ym)) {
        settlementSupport.requirePeriodUnlocked(actor.workspace(), ym);
      }
      boolean restDay = Boolean.TRUE.equals(item.restDay());
      String shiftId = restDay ? null : trimToNull(item.shiftId());
      if (!restDay && shiftId != null && !shiftsById.containsKey(shiftId)) {
        throw badRequest(
            "ATTENDANCE_SHIFT_NOT_FOUND",
            "attendance.error.shiftNotFound",
            "排班引用的班次不存在：" + shiftId);
      }
      String uid = item.userId().trim();
      String wd = workDate.toString();
      AttendanceRosterEntity entity =
          repository.findRoster(actor.workspace(), uid, wd).orElse(null);
      if (entity == null) {
        entity = new AttendanceRosterEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setWorkspace(actor.workspace());
        entity.setUserId(uid);
        entity.setWorkDate(wd);
        entity.setCreatedAt(now);
        entity.setCreatedBy(actor.userId());
      }
      entity.setGroupId(trimMax(command.groupId(), 64));
      entity.setShiftId(shiftId);
      entity.setRestDay(restDay);
      entity.setRemark(trimMax(item.remark(), 300));
      entity.setUpdatedAt(now);
      entity.setUpdatedBy(actor.userId());
      repository.saveRoster(entity);
      saved++;

      MemberSnapshot m = memberMap.get(uid);
      settlementSupport.settleAndPersistDay(
          actor.workspace(),
          actor.tenantId(),
          uid,
          m == null ? null : m.orgId(),
          workDate,
          groups,
          shiftsById,
          calendars);
    }
    return saved;
  }

  Map<String, WorkCalendarSnapshot> loadCalendarsMap(final String tenantId) {
    return loadCalendarsMap(workCalendarDirectory, tenantId);
  }

  static Map<String, WorkCalendarSnapshot> loadCalendarsMap(
      final WorkCalendarDirectory workCalendarDirectory, final String tenantId) {
    if (workCalendarDirectory == null || tenantId == null || "__platform__".equals(tenantId)) {
      return Map.of();
    }
    try {
      Map<String, WorkCalendarSnapshot> map = new LinkedHashMap<>();
      for (WorkCalendarSnapshot cal : workCalendarDirectory.listActiveCalendars(tenantId)) {
        map.put(cal.code(), cal);
      }
      return map;
    } catch (RuntimeException ex) {
      return Map.of();
    }
  }

  WorkCalendarSnapshot resolveCalendar(final String tenantId, final String preferredCode) {
    return resolveCalendar(workCalendarDirectory, tenantId, preferredCode);
  }

  static WorkCalendarSnapshot resolveCalendar(
      final WorkCalendarDirectory workCalendarDirectory,
      final String tenantId,
      final String preferredCode) {
    return pickCalendar(loadCalendarsMap(workCalendarDirectory, tenantId), preferredCode);
  }

  static WorkCalendarSnapshot pickCalendar(
      final Map<String, WorkCalendarSnapshot> calendars, final String preferredCode) {
    if (calendars == null || calendars.isEmpty()) {
      return null;
    }
    if (preferredCode != null && calendars.containsKey(preferredCode)) {
      return calendars.get(preferredCode);
    }
    return calendars.values().iterator().next();
  }

  static List<String> monthDates(final YearMonth ym) {
    int len = ym.lengthOfMonth();
    List<String> list = new ArrayList<>(len);
    for (int i = 1; i <= len; i++) {
      list.add(ym.atDay(i).toString());
    }
    return list;
  }
}
