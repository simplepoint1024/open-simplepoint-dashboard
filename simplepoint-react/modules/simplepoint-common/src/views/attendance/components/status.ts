import type {StatusTone} from '@simplepoint/components/StatusTag';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import type {DailyStatus, DayType, PeriodLockStatus, PunchResultStatus, ShiftType} from '@/api/attendance';

export type AttendanceStatusTone = StatusTone;

export function dailyStatusMeta(status?: DailyStatus | null): {label: string; tone: AttendanceStatusTone} {
  switch (status) {
    case 'NORMAL':
      return {label: '正常', tone: 'success'};
    case 'LATE':
      return {label: '迟到', tone: 'warning'};
    case 'EARLY_LEAVE':
      return {label: '早退', tone: 'warning'};
    case 'LATE_AND_EARLY':
      return {label: '迟到且早退', tone: 'error'};
    case 'MISSING_IN':
      return {label: '缺上班卡', tone: 'error'};
    case 'MISSING_OUT':
      return {label: '缺下班卡', tone: 'error'};
    case 'ABSENT':
      return {label: '旷工', tone: 'error'};
    case 'LEAVE':
      return {label: '请假', tone: 'processing'};
    case 'BUSINESS_TRIP':
      return {label: '出差', tone: 'processing'};
    case 'FIELD_WORK':
      return {label: '外勤', tone: 'processing'};
    case 'OVERTIME':
      return {label: '加班', tone: 'success'};
    case 'REST':
      return {label: '休息', tone: 'neutral'};
    default:
      return {label: status ? String(status) : '未知', tone: 'neutral'};
  }
}

export function punchStatusMeta(status?: PunchResultStatus | null): {label: string; tone: AttendanceStatusTone} {
  switch (status) {
    case 'NORMAL':
      return {label: '正常', tone: 'success'};
    case 'LATE':
      return {label: '迟到', tone: 'warning'};
    case 'EARLY_LEAVE':
      return {label: '早退', tone: 'warning'};
    case 'OUTSIDE_FIELD':
      return {label: '外勤打卡', tone: 'processing'};
    case 'SUSPECTED_MOCK':
      return {label: '疑似模拟定位', tone: 'error'};
    default:
      return {label: status ? String(status) : '未知', tone: 'neutral'};
  }
}

export function dayTypeLabel(dayType?: DayType | null): string {
  switch (dayType) {
    case 'WORKDAY':
      return '工作日';
    case 'WEEKEND':
      return '周末';
    case 'HOLIDAY':
      return '法定节假日';
    case 'MAKEUP_WORKDAY':
      return '调休补班';
    case 'REST_DAY':
      return '排班公休';
    default:
      return '工作日';
  }
}

export function shiftTypeLabel(shiftType?: ShiftType | null): string {
  switch (shiftType) {
    case 'FIXED':
      return '固定班次';
    case 'FLEXIBLE':
      return '弹性班次';
    case 'OVERNIGHT':
      return '跨天夜班';
    default:
      return '固定班次';
  }
}

export function periodLockMeta(status?: PeriodLockStatus | null): {label: string; tone: AttendanceStatusTone} {
  if (status === 'LOCKED') {
    return {label: '已锁账', tone: 'error'};
  }
  return {label: '未锁账', tone: 'success'};
}

export function formatInstant(value?: string | null, locale?: string): string {
  if (!value) return '—';
  return formatDateTime(value, locale);
}

export function formatMinutesToHours(minutes?: number | null): string {
  if (!minutes || minutes <= 0) return '0.0h';
  return `${(minutes / 60).toFixed(1)}h`;
}

export function currentYearMonth(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
}

export function shiftYearMonth(ym: string, delta: number): string {
  const [yStr, mStr] = ym.split('-');
  const d = new Date(Number(yStr), Number(mStr) - 1 + delta, 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}

export function monthBounds(ym: string): {startDate: string; endDate: string} {
  const [yStr, mStr] = ym.split('-');
  const y = Number(yStr);
  const m = Number(mStr);
  const lastDay = new Date(y, m, 0).getDate();
  return {
    startDate: `${ym}-01`,
    endDate: `${ym}-${String(lastDay).padStart(2, '0')}`,
  };
}

export function exportTeamMonthlyCsv(yearMonth: string, rows: Array<Record<string, unknown>>) {
  const headers = [
    ['userName', '员工姓名'],
    ['orgName', '部门'],
    ['groupName', '考勤组'],
    ['scheduledWorkDays', '应出勤天数'],
    ['actualWorkDays', '实出勤天数'],
    ['normalDays', '正常天数'],
    ['lateCount', '迟到次数'],
    ['lateMinutes', '迟到分钟'],
    ['earlyLeaveCount', '早退次数'],
    ['earlyLeaveMinutes', '早退分钟'],
    ['missingPunchCount', '缺卡次数'],
    ['absentDays', '旷工天数'],
    ['leaveDays', '请假天数'],
    ['tripDays', '出差天数'],
    ['fieldWorkCount', '外勤次数'],
    ['workHours', '实际工时(h)'],
    ['overtimeHours', '加班工时(h)'],
    ['abnormalDays', '异常天数'],
  ] as const;
  const escape = (v: unknown) => {
    const text = v == null ? '' : String(v);
    return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
  };
  const lines = [
    headers.map(([, title]) => title).join(','),
    ...rows.map(row => headers.map(([key]) => escape(row[key])).join(',')),
  ];
  const blob = new Blob([`\uFEFF${lines.join('\n')}`], {type: 'text/csv;charset=utf-8;'});
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = `attendance-monthly-${yearMonth}.csv`;
  anchor.click();
  URL.revokeObjectURL(url);
}
