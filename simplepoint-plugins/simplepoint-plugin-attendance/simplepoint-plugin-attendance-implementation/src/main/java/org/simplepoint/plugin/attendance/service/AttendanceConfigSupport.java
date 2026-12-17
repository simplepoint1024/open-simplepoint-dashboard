package org.simplepoint.plugin.attendance.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.simplepoint.plugin.attendance.api.AttendanceException;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.CoordinateSystem;
import org.simplepoint.plugin.attendance.api.AttendanceModels.GeofenceSite;
import org.simplepoint.plugin.attendance.api.AttendanceModels.SchedulingMode;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.WifiWhitelistEntry;
import org.simplepoint.plugin.attendance.api.entity.AttendanceGroupEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceShiftEntity;
import org.simplepoint.plugin.attendance.repository.AttendanceRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;

/**
 * Package-private collaborator managing shift templates, attendance group policies, deletion
 * protection, group/shift resolution, and JSON policy serialization.
 */
final class AttendanceConfigSupport {

  static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";
  static final String DEFAULT_SHIFT_START = "09:00";
  static final String DEFAULT_SHIFT_END = "18:00";
  static final int MAX_RECALC_DAYS = 62;
  static final int MAX_BATCH_ROSTERS = 2000;

  private static final ObjectMapper JSON = new ObjectMapper();

  private final AttendanceRepository repository;
  private final Clock clock;
  private final ContactsDirectory contactsDirectory;

  AttendanceConfigSupport(
      final AttendanceRepository repository,
      final Clock clock,
      final ContactsDirectory contactsDirectory) {
    this.repository = repository;
    this.clock = clock;
    this.contactsDirectory = contactsDirectory;
  }

  List<ShiftView> listShifts(final String workspace) {
    return repository.findShifts(workspace).stream().map(this::toShiftView).toList();
  }

  ShiftView saveShift(final String workspace, final String actorUserId, final ShiftInput input) {
    if (input == null || trimToNull(input.name()) == null || trimToNull(input.code()) == null) {
      throw badRequest(
          "ATTENDANCE_SHIFT_INVALID", "attendance.error.shiftInvalid", "班次编码和名称不能为空");
    }
    final String code = trimMax(input.code(), 48).toUpperCase();
    final ShiftType shiftType = input.shiftType() == null ? ShiftType.FIXED : input.shiftType();
    final LocalTime start = parseShiftTime(input.startTime(), DEFAULT_SHIFT_START);
    final LocalTime end = parseShiftTime(input.endTime(), DEFAULT_SHIFT_END);
    final boolean crossDay =
        Boolean.TRUE.equals(input.crossDay())
            || shiftType == ShiftType.OVERNIGHT
            || !end.isAfter(start);
    final int breakMinutes =
        input.breakMinutes() == null ? 60 : Math.max(0, Math.min(240, input.breakMinutes()));
    final int rawSpan =
        (int)
            Duration.between(
                    start.atDate(LocalDate.of(2026, 1, 1)),
                    end.atDate(LocalDate.of(2026, 1, crossDay ? 2 : 1)))
                .toMinutes();
    final int computedWork = Math.max(60, rawSpan - breakMinutes);
    final int standardWorkMinutes =
        input.standardWorkMinutes() == null || input.standardWorkMinutes() <= 0
            ? computedWork
            : Math.min(1440, input.standardWorkMinutes());

    final Instant now = clock.instant();
    AttendanceShiftEntity entity =
        trimToNull(input.id()) != null
            ? repository.findShift(workspace, input.id().trim()).orElse(null)
            : null;
    Optional<AttendanceShiftEntity> byCode = repository.findShiftByCode(workspace, code);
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
      entity.setWorkspace(workspace);
      entity.setCreatedAt(now);
      entity.setCreatedBy(actorUserId);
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
    entity.setUpdatedBy(actorUserId);
    return toShiftView(repository.saveShift(entity));
  }

