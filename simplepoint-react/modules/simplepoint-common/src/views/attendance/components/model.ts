import type {StatusTone} from '@simplepoint/components/StatusTag';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import type {
  AdjustmentInput,
  AdjustmentType,
  AttendanceGroupInput,
  AttendanceGroupView,
  BatchRosterCommand,
  DailyStatus,
  DayType,
  PeriodLockStatus,
  PunchAuditView,
  PunchCommand,
  PunchResultStatus,
  PunchType,
  RosterCellView,
  RosterRowView,
  SchedulingMode,
  ShiftInput,
  ShiftType,
  ShiftView,
  TeamMonthlySummaryRow,
  TodayAttendanceView,
} from '@/api/attendance';

export type AttendanceStatusTone = StatusTone;

export const REST_SHIFT_SENTINEL = '__REST__';
export const ALL_USERS_SCOPE = '__ALL__';

const WEEKDAY_NAMES = ['日', '一', '二', '三', '四', '五', '六'] as const;

export const TEAM_MONTHLY_CSV_HEADERS = [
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

export function extractErrorMessage(err: unknown, fallback: string): string {
  if (err instanceof Error && err.message) {
    return err.message;
  }
  if (typeof err === 'object' && err !== null && 'message' in err) {
    const message = (err as {message?: unknown}).message;
    if (typeof message === 'string' && message.trim().length > 0) {
      return message;
    }
  }
  return fallback;
}

export function dailyStatusMeta(
  status?: DailyStatus | null,
): {label: string; tone: AttendanceStatusTone} {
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

export function punchStatusMeta(
  status?: PunchResultStatus | null,
): {label: string; tone: AttendanceStatusTone} {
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

export function periodLockMeta(
  status?: PeriodLockStatus | null,
): {label: string; tone: AttendanceStatusTone} {
  if (status === 'LOCKED') {
    return {label: '已锁账', tone: 'error'};
  }
  return {label: '未锁账', tone: 'success'};
}

export function formatMinutesToHours(minutes?: number | null): string {
  if (!minutes || minutes <= 0) return '0.0h';
  return `${(minutes / 60).toFixed(1)}h`;
}

export function currentYearMonth(now: Date = new Date()): string {
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
}

export function shiftYearMonth(ym: string, delta: number): string {
  const [yStr, mStr] = ym.split('-');
  const d = new Date(Date.UTC(Number(yStr), Number(mStr) - 1 + delta, 1));
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}`;
}

export function monthBounds(ym: string): {startDate: string; endDate: string} {
  const [yStr, mStr] = ym.split('-');
  const y = Number(yStr);
  const m = Number(mStr);
  const lastDay = new Date(Date.UTC(y, m, 0)).getUTCDate();
  return {
    startDate: `${ym}-01`,
    endDate: `${ym}-${String(lastDay).padStart(2, '0')}`,
  };
}

export function parseIdList(raw?: unknown): string[] {
  if (Array.isArray(raw)) {
    return Array.from(
      new Set(
        raw
          .map(item => (typeof item === 'string' || typeof item === 'number' ? String(item).trim() : ''))
          .filter(Boolean),
      ),
    );
  }
  if (typeof raw !== 'string' && typeof raw !== 'number') {
    return [];
  }
  return String(raw)
    .split(/[\s,，]+/)
    .map(item => item.trim())
    .filter(Boolean);
}

export function enumerateDates(start: string, end: string, maxDays = 62): string[] {
  const result: string[] = [];
  const startDate = new Date(`${start}T00:00:00Z`);
  const endDate = new Date(`${end}T00:00:00Z`);
  if (Number.isNaN(startDate.getTime()) || Number.isNaN(endDate.getTime()) || endDate < startDate) {
    return result;
  }
  const cursor = new Date(startDate);
  let guard = 0;
  while (cursor <= endDate && guard < maxDays) {
    result.push(cursor.toISOString().slice(0, 10));
    cursor.setUTCDate(cursor.getUTCDate() + 1);
    guard += 1;
  }
  return result;
}

export function escapeCsvCell(value: unknown): string {
  const text = value == null ? '' : String(value);
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}

export function buildTeamMonthlyCsv(
  rows: ReadonlyArray<TeamMonthlySummaryRow | Record<string, unknown>>,
): string {
  const lines = [
    TEAM_MONTHLY_CSV_HEADERS.map(([, title]) => title).join(','),
    ...rows.map(row => {
      const record = row as Record<string, unknown>;
      return TEAM_MONTHLY_CSV_HEADERS.map(([key]) => escapeCsvCell(record[key])).join(',');
    }),
  ];
  return `\uFEFF${lines.join('\n')}`;
}

export function formatPunchLocation(
  record: Pick<PunchAuditView, 'matchedSiteName' | 'matchedWifiSsid' | 'address' | 'latitude' | 'longitude'>,
): string {
  if (record.matchedSiteName) {
    return record.matchedSiteName;
  }
  if (record.matchedWifiSsid) {
    return `Wi-Fi: ${record.matchedWifiSsid}`;
  }
  if (record.address) {
    return record.address;
  }
  if (record.latitude != null && record.longitude != null) {
    return `${record.latitude.toFixed(5)}, ${record.longitude.toFixed(5)}`;
  }
  return '—';
}

export function formatEffectiveShiftSummary(
  today: Pick<TodayAttendanceView, 'effectiveShift' | 'group'> | null,
): string {
  if (today?.effectiveShift) {
    return `${today.effectiveShift.name} (${today.effectiveShift.startTime}-${today.effectiveShift.endTime})`;
  }
  if (today?.group) {
    return `${today.group.shiftStartTime}-${today.group.shiftEndTime}`;
  }
  return '—';
}

export function getRosterWeekdayInfo(dateStr: string): {dayNum: string; weekday: string} {
  const dayNum = dateStr.slice(8, 10);
  const weekday = WEEKDAY_NAMES[new Date(`${dateStr}T00:00:00Z`).getUTCDay()] ?? '';
  return {dayNum, weekday};
}

export interface RosterCellDisplay {
  label: string;
  className: string;
  style?: {backgroundColor: string; color: string; borderColor: string};
  tooltip: string;
}

export function formatRosterCellDisplay(
  cell: RosterCellView,
  dateStr: string,
  editable: boolean,
): RosterCellDisplay {
  const isHoliday = cell.calendarDayType === 'HOLIDAY';
  const label = cell.restDay
    ? isHoliday
      ? '节休'
      : '休'
    : cell.shiftCode || cell.shiftName?.slice(0, 3) || '班';
  const color = cell.shiftColor || '#1677ff';
  const className = [
    'sp-attendance-roster-cell',
    editable ? 'sp-attendance-roster-cell--editable' : '',
    cell.restDay
      ? isHoliday
        ? 'sp-attendance-roster-cell--holiday'
        : 'sp-attendance-roster-cell--rest'
      : '',
    cell.explicitOverride ? 'sp-attendance-roster-cell--override' : '',
  ]
    .filter(Boolean)
    .join(' ');
  const style = cell.restDay
    ? undefined
    : {backgroundColor: `${color}1f`, color, borderColor: `${color}66`};
  const tooltip = `${dateStr} · ${dayTypeLabel(cell.calendarDayType)} · ${
    cell.restDay ? '公休' : cell.shiftName || '默认班次'
  }${cell.explicitOverride ? ' (手动排班)' : ''}${cell.remark ? ` · ${cell.remark}` : ''}`;
  return {label, className, style, tooltip};
}

export function buildWebPunchCommand(
  punchType: PunchType,
  today: TodayAttendanceView | null,
  nowMs: number = Date.now(),
): PunchCommand {
  const site = today?.group?.geofences?.[0];
  const key = `web-${punchType}-${nowMs}`;
  return {
    idempotencyKey: key,
    nonce: key,
    punchType,
    latitude: site?.latitude ?? null,
    longitude: site?.longitude ?? null,
    coordinateSystem: site?.coordinateSystem ?? 'GCJ02',
    address: site ? `${site.name} (Web端打卡)` : 'Web端办公打卡',
    fieldWork: !site,
    fieldWorkReason: !site ? 'Web端考勤打卡' : undefined,
    deviceId: 'web-browser',
  };
}

function readTrimmedString(value: unknown, fallback = ''): string {
  if (typeof value === 'string') {
    const trimmed = value.trim();
    return trimmed || fallback;
  }
  if (typeof value === 'number') {
    return String(value);
  }
  return fallback;
}

function readNullableTrimmedString(value: unknown): string | null {
  if (typeof value !== 'string' && typeof value !== 'number') {
    return null;
  }
  const trimmed = String(value).trim();
  return trimmed ? trimmed : null;
}

function readNumber(value: unknown, fallback: number): number {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value;
  }
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value);
    if (Number.isFinite(parsed)) {
      return parsed;
    }
  }
  return fallback;
}

function readNullableNumber(value: unknown): number | null {
  if (value == null || value === '') {
    return null;
  }
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

export function normalizeShiftType(value: unknown): ShiftType {
  if (value === 'FIXED' || value === 'FLEXIBLE' || value === 'OVERNIGHT') {
    return value;
  }
  return 'FIXED';
}

export function normalizeSchedulingMode(value: unknown): SchedulingMode {
  return value === 'ROSTER' ? 'ROSTER' : 'FIXED';
}

export function normalizeAdjustmentType(value: unknown): AdjustmentType {
  if (
    value === 'LEAVE' ||
    value === 'MAKEUP_IN' ||
    value === 'MAKEUP_OUT' ||
    value === 'OVERTIME' ||
    value === 'BUSINESS_TRIP' ||
    value === 'FIELD_WORK'
  ) {
    return value;
  }
  return 'MAKEUP_IN';
}

export function buildShiftInput(
  raw: Record<string, unknown>,
  editing?: ShiftView | null,
): ShiftInput {
  return {
    id: editing?.id ?? undefined,
    code: readTrimmedString(raw.code),
    name: readTrimmedString(raw.name),
    shiftType: normalizeShiftType(raw.shiftType),
    startTime: readTrimmedString(raw.startTime),
    endTime: readTrimmedString(raw.endTime),
    crossDay: Boolean(raw.crossDay),
    breakStartTime: readNullableTrimmedString(raw.breakStartTime),
    breakEndTime: readNullableTrimmedString(raw.breakEndTime),
    breakMinutes: readNumber(raw.breakMinutes, 0),
    standardWorkMinutes: readNumber(raw.standardWorkMinutes, 480),
    graceMinutes: readNumber(raw.graceMinutes, 5),
    earlyGraceMinutes: readNumber(raw.earlyGraceMinutes, 0),
    flexMinutes: readNumber(raw.flexMinutes, 0),
    color: readTrimmedString(raw.color, '#1677ff'),
    enabled: raw.enabled !== false,
  };
}

export function buildGroupInput(
  raw: Record<string, unknown>,
  editing?: AttendanceGroupView | null,
): AttendanceGroupInput {
  const siteName = readNullableTrimmedString(raw.siteName);
  const siteLat = readNullableNumber(raw.siteLatitude);
  const siteLng = readNullableNumber(raw.siteLongitude);
  const geofences =
    siteName && siteLat != null && siteLng != null
      ? [
          {
            siteId: editing?.geofences?.[0]?.siteId ?? 'site-primary',
            name: siteName,
            latitude: siteLat,
            longitude: siteLng,
            radiusMeters: readNumber(raw.siteRadiusMeters, 300),
            coordinateSystem: 'GCJ02' as const,
          },
        ]
      : editing?.geofences ?? [];

  const wifiSsid = readNullableTrimmedString(raw.wifiSsid);
  const wifiBssidHash = readNullableTrimmedString(raw.wifiBssidHash);
  const wifiWhitelist =
    wifiSsid && wifiBssidHash
      ? [{ssid: wifiSsid, bssidHash: wifiBssidHash}]
      : editing?.wifiWhitelist ?? [];

  return {
    id: editing?.id ?? undefined,
    name: readTrimmedString(raw.name),
    schedulingMode: normalizeSchedulingMode(raw.schedulingMode),
    defaultShiftId: readNullableTrimmedString(raw.defaultShiftId),
    workCalendarCode: readNullableTrimmedString(raw.workCalendarCode),
    timeZone: readTrimmedString(raw.timeZone, 'Asia/Shanghai'),
    shiftStartTime: readTrimmedString(raw.shiftStartTime, '09:00'),
    shiftEndTime: readTrimmedString(raw.shiftEndTime, '18:00'),
    graceMinutes: readNumber(raw.graceMinutes, 5),
    defaultGroup: Boolean(raw.defaultGroup),
    allowFieldWork: Boolean(raw.allowFieldWork),
    requireFieldWorkPhoto: Boolean(raw.requireFieldWorkPhoto),
    rejectMockLocation: Boolean(raw.rejectMockLocation),
    geofences,
    wifiWhitelist,
    departmentIds: parseIdList(raw.departmentIds ?? raw.departmentIdsText),
    memberUserIds: parseIdList(raw.memberUserIds ?? raw.memberUserIdsText),
    excludedUserIds: editing?.excludedUserIds ?? [],
    reminderBeforeMinutes: readNumber(raw.reminderBeforeMinutes, 10),
    reminderAfterMinutes: readNumber(raw.reminderAfterMinutes, 15),
  };
}

export function buildRosterCellCommand(
  raw: Record<string, unknown>,
  row: RosterRowView,
  cell: RosterCellView,
): BatchRosterCommand {
  const selection = readTrimmedString(raw.shiftSelection, REST_SHIFT_SENTINEL);
  const isRest = selection === REST_SHIFT_SENTINEL;
  return {
    groupId: row.groupId ?? undefined,
    assignments: [
      {
        userId: row.userId,
        workDate: cell.workDate,
        shiftId: isRest ? null : selection,
        restDay: isRest,
        remark: readNullableTrimmedString(raw.remark),
      },
    ],
  };
}

export function buildBatchRosterCommand(
  raw: Record<string, unknown>,
  rows: ReadonlyArray<RosterRowView>,
): BatchRosterCommand {
  const selection = readTrimmedString(raw.shiftSelection, REST_SHIFT_SENTINEL);
  const isRest = selection === REST_SHIFT_SENTINEL;
  const dates = enumerateDates(readTrimmedString(raw.startDate), readTrimmedString(raw.endDate));
  const targetUserScope = readTrimmedString(raw.targetUserScope, ALL_USERS_SCOPE);
  const userIds =
    targetUserScope === ALL_USERS_SCOPE ? rows.map(r => r.userId) : [targetUserScope];
  const remark = readNullableTrimmedString(raw.remark);
  const groupId = readNullableTrimmedString(raw.groupId);
  return {
    groupId: groupId ?? undefined,
    assignments: userIds.flatMap(uid =>
      dates.map(workDate => ({
        userId: uid,
        workDate,
        shiftId: isRest ? null : selection,
        restDay: isRest,
        remark,
      })),
    ),
  };
}

export function buildAdjustmentInput(raw: Record<string, unknown>): AdjustmentInput {
  const startDate = readTrimmedString(raw.startDate);
  const endDate = readNullableTrimmedString(raw.endDate) ?? startDate;
  return {
    userId: readTrimmedString(raw.userId),
    adjustmentType: normalizeAdjustmentType(raw.adjustmentType),
    startDate,
    endDate,
    effectiveTime: readNullableTrimmedString(raw.effectiveTime),
    durationDays: readNullableNumber(raw.durationDays),
    durationHours: readNullableNumber(raw.durationHours),
    leaveType: readNullableTrimmedString(raw.leaveType),
    sourceType: 'MANUAL',
    remark: readNullableTrimmedString(raw.remark),
  };
}

export const ALL_DAILY_STATUSES: ReadonlyArray<DailyStatus> = [
  'NORMAL',
  'LATE',
  'EARLY_LEAVE',
  'LATE_AND_EARLY',
  'MISSING_IN',
  'MISSING_OUT',
  'ABSENT',
  'LEAVE',
  'BUSINESS_TRIP',
  'FIELD_WORK',
  'REST',
  'OVERTIME',
];

const ALL_DAY_TYPES: ReadonlyArray<DayType> = [
  'WORKDAY',
  'WEEKEND',
  'HOLIDAY',
  'MAKEUP_WORKDAY',
  'REST_DAY',
];

const ALL_PUNCH_STATUSES: ReadonlyArray<PunchResultStatus> = [
  'NORMAL',
  'LATE',
  'EARLY_LEAVE',
  'OUTSIDE_FIELD',
  'SUSPECTED_MOCK',
];

export function enrichShiftTableSchema(schema: TableSchema): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.shiftType) {
    delete next.properties.shiftType.enum;
    next.properties.shiftType.oneOf = [
      {const: 'FIXED', title: shiftTypeLabel('FIXED')},
      {const: 'FLEXIBLE', title: shiftTypeLabel('FLEXIBLE')},
      {const: 'OVERNIGHT', title: shiftTypeLabel('OVERNIGHT')},
    ];
  }
  return next;
}

export function enrichGroupTableSchema(schema: TableSchema): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.schedulingMode) {
    delete next.properties.schedulingMode.enum;
    next.properties.schedulingMode.oneOf = [
      {const: 'FIXED', title: '固定班制'},
      {const: 'ROSTER', title: '多班排班制'},
    ];
  }
  return next;
}

export function enrichDailyLedgerTableSchema(
  schema: TableSchema,
  statusLabels?: Partial<Record<DailyStatus, string>>,
): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.status) {
    delete next.properties.status.enum;
    next.properties.status.oneOf = ALL_DAILY_STATUSES.map(code => ({
      const: code,
      title: statusLabels?.[code] ?? dailyStatusMeta(code).label,
    }));
  }
  if (next.properties?.dayType) {
    delete next.properties.dayType.enum;
    next.properties.dayType.oneOf = ALL_DAY_TYPES.map(code => ({
      const: code,
      title: dayTypeLabel(code),
    }));
  }
  return next;
}

export function enrichPunchAuditTableSchema(
  schema: TableSchema,
  labels?: {checkIn?: string; checkOut?: string},
): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.punchType) {
    delete next.properties.punchType.enum;
    next.properties.punchType.oneOf = [
      {const: 'CHECK_IN', title: labels?.checkIn ?? '上班卡'},
      {const: 'CHECK_OUT', title: labels?.checkOut ?? '下班卡'},
    ];
  }
  if (next.properties?.status) {
    delete next.properties.status.enum;
    next.properties.status.oneOf = ALL_PUNCH_STATUSES.map(code => ({
      const: code,
      title: punchStatusMeta(code).label,
    }));
  }
  return next;
}
