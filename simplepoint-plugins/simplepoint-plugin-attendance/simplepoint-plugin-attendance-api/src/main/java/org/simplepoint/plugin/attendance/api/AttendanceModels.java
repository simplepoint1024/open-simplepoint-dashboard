package org.simplepoint.plugin.attendance.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Public transport DTOs for the modular SimplePoint attendance domain. */
public final class AttendanceModels {

  private AttendanceModels() {}

  /** Supported coordinate reference systems (never implicitly mixed). */
  public enum CoordinateSystem {
    GCJ02,
    WGS84
  }

  /** Punch direction for a workday shift. */
  public enum PunchType {
    CHECK_IN,
    CHECK_OUT
  }

  /** Authoritative server-computed attendance punch outcome. */
  public enum PunchResultStatus {
    NORMAL,
    LATE,
    EARLY_LEAVE,
    OUTSIDE_FIELD,
    SUSPECTED_MOCK
  }

  /** Shift timing model. */
  public enum ShiftType {
    FIXED,
    FLEXIBLE,
    OVERNIGHT
  }

  /** Group scheduling strategy. */
  public enum SchedulingMode {
    FIXED,
    ROSTER
  }

  /** Calendar / roster day classification. */
  public enum DayType {
    WORKDAY,
    WEEKEND,
    HOLIDAY,
    MAKEUP_WORKDAY,
    REST_DAY
  }

  /** Server-settled daily attendance status. */
  public enum DailyStatus {
    NORMAL,
    LATE,
    EARLY_LEAVE,
    LATE_AND_EARLY,
    MISSING_IN,
    MISSING_OUT,
    ABSENT,
    LEAVE,
    BUSINESS_TRIP,
    FIELD_WORK,
    REST,
    OVERTIME
  }

  /** Approved leave/makeup/overtime/trip overlay type. */
  public enum AdjustmentType {
    LEAVE,
    MAKEUP_IN,
    MAKEUP_OUT,
    OVERTIME,
    BUSINESS_TRIP,
    FIELD_WORK
  }

  /** Lifecycle status of an attendance adjustment overlay. */
  public enum AdjustmentStatus {
    ACTIVE,
    CANCELLED
  }

  /** Monthly attendance period lock status. */
  public enum PeriodLockStatus {
    OPEN,
    LOCKED
  }

  /** Circular GPS geofence office site. */
  public record GeofenceSite(
      String siteId,
      String name,
      double latitude,
      double longitude,
      int radiusMeters,
      CoordinateSystem coordinateSystem) {}

  /** Whitelisted corporate Wi-Fi access point identified by SHA-256 BSSID hash. */
  public record WifiWhitelistEntry(String ssid, String bssidHash) {}

  /** Server-derived UI capabilities for the current workspace and caller. */
  public record AttendanceCapabilitiesView(
      boolean canManageGroups,
      boolean canViewTeam,
      boolean canLockPeriod,
      String tenantId,
      String timeZone) {}

  /** Shift template creation / update command. */
  public record ShiftInput(
      String id,
      String code,
      String name,
      ShiftType shiftType,
      String startTime,
      String endTime,
      Boolean crossDay,
      String breakStartTime,
      String breakEndTime,
      Integer breakMinutes,
      Integer standardWorkMinutes,
      Integer graceMinutes,
      Integer earlyGraceMinutes,
      Integer flexMinutes,
      String color,
      Boolean enabled) {}

  /** Reusable shift template view. */
  public record ShiftView(
      String id,
      String code,
      String name,
      ShiftType shiftType,
      String startTime,
      String endTime,
      boolean crossDay,
      String breakStartTime,
      String breakEndTime,
      int breakMinutes,
      int standardWorkMinutes,
      int graceMinutes,
      int earlyGraceMinutes,
      int flexMinutes,
      String color,
      boolean enabled) {}

  /** Tenant attendance group policy configuration input. */
  public record AttendanceGroupInput(
      String id,
      String name,
      String timeZone,
      String shiftStartTime,
      String shiftEndTime,
      int graceMinutes,
      boolean allowFieldWork,
      boolean requireFieldWorkPhoto,
      boolean rejectMockLocation,
      List<GeofenceSite> geofences,
      List<WifiWhitelistEntry> wifiWhitelist,
      String workCalendarCode,
      String defaultShiftId,
      SchedulingMode schedulingMode,
      List<String> departmentIds,
      List<String> memberUserIds,
      List<String> excludedUserIds,
      Boolean defaultGroup,
      Integer reminderBeforeMinutes,
      Integer reminderAfterMinutes) {

    /** V1 backward-compatible constructor for mobile and legacy callers. */
    public AttendanceGroupInput(
        String id,
        String name,
        String timeZone,
        String shiftStartTime,
        String shiftEndTime,
        int graceMinutes,
        boolean allowFieldWork,
        boolean requireFieldWorkPhoto,
        boolean rejectMockLocation,
        List<GeofenceSite> geofences,
        List<WifiWhitelistEntry> wifiWhitelist) {
      this(
          id,
          name,
          timeZone,
          shiftStartTime,
          shiftEndTime,
          graceMinutes,
          allowFieldWork,
          requireFieldWorkPhoto,
          rejectMockLocation,
          geofences,
          wifiWhitelist,
          null,
          null,
          SchedulingMode.FIXED,
          List.of(),
          List.of(),
          List.of(),
          false,
          10,
          15);
    }
  }

