package org.simplepoint.plugin.attendance.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceCapabilitiesView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AttendanceGroupView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.BatchRosterCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyLedgerPageView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyLedgerView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.MonthlyRosterView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.MonthlySummaryView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PeriodLockView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchAuditPageView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchAuditView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchRecordView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RecalculateCommand;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ReminderDispatchResult;
import org.simplepoint.plugin.attendance.api.AttendanceModels.RosterRowView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ServerTimeView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftInput;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryRow;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryView;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TodayAttendanceView;
import org.simplepoint.plugin.attendance.api.AttendanceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated attendance REST endpoints mounted under {@code /common/attendance}. */
@RestController
@RequestMapping("/attendance")
@DomainDataAuthorization
@PreAuthorize("isAuthenticated()")
@Tag(name = "考勤管理与打卡", description = "服务端授时、电子围栏/Wi-Fi打卡、多班次与按天排班表、每日结算与月度锁账")
public class AttendanceController {

  private final AttendanceService service;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the attendance REST controller backed by the owning domain service. */
  public AttendanceController(final AttendanceService service) {
    this(service, null);
  }

  /** Creates the attendance REST controller with platform table schema support. */
  @Autowired
  public AttendanceController(
      final AttendanceService service,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.service = service;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns server-derived capabilities for the current workspace and caller. */
  @GetMapping("/capabilities")
  @Operation(summary = "查询当前用户考勤模块权限能力")
  public Response<AttendanceCapabilitiesView> capabilities() {
    return Response.okay(service.capabilities());
  }

  /** Returns the authoritative server timestamp for mobile clock synchronization. */
  @GetMapping("/server-time")
  @Operation(summary = "获取服务端权威授时")
  public Response<ServerTimeView> serverTime() {
    return Response.okay(service.serverTime());
  }

  /** Returns today's active shift policy and punch records for the authenticated user. */
  @GetMapping("/today")
  @Operation(summary = "查询今日考勤班次与打卡状态")
  public Response<TodayAttendanceView> today() {
    return Response.okay(service.today());
  }

  /** Validates coordinates, Wi-Fi hash, anti-mock, and anti-replay before persisting a punch. */
  @PostMapping("/punch")
  @Operation(summary = "提交考勤打卡")
  public Response<PunchRecordView> punch(@RequestBody final PunchCommand command) {
    return Response.okay(service.punch(command));
  }

  /** Returns monthly attendance summary and logs for the requested {@code yyyy-MM} period. */
  @GetMapping("/monthly")
  @Operation(summary = "查询个人月度考勤统计")
  public Response<MonthlySummaryView> monthly(
      @RequestParam(name = "month", required = false) final String month) {
    return Response.okay(service.monthly(month));
  }

  /** Queries the current user's monthly daily ledgers using the platform table query contract. */
  @GetMapping("/monthly/my/page")
  @Operation(summary = "按平台表格契约分页查询个人月度考勤明细")
  public Response<Page<DailyLedgerView>> myMonthlyPage(
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = new LinkedHashMap<>(filters);
    sanitized.remove("month");
    return Response.limit(
        service.queryMyMonthlyPage(month, sanitized, pageable), DailyLedgerView.class);
  }

  /** Returns the platform table schema for the current user's personal monthly ledger. */
  @GetMapping("/monthly/my/page/schema")
  @Operation(summary = "查询个人月度考勤明细表格结构")
  public Response<Map<String, Object>> myMonthlyPageSchema() {
    service.capabilities();
    return Response.okay(
        AttendanceTableSchemaSupport.schema(schemas, DailyLedgerView.class, button -> false));
  }

  // --- Shifts ---

  /** Lists reusable shift templates in the active tenant workspace. */
  @GetMapping("/shifts")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('attendance.shifts.view',"
          + " 'attendance.groups.view', 'attendance.rosters.view', 'attendance.groups.manage',"
          + " 'attendance.team.view')")
  @Operation(summary = "查询班次模板列表")
  public Response<List<ShiftView>> shifts() {
    return Response.okay(service.listShifts());
  }

  /** Queries shift templates using the platform table query contract. */
  @GetMapping("/shifts/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('attendance.shifts.view',"
          + " 'attendance.groups.manage')")
  @Operation(summary = "按平台表格契约分页查询班次模板")
  public Response<Page<ShiftView>> shiftsPage(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(service.queryShiftsPage(filters, pageable), ShiftView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for shift templates. */
  @GetMapping("/shifts/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('attendance.shifts.view',"
          + " 'attendance.groups.manage')")
  @Operation(summary = "查询班次模板表格结构与操作权限")
  public Response<Map<String, Object>> shiftsPageSchema() {
    AttendanceCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        AttendanceTableSchemaSupport.schema(
            schemas, ShiftView.class, button -> capabilities.canManageGroups()));
  }

  /** Creates or updates a reusable shift template. */
  @PostMapping("/shifts")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "保存班次模板")
  public Response<ShiftView> saveShift(@RequestBody final ShiftInput input) {
    return Response.okay(service.saveShift(input));
  }

  /** Deletes an unused shift template. */
  @DeleteMapping("/shifts/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "删除班次模板")
  public Response<Map<String, Boolean>> deleteShift(@PathVariable("id") final String id) {
    service.deleteShift(id);
    return Response.okay(Map.of("deleted", true));
  }

  // --- Groups ---

  /** Lists configured attendance groups in the active tenant workspace. */
  @GetMapping("/groups")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('attendance.groups.view',"
          + " 'attendance.rosters.view', 'attendance.groups.manage', 'attendance.team.view')")
  @Operation(summary = "查询当前租户考勤组配置")
  public Response<List<AttendanceGroupView>> groups() {
    return Response.okay(service.listGroups());
  }

  /** Queries attendance groups using the platform table query contract. */
  @GetMapping("/groups/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('attendance.groups.view',"
          + " 'attendance.groups.manage')")
  @Operation(summary = "按平台表格契约分页查询考勤组")
  public Response<Page<AttendanceGroupView>> groupsPage(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(service.queryGroupsPage(filters, pageable), AttendanceGroupView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for attendance groups. */
  @GetMapping("/groups/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('attendance.groups.view',"
          + " 'attendance.groups.manage')")
  @Operation(summary = "查询考勤组表格结构与操作权限")
  public Response<Map<String, Object>> groupsPageSchema() {
    AttendanceCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        AttendanceTableSchemaSupport.schema(
            schemas, AttendanceGroupView.class, button -> capabilities.canManageGroups()));
  }

  /** Creates or updates an attendance group policy in the active tenant workspace. */
  @PostMapping("/groups")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "保存考勤组围栏与班次策略")
  public Response<AttendanceGroupView> saveGroup(@RequestBody final AttendanceGroupInput input) {
    return Response.okay(service.saveGroup(input));
  }

  /** Deletes an attendance group in the active tenant workspace. */
  @DeleteMapping("/groups/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "删除考勤组")
  public Response<Map<String, Boolean>> deleteGroup(@PathVariable("id") final String id) {
    service.deleteGroup(id);
    return Response.okay(Map.of("deleted", true));
  }

  // --- Per-Day Multi-Shift Rosters ---

  /** Returns the monthly per-day multi-shift roster matrix. */
  @GetMapping("/rosters")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.rosters.view')")
  @Operation(summary = "查询月度按天多班排班表")
  public Response<MonthlyRosterView> monthlyRoster(
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "groupId", required = false) final String groupId) {
    return Response.okay(service.monthlyRoster(month, orgId, groupId));
  }

  /** Queries monthly per-day roster rows using the platform table query contract. */
  @GetMapping("/rosters/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.rosters.view')")
  @Operation(summary = "按平台表格契约分页查询月度排班表")
  public Response<Page<RosterRowView>> rostersPage(
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "groupId", required = false) final String groupId,
      @RequestParam final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = new LinkedHashMap<>(filters);
    sanitized.remove("month");
    sanitized.remove("orgId");
    sanitized.remove("groupId");
    return Response.limit(
        service.queryRostersPage(month, orgId, groupId, sanitized, pageable), RosterRowView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for monthly rosters. */
  @GetMapping("/rosters/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.rosters.view')")
  @Operation(summary = "查询月度排班表表格结构与操作权限")
  public Response<Map<String, Object>> rostersPageSchema() {
    AttendanceCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        AttendanceTableSchemaSupport.schema(
            schemas, RosterRowView.class, button -> capabilities.canManageGroups()));
  }

  /** Batch saves per-day shift or rest-day assignments. */
  @PutMapping("/rosters/batch")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "批量保存按天多班排班表")
  public Response<Map<String, Integer>> saveRostersBatch(
      @RequestBody final BatchRosterCommand command) {
    return Response.okay(Map.of("saved", service.saveRostersBatch(command)));
  }

  // --- Daily Settlement Ledger ---

  /** Queries settled daily attendance ledgers across the team. */
  @GetMapping("/daily")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.daily.view')")
  @Operation(summary = "分页查询团队每日考勤明细台账")
  public Response<DailyLedgerPageView> listDaily(
      @RequestParam(name = "startDate", required = false) final String startDate,
      @RequestParam(name = "endDate", required = false) final String endDate,
      @RequestParam(name = "userId", required = false) final String userId,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "status", required = false) final DailyStatus status,
      @RequestParam(name = "abnormalOnly", defaultValue = "false") final boolean abnormalOnly,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(
        service.listDailyLedgers(
            startDate, endDate, userId, orgId, status, abnormalOnly, page, size));
  }

