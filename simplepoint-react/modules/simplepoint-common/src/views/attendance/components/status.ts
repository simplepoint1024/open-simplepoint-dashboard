import {formatDateTime} from '@simplepoint/shared/format/temporal';

export {
  buildWebPunchCommand,
  currentYearMonth,
  dailyStatusMeta,
  dayTypeLabel,
  enrichDailyLedgerTableSchema,
  enrichGroupTableSchema,
  enrichPunchAuditTableSchema,
  enrichShiftTableSchema,
  enumerateDates,
  formatEffectiveShiftSummary,
  formatMinutesToHours,
  formatPunchLocation,
  formatRosterCellDisplay,
  getRosterWeekdayInfo,
  monthBounds,
  periodLockMeta,
  punchStatusMeta,
  shiftTypeLabel,
  shiftYearMonth,
} from './model';

export function formatInstant(value?: string | null, locale?: string): string {
  if (!value) return '—';
  return formatDateTime(value, locale);
}
