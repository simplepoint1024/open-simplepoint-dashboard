package org.simplepoint.plugin.attendance.service;

import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.DEFAULT_SHIFT_END;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.DEFAULT_SHIFT_START;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.DEFAULT_TIME_ZONE;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.MAX_RECALC_DAYS;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.badRequest;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.groupNameMap;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.readStringList;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.safeZone;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.trimMax;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.trimToNull;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.writeJson;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AdjustmentReceipt;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceCancelAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceLockPeriodCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceMemberSyncCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncAction;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncReceipt;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.PeriodLockReceipt;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyLedgerPageView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyLedgerView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchRecordView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RecalculateCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.SchedulingMode;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryRow;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryView;
import org.simplepoint.plugin.attendance.api.entity.AttendanceAdjustmentEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceDailyLedgerEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePeriodLockEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

/**
 * Package-private collaborator managing daily ledger queries and recalculation, attendance
 * adjustments, period locking, team monthly rollups, trusted automation port commands, and shared
 * actor/member/view mapping helpers.
 */
final class AttendanceSettlementSupport {

  private final AttendanceRepository repository;
  private final Clock clock;
  private final WorkCalendarDirectory workCalendarDirectory;
  private final ContactsDirectory contactsDirectory;
  private final AttendanceConfigSupport configSupport;

  AttendanceSettlementSupport(
      final AttendanceRepository repository,
      final Clock clock,
      final WorkCalendarDirectory workCalendarDirectory,
      final ContactsDirectory contactsDirectory,
      final AttendanceConfigSupport configSupport) {
    this.repository = repository;
    this.clock = clock;
    this.workCalendarDirectory = workCalendarDirectory;
    this.contactsDirectory = contactsDirectory;
    this.configSupport = configSupport;
  }

  // --- Daily Ledger & Recalculation ---

  DailyLedgerPageView listDailyLedgers(
      final ActorScope actor,
      final String startDate,
      final String endDate,
      final String userId,
      final String orgId,
      final DailyStatus status,
      final boolean abnormalOnly,
      final int page,
      final int size) {
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
    LocalDate from =
        trimToNull(startDate) == null ? today.withDayOfMonth(1) : parseIsoDate(startDate);
    LocalDate to = trimToNull(endDate) == null ? today : parseIsoDate(endDate);
    if (to.isBefore(from)) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE", "attendance.error.invalidRange", "结束日期不能早于开始日期");
    }

