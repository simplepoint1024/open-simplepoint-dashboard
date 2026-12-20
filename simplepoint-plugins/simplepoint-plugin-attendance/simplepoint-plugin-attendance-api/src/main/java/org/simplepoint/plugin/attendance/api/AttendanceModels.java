package org.simplepoint.plugin.attendance.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.enums.ButtonVariantTypes;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.attendance.api.constants.AttendanceDictionaryCodes;
import org.springframework.core.annotation.Order;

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
  @Schema(title = "班次管理", description = "i18n:attendance.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:attendance.action.newShift",
        authority = "attendance.groups.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:attendance.action.editShift",
        authority = "attendance.groups.manage",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:attendance.action.deleteShift",
        authority = "attendance.groups.manage",
        icon = Icons.MINUS_CIRCLE,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("shiftType"),
        @QueryField("startTime"),
        @QueryField("endTime"),
        @QueryField("crossDay"),
        @QueryField("breakMinutes"),
        @QueryField("standardWorkMinutes"),
        @QueryField("graceMinutes"),
        @QueryField("earlyGraceMinutes"),
        @QueryField("flexMinutes"),
        @QueryField("enabled"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ShiftView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "班次编码",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(2)
          @Schema(
              title = "班次名称",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(3)
          @DictionaryField(AttendanceDictionaryCodes.SHIFT_TYPE)
          @Schema(
              title = "i18n:common.type",
              allowableValues = {"FIXED", "FLEXIBLE", "OVERNIGHT"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          ShiftType shiftType,
      @Order(4)
          @Schema(
              title = "上班时间",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String startTime,
      @Order(5)
          @Schema(
              title = "下班时间",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String endTime,
      @Order(6)
          @Schema(
              title = "跨天",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean crossDay,
      @Order(14)
          @Schema(
              title = "午休开始",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String breakStartTime,
      @Order(15)
          @Schema(
              title = "午休结束",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String breakEndTime,
      @Order(7)
          @Schema(
              title = "午休(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int breakMinutes,
      @Order(8)
          @Schema(
              title = "标准工时",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int standardWorkMinutes,
      @Order(9)
          @Schema(
              title = "迟到宽限(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int graceMinutes,
      @Order(10)
          @Schema(
              title = "早退宽限(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          int earlyGraceMinutes,
      @Order(11)
          @Schema(
              title = "弹性浮动(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int flexMinutes,
      @Order(16)
          @Schema(
              title = "颜色",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String color,
      @Order(12)
          @Schema(
              title = "i18n:tenant.resources.status",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(13)
          @Schema(
              title = "i18n:tenant.resources.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant createdAt,
      @Order(17)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant updatedAt) {

    /** Backward-compatible constructor without audit timestamps. */
    public ShiftView(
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
        boolean enabled) {
      this(
          id,
          code,
          name,
          shiftType,
          startTime,
          endTime,
          crossDay,
          breakStartTime,
          breakEndTime,
          breakMinutes,
          standardWorkMinutes,
          graceMinutes,
          earlyGraceMinutes,
          flexMinutes,
          color,
          enabled,
          null,
          null);
    }
  }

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
  @Schema(title = "i18n:attendance.tab.groups", description = "i18n:attendance.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:attendance.action.newGroup",
        authority = "attendance.groups.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:attendance.action.editGroup",
        authority = "attendance.groups.manage",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:attendance.action.deleteGroup",
        authority = "attendance.groups.manage",
        icon = Icons.MINUS_CIRCLE,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("name"),
        @QueryField("timeZone"),
        @QueryField("shiftStartTime"),
        @QueryField("shiftEndTime"),
        @QueryField("graceMinutes"),
        @QueryField("allowFieldWork"),
        @QueryField("requireFieldWorkPhoto"),
        @QueryField("rejectMockLocation"),
        @QueryField("workCalendarCode"),
        @QueryField("defaultShiftName"),
        @QueryField("schedulingMode"),
        @QueryField("defaultGroup"),
        @QueryField("reminderBeforeMinutes"),
        @QueryField("reminderAfterMinutes"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record AttendanceGroupView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "考勤组名称",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(6)
          @Schema(
              title = "考勤时区",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String timeZone,
      @Order(7)
          @Schema(
              title = "上班时间",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String shiftStartTime,
      @Order(8)
          @Schema(
              title = "下班时间",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String shiftEndTime,
      @Order(9)
          @Schema(
              title = "迟到宽限(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          int graceMinutes,
      @Order(10)
          @Schema(
              title = "允许外勤",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean allowFieldWork,
      @Order(11)
          @Schema(
              title = "外勤拍照",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          boolean requireFieldWorkPhoto,
      @Order(12)
          @Schema(
              title = "防模拟定位",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean rejectMockLocation,
      @Order(13)
          @Schema(
              title = "打卡围栏",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          List<GeofenceSite> geofences,
      @Order(14)
          @Schema(
              title = "企业 Wi-Fi",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          List<WifiWhitelistEntry> wifiWhitelist,
      @Order(5)
          @Schema(
              title = "工作日历",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String workCalendarCode,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String defaultShiftId,
      @Order(3)
          @DictionaryField(AttendanceDictionaryCodes.SCHEDULING_MODE)
          @Schema(
              title = "排班模式",
              allowableValues = {"FIXED", "ROSTER"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          SchedulingMode schedulingMode,
      @Order(15)
          @Schema(
              title = "适用部门",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          List<String> departmentIds,
      @Order(16)
          @Schema(
              title = "指定成员",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          List<String> memberUserIds,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> excludedUserIds,
      @Order(2)
          @Schema(
              title = "默认组",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean defaultGroup,
      @Order(21)
          @Schema(
              title = "班前提醒(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int reminderBeforeMinutes,
      @Order(22)
          @Schema(
              title = "缺卡催促(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int reminderAfterMinutes,
      @Order(4)
          @Schema(
              title = "默认班次",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String defaultShiftName,
      @Order(17)
          @Schema(
              title = "i18n:tenant.resources.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant createdAt,
      @Order(18)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          Instant updatedAt) {

    /** V2 backward-compatible constructor without resolved shift name or audit timestamps. */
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
          workCalendarCode,
          defaultShiftId,
          schedulingMode,
          departmentIds,
          memberUserIds,
          excludedUserIds,
          defaultGroup,
          reminderBeforeMinutes,
          reminderAfterMinutes,
          null,
          null,
          null);
    }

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
          15,
          null,
          null,
          null);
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
  @Schema(title = "月度排班表", description = "i18n:attendance.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "batchRoster",
        title = "i18n:attendance.action.batchRoster",
        authority = "attendance.groups.manage",
        icon = "CalendarOutlined",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID)
  })
  @TableQuery(
      value = {
        @QueryField("userName"),
        @QueryField("orgName"),
        @QueryField("groupName")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record RosterRowView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String userId,
      @Order(1)
          @Schema(
              title = "i18n:attendance.field.employee",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String userName,
      @Order(4)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String orgId,
      @Order(2)
          @Schema(
              title = "i18n:attendance.field.department",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String orgName,
      @Order(5)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String groupId,
      @Order(3)
          @Schema(
              title = "考勤组",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String groupName,
      @Order(6)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<RosterCellView> days) {

    /** Stable record identity for platform tables. */
    @JsonProperty(value = "id", access = JsonProperty.Access.READ_ONLY)
    public String id() {
      return userId;
    }
  }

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
  @Schema(title = "i18n:attendance.tab.daily", description = "i18n:attendance.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "recalculate",
        title = "i18n:attendance.action.recalculate",
        authority = "attendance.groups.manage",
        icon = "SyncOutlined",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "adjustment",
        title = "登记调整",
        authority = "attendance.groups.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 1,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "dispatchReminders",
        title = "i18n:attendance.action.dispatchReminders",
        authority = "attendance.groups.manage",
        icon = "BellOutlined",
        sort = 2,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("workDate"),
        @QueryField("userName"),
        @QueryField("orgName"),
        @QueryField("groupName"),
        @QueryField("shiftName"),
        @QueryField("dayType"),
        @QueryField("status"),
        @QueryField("checkInAt"),
        @QueryField("checkOutAt"),
        @QueryField("lateMinutes"),
        @QueryField("earlyLeaveMinutes"),
        @QueryField("workMinutes"),
        @QueryField("overtimeMinutes"),
        @QueryField("leaveDays"),
        @QueryField("tripDays"),
        @QueryField("fieldWorkCount"),
        @QueryField("missingPunchCount"),
        @QueryField("abnormal"),
        @QueryField("summaryNote"),
        @QueryField("recalculatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record DailyLedgerView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String userId,
      @Order(2)
          @Schema(
              title = "i18n:attendance.field.employee",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String userName,
      @Order(3)
          @Schema(
              title = "i18n:attendance.field.department",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String orgName,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String groupId,
      @Order(4)
          @Schema(
              title = "考勤组",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String groupName,
      @Order(23)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String shiftId,
      @Order(5)
          @Schema(
              title = "班次",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String shiftName,
      @Order(1)
          @Schema(
              title = "i18n:attendance.field.workDate",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String workDate,
      @Order(6)
          @Schema(
              title = "日类型",
              allowableValues = {"WORKDAY", "WEEKEND", "HOLIDAY", "MAKEUP_WORKDAY", "REST_DAY"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          DayType dayType,
      @Order(7)
          @DictionaryField(AttendanceDictionaryCodes.DAILY_STATUS)
          @Schema(
              title = "i18n:tenant.resources.status",
              allowableValues = {
                "NORMAL",
                "LATE",
                "EARLY_LEAVE",
                "LATE_AND_EARLY",
                "MISSING_IN",
                "MISSING_OUT",
                "ABSENT",
                "LEAVE",
                "BUSINESS_TRIP",
                "FIELD_WORK",
                "REST",
                "OVERTIME"
              },
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          DailyStatus status,
      @Order(9)
          @Schema(
              title = "i18n:attendance.action.checkIn",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant checkInAt,
      @Order(10)
          @Schema(
              title = "i18n:attendance.action.checkOut",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant checkOutAt,
      @Order(11)
          @Schema(
              title = "迟到(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int lateMinutes,
      @Order(12)
          @Schema(
              title = "早退(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int earlyLeaveMinutes,
      @Order(13)
          @Schema(
              title = "工时",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int workMinutes,
      @Order(14)
          @Schema(
              title = "加班",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int overtimeMinutes,
      @Order(15)
          @Schema(
              title = "请假(天)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal leaveDays,
      @Order(16)
          @Schema(
              title = "出差(天)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal tripDays,
      @Order(17)
          @Schema(
              title = "外勤次数",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          int fieldWorkCount,
      @Order(18)
          @Schema(
              title = "缺卡次数",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          int missingPunchCount,
      @Order(8)
          @Schema(
              title = "异常",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean abnormal,
      @Order(19)
          @Schema(
              title = "备注",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String summaryNote,
      @Order(20)
          @Schema(
              title = "重算时间",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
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
  @Schema(title = "i18n:attendance.tab.monthly", description = "i18n:attendance.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "lock",
        title = "i18n:attendance.action.lockPeriod",
        authority = "attendance.period.lock",
        icon = "LockOutlined",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "unlock",
        title = "i18n:attendance.action.unlockPeriod",
        authority = "attendance.period.lock",
        icon = "UnlockOutlined",
        sort = 1,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "export",
        title = "i18n:attendance.action.exportCsv",
        authority = "attendance.team.view",
        icon = "DownloadOutlined",
        sort = 2,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("userName"),
        @QueryField("orgName"),
        @QueryField("groupName"),
        @QueryField("scheduledWorkDays"),
        @QueryField("actualWorkDays"),
        @QueryField("normalDays"),
        @QueryField("lateCount"),
        @QueryField("lateMinutes"),
        @QueryField("earlyLeaveCount"),
        @QueryField("earlyLeaveMinutes"),
        @QueryField("missingPunchCount"),
        @QueryField("absentDays"),
        @QueryField("leaveDays"),
        @QueryField("tripDays"),
        @QueryField("fieldWorkCount"),
        @QueryField("workHours"),
        @QueryField("overtimeHours"),
        @QueryField("abnormalDays")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record TeamMonthlySummaryRow(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String userId,
      @Order(1)
          @Schema(
              title = "i18n:attendance.field.employee",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String userName,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String orgId,
      @Order(2)
          @Schema(
              title = "i18n:attendance.field.department",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String orgName,
      @Order(3)
          @Schema(
              title = "考勤组",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String groupName,
      @Order(4)
          @Schema(
              title = "应出勤",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int scheduledWorkDays,
      @Order(5)
          @Schema(
              title = "实出勤",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int actualWorkDays,
      @Order(6)
          @Schema(
              title = "正常天数",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int normalDays,
      @Order(7)
          @Schema(
              title = "迟到(次)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int lateCount,
      @Order(8)
          @Schema(
              title = "迟到(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          int lateMinutes,
      @Order(9)
          @Schema(
              title = "早退(次)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int earlyLeaveCount,
      @Order(10)
          @Schema(
              title = "早退(分)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          int earlyLeaveMinutes,
      @Order(11)
          @Schema(
              title = "缺卡",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int missingPunchCount,
      @Order(12)
          @Schema(
              title = "旷工",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int absentDays,
      @Order(13)
          @Schema(
              title = "请假(天)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal leaveDays,
      @Order(14)
          @Schema(
              title = "出差(天)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal tripDays,
      @Order(15)
          @Schema(
              title = "外勤(次)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int fieldWorkCount,
      @Order(16)
          @Schema(
              title = "总工时(h)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal workHours,
      @Order(17)
          @Schema(
              title = "加班(h)",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal overtimeHours,
      @Order(18)
          @Schema(
              title = "异常天数",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int abnormalDays) {

    /** Stable record identity for platform tables. */
    @JsonProperty(value = "id", access = JsonProperty.Access.READ_ONLY)
    public String id() {
      return userId;
    }
  }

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
  @Schema(title = "i18n:attendance.tab.punches", description = "i18n:attendance.title")
  @TableQuery(
      value = {
        @QueryField("workDate"),
        @QueryField("userName"),
        @QueryField("orgName"),
        @QueryField("groupName"),
        @QueryField("punchType"),
        @QueryField("status"),
        @QueryField("punchedAt"),
        @QueryField("distanceMeters"),
        @QueryField("matchedSiteName"),
        @QueryField("matchedWifiSsid"),
        @QueryField("address"),
        @QueryField("fieldWork"),
        @QueryField("mockDetected"),
        @QueryField("outOfRange"),
        @QueryField("deviceId")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record PunchAuditView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String userId,
      @Order(2)
          @Schema(
              title = "i18n:attendance.field.employee",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String userName,
      @Order(3)
          @Schema(
              title = "i18n:attendance.field.department",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String orgName,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String groupId,
      @Order(12)
          @Schema(
              title = "考勤组",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String groupName,
      @Order(1)
          @Schema(
              title = "i18n:attendance.field.workDate",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String workDate,
      @Order(4)
          @DictionaryField(AttendanceDictionaryCodes.PUNCH_TYPE)
          @Schema(
              title = "i18n:attendance.field.punchType",
              allowableValues = {"CHECK_IN", "CHECK_OUT"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          PunchType punchType,
      @Order(5)
          @DictionaryField(AttendanceDictionaryCodes.PUNCH_STATUS)
          @Schema(
              title = "i18n:attendance.field.punchStatus",
              allowableValues = {
                "NORMAL",
                "LATE",
                "EARLY_LEAVE",
                "OUTSIDE_FIELD",
                "SUSPECTED_MOCK"
              },
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          PunchResultStatus status,
      @Order(6)
          @Schema(
              title = "i18n:attendance.field.punchedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant punchedAt,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Double latitude,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Double longitude,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Double accuracyMeters,
      @Order(23)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          CoordinateSystem coordinateSystem,
      @Order(8)
          @Schema(
              title = "i18n:attendance.field.distance",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Double distanceMeters,
      @Order(13)
          @Schema(
              title = "匹配围栏",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String matchedSiteName,
      @Order(14)
          @Schema(
              title = "匹配 Wi-Fi",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String matchedWifiSsid,
      @Order(7)
          @Schema(
              title = "i18n:attendance.field.location",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String address,
      @Order(15)
          @Schema(
              title = "i18n:attendance.flag.fieldWork",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          boolean fieldWork,
      @Order(17)
          @Schema(
              title = "外勤事由",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String fieldWorkReason,
      @Order(24)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String photoAttachmentId,
      @Order(16)
          @Schema(
              title = "i18n:attendance.flag.mock",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          boolean mockDetected,
      @Order(10)
          @Schema(
              title = "i18n:attendance.field.deviceId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String deviceId,
      @Order(9)
          @Schema(
              title = "i18n:attendance.field.riskFlags",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean outOfRange) {

    /** Backward-compatible constructor deriving {@code outOfRange} from field/mock/status flags. */
    public PunchAuditView(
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
        String deviceId) {
      this(
          id,
          userId,
          userName,
          orgName,
          groupId,
          groupName,
          workDate,
          punchType,
          status,
          punchedAt,
          latitude,
          longitude,
          accuracyMeters,
          coordinateSystem,
          distanceMeters,
          matchedSiteName,
          matchedWifiSsid,
          address,
          fieldWork,
          fieldWorkReason,
          photoAttachmentId,
          mockDetected,
          deviceId,
          fieldWork
              || mockDetected
              || status == PunchResultStatus.OUTSIDE_FIELD
              || status == PunchResultStatus.SUSPECTED_MOCK);
    }
  }

  /** Paginated raw punch audit trail response. */
  public record PunchAuditPageView(
      List<PunchAuditView> content,
      long totalElements,
      int page,
      int size) {}
}
