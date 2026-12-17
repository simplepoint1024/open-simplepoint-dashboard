package org.simplepoint.plugin.attendance.service;

import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.badRequest;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.groupNameMap;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.safeZone;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.syntheticShiftFromGroup;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.trimMax;
import static org.simplepoint.plugin.attendance.service.AttendanceConfigSupport.trimToNull;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AdjustmentReceipt;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceCancelAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceLockPeriodCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceMemberSyncCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncReceipt;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.PeriodLockReceipt;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceCapabilitiesView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.BatchRosterCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyLedgerPageView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyLedgerView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.GeofenceSite;
import org.simplepoint.plugin.attendance.api.AttendanceModels.MonthlyRosterView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.MonthlySummaryView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchAuditPageView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchAuditView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchRecordView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RecalculateCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ReminderDispatchResult;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterRowView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ServerTimeView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryRow;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TodayAttendanceView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.WifiWhitelistEntry;
import org.simplepoint.plugin.attendance.api.AttendanceService;
import org.simplepoint.plugin.attendance.api.GeoCoordinateNormalizer;
import org.simplepoint.plugin.attendance.api.entity.AttendanceAdjustmentEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.attendance.service.AttendanceSettlementSupport.ActorScope;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Server-authoritative attendance domain service supporting multi-shift definitions, work-calendar
 * holiday/makeup integration, per-day roster scheduling, geofence/Wi-Fi anti-cheat punching,
 * leave/makeup/overtime/trip adjustment overlays, daily ledger settlement, monthly period locking,
 * and missing-punch reminders.
 */
@Service
@Transactional(readOnly = true)
public class AttendanceServiceImpl implements AttendanceService {

  private final AttendanceRepository repository;
  private final Clock clock;
  private final AttendanceConfigSupport configSupport;
  private final AttendanceSettlementSupport settlementSupport;
  private final AttendanceRosterSupport rosterSupport;
  private final AttendanceReminderAndExportSupport reminderAndExportSupport;

  /** Creates the attendance service backed by the system UTC clock (unit-test compatible). */
  public AttendanceServiceImpl(final AttendanceRepository repository) {
    this(repository, Clock.systemUTC(), null, null, null);
  }

  AttendanceServiceImpl(final AttendanceRepository repository, final Clock clock) {
    this(repository, clock, null, null, null);
  }

  AttendanceServiceImpl(
      final AttendanceRepository repository,
      final Clock clock,
      final WorkCalendarDirectory workCalendarDirectory,
      final ContactsDirectory contactsDirectory,
      final NotificationDeliveryService notificationDeliveryService) {
    this.repository = repository;
    this.clock = clock;
    this.configSupport = new AttendanceConfigSupport(repository, clock, contactsDirectory);
    this.settlementSupport =
        new AttendanceSettlementSupport(
            repository, clock, workCalendarDirectory, contactsDirectory, this.configSupport);
    this.rosterSupport =
        new AttendanceRosterSupport(
            repository, clock, workCalendarDirectory, this.configSupport, this.settlementSupport);
    this.reminderAndExportSupport =
        new AttendanceReminderAndExportSupport(
            repository,
            clock,
            notificationDeliveryService,
            this.configSupport,
            this.rosterSupport,
            this.settlementSupport);
  }

  /** Spring modular injection constructor wiring optional remote directories and notification ports. */
  @Autowired
  public AttendanceServiceImpl(
      final AttendanceRepository repository,
      final ObjectProvider<WorkCalendarDirectory> workCalendarDirectoryProvider,
      final ObjectProvider<ContactsDirectory> contactsDirectoryProvider,
      final ObjectProvider<NotificationDeliveryService> notificationDeliveryProvider) {
    this(
        repository,
        Clock.systemUTC(),
        workCalendarDirectoryProvider == null
            ? null
            : workCalendarDirectoryProvider.getIfAvailable(),
        contactsDirectoryProvider == null ? null : contactsDirectoryProvider.getIfAvailable(),
        notificationDeliveryProvider == null
            ? null
            : notificationDeliveryProvider.getIfAvailable());
  }

