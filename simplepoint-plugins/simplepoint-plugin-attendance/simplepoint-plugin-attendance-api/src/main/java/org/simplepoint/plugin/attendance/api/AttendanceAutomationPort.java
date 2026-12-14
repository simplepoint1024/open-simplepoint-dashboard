package org.simplepoint.plugin.attendance.api;

import java.math.BigDecimal;
import java.util.List;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.TeamMonthlySummaryRow;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Trusted cross-module automation contract allowing APP form workflows (leave, makeup, overtime,
 * business trip, leave cancellation, onboarding/offboarding, monthly confirmation) to drive the
 * authoritative attendance ledger idempotently.
 */
@RemoteContract(name = "attendance.automation", version = "1")
public interface AttendanceAutomationPort {

  /** Member lifecycle synchronization action. */
  enum MemberSyncAction {
    JOIN_DEFAULT_OR_GROUP,
    REMOVE_FROM_ALL
  }

  /** Idempotent leave/makeup/overtime/trip adjustment command. */
  record AttendanceAdjustmentCommand(
      String tenantId,
      String actorId,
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

  /** Idempotent cancellation command for previously applied leave/trip adjustments. */
  record AttendanceCancelAdjustmentCommand(
      String tenantId,
      String actorId,
      String operationId,
      String sourceId,
      String reason) {}

  /** Idempotent member group enrollment / removal command on HR onboarding, transfer, or offboarding. */
  record AttendanceMemberSyncCommand(
      String tenantId,
      String actorId,
      String userId,
      MemberSyncAction action,
      String targetGroupId,
      String effectiveDate) {}

  /** Idempotent monthly period lock command triggered by Monthly Attendance Confirmation approval. */
  record AttendanceLockPeriodCommand(
      String tenantId,
      String actorId,
      String yearMonth,
      String sourceSubmissionId) {}

  /** Durable receipt returned for adjustment upserts and cancellations. */
  record AdjustmentReceipt(
      String operationId,
      int affectedDays,
      String status) {}

  /** Durable receipt returned for member group sync. */
  record MemberSyncReceipt(
      String userId,
      String groupId,
      String action,
      int removedFutureRosters) {}

  /** Durable receipt returned for period locking. */
  record PeriodLockReceipt(
      String yearMonth,
      String status) {}

  /** Applies an idempotent attendance adjustment and recalculates affected daily ledgers. */
  @RemoteOperation(idempotent = true)
  AdjustmentReceipt upsertAdjustment(AttendanceAdjustmentCommand command);

  /** Cancels matching adjustments and recalculates affected daily ledgers. */
  @RemoteOperation(idempotent = true)
  AdjustmentReceipt cancelAdjustment(AttendanceCancelAdjustmentCommand command);

  /** Enrolls or removes a member across attendance groups and future rosters. */
  @RemoteOperation(idempotent = true)
  MemberSyncReceipt syncMember(AttendanceMemberSyncCommand command);

  /** Locks an attendance month so payroll reads an immutable attendance snapshot. */
  @RemoteOperation(idempotent = true)
  PeriodLockReceipt lockPeriod(AttendanceLockPeriodCommand command);

  /** Returns the authoritative monthly attendance rollup per employee for payroll or analytics. */
  @RemoteOperation(idempotent = true)
  List<TeamMonthlySummaryRow> monthlyTeamRollup(String tenantId, String yearMonth);
}
