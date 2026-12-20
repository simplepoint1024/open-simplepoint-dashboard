package org.simplepoint.plugin.attendance.service;

import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.DEFAULT_TIME_ZONE;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.MAX_RECALC_DAYS;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.badRequest;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.groupNameMap;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.trimToNull;
import static org.simplepoint.plugin.attendance.service.AttendanceSettlementSupport.memberDisplayName;
import static org.simplepoint.plugin.attendance.service.AttendanceSettlementSupport.parseIsoDate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchAuditPageView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchAuditView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ReminderDispatchResult;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryRow;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryView;
import org.simplepoint.plugin.attendance.api.entity.AttendanceAdjustmentEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.attendance.service.AttendanceSettlementSupport.ActorScope;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Package-private collaborator managing automated missing-punch reminder dispatch, raw punch audit
 * filtering/paging, and formula-injection-safe team monthly CSV export.
 */
final class AttendanceReminderAndExportSupport {

  private final AttendanceRepository repository;
  private final Clock clock;
  private final NotificationDeliveryService notificationDeliveryService;
  private final AttendanceConfigSupport configSupport;
  private final AttendanceRosterSupport rosterSupport;
  private final AttendanceSettlementSupport settlementSupport;

  AttendanceReminderAndExportSupport(
      final AttendanceRepository repository,
      final Clock clock,
      final NotificationDeliveryService notificationDeliveryService,
      final AttendanceConfigSupport configSupport,
      final AttendanceRosterSupport rosterSupport,
      final AttendanceSettlementSupport settlementSupport) {
    this.repository = repository;
    this.clock = clock;
    this.notificationDeliveryService = notificationDeliveryService;
    this.configSupport = configSupport;
    this.rosterSupport = rosterSupport;
    this.settlementSupport = settlementSupport;
  }

  ReminderDispatchResult dispatchReminders(final ActorScope actor, final String workDate) {
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    Instant now = clock.instant();
    final LocalDate targetDate =
        trimToNull(workDate) == null ? LocalDate.ofInstant(now, zone) : parseIsoDate(workDate);
    final String dateIso = targetDate.toString();

    final List<AttendanceGroupView> groups = configSupport.listGroups(actor.workspace());
    final Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(actor.workspace());
    final Map<String, WorkCalendarSnapshot> calendars =
        rosterSupport.loadCalendarsMap(actor.tenantId());
    List<MemberSnapshot> members = settlementSupport.loadAllActiveMembers(actor.tenantId());
    if (members.isEmpty()) {
      members =
          List.of(
              new MemberSnapshot(
                  actor.userId(), null, null, null, null, null, actor.orgId(), null, null));
    }

    int checked = 0;
    int sent = 0;
    for (MemberSnapshot member : members) {
      AttendanceGroupView group =
          configSupport.resolveGroupFromList(groups, member.userId(), member.orgId());
      if (group.excludedUserIds().contains(member.userId())) {
        continue;
      }
      checked++;
      WorkCalendarSnapshot cal =
          AttendanceRosterSupport.pickCalendar(calendars, group.workCalendarCode());
      AttendanceRosterEntity roster =
          repository.findRoster(actor.workspace(), member.userId(), dateIso).orElse(null);
      DayType dayType = AttendanceLedgerCalculator.resolveDayType(targetDate, cal, roster);
      if (dayType == DayType.WEEKEND
          || dayType == DayType.HOLIDAY
          || dayType == DayType.REST_DAY) {
        continue;
      }
      List<AttendanceAdjustmentEntity> activeAdj =
          repository.findActiveAdjustmentsByUserDate(actor.workspace(), member.userId(), dateIso);
      boolean excused =
          activeAdj.stream()
              .anyMatch(
                  a ->
                      AdjustmentType.LEAVE.name().equals(a.getAdjustmentType())
                          || AdjustmentType.BUSINESS_TRIP.name().equals(a.getAdjustmentType()));
      if (excused) {
        continue;
      }
      ShiftView shift = configSupport.resolveEffectiveShift(group, roster, shiftsById);
      if (shift == null) {
        continue;
      }
      List<AttendancePunchEntity> punches =
          repository.findPunchesByDate(actor.workspace(), member.userId(), dateIso);
      boolean hasIn =
          punches.stream().anyMatch(p -> PunchType.CHECK_IN.name().equals(p.getPunchType()));
      boolean hasOut =
          punches.stream().anyMatch(p -> PunchType.CHECK_OUT.name().equals(p.getPunchType()));

      if (!hasIn && notificationDeliveryService != null) {
        notificationDeliveryService.deliver(
            new NotificationDeliveryCommand(
                "attendance-reminder",
                "attendance-reminder:"
                    + actor.workspace()
                    + ":"
                    + dateIso
                    + ":"
                    + member.userId()
                    + ":IN",
                member.userId(),
                "上班考勤打卡提醒（" + dateIso + "）",
                "您今日班次「"
                    + shift.name()
                    + "」（"
                    + shift.startTime()
                    + "–"
                    + shift.endTime()
                    + "）尚未完成上班打卡，请及时在移动端或工作台打卡；如漏卡请提交补卡申请。",
                "/attendance/my",
                NotificationPriority.HIGH,
                null,
                actor.tenantId()));
        sent++;
      } else if (hasIn && !hasOut && notificationDeliveryService != null) {
        notificationDeliveryService.deliver(
            new NotificationDeliveryCommand(
                "attendance-reminder",
                "attendance-reminder:"
                    + actor.workspace()
                    + ":"
                    + dateIso
                    + ":"
                    + member.userId()
                    + ":OUT",
                member.userId(),
                "下班考勤打卡提醒（" + dateIso + "）",
                "您今日班次「"
                    + shift.name()
                    + "」（下班时间 "
                    + shift.endTime()
                    + "）尚未完成下班打卡，请离岗前记得打卡。",
                "/attendance/my",
                NotificationPriority.NORMAL,
                null,
                actor.tenantId()));
        sent++;
      }
    }
    return new ReminderDispatchResult(dateIso, checked, sent);
  }