  /** Queries settled daily attendance ledgers using the platform table query contract. */
  @GetMapping("/daily/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.daily.view')")
  @Operation(summary = "按平台表格契约分页查询团队每日考勤明细台账")
  public Response<Page<DailyLedgerView>> dailyPage(
      @RequestParam(name = "startDate", required = false) final String startDate,
      @RequestParam(name = "endDate", required = false) final String endDate,
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = new LinkedHashMap<>(filters);
    sanitized.remove("startDate");
    sanitized.remove("endDate");
    sanitized.remove("month");
    sanitized.remove("orgId");
    return Response.limit(
        service.queryDailyPage(startDate, endDate, month, orgId, sanitized, pageable),
        DailyLedgerView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for daily ledgers. */
  @GetMapping("/daily/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.daily.view')")
  @Operation(summary = "查询每日明细台账表格结构与操作权限")
  public Response<Map<String, Object>> dailyPageSchema() {
    AttendanceCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        AttendanceTableSchemaSupport.schema(
            schemas, DailyLedgerView.class, button -> capabilities.canManageGroups()));
  }

  /** Triggers server recalculation of daily attendance ledgers over a date range. */
  @PostMapping("/daily/recalculate")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "重算指定日期区间的每日考勤结算")
  public Response<Map<String, Integer>> recalculate(
      @RequestBody(required = false) final RecalculateCommand command) {
    return Response.okay(Map.of("recalculated", service.recalculateDailyLedgers(command)));
  }