  /** Public attendance group policy view. */
  public record AttendanceGroupView(
      String id,
      String name,
      String timeZone,
      String shiftStartTime,
      String shiftEndTime,
      int graceMinutes,
      boolean allowFieldWork,
      boolean requireFieldWorkPhoto,
      boolean rejectMockLocation,
      List<GeofenceSite> geofences,
      List<WifiWhitelistEntry> wifiWhitelist,
      String workCalendarCode,
      String defaultShiftId,
      SchedulingMode schedulingMode,
      List<String> departmentIds,
      List<String> memberUserIds,
      List<String> excludedUserIds,
      boolean defaultGroup,
      int reminderBeforeMinutes,
      int reminderAfterMinutes) {

    /** V1 backward-compatible constructor. */
    public AttendanceGroupView(
        String id,
        String name,
        String timeZone,
        String shiftStartTime,
        String shiftEndTime,
        int graceMinutes,
        boolean allowFieldWork,
        boolean requireFieldWorkPhoto,
        boolean rejectMockLocation,
        List<GeofenceSite> geofences,
        List<WifiWhitelistEntry> wifiWhitelist) {
      this(
          id,
          name,
          timeZone,
          shiftStartTime,
          shiftEndTime,
          graceMinutes,
          allowFieldWork,
          requireFieldWorkPhoto,
          rejectMockLocation,
          geofences,
          wifiWhitelist,
          null,
          null,
          SchedulingMode.FIXED,
          List.of(),
          List.of(),
          List.of(),
          false,
          10,
          15);
    }
  }

  /** Mobile check-in / check-out command; server clock is always authoritative. */
  public record PunchCommand(
      String idempotencyKey,
      String nonce,
      PunchType punchType,
      Double latitude,
      Double longitude,
      Double accuracyMeters,
      CoordinateSystem coordinateSystem,
      String address,
      String poiName,
      String wifiSsid,
      String wifiBssidHash,
      Boolean isMockDetected,
      Boolean fieldWork,
      String fieldWorkReason,
      String photoAttachmentId,
      String deviceId) {

    /** Returns {@code true} only when the client reported a simulated or mock location. */
    public boolean mockDetected() {
      return Boolean.TRUE.equals(isMockDetected);
    }

    /** Returns {@code true} only when the user explicitly opted into field-work check-in. */
    public boolean isFieldWork() {
      return Boolean.TRUE.equals(fieldWork);
    }
  }

  /** Persisted attendance punch record view. */
  public record PunchRecordView(
      String id,
      String workDate,
      PunchType punchType,
      PunchResultStatus status,
      Instant punchedAt,
      Double latitude,
      Double longitude,
      Double accuracyMeters,
      CoordinateSystem coordinateSystem,
      Double distanceMeters,
      String matchedSiteName,
      String matchedWifiSsid,
      String address,
      boolean fieldWork,
      String fieldWorkReason,
      String photoAttachmentId) {}

  /** Server-authoritative clock response used to eliminate phone wall-clock tampering. */
  public record ServerTimeView(Instant serverNow, long epochMillis, String timeZone) {}

  /** Today's attendance overview for the active user and tenant workspace. */
  public record TodayAttendanceView(
      String workDate,
      Instant serverNow,
      AttendanceGroupView group,
      PunchRecordView checkIn,
      PunchRecordView checkOut,
      List<PunchRecordView> punches,
      ShiftView effectiveShift,
      DayType dayType,
      DailyLedgerView dailySummary) {

    /** V1 backward-compatible constructor. */
    public TodayAttendanceView(
        String workDate,
        Instant serverNow,
        AttendanceGroupView group,
        PunchRecordView checkIn,
        PunchRecordView checkOut,
        List<PunchRecordView> punches) {
      this(workDate, serverNow, group, checkIn, checkOut, punches, null, DayType.WORKDAY, null);
    }
  }

  /** Monthly summary for one user in the active tenant workspace. */
  public record MonthlySummaryView(
      String yearMonth,
      int punchedDays,
      int normalCount,
      int lateCount,
      int earlyLeaveCount,
      int fieldWorkCount,
      List<PunchRecordView> punches,
      List<DailyLedgerView> dailyLedgers,
      PeriodLockStatus periodLockStatus) {

    /** V1 backward-compatible constructor. */
    public MonthlySummaryView(
        String yearMonth,
        int punchedDays,
        int normalCount,
        int lateCount,
        int earlyLeaveCount,
        int fieldWorkCount,
        List<PunchRecordView> punches) {
      this(
          yearMonth,
          punchedDays,
          normalCount,
          lateCount,
          earlyLeaveCount,
          fieldWorkCount,
          punches,
          List.of(),
          PeriodLockStatus.OPEN);
    }
  }

