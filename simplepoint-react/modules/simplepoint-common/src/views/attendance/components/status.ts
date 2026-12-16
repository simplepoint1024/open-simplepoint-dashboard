import {formatDateTime} from '@simplepoint/shared/format/temporal';
import type {TeamMonthlySummaryRow} from '@/api/attendance';
import {buildTeamMonthlyCsv} from './model';

export {
  ALL_USERS_SCOPE,
  REST_SHIFT_SENTINEL,
  TEAM_MONTHLY_CSV_HEADERS,
  buildAdjustmentInput,
  buildBatchRosterCommand,
  buildGroupInput,
  buildRosterCellCommand,
  buildShiftInput,
  buildTeamMonthlyCsv,
  buildWebPunchCommand,
  currentYearMonth,
  dailyStatusMeta,
  dayTypeLabel,
  enumerateDates,
  escapeCsvCell,
  extractErrorMessage,
  formatEffectiveShiftSummary,
  formatMinutesToHours,
  formatPunchLocation,
  formatRosterCellDisplay,
  getRosterWeekdayInfo,
  monthBounds,
  normalizeAdjustmentType,
  normalizeSchedulingMode,
  normalizeShiftType,
  parseIdList,
  periodLockMeta,
  punchStatusMeta,
  shiftTypeLabel,
  shiftYearMonth,
  type AttendanceStatusTone,
  type RosterCellDisplay,
} from './model';

export function formatInstant(value?: string | null, locale?: string): string {
  if (!value) return '—';
  return formatDateTime(value, locale);
}

export function exportTeamMonthlyCsv(
  yearMonth: string,
  rows: ReadonlyArray<TeamMonthlySummaryRow | Record<string, unknown>>,
) {
  const csvContent = buildTeamMonthlyCsv(rows);
  const blob = new Blob([csvContent], {type: 'text/csv;charset=utf-8;'});
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = `attendance-monthly-${yearMonth}.csv`;
  anchor.click();
  URL.revokeObjectURL(url);
}