  @Override
  public AttendanceCapabilitiesView capabilities() {
    ActorScope actor = settlementSupport.currentActor();
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    final boolean canManage =
        AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "attendance.groups.manage");
    final boolean canViewTeam =
        canManage
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "attendance.team.view")
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "attendance.daily.view")
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "attendance.punches.view")
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "attendance.team-monthly.view")
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "attendance.rosters.view");
    final boolean canLock =
        AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "attendance.period.lock");
    AttendanceGroupView group =
        configSupport.resolveActiveGroupForUser(
            actor.workspace(), actor.tenantId(), actor.userId(), actor.orgId());
    return new AttendanceCapabilitiesView(
        canManage, canViewTeam, canLock, actor.tenantId(), group.timeZone());
  }

  @Override
  public ServerTimeView serverTime() {
    ActorScope actor = settlementSupport.currentActor();
    AttendanceGroupView group =
        configSupport.resolveActiveGroupForUser(
            actor.workspace(), actor.tenantId(), actor.userId(), actor.orgId());
    Instant now = clock.instant();
    return new ServerTimeView(now, now.toEpochMilli(), group.timeZone());
  }

  @Override
  public TodayAttendanceView today() {
    ActorScope actor = settlementSupport.currentActor();
    AttendanceGroupView group =
        configSupport.resolveActiveGroupForUser(
            actor.workspace(), actor.tenantId(), actor.userId(), actor.orgId());
    final Instant now = clock.instant();
    final ZoneId zone = safeZone(group.timeZone());
    final LocalDate todayDate = LocalDate.ofInstant(now, zone);
    final String workDate = todayDate.toString();
    Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(actor.workspace());
    WorkCalendarSnapshot calendar =
        rosterSupport.resolveCalendar(actor.tenantId(), group.workCalendarCode());
    AttendanceRosterEntity roster =
        repository.findRoster(actor.workspace(), actor.userId(), workDate).orElse(null);
    final DayType dayType = AttendanceLedgerCalculator.resolveDayType(todayDate, calendar, roster);
    final ShiftView shift = configSupport.resolveEffectiveShift(group, roster, shiftsById);

    List<AttendancePunchEntity> punchEntities =
        repository.findPunchesByDate(actor.workspace(), actor.userId(), workDate);
    final List<PunchRecordView> punches =
        punchEntities.stream().map(settlementSupport::toPunchView).toList();
    final PunchRecordView checkIn =
        punches.stream().filter(p -> p.punchType() == PunchType.CHECK_IN).findFirst().orElse(null);
    final PunchRecordView checkOut =
        punches.stream()
            .filter(p -> p.punchType() == PunchType.CHECK_OUT)
            .reduce((first, second) -> second)
            .orElse(null);

    List<AttendanceAdjustmentEntity> activeAdj =
        repository.findActiveAdjustmentsByUserDate(actor.workspace(), actor.userId(), workDate);
    AttendanceLedgerCalculator.DailySettlement settled =
        AttendanceLedgerCalculator.settle(
            todayDate, zone, now, dayType, shift, punchEntities, activeAdj);
    DailyLedgerView dailySummary =
        new DailyLedgerView(
            null,
            actor.userId(),
            null,
            null,
            group.id(),
            group.name(),
            shift == null ? null : shift.id(),
            shift == null ? null : shift.name(),
            workDate,
            dayType,
            settled.status(),
            settled.checkInAt(),
            settled.checkOutAt(),
            settled.lateMinutes(),
            settled.earlyLeaveMinutes(),
            settled.workMinutes(),
            settled.overtimeMinutes(),
            settled.leaveDays(),
            settled.tripDays(),
            settled.fieldWorkCount(),
            settled.missingPunchCount(),
            settled.abnormal(),
            settled.summaryNote(),
            now);

    return new TodayAttendanceView(
        workDate, now, group, checkIn, checkOut, punches, shift, dayType, dailySummary);
  }

  @Override
  @Transactional
  public PunchRecordView punch(final PunchCommand command) {
    if (command == null || command.punchType() == null) {
      throw badRequest(
          "ATTENDANCE_INVALID_COMMAND", "attendance.error.invalidCommand", "打卡参数无效");
    }
    final String idempotencyKey = trimToNull(command.idempotencyKey());
    if (idempotencyKey == null || idempotencyKey.length() > 128) {
      throw badRequest(
          "ATTENDANCE_IDEMPOTENCY_REQUIRED",
          "attendance.error.idempotencyRequired",
          "缺少有效的幂等键");
    }

    final ActorScope actor = settlementSupport.currentActor();
    Optional<AttendancePunchEntity> existing =
        repository.findPunchByIdempotencyKey(actor.workspace(), actor.userId(), idempotencyKey);
    if (existing.isPresent()) {
      return settlementSupport.toPunchView(existing.get());
    }

    final String nonce = trimToNull(command.nonce());
    if (nonce != null && repository.existsByNonce(actor.workspace(), actor.userId(), nonce)) {
      throw new AttendanceException(
          409,
          "ATTENDANCE_REPLAY_DETECTED",
          "attendance.error.replayDetected",
          "检测到重复的打卡防重放令牌");
    }

    final AttendanceGroupView group =
        configSupport.resolveActiveGroupForUser(
            actor.workspace(), actor.tenantId(), actor.userId(), actor.orgId());
    if (command.mockDetected() && group.rejectMockLocation()) {
      throw new AttendanceException(
          422,
          "ATTENDANCE_MOCK_LOCATION_REJECTED",
          "attendance.error.mockLocationRejected",
          "检测到模拟定位，本次打卡已被拒绝");
    }

    validateOptionalCoordinates(command);

    final String matchedWifiSsid =
        matchWifiWhitelist(group.wifiWhitelist(), command.wifiBssidHash());
    final GeofenceMatch geofenceMatch = evaluateGeofences(group.geofences(), command);
    boolean insideRule =
        matchedWifiSsid != null
            || geofenceMatch.matched()
            || (group.geofences().isEmpty() && group.wifiWhitelist().isEmpty());

    final Instant serverNow = clock.instant();
    final ZoneId zone = safeZone(group.timeZone());
    final Map<String, ShiftView> shiftsById = configSupport.loadShiftsMap(actor.workspace());
    final LocalDate workDate =
        resolvePunchWorkDate(actor, group, shiftsById, command.punchType(), serverNow, zone);
    settlementSupport.requirePeriodUnlocked(actor.workspace(), YearMonth.from(workDate).toString());

    AttendanceRosterEntity roster =
        repository.findRoster(actor.workspace(), actor.userId(), workDate.toString()).orElse(null);
    ShiftView shift = configSupport.resolveEffectiveShift(group, roster, shiftsById);

    final PunchResultStatus status;
    boolean effectiveFieldWork = false;
    final String fieldWorkReason = trimToNull(command.fieldWorkReason());
    final String photoAttachmentId = trimToNull(command.photoAttachmentId());

    if (command.mockDetected()) {
      status = PunchResultStatus.SUSPECTED_MOCK;
    } else if (insideRule && !command.isFieldWork()) {
      Instant firstCheckIn =
          command.punchType() == PunchType.CHECK_OUT
              ? repository
                  .findPunchesByDate(actor.workspace(), actor.userId(), workDate.toString())
                  .stream()
                  .filter(p -> PunchType.CHECK_IN.name().equals(p.getPunchType()))
                  .map(AttendancePunchEntity::getPunchedAt)
                  .findFirst()
                  .orElse(null)
              : null;
      ShiftView evalShift = shift != null ? shift : syntheticShiftFromGroup(group);
      status =
          AttendanceLedgerCalculator.evaluatePunchStatus(
              workDate, evalShift, zone, command.punchType(), serverNow, firstCheckIn);
    } else {
      if (!group.allowFieldWork()) {
        throw new AttendanceException(
            422,
            "ATTENDANCE_OUTSIDE_GEOFENCE",
            "attendance.error.outsideGeofence",
            "当前位置不在考勤范围内，且当前考勤组不允许外勤打卡");
      }
      if (!command.isFieldWork()) {
        throw new AttendanceException(
            422,
            "ATTENDANCE_OUTSIDE_GEOFENCE",
            "attendance.error.outsideGeofence",
            "当前位置不在有效考勤围栏或企业 Wi-Fi 范围内，请切换外勤打卡");
      }
      if (fieldWorkReason == null) {
        throw badRequest(
            "ATTENDANCE_FIELD_REASON_REQUIRED",
            "attendance.error.fieldWorkReasonRequired",
            "外勤打卡必须填写外勤事由");
      }
      if (group.requireFieldWorkPhoto() && photoAttachmentId == null) {
        throw badRequest(
            "ATTENDANCE_FIELD_PHOTO_REQUIRED",
            "attendance.error.fieldWorkPhotoRequired",
            "外勤打卡必须上传现场实时拍照附件");
      }
      effectiveFieldWork = true;
      status = PunchResultStatus.OUTSIDE_FIELD;
    }

    AttendancePunchEntity entity = new AttendancePunchEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setWorkspace(actor.workspace());
    entity.setUserId(actor.userId());
    entity.setGroupId(group.id());
    entity.setWorkDate(workDate.toString());
    entity.setPunchType(command.punchType().name());
    entity.setStatus(status.name());
    entity.setPunchedAt(serverNow);
    entity.setLatitude(command.latitude());
    entity.setLongitude(command.longitude());
    entity.setAccuracyMeters(command.accuracyMeters());
    entity.setCoordinateSystem(
        command.coordinateSystem() == null ? null : command.coordinateSystem().name());
    entity.setDistanceMeters(geofenceMatch.nearestDistanceMeters());
    entity.setMatchedSiteName(geofenceMatch.matchedSiteName());
    entity.setMatchedWifiSsid(matchedWifiSsid);
    entity.setAddress(trimMax(command.address(), 300));
    entity.setFieldWork(effectiveFieldWork);
    entity.setFieldWorkReason(trimMax(fieldWorkReason, 500));
    entity.setPhotoAttachmentId(trimMax(photoAttachmentId, 128));
    entity.setMockDetected(command.mockDetected());
    entity.setDeviceId(trimMax(command.deviceId(), 128));
    entity.setIdempotencyKey(idempotencyKey);
    entity.setNonce(nonce);
    entity.setCreatedAt(serverNow);
    repository.savePunch(entity);

    // Immediately settle daily ledger for this user & date
    settlementSupport.settleAndPersistDay(
        actor.workspace(),
        actor.tenantId(),
        actor.userId(),
        actor.orgId(),
        workDate,
        List.of(group),
        shiftsById,
        null);

    return settlementSupport.toPunchView(entity);
  }

  @Override
  public MonthlySummaryView monthly(final String yearMonth) {
    ActorScope actor = settlementSupport.currentActor();
    AttendanceGroupView group =
        configSupport.resolveActiveGroupForUser(
            actor.workspace(), actor.tenantId(), actor.userId(), actor.orgId());
    String normalizedMonth =
        settlementSupport.normalizeYearMonth(yearMonth, safeZone(group.timeZone()));
    List<PunchRecordView> punches =
        repository.findPunchesByMonth(actor.workspace(), actor.userId(), normalizedMonth).stream()
            .map(settlementSupport::toPunchView)
            .toList();
    Set<String> days = new HashSet<>();
    int normal = 0;
    int late = 0;
    int early = 0;
    int field = 0;
    for (PunchRecordView punch : punches) {
      days.add(punch.workDate());
      switch (punch.status()) {
        case NORMAL -> normal++;
        case LATE -> late++;
        case EARLY_LEAVE -> early++;
        case OUTSIDE_FIELD -> field++;
        default -> {}
      }
    }
    Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));
    List<DailyLedgerView> ledgers =
        repository.findDailyLedgersByUserMonth(actor.workspace(), actor.userId(), normalizedMonth)
            .stream()
            .map(d -> settlementSupport.toDailyLedgerView(d, null, groupNames))
            .toList();
    PeriodLockStatus lockStatus =
        settlementSupport.periodLockStatus(actor.workspace(), normalizedMonth);
    return new MonthlySummaryView(
        normalizedMonth, days.size(), normal, late, early, field, punches, ledgers, lockStatus);
  }

  // --- Shift Management ---

  @Override
  public List<ShiftView> listShifts() {
    return configSupport.listShifts(settlementSupport.currentActor().workspace());
  }

  @Override
  @Transactional
  public ShiftView saveShift(final ShiftInput input) {
    ActorScope actor = settlementSupport.currentActor();
    return configSupport.saveShift(actor.workspace(), actor.userId(), input);
  }

  @Override
  @Transactional
  public void deleteShift(final String shiftId) {
    configSupport.deleteShift(settlementSupport.currentActor().workspace(), shiftId);
  }

  // --- Group Management ---

  @Override
  public List<AttendanceGroupView> listGroups() {
    return configSupport.listGroups(settlementSupport.currentActor().workspace());
  }

  @Override
  @Transactional
  public AttendanceGroupView saveGroup(final AttendanceGroupInput input) {
    ActorScope actor = settlementSupport.currentActor();
    return configSupport.saveGroup(actor.workspace(), actor.userId(), input);
  }

  @Override
  @Transactional
  public void deleteGroup(final String groupId) {
    configSupport.deleteGroup(settlementSupport.currentActor().workspace(), groupId);
  }

  // --- Per-Day Multi-Shift Roster ---

  @Override
  public MonthlyRosterView monthlyRoster(
      final String yearMonth, final String orgId, final String groupId) {
    return rosterSupport.monthlyRoster(
        settlementSupport.currentActor(), yearMonth, orgId, groupId);
  }

  @Override
  @Transactional
  public int saveRostersBatch(final BatchRosterCommand command) {
    return rosterSupport.saveRostersBatch(settlementSupport.currentActor(), command);
  }

  // --- Daily Ledger & Recalculation ---

  @Override
  public DailyLedgerPageView listDailyLedgers(
      final String startDate,
      final String endDate,
      final String userId,
      final String orgId,
      final DailyStatus status,
      final boolean abnormalOnly,
      final int page,
      final int size) {
    return settlementSupport.listDailyLedgers(
        settlementSupport.currentActor(),
        startDate,
        endDate,
        userId,
        orgId,
        status,
        abnormalOnly,
        page,
        size);
  }

  @Override
  @Transactional
  public int recalculateDailyLedgers(final RecalculateCommand command) {
    return settlementSupport.recalculateDailyLedgers(settlementSupport.currentActor(), command);
  }

  // --- Adjustments (Leave / Makeup / Overtime / Trip / Cancellation) ---

  @Override
  public List<AdjustmentView> listAdjustments(final String yearMonth, final String userId) {
    return settlementSupport.listAdjustments(settlementSupport.currentActor(), yearMonth, userId);
  }

  @Override
  @Transactional
  public List<AdjustmentView> applyAdjustment(final AdjustmentInput input) {
    return settlementSupport.applyAdjustment(settlementSupport.currentActor(), input);
  }

  @Override
  @Transactional
  public int cancelAdjustment(
      final String operationId, final String sourceId, final String reason) {
    return settlementSupport.cancelAdjustment(
        settlementSupport.currentActor(), operationId, sourceId, reason);
  }

  // --- Team Monthly Rollup & Period Locking ---

  @Override
  public TeamMonthlySummaryView teamMonthlySummary(
      final String yearMonth, final String orgId, final String keyword) {
    return settlementSupport.teamMonthlySummary(
        settlementSupport.currentActor(), yearMonth, orgId, keyword);
  }

  @Override
  public PeriodLockView getPeriodLock(final String yearMonth) {
    return settlementSupport.getPeriodLock(settlementSupport.currentActor(), yearMonth);
  }

  @Override
  @Transactional
  public PeriodLockView lockPeriod(final String yearMonth, final String sourceSubmissionId) {
    return settlementSupport.lockPeriod(
        settlementSupport.currentActor(), yearMonth, sourceSubmissionId);
  }

  @Override
  @Transactional
  public PeriodLockView unlockPeriod(final String yearMonth, final String reason) {
    return settlementSupport.unlockPeriod(settlementSupport.currentActor(), yearMonth, reason);
  }

  // --- Automated Punch Reminders, Audit & Export ---

  @Override
  @Transactional
  public ReminderDispatchResult dispatchReminders(final String workDate) {
    return reminderAndExportSupport.dispatchReminders(settlementSupport.currentActor(), workDate);
  }

  @Override
  public PunchAuditPageView listPunchesAudit(
      final String startDate,
      final String endDate,
      final String userId,
      final String orgId,
      final boolean outOfRangeOnly,
      final int page,
      final int size) {
    return reminderAndExportSupport.listPunchesAudit(
        settlementSupport.currentActor(),
        startDate,
        endDate,
        userId,
        orgId,
        outOfRangeOnly,
        page,
        size);
  }

  @Override
  public String exportTeamMonthlyCsv(
      final String yearMonth, final String orgId, final String keyword) {
    return reminderAndExportSupport.exportTeamMonthlyCsv(
        settlementSupport.currentActor(), yearMonth, orgId, keyword);
  }

  // --- Platform Table Paged Queries ---

  @Override
  public Page<ShiftView> queryShiftsPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = settlementSupport.currentActor();
    var prepared =
        CollectionQuery.prepare(
            ShiftView.class,
            AttendanceSettlementSupport.stripParams(filters, Set.of()),
            AttendanceSettlementSupport.defaultPageable(pageable),
            Comparator.comparing(ShiftView::id, Comparator.nullsLast(Comparator.reverseOrder())));
    return prepared.page(configSupport.listShifts(actor.workspace()));
  }

  @Override
  public Page<AttendanceGroupView> queryGroupsPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = settlementSupport.currentActor();
    var prepared =
        CollectionQuery.prepare(
            AttendanceGroupView.class,
            AttendanceSettlementSupport.stripParams(filters, Set.of()),
            AttendanceSettlementSupport.defaultPageable(pageable),
            Comparator.comparing(
                AttendanceGroupView::id, Comparator.nullsLast(Comparator.reverseOrder())));
    return prepared.page(configSupport.listGroups(actor.workspace()));
  }

  @Override
  public Page<DailyLedgerView> queryDailyPage(
      final String startDate,
      final String endDate,
      final String month,
      final String orgId,
      final Map<String, String> filters,
      final Pageable pageable) {
    return settlementSupport.queryDailyPage(
        settlementSupport.currentActor(), startDate, endDate, month, orgId, filters, pageable);
  }

  @Override
  public Page<PunchAuditView> queryPunchesPage(
      final String startDate,
      final String endDate,
      final String month,
      final String orgId,
      final Map<String, String> filters,
      final Pageable pageable) {
    return reminderAndExportSupport.queryPunchesPage(
        settlementSupport.currentActor(), startDate, endDate, month, orgId, filters, pageable);
  }

  @Override
  public Page<TeamMonthlySummaryRow> queryTeamMonthlyPage(
      final String yearMonth,
      final String orgId,
      final Map<String, String> filters,
      final Pageable pageable) {
    return settlementSupport.queryTeamMonthlyPage(
        settlementSupport.currentActor(), yearMonth, orgId, filters, pageable);
  }

  @Override
  public Page<RosterRowView> queryRostersPage(
      final String yearMonth,
      final String orgId,
      final String groupId,
      final Map<String, String> filters,
      final Pageable pageable) {
    return rosterSupport.queryRostersPage(
        settlementSupport.currentActor(), yearMonth, orgId, groupId, filters, pageable);
  }

  @Override
  public Page<DailyLedgerView> queryMyMonthlyPage(
      final String yearMonth, final Map<String, String> filters, final Pageable pageable) {
    return settlementSupport.queryMyMonthlyPage(
        settlementSupport.currentActor(), yearMonth, filters, pageable);
  }

  /** Package-private scheduled hook settling yesterday's ledgers for every unlocked workspace. */
  @Transactional
  int settleYesterdayAcrossWorkspaces() {
    return settlementSupport.settleYesterdayAcrossWorkspaces();
  }

  // --- Trusted Automation Port Operations (Package-Private) ---

  @Transactional
  AdjustmentReceipt executeAutomationUpsertAdjustment(final AttendanceAdjustmentCommand cmd) {
    return settlementSupport.executeAutomationUpsertAdjustment(cmd);
  }

  @Transactional
  AdjustmentReceipt executeAutomationCancelAdjustment(final AttendanceCancelAdjustmentCommand cmd) {
    return settlementSupport.executeAutomationCancelAdjustment(cmd);
  }

  @Transactional
  MemberSyncReceipt executeAutomationSyncMember(final AttendanceMemberSyncCommand cmd) {
    return settlementSupport.executeAutomationSyncMember(cmd);
  }

  @Transactional
  PeriodLockReceipt executeAutomationLockPeriod(final AttendanceLockPeriodCommand cmd) {
    return settlementSupport.executeAutomationLockPeriod(cmd);
  }

  List<TeamMonthlySummaryRow> executeAutomationMonthlyRollup(
      final String tenantId, final String yearMonth) {
    return settlementSupport.executeAutomationMonthlyRollup(tenantId, yearMonth);
  }

  // --- Punch Validation & Attribution Helpers ---

  private LocalDate resolvePunchWorkDate(
      final ActorScope actor,
      final AttendanceGroupView group,
      final Map<String, ShiftView> shiftsById,
      final PunchType punchType,
      final Instant serverNow,
      final ZoneId zone) {
    LocalDate today = LocalDate.ofInstant(serverNow, zone);
    if (punchType != PunchType.CHECK_OUT) {
      return today;
    }
    LocalTime localNow = LocalTime.ofInstant(serverNow, zone);
    if (!localNow.isBefore(LocalTime.NOON)) {
      return today;
    }
    // Early-morning checkout: if yesterday's effective shift is cross-day (OVERNIGHT), attribute to yesterday.
    LocalDate yesterday = today.minusDays(1);
    AttendanceRosterEntity yesterdayRoster =
        repository.findRoster(actor.workspace(), actor.userId(), yesterday.toString()).orElse(null);
    ShiftView yesterdayShift =
        configSupport.resolveEffectiveShift(group, yesterdayRoster, shiftsById);
    if (yesterdayShift != null
        && (yesterdayShift.crossDay() || yesterdayShift.shiftType() == ShiftType.OVERNIGHT)) {
      return yesterday;
    }
    return today;
  }

  private static void validateOptionalCoordinates(final PunchCommand command) {
    if (command.latitude() == null && command.longitude() == null) {
      return;
    }
    if (command.latitude() == null
        || command.longitude() == null
        || !Double.isFinite(command.latitude())
        || !Double.isFinite(command.longitude())
        || command.latitude() < -90.0
        || command.latitude() > 90.0
        || command.longitude() < -180.0
        || command.longitude() > 180.0) {
      throw badRequest(
          "ATTENDANCE_INVALID_COORDINATES",
          "attendance.error.invalidCoordinates",
          "经纬度坐标超出有效范围");
    }
    if (command.coordinateSystem() == null) {
      throw badRequest(
          "ATTENDANCE_CRS_REQUIRED",
          "attendance.error.coordinateSystemRequired",
          "提交坐标时必须声明坐标系（GCJ02 或 WGS84）");
    }
  }

  private static String matchWifiWhitelist(
      final List<WifiWhitelistEntry> whitelist, final String bssidHash) {
    String candidate = trimToNull(bssidHash);
    if (candidate == null || whitelist == null || whitelist.isEmpty()) {
      return null;
    }
    for (WifiWhitelistEntry entry : whitelist) {
      if (entry != null
          && entry.bssidHash() != null
          && entry.bssidHash().equalsIgnoreCase(candidate)) {
        return entry.ssid() != null && !entry.ssid().isBlank() ? entry.ssid() : "Corporate Wi-Fi";
      }
    }
    return null;
  }

  private static GeofenceMatch evaluateGeofences(
      final List<GeofenceSite> geofences, final PunchCommand command) {
    if (geofences == null
        || geofences.isEmpty()
        || command.latitude() == null
        || command.longitude() == null
        || command.coordinateSystem() == null) {
      return new GeofenceMatch(false, null, null);
    }
    double bestDistance = Double.POSITIVE_INFINITY;
    double matchedDistance = Double.POSITIVE_INFINITY;
    String matchedName = null;
    for (GeofenceSite site : geofences) {
      CoordinateSystem siteCrs =
          site.coordinateSystem() == null ? CoordinateSystem.GCJ02 : site.coordinateSystem();
      double distance =
          GeoCoordinateNormalizer.distanceMeters(
              command.latitude(),
              command.longitude(),
              command.coordinateSystem(),
              site.latitude(),
              site.longitude(),
              siteCrs);
      if (distance < bestDistance) {
        bestDistance = distance;
      }
      if (distance <= site.radiusMeters() && distance < matchedDistance) {
        matchedDistance = distance;
        matchedName = site.name();
      }
    }
    double rounded = Math.round(bestDistance * 10.0) / 10.0;
    return new GeofenceMatch(matchedName != null, matchedName, rounded);
  }

  private record GeofenceMatch(
      boolean matched, String matchedSiteName, Double nearestDistanceMeters) {}
}