  /** One cell in a monthly per-day multi-shift roster table. */
  public record RosterCellView(
      String workDate,
      DayType calendarDayType,
      String shiftId,
      String shiftCode,
      String shiftName,
      String shiftColor,
      boolean restDay,
      boolean explicitOverride,
      String remark) {}

  /** One employee row in a monthly roster grid. */
  public record RosterRowView(
      String userId,
      String userName,
      String orgId,
      String orgName,
      String groupId,
      String groupName,
      List<RosterCellView> days) {}

  /** Complete monthly multi-shift roster matrix. */
  public record MonthlyRosterView(
      String yearMonth,
      List<String> dates,
      List<ShiftView> shifts,
      List<RosterRowView> rows,
      PeriodLockStatus lockStatus) {}

  /** Single user-date assignment entry in a batch roster save. */
  public record RosterAssignmentInput(
      String userId,
      String workDate,
      String shiftId,
      Boolean restDay,
      String remark) {}

  /** Batch per-day multi-shift roster assignment command. */
  public record BatchRosterCommand(
      String groupId,
      List<RosterAssignmentInput> assignments) {}

  /** Manual or automated leave/makeup/overtime/trip adjustment input. */
  public record AdjustmentInput(
      String userId,
      String startDate,
      String endDate,
      AdjustmentType adjustmentType,
      String leaveType,
      BigDecimal durationHours,
      BigDecimal durationDays,
      String effectiveTime,
      String sourceType,
      String sourceId,
      String operationId,
      String remark) {}

  /** Persisted attendance adjustment view. */
  public record AdjustmentView(
      String id,
      String userId,
      String userName,
      String workDate,
      AdjustmentType adjustmentType,
      String leaveType,
      BigDecimal durationHours,
      BigDecimal durationDays,
      String effectiveTime,
      String sourceType,
      String sourceId,
      String operationId,
      AdjustmentStatus status,
      String remark,
      Instant createdAt) {}

  /** Settled daily attendance ledger row. */
  public record DailyLedgerView(
      String id,
      String userId,
      String userName,
      String orgName,
      String groupId,
      String groupName,
      String shiftId,
      String shiftName,
      String workDate,
      DayType dayType,
      DailyStatus status,
      Instant checkInAt,
      Instant checkOutAt,
      int lateMinutes,
      int earlyLeaveMinutes,
      int workMinutes,
      int overtimeMinutes,
      BigDecimal leaveDays,
      BigDecimal tripDays,
      int fieldWorkCount,
      int missingPunchCount,
      boolean abnormal,
      String summaryNote,
      Instant recalculatedAt) {}

  /** Paginated daily ledger response. */
  public record DailyLedgerPageView(
      List<DailyLedgerView> content,
      long totalElements,
      int page,
      int size) {}

  /** Command triggering daily attendance settlement recalculation. */
  public record RecalculateCommand(
      String startDate,
      String endDate,
      List<String> userIds) {}

  /** Per-employee monthly attendance rollup used by team reports and payroll calculation. */
  public record TeamMonthlySummaryRow(
      String userId,
      String userName,
      String orgId,
      String orgName,
      String groupName,
      int scheduledWorkDays,
      int actualWorkDays,
      int normalDays,
      int lateCount,
      int lateMinutes,
      int earlyLeaveCount,
      int earlyLeaveMinutes,
      int missingPunchCount,
      int absentDays,
      BigDecimal leaveDays,
      BigDecimal tripDays,
      int fieldWorkCount,
      BigDecimal workHours,
      BigDecimal overtimeHours,
      int abnormalDays) {}

  /** Monthly team attendance report and lock status. */
  public record TeamMonthlySummaryView(
      String yearMonth,
      PeriodLockView lock,
      List<TeamMonthlySummaryRow> rows) {}

  /** Monthly attendance period lock view. */
  public record PeriodLockView(
      String yearMonth,
      PeriodLockStatus status,
      String lockedBy,
      Instant lockedAt,
      String unlockReason,
      String sourceSubmissionId) {}

  /** Result of dispatching pre-shift or post-shift missing-punch reminders. */
  public record ReminderDispatchResult(
      String workDate,
      int checkedUsers,
      int remindersSent) {}

  /** Raw punch audit trail item including GPS, Wi-Fi, device, and anti-mock metadata. */
  public record PunchAuditView(
      String id,
      String userId,
      String userName,
      String orgName,
      String groupId,
      String groupName,
      String workDate,
      PunchType punchType,
      PunchResultStatus status,
      Instant punchedAt,
      Double latitude,
      Double longitude,
      Double accuracyMeters,
      CoordinateSystem coordinateSystem,
      Double distanceMeters,
      String matchedSiteName,
      String matchedWifiSsid,
      String address,
      boolean fieldWork,
      String fieldWorkReason,
      String photoAttachmentId,
      boolean mockDetected,
      String deviceId) {}

  /** Paginated raw punch audit trail response. */
  public record PunchAuditPageView(
      List<PunchAuditView> content,
      long totalElements,
      int page,
      int size) {}
}