  void deleteShift(final String workspace, final String shiftId) {
    AttendanceShiftEntity entity =
        repository
            .findShift(workspace, trimToNull(shiftId))
            .orElseThrow(
                () ->
                    new AttendanceException(
                        404,
                        "ATTENDANCE_SHIFT_NOT_FOUND",
                        "attendance.error.shiftNotFound",
                        "班次不存在"));
    boolean inUse =
        repository.findGroups(workspace).stream()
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

  List<AttendanceGroupView> listGroups(final String workspace) {
    Map<String, ShiftView> shiftsById = loadShiftsMap(workspace);
    return repository.findGroups(workspace).stream()
        .map(entity -> toGroupView(entity, shiftsById))
        .toList();
  }

  AttendanceGroupView saveGroup(
      final String workspace, final String actorUserId, final AttendanceGroupInput input) {
    if (input == null || trimToNull(input.name()) == null) {
      throw badRequest(
          "ATTENDANCE_GROUP_INVALID", "attendance.error.groupInvalid", "考勤组名称不能为空");
    }
    final ZoneId zone = safeZone(input.timeZone());
    final String defaultShiftId = trimToNull(input.defaultShiftId());
    ShiftView linkedShift = null;
    if (defaultShiftId != null) {
      linkedShift =
          repository
              .findShift(workspace, defaultShiftId)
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
    final SchedulingMode mode =
        input.schedulingMode() == null ? SchedulingMode.FIXED : input.schedulingMode();
    final List<String> deptIds = sanitizeStringList(input.departmentIds(), 200);
    final List<String> memberIds = sanitizeStringList(input.memberUserIds(), 1000);
    final List<String> excludedIds = sanitizeStringList(input.excludedUserIds(), 500);
    final boolean isDefault = Boolean.TRUE.equals(input.defaultGroup());

    final Instant now = clock.instant();
    if (isDefault) {
      for (AttendanceGroupEntity other : repository.findGroups(workspace)) {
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
            ? repository.findGroup(workspace, input.id().trim()).orElse(null)
            : null;
    if (entity == null) {
      entity = new AttendanceGroupEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setWorkspace(workspace);
      entity.setCreatedAt(now);
      entity.setCreatedBy(actorUserId);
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
    entity.setUpdatedBy(actorUserId);
    String linkedShiftName = linkedShift == null ? null : linkedShift.name();
    return toGroupView(repository.saveGroup(entity), linkedShiftName);
  }

  void deleteGroup(final String workspace, final String groupId) {
    AttendanceGroupEntity entity =
        repository
            .findGroup(workspace, trimToNull(groupId))
            .orElseThrow(
                () ->
                    new AttendanceException(
                        404,
                        "ATTENDANCE_GROUP_NOT_FOUND",
                        "attendance.error.groupNotFound",
                        "考勤组不存在"));
    repository.deleteGroup(entity);
  }

  AttendanceGroupView resolveActiveGroupForUser(
      final String workspace, final String tenantId, final String userId, final String orgId) {
    List<AttendanceGroupView> groups =
        repository.findGroups(workspace).stream().map(this::toGroupView).toList();
    String effectiveOrgId = orgId;
    if (effectiveOrgId == null && contactsDirectory != null && tenantId != null) {
      effectiveOrgId =
          contactsDirectory
              .findActiveMember(tenantId, userId)
              .map(MemberSnapshot::orgId)
              .orElse(null);
    }
    return resolveGroupFromList(groups, userId, effectiveOrgId);
  }

  AttendanceGroupView resolveGroupFromList(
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

  static AttendanceGroupView syntheticDefaultGroup() {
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

  ShiftView resolveEffectiveShift(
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

  ShiftView resolveDefaultShift(
      final AttendanceGroupView group, final Map<String, ShiftView> shiftsById) {
    if (group.defaultShiftId() != null && shiftsById.containsKey(group.defaultShiftId())) {
      return shiftsById.get(group.defaultShiftId());
    }
    return syntheticShiftFromGroup(group);
  }

  static ShiftView syntheticShiftFromGroup(final AttendanceGroupView group) {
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

  Map<String, ShiftView> loadShiftsMap(final String workspace) {
    Map<String, ShiftView> map = new LinkedHashMap<>();
    for (AttendanceShiftEntity e : repository.findShifts(workspace)) {
      map.put(e.getId(), toShiftView(e));
    }
    return map;
  }

  static Map<String, String> groupNameMap(final List<AttendanceGroupEntity> groups) {
    Map<String, String> map = new HashMap<>();
    for (AttendanceGroupEntity g : groups) {
      map.put(g.getId(), g.getName());
    }
    return map;
  }

  ShiftView toShiftView(final AttendanceShiftEntity entity) {
    return new ShiftView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        ShiftType.valueOf(entity.getShiftType()),
        entity.getStartTime(),
        entity.getEndTime(),
        entity.isCrossDay(),
        entity.getBreakStartTime(),
        entity.getBreakEndTime(),
        entity.getBreakMinutes(),
        entity.getStandardWorkMinutes(),
        entity.getGraceMinutes(),
        entity.getEarlyGraceMinutes(),
        entity.getFlexMinutes(),
        entity.getColor(),
        entity.isEnabled(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  AttendanceGroupView toGroupView(final AttendanceGroupEntity entity) {
    return toGroupView(entity, (String) null);
  }

  AttendanceGroupView toGroupView(
      final AttendanceGroupEntity entity, final Map<String, ShiftView> shiftsById) {
    String shiftName = null;
    if (shiftsById != null && entity.getDefaultShiftId() != null) {
      ShiftView linked = shiftsById.get(entity.getDefaultShiftId());
      if (linked != null) {
        shiftName = linked.name();
      }
    }
    return toGroupView(entity, shiftName);
  }

  private AttendanceGroupView toGroupView(
      final AttendanceGroupEntity entity, final String defaultShiftName) {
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
        entity.getReminderAfterMinutes(),
        defaultShiftName,
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  static List<GeofenceSite> validateGeofences(final List<GeofenceSite> raw) {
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

  static List<WifiWhitelistEntry> sanitizeWifiEntries(final List<WifiWhitelistEntry> raw) {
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

  static List<String> sanitizeStringList(final List<String> raw, final int limit) {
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

  static List<GeofenceSite> readGeofences(final String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      return JSON.readValue(raw, new TypeReference<>() {});
    } catch (Exception ex) {
      return List.of();
    }
  }

  static List<WifiWhitelistEntry> readWifis(final String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      return JSON.readValue(raw, new TypeReference<>() {});
    } catch (Exception ex) {
      return List.of();
    }
  }

  static List<String> readStringList(final String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      return JSON.readValue(raw, new TypeReference<>() {});
    } catch (Exception ex) {
      return List.of();
    }
  }

  static String writeJson(final Object value) {
    try {
      return JSON.writeValueAsString(value);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to serialize attendance policy JSON", ex);
    }
  }

  static ZoneId safeZone(final String raw) {
    if (raw == null || raw.isBlank()) {
      return ZoneId.of(DEFAULT_TIME_ZONE);
    }
    try {
      return ZoneId.of(raw.trim());
    } catch (RuntimeException ex) {
      return ZoneId.of(DEFAULT_TIME_ZONE);
    }
  }

  static LocalTime parseShiftTime(final String raw, final String fallback) {
    try {
      return LocalTime.parse(raw == null || raw.isBlank() ? fallback : raw.trim());
    } catch (RuntimeException ex) {
      return LocalTime.parse(fallback);
    }
  }

  static AttendanceException badRequest(
      final String code, final String key, final String message) {
    return new AttendanceException(400, code, key, message);
  }

  static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  static String trimMax(final String raw, final int max) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
  }
}
