package org.simplepoint.plugin.attendance.api;

import java.util.List;
import java.util.Map;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Tenant-scoped attendance check-in, multi-shift roster, ledger settlement, and closing service. */
public interface AttendanceService {

  /** Returns server-derived capabilities for the authenticated workspace. */
  AttendanceCapabilitiesView capabilities();

  /** Returns the authoritative server clock for mobile countdown synchronization. */
  ServerTimeView serverTime();

  /** Returns today's shift policy and punch records for the authenticated user. */
  TodayAttendanceView today();

  /** Validates coordinates/Wi-Fi/anti-mock/anti-replay and records an authoritative punch. */
  PunchRecordView punch(PunchCommand command);

  /** Returns monthly attendance summary and punch logs for {@code yyyy-MM}. */
  MonthlySummaryView monthly(String yearMonth);

  /** Lists configured shift templates in the active tenant workspace. */
  List<ShiftView> listShifts();

  /** Creates or updates a reusable shift template. */
  ShiftView saveShift(ShiftInput input);

  /** Deletes a shift template if not referenced as an active group default shift. */
  void deleteShift(String shiftId);

  /** Lists configured attendance groups in the active tenant workspace. */
  List<AttendanceGroupView> listGroups();

  /** Creates or updates an attendance group policy in the active tenant workspace. */
  AttendanceGroupView saveGroup(AttendanceGroupInput input);

  /** Deletes an attendance group in the active tenant workspace. */
  void deleteGroup(String groupId);

  /** Returns the monthly per-day multi-shift roster matrix. */
  MonthlyRosterView monthlyRoster(String yearMonth, String orgId, String groupId);

  /** Batch saves per-day shift or rest-day assignments and recalculates affected daily ledgers. */
  int saveRostersBatch(BatchRosterCommand command);

  /** Queries settled daily attendance ledgers across the tenant/team. */
  DailyLedgerPageView listDailyLedgers(
      String startDate,
      String endDate,
      String userId,
      String orgId,
      DailyStatus status,
      boolean abnormalOnly,
      int page,
      int size);

  /** Recalculates daily attendance ledgers over a date range from roster, calendar, punches, and adjustments. */
  int recalculateDailyLedgers(RecalculateCommand command);

  /** Lists attendance adjustments (leave, makeup, overtime, trip) for a month. */
  List<AdjustmentView> listAdjustments(String yearMonth, String userId);

  /** Applies a manual or approved attendance adjustment and recalculates affected dates. */
  List<AdjustmentView> applyAdjustment(AdjustmentInput input);

  /** Cancels an adjustment by operationId or sourceId and recalculates affected dates. */
  int cancelAdjustment(String operationId, String sourceId, String reason);

  /** Computes the team monthly attendance rollup and current period lock state. */
  TeamMonthlySummaryView teamMonthlySummary(String yearMonth, String orgId, String keyword);

  /** Reads the lock state for {@code yyyy-MM}. */
  PeriodLockView getPeriodLock(String yearMonth);

  /** Locks {@code yyyy-MM} against further punches/adjustments prior to payroll. */
  PeriodLockView lockPeriod(String yearMonth, String sourceSubmissionId);

  /** Reopens a previously locked {@code yyyy-MM} period with an audit reason. */
  PeriodLockView unlockPeriod(String yearMonth, String reason);

  /** Dispatches missing-punch or pre-shift attendance reminders to eligible shift members. */
  ReminderDispatchResult dispatchReminders(String workDate);

  /** Pages raw punch audit logs (GPS, Wi-Fi, anti-mock, device) within the caller's team scope. */
  PunchAuditPageView listPunchesAudit(
      String startDate,
      String endDate,
      String userId,
      String orgId,
      boolean outOfRangeOnly,
      int page,
      int size);

  /** Exports formula-injection-safe UTF-8 BOM CSV for the team monthly attendance summary. */
  String exportTeamMonthlyCsv(String yearMonth, String orgId, String keyword);

  /** Queries shift templates using the platform table query contract. */
  Page<ShiftView> queryShiftsPage(Map<String, String> filters, Pageable pageable);

  /** Queries attendance groups using the platform table query contract. */
  Page<AttendanceGroupView> queryGroupsPage(Map<String, String> filters, Pageable pageable);

  /** Queries settled daily attendance ledgers using the platform table query contract. */
  Page<DailyLedgerView> queryDailyPage(
      String startDate,
      String endDate,
      String month,
      String orgId,
      Map<String, String> filters,
      Pageable pageable);

  /** Queries raw punch audit records using the platform table query contract. */
  Page<PunchAuditView> queryPunchesPage(
      String startDate,
      String endDate,
      String month,
      String orgId,
      Map<String, String> filters,
      Pageable pageable);

  /** Queries team monthly attendance rollups using the platform table query contract. */
  Page<TeamMonthlySummaryRow> queryTeamMonthlyPage(
      String yearMonth, String orgId, Map<String, String> filters, Pageable pageable);

  /** Queries monthly per-day roster rows using the platform table query contract. */
  Page<RosterRowView> queryRostersPage(
      String yearMonth,
      String orgId,
      String groupId,
      Map<String, String> filters,
      Pageable pageable);

  /** Queries the current user's monthly daily ledgers using the platform table query contract. */
  Page<DailyLedgerView> queryMyMonthlyPage(
      String yearMonth, Map<String, String> filters, Pageable pageable);
}
