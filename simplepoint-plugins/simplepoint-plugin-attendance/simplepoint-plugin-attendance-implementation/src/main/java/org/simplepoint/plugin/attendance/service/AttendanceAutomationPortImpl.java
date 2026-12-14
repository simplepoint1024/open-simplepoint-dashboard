package org.simplepoint.plugin.attendance.service;

import java.util.List;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryRow;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

/** Trusted RPC provider exposing attendance ledger automation to APP workflows and HR lifecycles. */
@Service
@RemoteProvider
public class AttendanceAutomationPortImpl implements AttendanceAutomationPort {

  private final AttendanceServiceImpl attendanceService;

  /** Creates the remote automation provider backed by the owning attendance domain service. */
  public AttendanceAutomationPortImpl(final AttendanceServiceImpl attendanceService) {
    this.attendanceService = attendanceService;
  }

  @Override
  public AdjustmentReceipt upsertAdjustment(final AttendanceAdjustmentCommand command) {
    return attendanceService.executeAutomationUpsertAdjustment(command);
  }

  @Override
  public AdjustmentReceipt cancelAdjustment(final AttendanceCancelAdjustmentCommand command) {
    return attendanceService.executeAutomationCancelAdjustment(command);
  }

  @Override
  public MemberSyncReceipt syncMember(final AttendanceMemberSyncCommand command) {
    return attendanceService.executeAutomationSyncMember(command);
  }

  @Override
  public PeriodLockReceipt lockPeriod(final AttendanceLockPeriodCommand command) {
    return attendanceService.executeAutomationLockPeriod(command);
  }

  @Override
  public List<TeamMonthlySummaryRow> monthlyTeamRollup(
      final String tenantId, final String yearMonth) {
    return attendanceService.executeAutomationMonthlyRollup(tenantId, yearMonth);
  }
}