  // --- Adjustments ---

  /** Lists active and cancelled leave/makeup/overtime/trip adjustments for a month. */
  @GetMapping("/adjustments")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.daily.view')")
  @Operation(summary = "查询月度假勤调整与补卡记录")
  public Response<List<AdjustmentView>> listAdjustments(
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "userId", required = false) final String userId) {
    return Response.okay(service.listAdjustments(month, userId));
  }

  /** Applies an attendance adjustment overlay and recalculates affected dates. */
  @PostMapping("/adjustments")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "写入考勤调整单（补卡/请假/加班/出差）")
  public Response<List<AdjustmentView>> applyAdjustment(
      @RequestBody final AdjustmentInput input) {
    return Response.okay(service.applyAdjustment(input));
  }

  /** Cancels a previous adjustment by operationId or sourceId. */
  @PostMapping("/adjustments/cancel")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "冲销/取消考勤调整记录")
  public Response<Map<String, Integer>> cancelAdjustment(
      @RequestBody final Map<String, String> body) {
    int count =
        service.cancelAdjustment(
            body == null ? null : body.get("operationId"),
            body == null ? null : body.get("sourceId"),
            body == null ? null : body.get("reason"));
    return Response.okay(Map.of("cancelled", count));
  }

  // --- Team Monthly Rollup & Period Locking ---

  /** Returns the monthly team attendance rollup and lock state. */
  @GetMapping("/monthly/team")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.period.lock')"
          + " or hasAuthority('attendance.team-monthly.view')")
  @Operation(summary = "查询团队月度考勤汇总报表")
  public Response<TeamMonthlySummaryView> teamMonthlySummary(
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "keyword", required = false) final String keyword) {
    return Response.okay(service.teamMonthlySummary(month, orgId, keyword));
  }

  /** Queries team monthly rollups using the platform table query contract. */
  @GetMapping("/monthly/team/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.period.lock')"
          + " or hasAuthority('attendance.team-monthly.view')")
  @Operation(summary = "按平台表格契约分页查询团队月度考勤汇总")
  public Response<Page<TeamMonthlySummaryRow>> teamMonthlyPage(
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = new LinkedHashMap<>(filters);
    sanitized.remove("month");
    sanitized.remove("orgId");
    return Response.limit(
        service.queryTeamMonthlyPage(month, orgId, sanitized, pageable),
        TeamMonthlySummaryRow.class);
  }

  /** Returns the platform table schema and capability-filtered actions for team monthly reports. */
  @GetMapping("/monthly/team/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.period.lock')"
          + " or hasAuthority('attendance.team-monthly.view')")
  @Operation(summary = "查询团队月报表格结构与操作权限")
  public Response<Map<String, Object>> teamMonthlyPageSchema() {
    AttendanceCapabilitiesView capabilities = service.capabilities();
    return Response.okay(
        AttendanceTableSchemaSupport.schema(
            schemas,
            TeamMonthlySummaryRow.class,
            button -> allowTeamMonthlyButton(button.key(), capabilities)));
  }

  /** Returns the lock state for {@code yyyy-MM}. */
  @GetMapping("/locks/{yearMonth}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.period.lock')"
          + " or hasAuthority('attendance.team-monthly.view')"
          + " or hasAuthority('attendance.rosters.view')")
  @Operation(summary = "查询月度考勤锁账状态")
  public Response<PeriodLockView> getLock(@PathVariable("yearMonth") final String yearMonth) {
    return Response.okay(service.getPeriodLock(yearMonth));
  }

  /** Locks a monthly attendance period prior to payroll calculation. */
  @PostMapping("/locks/{yearMonth}/lock")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.period.lock')")
  @Operation(summary = "月结锁账考勤周期")
  public Response<PeriodLockView> lockPeriod(
      @PathVariable("yearMonth") final String yearMonth,
      @RequestBody(required = false) final Map<String, String> body) {
    return Response.okay(
        service.lockPeriod(yearMonth, body == null ? null : body.get("sourceSubmissionId")));
  }

  /** Reopens a previously locked monthly attendance period with an audit reason. */
  @PostMapping("/locks/{yearMonth}/unlock")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.period.lock')")
  @Operation(summary = "解锁考勤周期")
  public Response<PeriodLockView> unlockPeriod(
      @PathVariable("yearMonth") final String yearMonth,
      @RequestBody final Map<String, String> body) {
    return Response.okay(
        service.unlockPeriod(yearMonth, body == null ? null : body.get("reason")));
  }

  /** Dispatches pre-shift or missing-punch attendance reminders to mobile push & personal inbox. */
  @PostMapping("/reminders/dispatch")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('attendance.groups.manage')")
  @Operation(summary = "触发缺卡/考勤提醒推送")
  public Response<ReminderDispatchResult> dispatchReminders(
      @RequestParam(name = "workDate", required = false) final String workDate) {
    return Response.okay(service.dispatchReminders(workDate));
  }

  /** Pages raw punch audit records (GPS, Wi-Fi, device, anti-mock) for HR/team auditors. */
  @GetMapping("/punches")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.punches.view')")
  @Operation(summary = "分页查询团队原始打卡审计流水")
  public Response<PunchAuditPageView> listPunchesAudit(
      @RequestParam(name = "startDate", required = false) final String startDate,
      @RequestParam(name = "endDate", required = false) final String endDate,
      @RequestParam(name = "userId", required = false) final String userId,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "outOfRangeOnly", defaultValue = "false") final boolean outOfRangeOnly,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(
        service.listPunchesAudit(
            startDate, endDate, userId, orgId, outOfRangeOnly, page, size));
  }

  /** Queries raw punch audit records using the platform table query contract. */
  @GetMapping("/punches/page")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.punches.view')")
  @Operation(summary = "按平台表格契约分页查询原始打卡审计流水")
  public Response<Page<PunchAuditView>> punchesPage(
      @RequestParam(name = "startDate", required = false) final String startDate,
      @RequestParam(name = "endDate", required = false) final String endDate,
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = new LinkedHashMap<>(filters);
    sanitized.remove("startDate");
    sanitized.remove("endDate");
    sanitized.remove("month");
    sanitized.remove("orgId");
    return Response.limit(
        service.queryPunchesPage(startDate, endDate, month, orgId, sanitized, pageable),
        PunchAuditView.class);
  }

  /** Returns the platform table schema for raw punch audit records. */
  @GetMapping("/punches/page/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.punches.view')")
  @Operation(summary = "查询原始打卡审计表格结构")
  public Response<Map<String, Object>> punchesPageSchema() {
    service.capabilities();
    return Response.okay(
        AttendanceTableSchemaSupport.schema(schemas, PunchAuditView.class, button -> false));
  }

  /** Exports formula-injection-safe UTF-8 BOM CSV for team monthly attendance summary. */
  @GetMapping(value = "/monthly/team/export", produces = "text/csv; charset=UTF-8")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('attendance.groups.manage')"
          + " or hasAuthority('attendance.team.view') or hasAuthority('attendance.period.lock')"
          + " or hasAuthority('attendance.team-monthly.view')")
  @Operation(summary = "服务端导出团队月度考勤汇总 CSV")
  public ResponseEntity<byte[]> exportTeamMonthlyCsv(
      @RequestParam(name = "month", required = false) final String month,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "keyword", required = false) final String keyword) {
    String csv = service.exportTeamMonthlyCsv(month, orgId, keyword);
    String safeMonth =
        month != null && month.matches("\\d{4}-\\d{2}") ? month : "monthly";
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
    headers.setContentDisposition(
        ContentDisposition.attachment()
            .filename("attendance-" + safeMonth + ".csv", StandardCharsets.UTF_8)
            .build());
    return ResponseEntity.ok().headers(headers).body(csv.getBytes(StandardCharsets.UTF_8));
  }

  private static boolean allowTeamMonthlyButton(
      final String key, final AttendanceCapabilitiesView capabilities) {
    return switch (key) {
      case "lock", "unlock" -> capabilities.canLockPeriod();
      case "export" ->
          capabilities.canViewTeam()
              || capabilities.canManageGroups()
              || capabilities.canLockPeriod();
      default -> false;
    };
  }
}