    final Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    final Set<String> allowedUsers = allowedUserIdsForTeamView(actor, orgId, memberMap);
    final Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));
    final String targetUserId = trimToNull(userId);

    List<DailyLedgerView> filtered =
        repository
            .findDailyLedgersByDateRange(actor.workspace(), from.toString(), to.toString())
            .stream()
            .filter(d -> allowedUsers == null || allowedUsers.contains(d.getUserId()))
            .filter(d -> targetUserId == null || targetUserId.equals(d.getUserId()))
            .filter(d -> status == null || status.name().equals(d.getStatus()))
            .filter(d -> !abnormalOnly || d.isAbnormal())
            .map(d -> toDailyLedgerView(d, memberMap.get(d.getUserId()), groupNames))
            .toList();

    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(500, size <= 0 ? 50 : size));
    int fromIdx = Math.min(filtered.size(), safePage * safeSize);
    int toIdx = Math.min(filtered.size(), fromIdx + safeSize);
    return new DailyLedgerPageView(
        filtered.subList(fromIdx, toIdx), filtered.size(), safePage, safeSize);
  }

  Page<DailyLedgerView> queryDailyPage(
      final ActorScope actor,
      final String startDate,
      final String endDate,
      final String month,
      final String orgId,
      final Map<String, String> filters,
      final Pageable pageable) {
    var prepared =
        CollectionQuery.prepare(
            DailyLedgerView.class,
            stripParams(filters, Set.of("startDate", "endDate", "month", "orgId", "userId")),
            defaultPageable(pageable),
            dailyLedgerStableOrder());

    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
    LocalDate from;
    LocalDate to;
    if (trimToNull(startDate) == null && trimToNull(endDate) == null && trimToNull(month) != null) {
      YearMonth ym = YearMonth.parse(normalizeYearMonth(month, zone));
      from = ym.atDay(1);
      to = ym.atEndOfMonth();
    } else {
      from = trimToNull(startDate) == null ? today.withDayOfMonth(1) : parseIsoDate(startDate);
      to = trimToNull(endDate) == null ? today : parseIsoDate(endDate);
    }
    if (to.isBefore(from)) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE", "attendance.error.invalidRange", "结束日期不能早于开始日期");
    }

    final Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    final Set<String> allowedUsers = allowedUserIdsForTeamView(actor, orgId, memberMap);
    final Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));

    List<DailyLedgerView> rows =
        repository
            .findDailyLedgersByDateRange(actor.workspace(), from.toString(), to.toString())
            .stream()
            .filter(d -> allowedUsers == null || allowedUsers.contains(d.getUserId()))
            .map(d -> toDailyLedgerView(d, memberMap.get(d.getUserId()), groupNames))
            .toList();
    return prepared.page(rows);
  }

  Page<DailyLedgerView> queryMyMonthlyPage(
      final ActorScope actor,
      final String yearMonth,
      final Map<String, String> filters,
      final Pageable pageable) {
    var prepared =
        CollectionQuery.prepare(
            DailyLedgerView.class,
            stripParams(filters, Set.of("month")),
            defaultPageable(pageable),
            dailyLedgerStableOrder());

    AttendanceGroupView group =
        configSupport.resolveActiveGroupForUser(
            actor.workspace(), actor.tenantId(), actor.userId(), actor.orgId());
    String normalizedMonth = normalizeYearMonth(yearMonth, safeZone(group.timeZone()));
    Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));
    List<DailyLedgerView> rows =
        repository.findDailyLedgersByUserMonth(actor.workspace(), actor.userId(), normalizedMonth)
            .stream()
            .map(d -> toDailyLedgerView(d, null, groupNames))
            .toList();
    return prepared.page(rows);
  }

  Page<TeamMonthlySummaryRow> queryTeamMonthlyPage(
      final ActorScope actor,
      final String yearMonth,
      final String orgId,
      final Map<String, String> filters,
      final Pageable pageable) {
    var prepared =
        CollectionQuery.prepare(
            TeamMonthlySummaryRow.class,
            stripParams(filters, Set.of("month", "orgId")),
            defaultPageable(pageable),
            Comparator.comparing(
                    TeamMonthlySummaryRow::userName,
                    Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                .thenComparing(
                    TeamMonthlySummaryRow::userId, Comparator.nullsLast(Comparator.naturalOrder())));

    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    List<TeamMonthlySummaryRow> rows =
        computeTeamMonthlyRollup(
            actor.workspace(), actor.tenantId(), normalizedMonth, orgId, null, actor);
    return prepared.page(rows);
  }

  static Pageable defaultPageable(final Pageable pageable) {
    return pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
  }

  static Map<String, String> stripParams(
      final Map<String, String> filters, final Set<String> excludedKeys) {
    if (filters == null || filters.isEmpty()) {
      return Map.of();
    }
    Map<String, String> sanitized = new LinkedHashMap<>();
    filters.forEach(
        (key, value) -> {
          if (key != null && !excludedKeys.contains(key)) {
            sanitized.put(key, value);
          }
        });
    return sanitized;
  }

  private static Comparator<DailyLedgerView> dailyLedgerStableOrder() {
    return Comparator.comparing(
            DailyLedgerView::workDate, Comparator.nullsLast(Comparator.reverseOrder()))
        .thenComparing(
            DailyLedgerView::userName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
        .thenComparing(DailyLedgerView::id, Comparator.nullsLast(Comparator.reverseOrder()));
  }

  int recalculateDailyLedgers(final ActorScope actor, final RecalculateCommand command) {
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
    LocalDate from =
        command == null || trimToNull(command.startDate()) == null
            ? today.withDayOfMonth(1)
            : parseIsoDate(command.startDate());
    LocalDate to =
        command == null || trimToNull(command.endDate()) == null
            ? today
            : parseIsoDate(command.endDate());
    if (to.isBefore(from)
        || Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() > MAX_RECALC_DAYS) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE",
          "attendance.error.invalidRange",
          "重算日期范围无效或超过最大 62 天限制");
    }
    return recalculateInternal(
        actor.workspace(),
        actor.tenantId(),
        from,
        to,
        command == null ? null : command.userIds());
  }

  // --- Adjustments (Leave / Makeup / Overtime / Trip / Cancellation) ---

  List<AdjustmentView> listAdjustments(
      final ActorScope actor, final String yearMonth, final String userId) {
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    final Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    final Set<String> allowedUsers = allowedUserIdsForTeamView(actor, null, memberMap);
    String targetUserId = trimToNull(userId);
    return repository.findAdjustmentsByMonth(actor.workspace(), normalizedMonth, targetUserId)
        .stream()
        .filter(a -> allowedUsers == null || allowedUsers.contains(a.getUserId()))
        .map(a -> toAdjustmentView(a, memberMap.get(a.getUserId())))
        .toList();
  }

  List<AdjustmentView> applyAdjustment(final ActorScope actor, final AdjustmentInput input) {
    return upsertAdjustmentInternal(
        actor.workspace(),
        actor.tenantId(),
        actor.userId(),
        input,
        loadMemberMap(actor.tenantId()));
  }

  int cancelAdjustment(
      final ActorScope actor,
      final String operationId,
      final String sourceId,
      final String reason) {
    return cancelAdjustmentInternal(
        actor.workspace(), actor.tenantId(), actor.userId(), operationId, sourceId, reason);
  }

  // --- Team Monthly Rollup & Period Locking ---

  TeamMonthlySummaryView teamMonthlySummary(
      final ActorScope actor, final String yearMonth, final String orgId, final String keyword) {
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    List<TeamMonthlySummaryRow> rows =
        computeTeamMonthlyRollup(
            actor.workspace(), actor.tenantId(), normalizedMonth, orgId, keyword, actor);
    PeriodLockView lock = getPeriodLockInternal(actor.workspace(), normalizedMonth);
    return new TeamMonthlySummaryView(normalizedMonth, lock, rows);
  }

  PeriodLockView getPeriodLock(final ActorScope actor, final String yearMonth) {
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    return getPeriodLockInternal(actor.workspace(), normalizedMonth);
  }

  PeriodLockView lockPeriod(
      final ActorScope actor, final String yearMonth, final String sourceSubmissionId) {
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    return lockPeriodInternal(
        actor.workspace(), actor.tenantId(), normalizedMonth, actor.userId(), sourceSubmissionId);
  }

  PeriodLockView unlockPeriod(
      final ActorScope actor, final String yearMonth, final String reason) {
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    if (trimToNull(reason) == null) {
      throw badRequest(
          "ATTENDANCE_UNLOCK_REASON_REQUIRED",
          "attendance.error.unlockReasonRequired",
          "解锁已锁账考勤周期必须填写原因");
    }
    AttendancePeriodLockEntity entity =
        repository.findPeriodLock(actor.workspace(), normalizedMonth).orElse(null);
    if (entity == null) {
      return new PeriodLockView(normalizedMonth, PeriodLockStatus.OPEN, null, null, null, null);
    }
    entity.setStatus(PeriodLockStatus.OPEN.name());
    entity.setUnlockReason(trimMax(reason, 500));
    entity.setUpdatedAt(clock.instant());
    return toPeriodLockView(repository.savePeriodLock(entity));
  }

  int settleYesterdayAcrossWorkspaces() {
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    LocalDate yesterday = LocalDate.ofInstant(clock.instant(), zone).minusDays(1);
    String ym = YearMonth.from(yesterday).toString();
    int settled = 0;
    for (String workspace : repository.findDistinctWorkspaces()) {
      if (workspace == null || !workspace.startsWith("TENANT:")) {
        continue;
      }
      if (periodLockStatus(workspace, ym) == PeriodLockStatus.LOCKED) {
        continue;
      }
      String tenantId = workspace.substring("TENANT:".length()).trim();
      if (tenantId.isEmpty()) {
        continue;
      }
      settled += recalculateInternal(workspace, tenantId, yesterday, yesterday, null);
    }
    return settled;
  }

  // --- Trusted Automation Port Operations ---

  AdjustmentReceipt executeAutomationUpsertAdjustment(final AttendanceAdjustmentCommand cmd) {
    if (cmd == null || trimToNull(cmd.tenantId()) == null || trimToNull(cmd.userId()) == null) {
      throw badRequest(
          "ATTENDANCE_AUTOMATION_INVALID",
          "attendance.error.automationInvalid",
          "考勤联动参数不完整");
    }
    String workspace = tenantWorkspace(cmd.tenantId());
    List<AdjustmentView> applied =
        upsertAdjustmentInternal(
            workspace,
            cmd.tenantId().trim(),
            trimToNull(cmd.actorId()) == null ? "system" : cmd.actorId().trim(),
            new AdjustmentInput(
                cmd.userId(),
                cmd.startDate(),
                cmd.endDate(),
                cmd.adjustmentType(),
                cmd.leaveType(),
                cmd.durationHours(),
                cmd.durationDays(),
                cmd.effectiveTime(),
                cmd.sourceType() == null ? "APP_FORM" : cmd.sourceType(),
                cmd.sourceId(),
                cmd.operationId(),
                cmd.remark()),
            loadMemberMap(cmd.tenantId().trim()));
    return new AdjustmentReceipt(cmd.operationId(), applied.size(), "APPLIED");
  }

  AdjustmentReceipt executeAutomationCancelAdjustment(final AttendanceCancelAdjustmentCommand cmd) {
    if (cmd == null || trimToNull(cmd.tenantId()) == null) {
      throw badRequest(
          "ATTENDANCE_AUTOMATION_INVALID",
          "attendance.error.automationInvalid",
          "考勤冲销参数不完整");
    }
    String workspace = tenantWorkspace(cmd.tenantId());
    int cancelled =
        cancelAdjustmentInternal(
            workspace,
            cmd.tenantId().trim(),
            trimToNull(cmd.actorId()) == null ? "system" : cmd.actorId().trim(),
            cmd.operationId(),
            cmd.sourceId(),
            cmd.reason());
    return new AdjustmentReceipt(
        cmd.operationId() != null ? cmd.operationId() : cmd.sourceId(),
        cancelled,
        cancelled > 0 ? "CANCELLED" : "NOOP");
  }

  MemberSyncReceipt executeAutomationSyncMember(final AttendanceMemberSyncCommand cmd) {
    if (cmd == null
        || trimToNull(cmd.tenantId()) == null
        || trimToNull(cmd.userId()) == null
        || cmd.action() == null) {
      throw badRequest(
          "ATTENDANCE_MEMBER_SYNC_INVALID",
          "attendance.error.memberSyncInvalid",
          "考勤成员同步参数不完整");
    }
    String tenantId = cmd.tenantId().trim();
    String workspace = tenantWorkspace(tenantId);
    final String uid = cmd.userId().trim();
    final Instant now = clock.instant();
    List<AttendanceGroupEntity> groups = repository.findGroups(workspace);

    if (cmd.action() == MemberSyncAction.REMOVE_FROM_ALL) {
      for (AttendanceGroupEntity g : groups) {
        List<String> members = new ArrayList<>(readStringList(g.getMemberUserIdsJson()));
        if (members.remove(uid)) {
          g.setMemberUserIdsJson(writeJson(members));
          g.setUpdatedAt(now);
          g.setUpdatedBy(cmd.actorId());
          repository.saveGroup(g);
        }
      }
      String fromDate =
          trimToNull(cmd.effectiveDate()) != null
              ? parseIsoDate(cmd.effectiveDate()).toString()
              : LocalDate.ofInstant(now, ZoneId.of(DEFAULT_TIME_ZONE)).toString();
      int removedRosters = repository.deleteFutureRosters(workspace, uid, fromDate);
      return new MemberSyncReceipt(
          uid, null, MemberSyncAction.REMOVE_FROM_ALL.name(), removedRosters);
    }

    // JOIN_DEFAULT_OR_GROUP: enroll into specified group or default group (creating one if empty)
    AttendanceGroupEntity target = null;
    if (trimToNull(cmd.targetGroupId()) != null) {
      target = repository.findGroup(workspace, cmd.targetGroupId().trim()).orElse(null);
    }
    if (target == null) {
      target =
          groups.stream()
              .filter(AttendanceGroupEntity::isDefaultGroup)
              .findFirst()
              .orElse(groups.isEmpty() ? null : groups.get(0));
    }
    if (target == null) {
      target = new AttendanceGroupEntity();
      target.setId(UUID.randomUUID().toString());
      target.setWorkspace(workspace);
      target.setName("默认标准考勤组");
      target.setTimeZone(DEFAULT_TIME_ZONE);
      target.setShiftStartTime(DEFAULT_SHIFT_START);
      target.setShiftEndTime(DEFAULT_SHIFT_END);
      target.setGraceMinutes(5);
      target.setAllowFieldWork(true);
      target.setRequireFieldWorkPhoto(false);
      target.setRejectMockLocation(true);
      target.setGeofencesJson("[]");
      target.setWifiWhitelistJson("[]");
      target.setSchedulingMode(SchedulingMode.FIXED.name());
      target.setDepartmentIdsJson("[]");
      target.setMemberUserIdsJson("[]");
      target.setExcludedUserIdsJson("[]");
      target.setDefaultGroup(true);
      target.setCreatedAt(now);
      target.setCreatedBy(cmd.actorId());
    }
    // Remove from any other group first so membership stays unambiguous
    for (AttendanceGroupEntity other : groups) {
      if (!other.getId().equals(target.getId())) {
        List<String> otherMembers = new ArrayList<>(readStringList(other.getMemberUserIdsJson()));
        if (otherMembers.remove(uid)) {
          other.setMemberUserIdsJson(writeJson(otherMembers));
          other.setUpdatedAt(now);
          other.setUpdatedBy(cmd.actorId());
          repository.saveGroup(other);
        }
      }
    }
    LinkedHashSet<String> targetMembers =
        new LinkedHashSet<>(readStringList(target.getMemberUserIdsJson()));
    targetMembers.add(uid);
    target.setMemberUserIdsJson(writeJson(new ArrayList<>(targetMembers)));
    target.setUpdatedAt(now);
    target.setUpdatedBy(cmd.actorId());
    AttendanceGroupEntity saved = repository.saveGroup(target);
    return new MemberSyncReceipt(
        uid, saved.getId(), MemberSyncAction.JOIN_DEFAULT_OR_GROUP.name(), 0);
  }

  PeriodLockReceipt executeAutomationLockPeriod(final AttendanceLockPeriodCommand cmd) {
    if (cmd == null || trimToNull(cmd.tenantId()) == null || trimToNull(cmd.yearMonth()) == null) {
      throw badRequest(
          "ATTENDANCE_LOCK_INVALID", "attendance.error.lockInvalid", "考勤锁账参数不完整");
    }
    String tenantId = cmd.tenantId().trim();
    String workspace = tenantWorkspace(tenantId);
    String ym = normalizeYearMonth(cmd.yearMonth(), ZoneId.of(DEFAULT_TIME_ZONE));
    PeriodLockView view =
        lockPeriodInternal(
            workspace,
            tenantId,
            ym,
            trimToNull(cmd.actorId()) == null ? "system" : cmd.actorId().trim(),
            cmd.sourceSubmissionId());
    return new PeriodLockReceipt(view.yearMonth(), view.status().name());
  }

  List<TeamMonthlySummaryRow> executeAutomationMonthlyRollup(
      final String tenantId, final String yearMonth) {
    String workspace = tenantWorkspace(tenantId);
    String ym = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    return computeTeamMonthlyRollup(workspace, tenantId.trim(), ym, null, null, null);
  }

  // --- Shared Settlement, Locking & Directory Mechanics ---

  AttendanceDailyLedgerEntity settleAndPersistDay(
      final String workspace,
      final String tenantId,
      final String userId,
      final String orgId,
      final LocalDate workDate,
      final List<AttendanceGroupView> groups,
      final Map<String, ShiftView> shiftsById,
      final Map<String, WorkCalendarSnapshot> calendarsOrNull) {
    final AttendanceGroupView group = configSupport.resolveGroupFromList(groups, userId, orgId);
    ZoneId zone = safeZone(group.timeZone());
    String wd = workDate.toString();
    WorkCalendarSnapshot cal =
        calendarsOrNull != null
            ? AttendanceRosterSupport.pickCalendar(calendarsOrNull, group.workCalendarCode())
            : AttendanceRosterSupport.resolveCalendar(
                workCalendarDirectory, tenantId, group.workCalendarCode());
    AttendanceRosterEntity roster = repository.findRoster(workspace, userId, wd).orElse(null);
    final DayType dayType = AttendanceLedgerCalculator.resolveDayType(workDate, cal, roster);
    final ShiftView shift = configSupport.resolveEffectiveShift(group, roster, shiftsById);

    List<AttendancePunchEntity> punches = repository.findPunchesByDate(workspace, userId, wd);
    List<AttendanceAdjustmentEntity> activeAdj =
        repository.findActiveAdjustmentsByUserDate(workspace, userId, wd);
    final Instant now = clock.instant();
    final AttendanceLedgerCalculator.DailySettlement settled =
        AttendanceLedgerCalculator.settle(workDate, zone, now, dayType, shift, punches, activeAdj);

    AttendanceDailyLedgerEntity entity =
        repository.findDailyLedger(workspace, userId, wd).orElse(null);
    if (entity == null) {
      entity = new AttendanceDailyLedgerEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setWorkspace(workspace);
      entity.setUserId(userId);
      entity.setWorkDate(wd);
    }
    entity.setGroupId(group.id());
    entity.setShiftId(shift == null ? null : shift.id());
    entity.setShiftName(shift == null ? null : shift.name());
    entity.setDayType(dayType.name());
    entity.setStatus(settled.status().name());
    entity.setCheckInAt(settled.checkInAt());
    entity.setCheckOutAt(settled.checkOutAt());
    entity.setLateMinutes(settled.lateMinutes());
    entity.setEarlyLeaveMinutes(settled.earlyLeaveMinutes());
    entity.setWorkMinutes(settled.workMinutes());
    entity.setOvertimeMinutes(settled.overtimeMinutes());
    entity.setLeaveDays(settled.leaveDays());
    entity.setTripDays(settled.tripDays());
    entity.setFieldWorkCount(settled.fieldWorkCount());
    entity.setMissingPunchCount(settled.missingPunchCount());
    entity.setAbnormal(settled.abnormal());
    entity.setSummaryNote(settled.summaryNote());
    entity.setRecalculatedAt(now);
    return repository.saveDailyLedger(entity);
  }

  PeriodLockStatus periodLockStatus(final String workspace, final String yearMonth) {
    return repository
        .findPeriodLock(workspace, yearMonth)
        .map(l -> PeriodLockStatus.valueOf(l.getStatus()))
        .orElse(PeriodLockStatus.OPEN);
  }

  void requirePeriodUnlocked(final String workspace, final String yearMonth) {
    if (periodLockStatus(workspace, yearMonth) == PeriodLockStatus.LOCKED) {
      throw new AttendanceException(
          409,
          "ATTENDANCE_PERIOD_LOCKED",
          "attendance.error.periodLocked",
          yearMonth + " 考勤周期已月结锁账，禁止新增打卡、改排班或调整记录");
    }
  }

  List<MemberSnapshot> loadAllActiveMembers(final String tenantId) {
    if (contactsDirectory == null || tenantId == null || "__platform__".equals(tenantId)) {
      return List.of();
    }
    try {
      return contactsDirectory.listActiveMembers(tenantId);
    } catch (RuntimeException ex) {
      return List.of();
    }
  }

  Map<String, MemberSnapshot> loadMemberMap(final String tenantId) {
    Map<String, MemberSnapshot> map = new LinkedHashMap<>();
    for (MemberSnapshot m : loadAllActiveMembers(tenantId)) {
      map.put(m.userId(), m);
    }
    return map;
  }

  List<MemberSnapshot> loadVisibleMembers(final ActorScope actor, final String orgIdFilter) {
    Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    Set<String> allowed = allowedUserIdsForTeamView(actor, orgIdFilter, memberMap);
    List<MemberSnapshot> result = new ArrayList<>();
    for (MemberSnapshot m : memberMap.values()) {
      if (allowed == null || allowed.contains(m.userId())) {
        result.add(m);
      }
    }
    if (result.isEmpty() && memberMap.isEmpty()) {
      result.add(
          new MemberSnapshot(
              actor.userId(), "当前用户", null, null, null, null, actor.orgId(), null, null));
    }
    return result;
  }

  Set<String> allowedUserIdsForTeamView(
      final ActorScope actor,
      final String orgIdFilter,
      final Map<String, MemberSnapshot> memberMap) {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    boolean admin = AuthorizationScopeGuards.isPlatformAdministrator(ctx);
    String requestedOrg = trimToNull(orgIdFilter);

    if (admin || ctx == null) {
      if (requestedOrg == null) {
        return null;
      }
      Set<String> inOrg = new HashSet<>();
      for (MemberSnapshot m : memberMap.values()) {
        if (requestedOrg.equals(m.orgId())) {
          inOrg.add(m.userId());
        }
      }
      return inOrg;
    }

    String scopeType = ctx.getDataScopeType();
    if ("ALL".equals(scopeType) || scopeType == null) {
      if (requestedOrg == null) {
        return null;
      }
      Set<String> inOrg = new HashSet<>();
      for (MemberSnapshot m : memberMap.values()) {
        if (requestedOrg.equals(m.orgId())) {
          inOrg.add(m.userId());
        }
      }
      return inOrg;
    }
    if ("SELF".equals(scopeType)) {
      return Set.of(actor.userId());
    }
    // DEPT / CUSTOM
    Set<String> allowedDepts = ctx.getDeptIds() == null ? Set.of() : ctx.getDeptIds();
    Set<String> allowedUsers = new HashSet<>();
    if (Boolean.TRUE.equals(ctx.getDataScopeIncludeSelf()) || allowedDepts.isEmpty()) {
      allowedUsers.add(actor.userId());
    }
    for (MemberSnapshot m : memberMap.values()) {
      if (m.orgId() != null && allowedDepts.contains(m.orgId())) {
        if (requestedOrg == null || requestedOrg.equals(m.orgId())) {
          allowedUsers.add(m.userId());
        }
      }
    }
    return allowedUsers;
  }

  static String memberDisplayName(final MemberSnapshot member) {
    if (member == null) {
      return "";
    }
    if (member.explicitName() != null && !member.explicitName().isBlank()) {
      return member.explicitName();
    }
    if (member.nickname() != null && !member.nickname().isBlank()) {
      return member.nickname();
    }
    return member.email() != null ? member.email() : member.userId();
  }

  PunchRecordView toPunchView(final AttendancePunchEntity entity) {
    return new PunchRecordView(
        entity.getId(),
        entity.getWorkDate(),
        PunchType.valueOf(entity.getPunchType()),
        PunchResultStatus.valueOf(entity.getStatus()),
        entity.getPunchedAt(),
        entity.getLatitude(),
        entity.getLongitude(),
        entity.getAccuracyMeters(),
        entity.getCoordinateSystem() == null
            ? null
            : CoordinateSystem.valueOf(entity.getCoordinateSystem()),
        entity.getDistanceMeters(),
        entity.getMatchedSiteName(),
        entity.getMatchedWifiSsid(),
        entity.getAddress(),
        entity.isFieldWork(),
        entity.getFieldWorkReason(),
        entity.getPhotoAttachmentId());
  }

  AdjustmentView toAdjustmentView(
      final AttendanceAdjustmentEntity entity, final MemberSnapshot member) {
    return new AdjustmentView(
        entity.getId(),
        entity.getUserId(),
        member == null ? entity.getUserId() : memberDisplayName(member),
        entity.getWorkDate(),
        AdjustmentType.valueOf(entity.getAdjustmentType()),
        entity.getLeaveType(),
        entity.getDurationHours(),
        entity.getDurationDays(),
        entity.getEffectiveTime(),
        entity.getSourceType(),
        entity.getSourceId(),
        entity.getOperationId(),
        AdjustmentStatus.valueOf(entity.getStatus()),
        entity.getRemark(),
        entity.getCreatedAt());
  }

  DailyLedgerView toDailyLedgerView(
      final AttendanceDailyLedgerEntity ledger,
      final MemberSnapshot member,
      final Map<String, String> groupNames) {
    return new DailyLedgerView(
        ledger.getId(),
        ledger.getUserId(),
        member == null ? null : memberDisplayName(member),
        member == null ? null : member.orgName(),
        ledger.getGroupId(),
        ledger.getGroupId() == null
            ? null
            : groupNames.getOrDefault(ledger.getGroupId(), ledger.getGroupId()),
        ledger.getShiftId(),
        ledger.getShiftName(),
        ledger.getWorkDate(),
        DayType.valueOf(ledger.getDayType()),
        DailyStatus.valueOf(ledger.getStatus()),
        ledger.getCheckInAt(),
        ledger.getCheckOutAt(),
        ledger.getLateMinutes(),
        ledger.getEarlyLeaveMinutes(),
        ledger.getWorkMinutes(),
        ledger.getOvertimeMinutes(),
        ledger.getLeaveDays(),
        ledger.getTripDays(),
        ledger.getFieldWorkCount(),
        ledger.getMissingPunchCount(),
        ledger.isAbnormal(),
        ledger.getSummaryNote(),
        ledger.getRecalculatedAt());
  }

  PeriodLockView toPeriodLockView(final AttendancePeriodLockEntity entity) {
    return new PeriodLockView(
        entity.getYearMonth(),
        PeriodLockStatus.valueOf(entity.getStatus()),
        entity.getLockedBy(),
        entity.getLockedAt(),
        entity.getUnlockReason(),
        entity.getSourceSubmissionId());
  }

  ActorScope currentActor() {
    var context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    String tenant =
        context.getScopeType() == AuthorizationScopeType.SYSTEM
            ? "__system__"
            : context.getScopeType() == AuthorizationScopeType.PLATFORM
                ? "__platform__"
                : trimToNull(context.getAttribute("X-Tenant-Id"));
    if (tenant == null) {
      throw new AccessDeniedException("缺少工作空间标识");
    }
    String orgId = trimToNull(context.getAttribute("X-Org-Dept-Id"));
    return new ActorScope(
        context.getUserId(), context.getScopeType().name() + ":" + tenant, tenant, orgId);
  }

  static String tenantWorkspace(final String tenantId) {
    return AuthorizationScopeType.TENANT.name() + ":" + tenantId.trim();
  }

  String normalizeYearMonth(final String raw, final ZoneId zone) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return YearMonth.from(LocalDate.ofInstant(clock.instant(), zone)).toString();
    }
    try {
      return YearMonth.parse(trimmed).toString();
    } catch (RuntimeException ex) {
      throw badRequest(
          "ATTENDANCE_INVALID_MONTH", "attendance.error.invalidMonth", "月份格式须为 yyyy-MM");
    }
  }

  static LocalDate parseIsoDate(final String raw) {
    try {
      return LocalDate.parse(raw.trim());
    } catch (RuntimeException ex) {
      throw badRequest(
          "ATTENDANCE_INVALID_DATE", "attendance.error.invalidDate", "日期格式须为 yyyy-MM-dd");
    }
  }

  // --- Private Internal Helpers ---

  private List<AdjustmentView> upsertAdjustmentInternal(
      final String workspace,
      final String tenantId,
      final String actorId,
      final AdjustmentInput input,
      final Map<String, MemberSnapshot> memberMap) {
    if (input == null
        || trimToNull(input.userId()) == null
        || trimToNull(input.startDate()) == null
        || input.adjustmentType() == null) {
      throw badRequest(
          "ATTENDANCE_ADJUSTMENT_INVALID",
          "attendance.error.adjustmentInvalid",
          "考勤调整单缺少员工、日期或类型");
    }
    LocalDate start = parseIsoDate(input.startDate());
    LocalDate end = trimToNull(input.endDate()) == null ? start : parseIsoDate(input.endDate());
    if (end.isBefore(start)
        || Duration.between(start.atStartOfDay(), end.atStartOfDay()).toDays() > MAX_RECALC_DAYS) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE",
          "attendance.error.invalidRange",
          "调整日期区间无效或超过 62 天");
    }
    final String uid = input.userId().trim();
    final String baseOp =
        trimToNull(input.operationId()) != null
            ? input.operationId().trim()
            : ("manual:" + UUID.randomUUID());

    // Verify none of the covered months are locked
    Set<String> months = new HashSet<>();
    for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
      String ym = YearMonth.from(d).toString();
      if (months.add(ym)) {
        requirePeriodUnlocked(workspace, ym);
      }
    }

    final int dayCount =
        (int) Duration.between(start.atStartOfDay(), end.atStartOfDay()).toDays() + 1;
    final BigDecimal perDayDays =
        input.durationDays() != null && input.durationDays().compareTo(BigDecimal.ZERO) > 0
            ? (dayCount == 1
                ? input.durationDays()
                : input.durationDays()
                    .divide(BigDecimal.valueOf(dayCount), 2, RoundingMode.HALF_UP)
                    .min(BigDecimal.ONE))
            : BigDecimal.ONE;
    final BigDecimal perDayHours =
        input.durationHours() != null && input.durationHours().compareTo(BigDecimal.ZERO) > 0
            ? (dayCount == 1
                ? input.durationHours()
                : input.durationHours()
                    .divide(BigDecimal.valueOf(dayCount), 2, RoundingMode.HALF_UP))
            : null;

    final List<AttendanceGroupView> groups = configSupport.listGroups(workspace);
    final Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(workspace);
    final Map<String, WorkCalendarSnapshot> calendars =
        AttendanceRosterSupport.loadCalendarsMap(workCalendarDirectory, tenantId);
    final MemberSnapshot member = memberMap.get(uid);
    final Instant now = clock.instant();
    List<AdjustmentView> result = new ArrayList<>(dayCount);

    for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
      String wd = d.toString();
      String opKey = dayCount == 1 ? trimMax(baseOp, 160) : trimMax(baseOp + ":" + wd, 160);
      AttendanceAdjustmentEntity entity =
          repository.findAdjustmentByOperationId(workspace, opKey).orElse(null);
      if (entity == null) {
        entity = new AttendanceAdjustmentEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setWorkspace(workspace);
        entity.setOperationId(opKey);
        entity.setCreatedAt(now);
        entity.setCreatedBy(actorId);
      }
      entity.setUserId(uid);
      entity.setWorkDate(wd);
      entity.setAdjustmentType(input.adjustmentType().name());
      entity.setLeaveType(trimMax(input.leaveType(), 64));
      entity.setDurationHours(perDayHours);
      entity.setDurationDays(
          input.adjustmentType() == AdjustmentType.LEAVE
                  || input.adjustmentType() == AdjustmentType.BUSINESS_TRIP
              ? perDayDays
              : null);
      entity.setEffectiveTime(trimMax(input.effectiveTime(), 16));
      entity.setSourceType(
          trimMax(input.sourceType() == null ? "MANUAL" : input.sourceType(), 48));
      entity.setSourceId(trimMax(input.sourceId(), 128));
      entity.setStatus(AdjustmentStatus.ACTIVE.name());
      entity.setRemark(trimMax(input.remark(), 500));
      entity.setUpdatedAt(now);
      entity.setUpdatedBy(actorId);
      AttendanceAdjustmentEntity saved = repository.saveAdjustment(entity);
      result.add(toAdjustmentView(saved, member));

      settleAndPersistDay(
          workspace,
          tenantId,
          uid,
          member == null ? null : member.orgId(),
          d,
          groups,
          shiftsById,
          calendars);
    }
    return result;
  }

  private int cancelAdjustmentInternal(
      final String workspace,
      final String tenantId,
      final String actorId,
      final String operationId,
      final String sourceId,
      final String reason) {
    List<AttendanceAdjustmentEntity> matches = new ArrayList<>();
    if (trimToNull(operationId) != null) {
      repository
          .findAdjustmentByOperationId(workspace, operationId.trim())
          .ifPresent(matches::add);
    }
    if (matches.isEmpty() && trimToNull(sourceId) != null) {
      matches.addAll(repository.findAdjustmentsBySourceId(workspace, sourceId.trim()));
    }
    if (matches.isEmpty()) {
      return 0;
    }
    final Instant now = clock.instant();
    final List<AttendanceGroupView> groups = configSupport.listGroups(workspace);
    final Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(workspace);
    final Map<String, WorkCalendarSnapshot> calendars =
        AttendanceRosterSupport.loadCalendarsMap(workCalendarDirectory, tenantId);
    final Map<String, MemberSnapshot> memberMap = loadMemberMap(tenantId);
    int cancelled = 0;

    for (AttendanceAdjustmentEntity adj : matches) {
      if (AdjustmentStatus.CANCELLED.name().equals(adj.getStatus())) {
        continue;
      }
      LocalDate ld = parseIsoDate(adj.getWorkDate());
      requirePeriodUnlocked(workspace, YearMonth.from(ld).toString());
      adj.setStatus(AdjustmentStatus.CANCELLED.name());
      if (trimToNull(reason) != null) {
        adj.setRemark(
            trimMax(
                (adj.getRemark() == null ? "" : adj.getRemark() + " | 销假/冲销：") + reason.trim(),
                500));
      }
      adj.setUpdatedAt(now);
      adj.setUpdatedBy(actorId);
      repository.saveAdjustment(adj);
      cancelled++;

      MemberSnapshot m = memberMap.get(adj.getUserId());
      settleAndPersistDay(
          workspace,
          tenantId,
          adj.getUserId(),
          m == null ? null : m.orgId(),
          ld,
          groups,
          shiftsById,
          calendars);
    }
    return cancelled;
  }

  private int recalculateInternal(
      final String workspace,
      final String tenantId,
      final LocalDate from,
      final LocalDate to,
      final List<String> explicitUserIds) {
    final List<AttendanceGroupView> groups = configSupport.listGroups(workspace);
    final Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(workspace);
    final Map<String, WorkCalendarSnapshot> calendars =
        AttendanceRosterSupport.loadCalendarsMap(workCalendarDirectory, tenantId);
    final Map<String, MemberSnapshot> memberMap = loadMemberMap(tenantId);

    LinkedHashSet<String> targetUsers = new LinkedHashSet<>();
    if (explicitUserIds != null && !explicitUserIds.isEmpty()) {
      for (String u : explicitUserIds) {
        if (trimToNull(u) != null) {
          targetUsers.add(u.trim());
        }
      }
    } else {
      targetUsers.addAll(memberMap.keySet());
      for (AttendancePunchEntity p :
          repository.findPunchesByDateRange(workspace, from.toString(), to.toString())) {
        targetUsers.add(p.getUserId());
      }
      for (AttendanceRosterEntity r :
          repository.findRostersByDateRange(workspace, from.toString(), to.toString())) {
        targetUsers.add(r.getUserId());
      }
      for (AttendanceAdjustmentEntity a :
          repository.findActiveAdjustmentsByDateRange(workspace, from.toString(), to.toString())) {
        targetUsers.add(a.getUserId());
      }
    }

    int count = 0;
    for (String uid : targetUsers) {
      MemberSnapshot m = memberMap.get(uid);
      for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
        settleAndPersistDay(
            workspace,
            tenantId,
            uid,
            m == null ? null : m.orgId(),
            d,
            groups,
            shiftsById,
            calendars);
        count++;
      }
    }
    return count;
  }

  private List<TeamMonthlySummaryRow> computeTeamMonthlyRollup(
      final String workspace,
      final String tenantId,
      final String yearMonth,
      final String orgId,
      final String keyword,
      final ActorScope actorOrNull) {
    YearMonth ym = YearMonth.parse(yearMonth);
    LocalDate from = ym.atDay(1);
    LocalDate to = ym.atEndOfMonth();
    final Map<String, MemberSnapshot> memberMap = loadMemberMap(tenantId);
    final Set<String> allowedUsers =
        actorOrNull == null ? null : allowedUserIdsForTeamView(actorOrNull, orgId, memberMap);

    List<AttendanceDailyLedgerEntity> ledgers =
        repository.findDailyLedgersByDateRange(workspace, from.toString(), to.toString());
    Map<String, List<AttendanceDailyLedgerEntity>> byUser = new LinkedHashMap<>();
    for (AttendanceDailyLedgerEntity d : ledgers) {
      if (allowedUsers != null && !allowedUsers.contains(d.getUserId())) {
        continue;
      }
      byUser.computeIfAbsent(d.getUserId(), k -> new ArrayList<>()).add(d);
    }
    // Include active members with no ledger rows yet so HR sees the complete roster
    for (MemberSnapshot m : memberMap.values()) {
      if (allowedUsers != null && !allowedUsers.contains(m.userId())) {
        continue;
      }
      byUser.computeIfAbsent(m.userId(), k -> new ArrayList<>());
    }

    final List<AttendanceGroupView> groups = configSupport.listGroups(workspace);
    final String kw = trimToNull(keyword) == null ? null : keyword.trim().toLowerCase();
    List<TeamMonthlySummaryRow> rows = new ArrayList<>();

    for (var entry : byUser.entrySet()) {
      String uid = entry.getKey();
      MemberSnapshot m = memberMap.get(uid);
      String name = m == null ? null : memberDisplayName(m);
      if (kw != null
          && !(name != null && name.toLowerCase().contains(kw))
          && !(m != null && m.orgName() != null && m.orgName().toLowerCase().contains(kw))) {
        continue;
      }
      AttendanceGroupView grp =
          configSupport.resolveGroupFromList(groups, uid, m == null ? null : m.orgId());
      int scheduledWorkDays = 0;
      int actualWorkDays = 0;
      int normalDays = 0;
      int lateCount = 0;
      int lateMinutes = 0;
      int earlyLeaveCount = 0;
      int earlyLeaveMinutes = 0;
      int missingPunchCount = 0;
      int absentDays = 0;
      BigDecimal leaveDays = BigDecimal.ZERO;
      BigDecimal tripDays = BigDecimal.ZERO;
      int fieldWorkCount = 0;
      int workMinutes = 0;
      int overtimeMinutes = 0;
      int abnormalDays = 0;

      for (AttendanceDailyLedgerEntity d : entry.getValue()) {
        DayType dt = DayType.valueOf(d.getDayType());
        DailyStatus st = DailyStatus.valueOf(d.getStatus());
        if (dt == DayType.WORKDAY || dt == DayType.MAKEUP_WORKDAY) {
          scheduledWorkDays++;
        }
        if (st == DailyStatus.NORMAL
            || st == DailyStatus.LATE
            || st == DailyStatus.EARLY_LEAVE
            || st == DailyStatus.LATE_AND_EARLY
            || st == DailyStatus.FIELD_WORK
            || st == DailyStatus.BUSINESS_TRIP) {
          actualWorkDays++;
        }
        if (st == DailyStatus.NORMAL
            || st == DailyStatus.FIELD_WORK
            || st == DailyStatus.BUSINESS_TRIP) {
          normalDays++;
        }
        if (d.getLateMinutes() > 0) {
          lateCount++;
          lateMinutes += d.getLateMinutes();
        }
        if (d.getEarlyLeaveMinutes() > 0) {
          earlyLeaveCount++;
          earlyLeaveMinutes += d.getEarlyLeaveMinutes();
        }
        missingPunchCount += d.getMissingPunchCount();
        if (st == DailyStatus.ABSENT) {
          absentDays++;
        }
        leaveDays = leaveDays.add(d.getLeaveDays() == null ? BigDecimal.ZERO : d.getLeaveDays());
        tripDays = tripDays.add(d.getTripDays() == null ? BigDecimal.ZERO : d.getTripDays());
        fieldWorkCount += d.getFieldWorkCount();
        workMinutes += d.getWorkMinutes();
        overtimeMinutes += d.getOvertimeMinutes();
        if (d.isAbnormal()) {
          abnormalDays++;
        }
      }

      rows.add(
          new TeamMonthlySummaryRow(
              uid,
              name,
              m == null ? null : m.orgId(),
              m == null ? null : m.orgName(),
              grp.name(),
              scheduledWorkDays,
              actualWorkDays,
              normalDays,
              lateCount,
              lateMinutes,
              earlyLeaveCount,
              earlyLeaveMinutes,
              missingPunchCount,
              absentDays,
              leaveDays.setScale(2, RoundingMode.HALF_UP),
              tripDays.setScale(2, RoundingMode.HALF_UP),
              fieldWorkCount,
              BigDecimal.valueOf(workMinutes)
                  .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP),
              BigDecimal.valueOf(overtimeMinutes)
                  .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP),
              abnormalDays));
    }
    rows.sort(
        Comparator.comparing(
            TeamMonthlySummaryRow::userName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
    return rows;
  }

  private PeriodLockView lockPeriodInternal(
      final String workspace,
      final String tenantId,
      final String yearMonth,
      final String actorId,
      final String sourceSubmissionId) {
    YearMonth ym = YearMonth.parse(yearMonth);
    recalculateInternal(workspace, tenantId, ym.atDay(1), ym.atEndOfMonth(), null);
    final List<TeamMonthlySummaryRow> snapshot =
        computeTeamMonthlyRollup(workspace, tenantId, yearMonth, null, null, null);
    final Instant now = clock.instant();
    AttendancePeriodLockEntity entity =
        repository.findPeriodLock(workspace, yearMonth).orElse(null);
    if (entity == null) {
      entity = new AttendancePeriodLockEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setWorkspace(workspace);
      entity.setYearMonth(yearMonth);
      entity.setCreatedAt(now);
    }
    entity.setStatus(PeriodLockStatus.LOCKED.name());
    entity.setLockedBy(actorId);
    entity.setLockedAt(now);
    entity.setUnlockReason(null);
    entity.setSourceSubmissionId(trimMax(sourceSubmissionId, 128));
    entity.setSnapshotJson(writeJson(snapshot));
    entity.setUpdatedAt(now);
    return toPeriodLockView(repository.savePeriodLock(entity));
  }

  private PeriodLockView getPeriodLockInternal(final String workspace, final String yearMonth) {
    return repository
        .findPeriodLock(workspace, yearMonth)
        .map(this::toPeriodLockView)
        .orElseGet(
            () -> new PeriodLockView(yearMonth, PeriodLockStatus.OPEN, null, null, null, null));
  }

  record ActorScope(String userId, String workspace, String tenantId, String orgId) {}
}