  PunchAuditPageView listPunchesAudit(
      final ActorScope actor,
      final String startDate,
      final String endDate,
      final String userId,
      final String orgId,
      final boolean outOfRangeOnly,
      final int page,
      final int size) {
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
    LocalDate from =
        trimToNull(startDate) == null ? today.minusDays(6) : parseIsoDate(startDate);
    LocalDate to = trimToNull(endDate) == null ? today : parseIsoDate(endDate);
    if (to.isBefore(from)
        || Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() > MAX_RECALC_DAYS) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE",
          "attendance.error.invalidRange",
          "打卡审计查询日期范围无效或超过最大 62 天限制");
    }

    final Map<String, MemberSnapshot> memberMap = settlementSupport.loadMemberMap(actor.tenantId());
    final Set<String> allowedUsers =
        settlementSupport.allowedUserIdsForTeamView(actor, orgId, memberMap);
    final Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));
    final String targetUserId = trimToNull(userId);

    List<PunchAuditView> filtered =
        repository
            .findPunchesByDateRange(actor.workspace(), from.toString(), to.toString())
            .stream()
            .filter(p -> allowedUsers == null || allowedUsers.contains(p.getUserId()))
            .filter(p -> targetUserId == null || targetUserId.equals(p.getUserId()))
            .filter(
                p ->
                    !outOfRangeOnly
                        || p.isFieldWork()
                        || p.isMockDetected()
                        || PunchResultStatus.OUTSIDE_FIELD.name().equals(p.getStatus())
                        || PunchResultStatus.SUSPECTED_MOCK.name().equals(p.getStatus()))
            .sorted(
                Comparator.comparing(
                        AttendancePunchEntity::getPunchedAt,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(
                        AttendancePunchEntity::getId,
                        Comparator.nullsLast(Comparator.reverseOrder())))
            .map(
                p -> {
                  MemberSnapshot m = memberMap.get(p.getUserId());
                  return new PunchAuditView(
                      p.getId(),
                      p.getUserId(),
                      m == null ? p.getUserId() : memberDisplayName(m),
                      m == null ? null : m.orgName(),
                      p.getGroupId(),
                      p.getGroupId() == null ? null : groupNames.get(p.getGroupId()),
                      p.getWorkDate(),
                      PunchType.valueOf(p.getPunchType()),
                      PunchResultStatus.valueOf(p.getStatus()),
                      p.getPunchedAt(),
                      p.getLatitude(),
                      p.getLongitude(),
                      p.getAccuracyMeters(),
                      p.getCoordinateSystem() == null
                          ? null
                          : CoordinateSystem.valueOf(p.getCoordinateSystem()),
                      p.getDistanceMeters(),
                      p.getMatchedSiteName(),
                      p.getMatchedWifiSsid(),
                      p.getAddress(),
                      p.isFieldWork(),
                      p.getFieldWorkReason(),
                      p.getPhotoAttachmentId(),
                      p.isMockDetected(),
                      p.getDeviceId());
                })
            .toList();

    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(500, size <= 0 ? 50 : size));
    int fromIdx = Math.min(filtered.size(), safePage * safeSize);
    int toIdx = Math.min(filtered.size(), fromIdx + safeSize);
    return new PunchAuditPageView(
        filtered.subList(fromIdx, toIdx), filtered.size(), safePage, safeSize);
  }

  Page<PunchAuditView> queryPunchesPage(
      final ActorScope actor,
      final String startDate,
      final String endDate,
      final String month,
      final String orgId,
      final Map<String, String> filters,
      final Pageable pageable) {
    var prepared =
        CollectionQuery.prepare(
            PunchAuditView.class,
            AttendanceSettlementSupport.stripParams(
                filters, Set.of("startDate", "endDate", "month", "orgId", "userId")),
            AttendanceSettlementSupport.defaultPageable(pageable),
            Comparator.comparing(
                    PunchAuditView::punchedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(
                    PunchAuditView::id, Comparator.nullsLast(Comparator.reverseOrder())));

    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
    LocalDate from;
    LocalDate to;
    if (trimToNull(startDate) == null && trimToNull(endDate) == null && trimToNull(month) != null) {
      YearMonth ym = YearMonth.parse(settlementSupport.normalizeYearMonth(month, zone));
      from = ym.atDay(1);
      to = ym.atEndOfMonth();
    } else {
      from = trimToNull(startDate) == null ? today.withDayOfMonth(1) : parseIsoDate(startDate);
      to = trimToNull(endDate) == null ? today : parseIsoDate(endDate);
    }
    if (to.isBefore(from)
        || Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() > MAX_RECALC_DAYS) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE",
          "attendance.error.invalidRange",
          "打卡审计查询日期范围无效或超过最大 62 天限制");
    }

    final Map<String, MemberSnapshot> memberMap = settlementSupport.loadMemberMap(actor.tenantId());
    final Set<String> allowedUsers =
        settlementSupport.allowedUserIdsForTeamView(actor, orgId, memberMap);
    final Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));

    List<PunchAuditView> rows =
        repository
            .findPunchesByDateRange(actor.workspace(), from.toString(), to.toString())
            .stream()
            .filter(p -> allowedUsers == null || allowedUsers.contains(p.getUserId()))
            .map(
                p -> {
                  MemberSnapshot m = memberMap.get(p.getUserId());
                  return new PunchAuditView(
                      p.getId(),
                      p.getUserId(),
                      m == null ? p.getUserId() : memberDisplayName(m),
                      m == null ? null : m.orgName(),
                      p.getGroupId(),
                      p.getGroupId() == null ? null : groupNames.get(p.getGroupId()),
                      p.getWorkDate(),
                      PunchType.valueOf(p.getPunchType()),
                      PunchResultStatus.valueOf(p.getStatus()),
                      p.getPunchedAt(),
                      p.getLatitude(),
                      p.getLongitude(),
                      p.getAccuracyMeters(),
                      p.getCoordinateSystem() == null
                          ? null
                          : CoordinateSystem.valueOf(p.getCoordinateSystem()),
                      p.getDistanceMeters(),
                      p.getMatchedSiteName(),
                      p.getMatchedWifiSsid(),
                      p.getAddress(),
                      p.isFieldWork(),
                      p.getFieldWorkReason(),
                      p.getPhotoAttachmentId(),
                      p.isMockDetected(),
                      p.getDeviceId());
                })
            .toList();
    return prepared.page(rows);
  }

  String exportTeamMonthlyCsv(
      final ActorScope actor, final String yearMonth, final String orgId, final String keyword) {
    TeamMonthlySummaryView summary =
        settlementSupport.teamMonthlySummary(actor, yearMonth, orgId, keyword);
    StringBuilder csv = new StringBuilder("\uFEFF");
    csv.append(
        "月份,员工姓名,部门,考勤组,应出勤天数,实出勤天数,正常天数,迟到次数,迟到分钟,早退次数,早退分钟,"
            + "缺卡次数,旷工天数,请假天数,出差天数,外勤次数,有效工时(h),加班工时(h),异常天数\r\n");
    for (TeamMonthlySummaryRow row : summary.rows()) {
      csv.append(csvCell(summary.yearMonth())).append(',');
      csv.append(csvCell(row.userName())).append(',');
      csv.append(csvCell(row.orgName())).append(',');
      csv.append(csvCell(row.groupName())).append(',');
      csv.append(row.scheduledWorkDays()).append(',');
      csv.append(row.actualWorkDays()).append(',');
      csv.append(row.normalDays()).append(',');
      csv.append(row.lateCount()).append(',');
      csv.append(row.lateMinutes()).append(',');
      csv.append(row.earlyLeaveCount()).append(',');
      csv.append(row.earlyLeaveMinutes()).append(',');
      csv.append(row.missingPunchCount()).append(',');
      csv.append(row.absentDays()).append(',');
      csv.append(row.leaveDays() == null ? "0" : row.leaveDays().toPlainString()).append(',');
      csv.append(row.tripDays() == null ? "0" : row.tripDays().toPlainString()).append(',');
      csv.append(row.fieldWorkCount()).append(',');
      csv.append(row.workHours() == null ? "0" : row.workHours().toPlainString()).append(',');
      csv.append(row.overtimeHours() == null ? "0" : row.overtimeHours().toPlainString())
          .append(',');
      csv.append(row.abnormalDays()).append("\r\n");
    }
    return csv.toString();
  }

  static String csvCell(final String raw) {
    if (raw == null || raw.isEmpty()) {
      return "";
    }
    String safe = raw;
    char first = safe.charAt(0);
    if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t'
        || first == '\r') {
      safe = "'" + safe;
    }
    if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0
        || safe.indexOf('\r') >= 0) {
      return '"' + safe.replace("\"", "\"\"") + '"';
    }
    return safe;
  }
}
