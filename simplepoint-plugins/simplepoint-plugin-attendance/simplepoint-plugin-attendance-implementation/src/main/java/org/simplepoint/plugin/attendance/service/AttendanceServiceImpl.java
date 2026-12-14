package org.simplepoint.plugin.attendance.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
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
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterAssignmentInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterCellView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterRowView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.SchedulingMode;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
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

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";
  private static final String DEFAULT_SHIFT_START = "09:00";
  private static final String DEFAULT_SHIFT_END = "18:00";
  private static final int MAX_RECALC_DAYS = 62;
  private static final int MAX_BATCH_ROSTERS = 2000;

  private final AttendanceRepository repository;
  private final Clock clock;
  private final WorkCalendarDirectory workCalendarDirectory;
  private final ContactsDirectory contactsDirectory;
  private final NotificationDeliveryService notificationDeliveryService;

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
    this.workCalendarDirectory = workCalendarDirectory;
    this.contactsDirectory = contactsDirectory;
    this.notificationDeliveryService = notificationDeliveryService;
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
    ActorScope actor = currentActor();
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    boolean admin = AuthorizationScopeGuards.isPlatformAdministrator(ctx);
    Set<String> res =
        ctx == null || ctx.getResources() == null
            ? Set.of()
            : Set.copyOf(ctx.getResources());
    boolean canManage = admin || res.contains("attendance.groups.manage");
    boolean canViewTeam = admin || canManage || res.contains("attendance.team.view");
    boolean canLock = admin || res.contains("attendance.period.lock");
    AttendanceGroupView group = resolveActiveGroupForUser(actor, actor.userId(), actor.orgId());
    return new AttendanceCapabilitiesView(
        canManage, canViewTeam, canLock, actor.tenantId(), group.timeZone());
  }

  @Override
  public ServerTimeView serverTime() {
    ActorScope actor = currentActor();
    AttendanceGroupView group = resolveActiveGroupForUser(actor, actor.userId(), actor.orgId());
    Instant now = clock.instant();
    return new ServerTimeView(now, now.toEpochMilli(), group.timeZone());
  }

  @Override
  public TodayAttendanceView today() {
    ActorScope actor = currentActor();
    AttendanceGroupView group = resolveActiveGroupForUser(actor, actor.userId(), actor.orgId());
    Instant now = clock.instant();
    ZoneId zone = safeZone(group.timeZone());
    LocalDate todayDate = LocalDate.ofInstant(now, zone);
    String workDate = todayDate.toString();
    Map<String, ShiftView> shiftsById = loadShiftsMap(actor.workspace());
    WorkCalendarSnapshot calendar = resolveCalendar(actor.tenantId(), group.workCalendarCode());
    AttendanceRosterEntity roster =
        repository.findRoster(actor.workspace(), actor.userId(), workDate).orElse(null);
    DayType dayType = AttendanceLedgerCalculator.resolveDayType(todayDate, calendar, roster);
    ShiftView shift = resolveEffectiveShift(group, roster, shiftsById);

    List<AttendancePunchEntity> punchEntities =
        repository.findPunchesByDate(actor.workspace(), actor.userId(), workDate);
    List<PunchRecordView> punches = punchEntities.stream().map(this::toPunchView).toList();
    PunchRecordView checkIn =
        punches.stream().filter(p -> p.punchType() == PunchType.CHECK_IN).findFirst().orElse(null);
    PunchRecordView checkOut =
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
      throw badRequest("ATTENDANCE_INVALID_COMMAND", "attendance.error.invalidCommand", "打卡参数无效");
    }
    String idempotencyKey = trimToNull(command.idempotencyKey());
    if (idempotencyKey == null || idempotencyKey.length() > 128) {
      throw badRequest(
          "ATTENDANCE_IDEMPOTENCY_REQUIRED",
          "attendance.error.idempotencyRequired",
          "缺少有效的幂等键");
    }

    ActorScope actor = currentActor();
    Optional<AttendancePunchEntity> existing =
        repository.findPunchByIdempotencyKey(actor.workspace(), actor.userId(), idempotencyKey);
    if (existing.isPresent()) {
      return toPunchView(existing.get());
    }

    String nonce = trimToNull(command.nonce());
    if (nonce != null && repository.existsByNonce(actor.workspace(), actor.userId(), nonce)) {
      throw new AttendanceException(
          409,
          "ATTENDANCE_REPLAY_DETECTED",
          "attendance.error.replayDetected",
          "检测到重复的打卡防重放令牌");
    }

    AttendanceGroupView group = resolveActiveGroupForUser(actor, actor.userId(), actor.orgId());
    if (command.mockDetected() && group.rejectMockLocation()) {
      throw new AttendanceException(
          422,
          "ATTENDANCE_MOCK_LOCATION_REJECTED",
          "attendance.error.mockLocationRejected",
          "检测到模拟定位，本次打卡已被拒绝");
    }

    validateOptionalCoordinates(command);

    String matchedWifiSsid = matchWifiWhitelist(group.wifiWhitelist(), command.wifiBssidHash());
    GeofenceMatch geofenceMatch = evaluateGeofences(group.geofences(), command);
    boolean insideRule =
        matchedWifiSsid != null
            || geofenceMatch.matched()
            || (group.geofences().isEmpty() && group.wifiWhitelist().isEmpty());

    Instant serverNow = clock.instant();
    ZoneId zone = safeZone(group.timeZone());
    Map<String, ShiftView> shiftsById = loadShiftsMap(actor.workspace());
    LocalDate workDate = resolvePunchWorkDate(actor, group, shiftsById, command.punchType(), serverNow, zone);
    requirePeriodUnlocked(actor.workspace(), YearMonth.from(workDate).toString());

    AttendanceRosterEntity roster =
        repository.findRoster(actor.workspace(), actor.userId(), workDate.toString()).orElse(null);
    ShiftView shift = resolveEffectiveShift(group, roster, shiftsById);

    PunchResultStatus status;
    boolean effectiveFieldWork = false;
    String fieldWorkReason = trimToNull(command.fieldWorkReason());
    String photoAttachmentId = trimToNull(command.photoAttachmentId());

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
    settleAndPersistDay(
        actor.workspace(),
        actor.tenantId(),
        actor.userId(),
        actor.orgId(),
        workDate,
        List.of(group),
        shiftsById,
        null);

    return toPunchView(entity);
  }

  @Override
  public MonthlySummaryView monthly(final String yearMonth) {
    ActorScope actor = currentActor();
    AttendanceGroupView group = resolveActiveGroupForUser(actor, actor.userId(), actor.orgId());
    String normalizedMonth = normalizeYearMonth(yearMonth, safeZone(group.timeZone()));
    List<PunchRecordView> punches =
        repository.findPunchesByMonth(actor.workspace(), actor.userId(), normalizedMonth).stream()
            .map(this::toPunchView)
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
            .map(d -> toDailyLedgerView(d, null, groupNames))
            .toList();
    PeriodLockStatus lockStatus = periodLockStatus(actor.workspace(), normalizedMonth);
    return new MonthlySummaryView(
        normalizedMonth, days.size(), normal, late, early, field, punches, ledgers, lockStatus);
  }

  // --- Shift Management ---

  @Override
  public List<ShiftView> listShifts() {
    ActorScope actor = currentActor();
    return repository.findShifts(actor.workspace()).stream().map(this::toShiftView).toList();
  }

  @Override
  @Transactional
  public ShiftView saveShift(final ShiftInput input) {
    if (input == null || trimToNull(input.name()) == null || trimToNull(input.code()) == null) {
      throw badRequest(
          "ATTENDANCE_SHIFT_INVALID", "attendance.error.shiftInvalid", "班次编码和名称不能为空");
    }
    ActorScope actor = currentActor();
    String code = trimMax(input.code(), 48).toUpperCase();
    ShiftType shiftType = input.shiftType() == null ? ShiftType.FIXED : input.shiftType();
    LocalTime start = parseShiftTime(input.startTime(), DEFAULT_SHIFT_START);
    LocalTime end = parseShiftTime(input.endTime(), DEFAULT_SHIFT_END);
    boolean crossDay =
        Boolean.TRUE.equals(input.crossDay())
            || shiftType == ShiftType.OVERNIGHT
            || !end.isAfter(start);
    int breakMinutes =
        input.breakMinutes() == null ? 60 : Math.max(0, Math.min(240, input.breakMinutes()));
    int rawSpan =
        (int)
            Duration.between(
                    start.atDate(LocalDate.of(2026, 1, 1)),
                    end.atDate(LocalDate.of(2026, 1, crossDay ? 2 : 1)))
                .toMinutes();
    int computedWork = Math.max(60, rawSpan - breakMinutes);
    int standardWorkMinutes =
        input.standardWorkMinutes() == null || input.standardWorkMinutes() <= 0
            ? computedWork
            : Math.min(1440, input.standardWorkMinutes());

    Instant now = clock.instant();
    AttendanceShiftEntity entity =
        trimToNull(input.id()) != null
            ? repository.findShift(actor.workspace(), input.id().trim()).orElse(null)
            : null;
    Optional<AttendanceShiftEntity> byCode = repository.findShiftByCode(actor.workspace(), code);
    if (byCode.isPresent() && (entity == null || !byCode.get().getId().equals(entity.getId()))) {
      throw new AttendanceException(
          409,
          "ATTENDANCE_SHIFT_CODE_CONFLICT",
          "attendance.error.shiftCodeConflict",
          "班次编码已存在：" + code);
    }
    if (entity == null) {
      entity = new AttendanceShiftEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setWorkspace(actor.workspace());
      entity.setCreatedAt(now);
      entity.setCreatedBy(actor.userId());
    }
    entity.setCode(code);
    entity.setName(trimMax(input.name(), 120));
    entity.setShiftType(shiftType.name());
    entity.setStartTime(start.toString());
    entity.setEndTime(end.toString());
    entity.setCrossDay(crossDay);
    entity.setBreakStartTime(trimMax(input.breakStartTime(), 16));
    entity.setBreakEndTime(trimMax(input.breakEndTime(), 16));
    entity.setBreakMinutes(breakMinutes);
    entity.setStandardWorkMinutes(standardWorkMinutes);
    entity.setGraceMinutes(
        input.graceMinutes() == null ? 5 : Math.max(0, Math.min(120, input.graceMinutes())));
    entity.setEarlyGraceMinutes(
        input.earlyGraceMinutes() == null
            ? 0
            : Math.max(0, Math.min(120, input.earlyGraceMinutes())));
    entity.setFlexMinutes(
        input.flexMinutes() == null ? 0 : Math.max(0, Math.min(240, input.flexMinutes())));
    entity.setColor(trimMax(input.color() == null ? "#1677ff" : input.color(), 24));
    entity.setEnabled(input.enabled() == null || input.enabled());
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    return toShiftView(repository.saveShift(entity));
  }

  @Override
  @Transactional
  public void deleteShift(final String shiftId) {
    ActorScope actor = currentActor();
    AttendanceShiftEntity entity =
        repository
            .findShift(actor.workspace(), trimToNull(shiftId))
            .orElseThrow(
                () ->
                    new AttendanceException(
                        404,
                        "ATTENDANCE_SHIFT_NOT_FOUND",
                        "attendance.error.shiftNotFound",
                        "班次不存在"));
    boolean inUse =
        repository.findGroups(actor.workspace()).stream()
            .anyMatch(g -> entity.getId().equals(g.getDefaultShiftId()));
    if (inUse) {
      throw new AttendanceException(
          409,
          "ATTENDANCE_SHIFT_IN_USE",
          "attendance.error.shiftInUse",
          "该班次正在被考勤组作为默认班次引用，无法删除");
    }
    repository.deleteShift(entity);
  }

  // --- Group Management ---

  @Override
  public List<AttendanceGroupView> listGroups() {
    ActorScope actor = currentActor();
    return repository.findGroups(actor.workspace()).stream().map(this::toGroupView).toList();
  }

  @Override
  @Transactional
  public AttendanceGroupView saveGroup(final AttendanceGroupInput input) {
    if (input == null || trimToNull(input.name()) == null) {
      throw badRequest(
          "ATTENDANCE_GROUP_INVALID", "attendance.error.groupInvalid", "考勤组名称不能为空");
    }
    ActorScope actor = currentActor();
    ZoneId zone = safeZone(input.timeZone());
    String defaultShiftId = trimToNull(input.defaultShiftId());
    ShiftView linkedShift = null;
    if (defaultShiftId != null) {
      linkedShift =
          repository
              .findShift(actor.workspace(), defaultShiftId)
              .map(this::toShiftView)
              .orElseThrow(
                  () ->
                      badRequest(
                          "ATTENDANCE_SHIFT_NOT_FOUND",
                          "attendance.error.shiftNotFound",
                          "所选默认班次不存在"));
    }

    final LocalTime start =
        parseShiftTime(
            input.shiftStartTime() != null
                ? input.shiftStartTime()
                : (linkedShift == null ? null : linkedShift.startTime()),
            DEFAULT_SHIFT_START);
    final LocalTime end =
        parseShiftTime(
            input.shiftEndTime() != null
                ? input.shiftEndTime()
                : (linkedShift == null ? null : linkedShift.endTime()),
            DEFAULT_SHIFT_END);
    final int grace = Math.max(0, Math.min(120, input.graceMinutes()));
    final List<GeofenceSite> geofences = validateGeofences(input.geofences());
    final List<WifiWhitelistEntry> wifis = sanitizeWifiEntries(input.wifiWhitelist());
    SchedulingMode mode =
        input.schedulingMode() == null ? SchedulingMode.FIXED : input.schedulingMode();
    List<String> deptIds = sanitizeStringList(input.departmentIds(), 200);
    List<String> memberIds = sanitizeStringList(input.memberUserIds(), 1000);
    List<String> excludedIds = sanitizeStringList(input.excludedUserIds(), 500);
    boolean isDefault = Boolean.TRUE.equals(input.defaultGroup());

    Instant now = clock.instant();
    if (isDefault) {
      for (AttendanceGroupEntity other : repository.findGroups(actor.workspace())) {
        if (other.isDefaultGroup()
            && (trimToNull(input.id()) == null || !other.getId().equals(input.id().trim()))) {
          other.setDefaultGroup(false);
          other.setUpdatedAt(now);
          repository.saveGroup(other);
        }
      }
    }

    AttendanceGroupEntity entity =
        trimToNull(input.id()) != null
            ? repository.findGroup(actor.workspace(), input.id().trim()).orElse(null)
            : null;
    if (entity == null) {
      entity = new AttendanceGroupEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setWorkspace(actor.workspace());
      entity.setCreatedAt(now);
      entity.setCreatedBy(actor.userId());
    }
    entity.setName(trimMax(input.name(), 120));
    entity.setTimeZone(zone.getId());
    entity.setShiftStartTime(start.toString());
    entity.setShiftEndTime(end.toString());
    entity.setGraceMinutes(grace);
    entity.setAllowFieldWork(input.allowFieldWork());
    entity.setRequireFieldWorkPhoto(input.requireFieldWorkPhoto());
    entity.setRejectMockLocation(input.rejectMockLocation());
    entity.setGeofencesJson(writeJson(geofences));
    entity.setWifiWhitelistJson(writeJson(wifis));
    entity.setWorkCalendarCode(trimMax(input.workCalendarCode(), 64));
    entity.setDefaultShiftId(defaultShiftId);
    entity.setSchedulingMode(mode.name());
    entity.setDepartmentIdsJson(writeJson(deptIds));
    entity.setMemberUserIdsJson(writeJson(memberIds));
    entity.setExcludedUserIdsJson(writeJson(excludedIds));
    entity.setDefaultGroup(isDefault);
    entity.setReminderBeforeMinutes(
        input.reminderBeforeMinutes() == null
            ? 10
            : Math.max(0, Math.min(120, input.reminderBeforeMinutes())));
    entity.setReminderAfterMinutes(
        input.reminderAfterMinutes() == null
            ? 15
            : Math.max(0, Math.min(180, input.reminderAfterMinutes())));
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    return toGroupView(repository.saveGroup(entity));
  }

  @Override
  @Transactional
  public void deleteGroup(final String groupId) {
    ActorScope actor = currentActor();
    AttendanceGroupEntity entity =
        repository
            .findGroup(actor.workspace(), trimToNull(groupId))
            .orElseThrow(
                () ->
                    new AttendanceException(
                        404,
                        "ATTENDANCE_GROUP_NOT_FOUND",
                        "attendance.error.groupNotFound",
                        "考勤组不存在"));
    repository.deleteGroup(entity);
  }

  // --- Per-Day Multi-Shift Roster ---

  @Override
  public MonthlyRosterView monthlyRoster(
      final String yearMonth, final String orgId, final String groupId) {
    ActorScope actor = currentActor();
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    String normalizedMonth = normalizeYearMonth(yearMonth, zone);
    YearMonth ym = YearMonth.parse(normalizedMonth);
    List<String> dates = monthDates(ym);
    String startDate = dates.get(0);
    String endDate = dates.get(dates.size() - 1);

    List<AttendanceGroupView> groups =
        repository.findGroups(actor.workspace()).stream().map(this::toGroupView).toList();
    Map<String, ShiftView> shiftsById = loadShiftsMap(actor.workspace());
    List<ShiftView> allShifts = new ArrayList<>(shiftsById.values());
    Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(actor.tenantId());

    Map<String, AttendanceRosterEntity> rosterByKey = new HashMap<>();
    for (AttendanceRosterEntity r :
        repository.findRostersByDateRange(actor.workspace(), startDate, endDate)) {
      rosterByKey.put(r.getUserId() + "|" + r.getWorkDate(), r);
    }

    List<MemberSnapshot> members = loadVisibleMembers(actor, orgId);
    String filterGroupId = trimToNull(groupId);
    List<RosterRowView> rows = new ArrayList<>();
    for (MemberSnapshot member : members) {
      AttendanceGroupView effectiveGroup =
          resolveGroupFromList(groups, member.userId(), member.orgId());
      if (filterGroupId != null && !filterGroupId.equals(effectiveGroup.id())) {
        continue;
      }
      WorkCalendarSnapshot cal = pickCalendar(calendars, effectiveGroup.workCalendarCode());
      ShiftView defaultShift = resolveDefaultShift(effectiveGroup, shiftsById);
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
        periodLockStatus(actor.workspace(), normalizedMonth));
  }

  @Override
  @Transactional
  public int saveRostersBatch(final BatchRosterCommand command) {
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
    ActorScope actor = currentActor();
    Map<String, ShiftView> shiftsById = loadShiftsMap(actor.workspace());
    List<AttendanceGroupView> groups =
        repository.findGroups(actor.workspace()).stream().map(this::toGroupView).toList();
    Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(actor.tenantId());
    Instant now = clock.instant();
    Set<String> checkedMonths = new HashSet<>();
    int saved = 0;

    for (RosterAssignmentInput item : command.assignments()) {
      if (item == null || trimToNull(item.userId()) == null || trimToNull(item.workDate()) == null) {
        throw badRequest(
            "ATTENDANCE_ROSTER_INVALID",
            "attendance.error.rosterInvalid",
            "排班项缺少员工或日期");
      }
      LocalDate workDate = parseIsoDate(item.workDate());
      String ym = YearMonth.from(workDate).toString();
      if (checkedMonths.add(ym)) {
        requirePeriodUnlocked(actor.workspace(), ym);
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
      settleAndPersistDay(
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
    ActorScope actor = currentActor();
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
    LocalDate from = trimToNull(startDate) == null ? today.withDayOfMonth(1) : parseIsoDate(startDate);
    LocalDate to = trimToNull(endDate) == null ? today : parseIsoDate(endDate);
    if (to.isBefore(from)) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE", "attendance.error.invalidRange", "结束日期不能早于开始日期");
    }

    Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    Set<String> allowedUsers = allowedUserIdsForTeamView(actor, orgId, memberMap);
    Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));
    String targetUserId = trimToNull(userId);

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

  @Override
  @Transactional
  public int recalculateDailyLedgers(final RecalculateCommand command) {
    ActorScope actor = currentActor();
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
    if (to.isBefore(from) || Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() > MAX_RECALC_DAYS) {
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

  @Override
  public List<AdjustmentView> listAdjustments(final String yearMonth, final String userId) {
    ActorScope actor = currentActor();
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    Set<String> allowedUsers = allowedUserIdsForTeamView(actor, null, memberMap);
    String targetUserId = trimToNull(userId);
    return repository.findAdjustmentsByMonth(actor.workspace(), normalizedMonth, targetUserId)
        .stream()
        .filter(a -> allowedUsers == null || allowedUsers.contains(a.getUserId()))
        .map(a -> toAdjustmentView(a, memberMap.get(a.getUserId())))
        .toList();
  }

  @Override
  @Transactional
  public List<AdjustmentView> applyAdjustment(final AdjustmentInput input) {
    ActorScope actor = currentActor();
    return upsertAdjustmentInternal(
        actor.workspace(),
        actor.tenantId(),
        actor.userId(),
        input,
        loadMemberMap(actor.tenantId()));
  }

  @Override
  @Transactional
  public int cancelAdjustment(
      final String operationId, final String sourceId, final String reason) {
    ActorScope actor = currentActor();
    return cancelAdjustmentInternal(
        actor.workspace(), actor.tenantId(), actor.userId(), operationId, sourceId, reason);
  }

  // --- Team Monthly Rollup & Period Locking ---

  @Override
  public TeamMonthlySummaryView teamMonthlySummary(
      final String yearMonth, final String orgId, final String keyword) {
    ActorScope actor = currentActor();
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    List<TeamMonthlySummaryRow> rows =
        computeTeamMonthlyRollup(actor.workspace(), actor.tenantId(), normalizedMonth, orgId, keyword, actor);
    PeriodLockView lock = getPeriodLockInternal(actor.workspace(), normalizedMonth);
    return new TeamMonthlySummaryView(normalizedMonth, lock, rows);
  }

  @Override
  public PeriodLockView getPeriodLock(final String yearMonth) {
    ActorScope actor = currentActor();
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    return getPeriodLockInternal(actor.workspace(), normalizedMonth);
  }

  @Override
  @Transactional
  public PeriodLockView lockPeriod(final String yearMonth, final String sourceSubmissionId) {
    ActorScope actor = currentActor();
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    return lockPeriodInternal(
        actor.workspace(), actor.tenantId(), normalizedMonth, actor.userId(), sourceSubmissionId);
  }

  @Override
  @Transactional
  public PeriodLockView unlockPeriod(final String yearMonth, final String reason) {
    ActorScope actor = currentActor();
    String normalizedMonth = normalizeYearMonth(yearMonth, ZoneId.of(DEFAULT_TIME_ZONE));
    if (trimToNull(reason) == null) {
      throw badRequest(
          "ATTENDANCE_UNLOCK_REASON_REQUIRED",
          "attendance.error.unlockReasonRequired",
          "解锁已锁账考勤周期必须填写原因");
    }
    AttendancePeriodLockEntity entity =
        repository.findPeriodLock(actor.workspace(), normalizedMonth).orElse(null);
    Instant now = clock.instant();
    if (entity == null) {
      return new PeriodLockView(normalizedMonth, PeriodLockStatus.OPEN, null, null, null, null);
    }
    entity.setStatus(PeriodLockStatus.OPEN.name());
    entity.setUnlockReason(trimMax(reason, 500));
    entity.setUpdatedAt(now);
    return toPeriodLockView(repository.savePeriodLock(entity));
  }

  // --- Automated Punch Reminders (Notification + Mobile Push Outbox) ---

  @Override
  @Transactional
  public ReminderDispatchResult dispatchReminders(final String workDate) {
    ActorScope actor = currentActor();
    ZoneId zone = ZoneId.of(DEFAULT_TIME_ZONE);
    Instant now = clock.instant();
    LocalDate targetDate =
        trimToNull(workDate) == null ? LocalDate.ofInstant(now, zone) : parseIsoDate(workDate);
    String dateIso = targetDate.toString();

    List<AttendanceGroupView> groups =
        repository.findGroups(actor.workspace()).stream().map(this::toGroupView).toList();
    Map<String, ShiftView> shiftsById = loadShiftsMap(actor.workspace());
    Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(actor.tenantId());
    List<MemberSnapshot> members = loadAllActiveMembers(actor.tenantId());
    if (members.isEmpty()) {
      members =
          List.of(
              new MemberSnapshot(
                  actor.userId(), null, null, null, null, null, actor.orgId(), null, null));
    }

    int checked = 0;
    int sent = 0;
    for (MemberSnapshot member : members) {
      AttendanceGroupView group = resolveGroupFromList(groups, member.userId(), member.orgId());
      if (group.excludedUserIds().contains(member.userId())) {
        continue;
      }
      checked++;
      WorkCalendarSnapshot cal = pickCalendar(calendars, group.workCalendarCode());
      AttendanceRosterEntity roster =
          repository.findRoster(actor.workspace(), member.userId(), dateIso).orElse(null);
      DayType dayType = AttendanceLedgerCalculator.resolveDayType(targetDate, cal, roster);
      if (dayType == DayType.WEEKEND || dayType == DayType.HOLIDAY || dayType == DayType.REST_DAY) {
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
      ShiftView shift = resolveEffectiveShift(group, roster, shiftsById);
      if (shift == null) {
        continue;
      }
      List<AttendancePunchEntity> punches =
          repository.findPunchesByDate(actor.workspace(), member.userId(), dateIso);
      boolean hasIn = punches.stream().anyMatch(p -> PunchType.CHECK_IN.name().equals(p.getPunchType()));
      boolean hasOut = punches.stream().anyMatch(p -> PunchType.CHECK_OUT.name().equals(p.getPunchType()));

      if (!hasIn && notificationDeliveryService != null) {
        notificationDeliveryService.deliver(
            new NotificationDeliveryCommand(
                "attendance-reminder",
                "attendance-reminder:" + actor.workspace() + ":" + dateIso + ":" + member.userId() + ":IN",
                member.userId(),
                "上班考勤打卡提醒（" + dateIso + "）",
                "您今日班次「"
                    + shift.name()
                    + "」（"
                    + shift.startTime()
                    + "–"
                    + shift.endTime()
                    + "）尚未完成上班打卡，请及时在移动端或工作台打卡；如漏卡请提交补卡申请。",
                "/attendance",
                NotificationPriority.HIGH,
                null,
                actor.tenantId()));
        sent++;
      } else if (hasIn && !hasOut && notificationDeliveryService != null) {
        notificationDeliveryService.deliver(
            new NotificationDeliveryCommand(
                "attendance-reminder",
                "attendance-reminder:" + actor.workspace() + ":" + dateIso + ":" + member.userId() + ":OUT",
                member.userId(),
                "下班考勤打卡提醒（" + dateIso + "）",
                "您今日班次「"
                    + shift.name()
                    + "」（下班时间 "
                    + shift.endTime()
                    + "）尚未完成下班打卡，请离岗前记得打卡。",
                "/attendance",
                NotificationPriority.NORMAL,
                null,
                actor.tenantId()));
        sent++;
      }
    }
    return new ReminderDispatchResult(dateIso, checked, sent);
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
    ActorScope actor = currentActor();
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

    Map<String, MemberSnapshot> memberMap = loadMemberMap(actor.tenantId());
    Set<String> allowedUsers = allowedUserIdsForTeamView(actor, orgId, memberMap);
    Map<String, String> groupNames = groupNameMap(repository.findGroups(actor.workspace()));
    String targetUserId = trimToNull(userId);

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

  @Override
  public String exportTeamMonthlyCsv(
      final String yearMonth, final String orgId, final String keyword) {
    TeamMonthlySummaryView summary = teamMonthlySummary(yearMonth, orgId, keyword);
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

  /** Package-private scheduled hook settling yesterday's ledgers for every unlocked workspace. */
  @Transactional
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

  private static String csvCell(final String raw) {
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

  // --- Trusted Automation Port Operations (Package-Private) ---

  @Transactional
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

  @Transactional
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

  @Transactional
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
    String uid = cmd.userId().trim();
    Instant now = clock.instant();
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
      return new MemberSyncReceipt(uid, null, MemberSyncAction.REMOVE_FROM_ALL.name(), removedRosters);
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
    LinkedHashSet<String> targetMembers = new LinkedHashSet<>(readStringList(target.getMemberUserIdsJson()));
    targetMembers.add(uid);
    target.setMemberUserIdsJson(writeJson(new ArrayList<>(targetMembers)));
    target.setUpdatedAt(now);
    target.setUpdatedBy(cmd.actorId());
    AttendanceGroupEntity saved = repository.saveGroup(target);
    return new MemberSyncReceipt(
        uid, saved.getId(), MemberSyncAction.JOIN_DEFAULT_OR_GROUP.name(), 0);
  }

  @Transactional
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

  // --- Internal Core Mechanics ---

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
    if (end.isBefore(start) || Duration.between(start.atStartOfDay(), end.atStartOfDay()).toDays() > MAX_RECALC_DAYS) {
      throw badRequest(
          "ATTENDANCE_INVALID_RANGE",
          "attendance.error.invalidRange",
          "调整日期区间无效或超过 62 天");
    }
    String uid = input.userId().trim();
    String baseOp =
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

    int dayCount = (int) Duration.between(start.atStartOfDay(), end.atStartOfDay()).toDays() + 1;
    BigDecimal perDayDays =
        input.durationDays() != null && input.durationDays().compareTo(BigDecimal.ZERO) > 0
            ? (dayCount == 1
                ? input.durationDays()
                : input.durationDays()
                    .divide(BigDecimal.valueOf(dayCount), 2, RoundingMode.HALF_UP)
                    .min(BigDecimal.ONE))
            : BigDecimal.ONE;
    BigDecimal perDayHours =
        input.durationHours() != null && input.durationHours().compareTo(BigDecimal.ZERO) > 0
            ? (dayCount == 1
                ? input.durationHours()
                : input.durationHours().divide(BigDecimal.valueOf(dayCount), 2, RoundingMode.HALF_UP))
            : null;

    List<AttendanceGroupView> groups =
        repository.findGroups(workspace).stream().map(this::toGroupView).toList();
    Map<String, ShiftView> shiftsById = loadShiftsMap(workspace);
    Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(tenantId);
    MemberSnapshot member = memberMap.get(uid);
    Instant now = clock.instant();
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
    Instant now = clock.instant();
    List<AttendanceGroupView> groups =
        repository.findGroups(workspace).stream().map(this::toGroupView).toList();
    Map<String, ShiftView> shiftsById = loadShiftsMap(workspace);
    Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(tenantId);
    Map<String, MemberSnapshot> memberMap = loadMemberMap(tenantId);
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
    List<AttendanceGroupView> groups =
        repository.findGroups(workspace).stream().map(this::toGroupView).toList();
    Map<String, ShiftView> shiftsById = loadShiftsMap(workspace);
    Map<String, WorkCalendarSnapshot> calendars = loadCalendarsMap(tenantId);
    Map<String, MemberSnapshot> memberMap = loadMemberMap(tenantId);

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

  private AttendanceDailyLedgerEntity settleAndPersistDay(
      final String workspace,
      final String tenantId,
      final String userId,
      final String orgId,
      final LocalDate workDate,
      final List<AttendanceGroupView> groups,
      final Map<String, ShiftView> shiftsById,
      final Map<String, WorkCalendarSnapshot> calendarsOrNull) {
    AttendanceGroupView group = resolveGroupFromList(groups, userId, orgId);
    ZoneId zone = safeZone(group.timeZone());
    String wd = workDate.toString();
    WorkCalendarSnapshot cal =
        calendarsOrNull != null
            ? pickCalendar(calendarsOrNull, group.workCalendarCode())
            : resolveCalendar(tenantId, group.workCalendarCode());
    AttendanceRosterEntity roster = repository.findRoster(workspace, userId, wd).orElse(null);
    DayType dayType = AttendanceLedgerCalculator.resolveDayType(workDate, cal, roster);
    ShiftView shift = resolveEffectiveShift(group, roster, shiftsById);

    List<AttendancePunchEntity> punches = repository.findPunchesByDate(workspace, userId, wd);
    List<AttendanceAdjustmentEntity> activeAdj =
        repository.findActiveAdjustmentsByUserDate(workspace, userId, wd);
    Instant now = clock.instant();
    AttendanceLedgerCalculator.DailySettlement settled =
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
    Map<String, MemberSnapshot> memberMap = loadMemberMap(tenantId);
    Set<String> allowedUsers =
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

    List<AttendanceGroupView> groups =
        repository.findGroups(workspace).stream().map(this::toGroupView).toList();
    String kw = trimToNull(keyword) == null ? null : keyword.trim().toLowerCase();
    List<TeamMonthlySummaryRow> rows = new ArrayList<>();

    for (var entry : byUser.entrySet()) {
      String uid = entry.getKey();
      MemberSnapshot m = memberMap.get(uid);
      String name = m == null ? uid : memberDisplayName(m);
      if (kw != null
          && !name.toLowerCase().contains(kw)
          && !(m != null && m.orgName() != null && m.orgName().toLowerCase().contains(kw))) {
        continue;
      }
      AttendanceGroupView grp = resolveGroupFromList(groups, uid, m == null ? null : m.orgId());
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
        if (st == DailyStatus.NORMAL || st == DailyStatus.FIELD_WORK || st == DailyStatus.BUSINESS_TRIP) {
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
    rows.sort(Comparator.comparing(TeamMonthlySummaryRow::userName, String.CASE_INSENSITIVE_ORDER));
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
    List<TeamMonthlySummaryRow> snapshot =
        computeTeamMonthlyRollup(workspace, tenantId, yearMonth, null, null, null);
    Instant now = clock.instant();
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

  private PeriodLockStatus periodLockStatus(final String workspace, final String yearMonth) {
    return repository
        .findPeriodLock(workspace, yearMonth)
        .map(l -> PeriodLockStatus.valueOf(l.getStatus()))
        .orElse(PeriodLockStatus.OPEN);
  }

  private void requirePeriodUnlocked(final String workspace, final String yearMonth) {
    if (periodLockStatus(workspace, yearMonth) == PeriodLockStatus.LOCKED) {
      throw new AttendanceException(
          409,
          "ATTENDANCE_PERIOD_LOCKED",
          "attendance.error.periodLocked",
          yearMonth + " 考勤周期已月结锁账，禁止新增打卡、改排班或调整记录");
    }
  }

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
    AttendanceRosterEntity yRoster =
        repository.findRoster(actor.workspace(), actor.userId(), yesterday.toString()).orElse(null);
    ShiftView yShift = resolveEffectiveShift(group, yRoster, shiftsById);
    if (yShift != null && (yShift.crossDay() || yShift.shiftType() == ShiftType.OVERNIGHT)) {
      return yesterday;
    }
    return today;
  }

  private AttendanceGroupView resolveActiveGroupForUser(
      final ActorScope actor, final String userId, final String orgId) {
    List<AttendanceGroupView> groups =
        repository.findGroups(actor.workspace()).stream().map(this::toGroupView).toList();
    String effectiveOrgId = orgId;
    if (effectiveOrgId == null && contactsDirectory != null && actor.tenantId() != null) {
      effectiveOrgId =
          contactsDirectory
              .findActiveMember(actor.tenantId(), userId)
              .map(MemberSnapshot::orgId)
              .orElse(null);
    }
    return resolveGroupFromList(groups, userId, effectiveOrgId);
  }

  private AttendanceGroupView resolveGroupFromList(
      final List<AttendanceGroupView> groups, final String userId, final String orgId) {
    if (groups == null || groups.isEmpty()) {
      return syntheticDefaultGroup();
    }
    // Priority 1: explicit member match
    for (AttendanceGroupView g : groups) {
      if (g.memberUserIds().contains(userId) && !g.excludedUserIds().contains(userId)) {
        return g;
      }
    }
    // Priority 2: department match
    if (orgId != null && !orgId.isBlank()) {
      for (AttendanceGroupView g : groups) {
        if (g.departmentIds().contains(orgId) && !g.excludedUserIds().contains(userId)) {
          return g;
        }
      }
    }
    // Priority 3: explicit default group
    for (AttendanceGroupView g : groups) {
      if (g.defaultGroup()) {
        return g;
      }
    }
    return groups.get(0);
  }

  private static AttendanceGroupView syntheticDefaultGroup() {
    return new AttendanceGroupView(
        "default",
        "默认标准考勤组",
        DEFAULT_TIME_ZONE,
        DEFAULT_SHIFT_START,
        DEFAULT_SHIFT_END,
        5,
        true,
        false,
        true,
        List.of(),
        List.of(),
        null,
        null,
        SchedulingMode.FIXED,
        List.of(),
        List.of(),
        List.of(),
        true,
        10,
        15);
  }

  private ShiftView resolveEffectiveShift(
      final AttendanceGroupView group,
      final AttendanceRosterEntity roster,
      final Map<String, ShiftView> shiftsById) {
    if (roster != null) {
      if (roster.isRestDay()) {
        return null;
      }
      if (roster.getShiftId() != null && shiftsById.containsKey(roster.getShiftId())) {
        return shiftsById.get(roster.getShiftId());
      }
    }
    return resolveDefaultShift(group, shiftsById);
  }

  private ShiftView resolveDefaultShift(
      final AttendanceGroupView group, final Map<String, ShiftView> shiftsById) {
    if (group.defaultShiftId() != null && shiftsById.containsKey(group.defaultShiftId())) {
      return shiftsById.get(group.defaultShiftId());
    }
    return syntheticShiftFromGroup(group);
  }

  private static ShiftView syntheticShiftFromGroup(final AttendanceGroupView group) {
    LocalTime start = parseShiftTime(group.shiftStartTime(), DEFAULT_SHIFT_START);
    LocalTime end = parseShiftTime(group.shiftEndTime(), DEFAULT_SHIFT_END);
    boolean crossDay = !end.isAfter(start);
    return new ShiftView(
        "group:" + group.id(),
        "STD",
        group.name() + "标准班",
        crossDay ? ShiftType.OVERNIGHT : ShiftType.FIXED,
        start.toString(),
        end.toString(),
        crossDay,
        "12:00",
        "13:00",
        60,
        480,
        group.graceMinutes(),
        0,
        0,
        "#1677ff",
        true);
  }

  private Map<String, ShiftView> loadShiftsMap(final String workspace) {
    Map<String, ShiftView> map = new LinkedHashMap<>();
    for (AttendanceShiftEntity e : repository.findShifts(workspace)) {
      map.put(e.getId(), toShiftView(e));
    }
    return map;
  }

  private Map<String, WorkCalendarSnapshot> loadCalendarsMap(final String tenantId) {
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

  private WorkCalendarSnapshot resolveCalendar(final String tenantId, final String preferredCode) {
    return pickCalendar(loadCalendarsMap(tenantId), preferredCode);
  }

  private static WorkCalendarSnapshot pickCalendar(
      final Map<String, WorkCalendarSnapshot> calendars, final String preferredCode) {
    if (calendars == null || calendars.isEmpty()) {
      return null;
    }
    if (preferredCode != null && calendars.containsKey(preferredCode)) {
      return calendars.get(preferredCode);
    }
    return calendars.values().iterator().next();
  }

  private List<MemberSnapshot> loadAllActiveMembers(final String tenantId) {
    if (contactsDirectory == null || tenantId == null || "__platform__".equals(tenantId)) {
      return List.of();
    }
    try {
      return contactsDirectory.listActiveMembers(tenantId);
    } catch (RuntimeException ex) {
      return List.of();
    }
  }

  private Map<String, MemberSnapshot> loadMemberMap(final String tenantId) {
    Map<String, MemberSnapshot> map = new LinkedHashMap<>();
    for (MemberSnapshot m : loadAllActiveMembers(tenantId)) {
      map.put(m.userId(), m);
    }
    return map;
  }

  private List<MemberSnapshot> loadVisibleMembers(final ActorScope actor, final String orgIdFilter) {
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

  private Set<String> allowedUserIdsForTeamView(
      final ActorScope actor, final String orgIdFilter, final Map<String, MemberSnapshot> memberMap) {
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

  private static String memberDisplayName(final MemberSnapshot m) {
    if (m == null) {
      return "";
    }
    if (m.explicitName() != null && !m.explicitName().isBlank()) {
      return m.explicitName();
    }
    if (m.nickname() != null && !m.nickname().isBlank()) {
      return m.nickname();
    }
    return m.email() != null ? m.email() : m.userId();
  }

  private static Map<String, String> groupNameMap(final List<AttendanceGroupEntity> groups) {
    Map<String, String> map = new HashMap<>();
    for (AttendanceGroupEntity g : groups) {
      map.put(g.getId(), g.getName());
    }
    return map;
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

  private static List<GeofenceSite> validateGeofences(final List<GeofenceSite> raw) {
    if (raw == null || raw.isEmpty()) {
      return List.of();
    }
    if (raw.size() > 20) {
      throw badRequest(
          "ATTENDANCE_TOO_MANY_SITES",
          "attendance.error.tooManySites",
          "单个考勤组最多配置 20 个打卡地点");
    }
    return raw.stream()
        .map(
            site -> {
              if (site.latitude() < -90.0
                  || site.latitude() > 90.0
                  || site.longitude() < -180.0
                  || site.longitude() > 180.0
                  || site.radiusMeters() < 50
                  || site.radiusMeters() > 1000) {
                throw badRequest(
                    "ATTENDANCE_INVALID_SITE",
                    "attendance.error.invalidSite",
                    "打卡地点坐标或围栏半径（50-1000米）无效");
              }
              return new GeofenceSite(
                  trimToNull(site.siteId()) != null
                      ? site.siteId().trim()
                      : UUID.randomUUID().toString(),
                  trimMax(site.name() == null ? "办公地点" : site.name(), 120),
                  site.latitude(),
                  site.longitude(),
                  site.radiusMeters(),
                  site.coordinateSystem() == null
                      ? CoordinateSystem.GCJ02
                      : site.coordinateSystem());
            })
        .toList();
  }

  private static List<WifiWhitelistEntry> sanitizeWifiEntries(
      final List<WifiWhitelistEntry> raw) {
    if (raw == null || raw.isEmpty()) {
      return List.of();
    }
    return raw.stream()
        .filter(e -> e != null && trimToNull(e.bssidHash()) != null)
        .limit(50)
        .map(
            e ->
                new WifiWhitelistEntry(
                    trimMax(e.ssid() == null ? "Corporate Wi-Fi" : e.ssid(), 120),
                    e.bssidHash().trim().toLowerCase()))
        .toList();
  }

  private static List<String> sanitizeStringList(final List<String> raw, final int limit) {
    if (raw == null || raw.isEmpty()) {
      return List.of();
    }
    LinkedHashSet<String> set = new LinkedHashSet<>();
    for (String item : raw) {
      String trimmed = trimToNull(item);
      if (trimmed != null && trimmed.length() <= 64) {
        set.add(trimmed);
        if (set.size() >= limit) {
          break;
        }
      }
    }
    return List.copyOf(set);
  }

  private ShiftView toShiftView(final AttendanceShiftEntity e) {
    return new ShiftView(
        e.getId(),
        e.getCode(),
        e.getName(),
        ShiftType.valueOf(e.getShiftType()),
        e.getStartTime(),
        e.getEndTime(),
        e.isCrossDay(),
        e.getBreakStartTime(),
        e.getBreakEndTime(),
        e.getBreakMinutes(),
        e.getStandardWorkMinutes(),
        e.getGraceMinutes(),
        e.getEarlyGraceMinutes(),
        e.getFlexMinutes(),
        e.getColor(),
        e.isEnabled());
  }

  private AttendanceGroupView toGroupView(final AttendanceGroupEntity entity) {
    SchedulingMode mode =
        entity.getSchedulingMode() == null
            ? SchedulingMode.FIXED
            : SchedulingMode.valueOf(entity.getSchedulingMode());
    return new AttendanceGroupView(
        entity.getId(),
        entity.getName(),
        entity.getTimeZone(),
        entity.getShiftStartTime(),
        entity.getShiftEndTime(),
        entity.getGraceMinutes(),
        entity.isAllowFieldWork(),
        entity.isRequireFieldWorkPhoto(),
        entity.isRejectMockLocation(),
        readGeofences(entity.getGeofencesJson()),
        readWifis(entity.getWifiWhitelistJson()),
        entity.getWorkCalendarCode(),
        entity.getDefaultShiftId(),
        mode,
        readStringList(entity.getDepartmentIdsJson()),
        readStringList(entity.getMemberUserIdsJson()),
        readStringList(entity.getExcludedUserIdsJson()),
        entity.isDefaultGroup(),
        entity.getReminderBeforeMinutes(),
        entity.getReminderAfterMinutes());
  }

  private PunchRecordView toPunchView(final AttendancePunchEntity entity) {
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

  private AdjustmentView toAdjustmentView(
      final AttendanceAdjustmentEntity e, final MemberSnapshot member) {
    return new AdjustmentView(
        e.getId(),
        e.getUserId(),
        member == null ? e.getUserId() : memberDisplayName(member),
        e.getWorkDate(),
        AdjustmentType.valueOf(e.getAdjustmentType()),
        e.getLeaveType(),
        e.getDurationHours(),
        e.getDurationDays(),
        e.getEffectiveTime(),
        e.getSourceType(),
        e.getSourceId(),
        e.getOperationId(),
        AdjustmentStatus.valueOf(e.getStatus()),
        e.getRemark(),
        e.getCreatedAt());
  }

  private DailyLedgerView toDailyLedgerView(
      final AttendanceDailyLedgerEntity d,
      final MemberSnapshot member,
      final Map<String, String> groupNames) {
    return new DailyLedgerView(
        d.getId(),
        d.getUserId(),
        member == null ? d.getUserId() : memberDisplayName(member),
        member == null ? null : member.orgName(),
        d.getGroupId(),
        d.getGroupId() == null ? null : groupNames.getOrDefault(d.getGroupId(), d.getGroupId()),
        d.getShiftId(),
        d.getShiftName(),
        d.getWorkDate(),
        DayType.valueOf(d.getDayType()),
        DailyStatus.valueOf(d.getStatus()),
        d.getCheckInAt(),
        d.getCheckOutAt(),
        d.getLateMinutes(),
        d.getEarlyLeaveMinutes(),
        d.getWorkMinutes(),
        d.getOvertimeMinutes(),
        d.getLeaveDays(),
        d.getTripDays(),
        d.getFieldWorkCount(),
        d.getMissingPunchCount(),
        d.isAbnormal(),
        d.getSummaryNote(),
        d.getRecalculatedAt());
  }

  private PeriodLockView toPeriodLockView(final AttendancePeriodLockEntity e) {
    return new PeriodLockView(
        e.getYearMonth(),
        PeriodLockStatus.valueOf(e.getStatus()),
        e.getLockedBy(),
        e.getLockedAt(),
        e.getUnlockReason(),
        e.getSourceSubmissionId());
  }

  private ActorScope currentActor() {
    var context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    String tenant =
        context.getScopeType() == AuthorizationScopeType.PLATFORM
            ? "__platform__"
            : trimToNull(context.getAttribute("X-Tenant-Id"));
    if (tenant == null) {
      throw new AccessDeniedException("缺少工作空间标识");
    }
    String orgId = trimToNull(context.getAttribute("X-Org-Dept-Id"));
    return new ActorScope(
        context.getUserId(), context.getScopeType().name() + ":" + tenant, tenant, orgId);
  }

  private static String tenantWorkspace(final String tenantId) {
    return AuthorizationScopeType.TENANT.name() + ":" + tenantId.trim();
  }

  private String normalizeYearMonth(final String raw, final ZoneId zone) {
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

  private static LocalDate parseIsoDate(final String raw) {
    try {
      return LocalDate.parse(raw.trim());
    } catch (RuntimeException ex) {
      throw badRequest(
          "ATTENDANCE_INVALID_DATE", "attendance.error.invalidDate", "日期格式须为 yyyy-MM-dd");
    }
  }

  private static List<String> monthDates(final YearMonth ym) {
    int len = ym.lengthOfMonth();
    List<String> list = new ArrayList<>(len);
    for (int i = 1; i <= len; i++) {
      list.add(ym.atDay(i).toString());
    }
    return list;
  }

  private static ZoneId safeZone(final String raw) {
    if (raw == null || raw.isBlank()) {
      return ZoneId.of(DEFAULT_TIME_ZONE);
    }
    try {
      return ZoneId.of(raw.trim());
    } catch (RuntimeException ex) {
      return ZoneId.of(DEFAULT_TIME_ZONE);
    }
  }

  private static LocalTime parseShiftTime(final String raw, final String fallback) {
    try {
      return LocalTime.parse(raw == null || raw.isBlank() ? fallback : raw.trim());
    } catch (RuntimeException ex) {
      return LocalTime.parse(fallback);
    }
  }

  private static List<GeofenceSite> readGeofences(final String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      return JSON.readValue(raw, new TypeReference<>() {});
    } catch (Exception ex) {
      return List.of();
    }
  }

  private static List<WifiWhitelistEntry> readWifis(final String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      return JSON.readValue(raw, new TypeReference<>() {});
    } catch (Exception ex) {
      return List.of();
    }
  }

  private static List<String> readStringList(final String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      return JSON.readValue(raw, new TypeReference<>() {});
    } catch (Exception ex) {
      return List.of();
    }
  }

  private static String writeJson(final Object value) {
    try {
      return JSON.writeValueAsString(value);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to serialize attendance policy JSON", ex);
    }
  }

  private static AttendanceException badRequest(
      final String code, final String key, final String message) {
    return new AttendanceException(400, code, key, message);
  }

  private static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String trimMax(final String raw, final int max) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
  }

  private record ActorScope(String userId, String workspace, String tenantId, String orgId) {}

  private record GeofenceMatch(
      boolean matched, String matchedSiteName, Double nearestDistanceMeters) {}
}
