export const SCHEDULE_RULE_COMPONENT = 'field.schedule-rule';

export type ScheduleMode = 'ONCE' | 'CRON' | 'INTERVAL';

export function initializeScheduleRuleComponent<T extends {properties: Record<string, {kind: string; value?: string | null}>}>(node: T): T {
  return {
    ...node,
    properties: {
      ...node.properties,
      allowedModes: node.properties.allowedModes ?? {kind: 'STRING', value: 'ONCE,CRON,INTERVAL'},
      defaultTimeZone: node.properties.defaultTimeZone ?? {kind: 'STRING', value: 'Asia/Shanghai'},
      allowHolidayPolicy: node.properties.allowHolidayPolicy ?? {kind: 'BOOLEAN', value: 'true'},
    },
  };
}
export type HolidayPolicy = 'RUN' | 'SKIP' | 'NEXT_WORKDAY';
export type CronPreset = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'CUSTOM';
export type IntervalUnit = 'seconds' | 'minutes' | 'hours' | 'days';

export type ScheduleRuleValue = {
  mode: ScheduleMode;
  fireAt?: string | null;
  cronExpression?: string | null;
  intervalSeconds?: number | null;
  timeZone: string;
  calendarCode?: string | null;
  holidayPolicy: HolidayPolicy;
  startAt?: string | null;
  endAt?: string | null;
};

export type WorkCalendarOption = {
  code: string;
  name: string;
};

export const TIME_ZONE_OPTIONS = [
  {value: 'Asia/Shanghai', label: 'Asia/Shanghai (UTC+8)'},
  {value: 'UTC', label: 'UTC (UTC+0)'},
  {value: 'Asia/Tokyo', label: 'Asia/Tokyo (UTC+9)'},
  {value: 'Asia/Singapore', label: 'Asia/Singapore (UTC+8)'},
  {value: 'Europe/London', label: 'Europe/London'},
  {value: 'America/New_York', label: 'America/New_York'},
] as const;

export const DEFAULT_SCHEDULE_RULE: ScheduleRuleValue = {
  mode: 'CRON',
  cronExpression: '0 9 * * *',
  timeZone: 'Asia/Shanghai',
  calendarCode: null,
  holidayPolicy: 'RUN',
  fireAt: null,
  intervalSeconds: null,
  startAt: null,
  endAt: null,
};

export function normalizeScheduleRule(raw: unknown, defaultTimeZone = 'Asia/Shanghai'): ScheduleRuleValue {
  let obj: Record<string, unknown> | null = null;
  if (raw && typeof raw === 'object' && !Array.isArray(raw)) {
    obj = raw as Record<string, unknown>;
  } else if (typeof raw === 'string' && raw.trim()) {
    try {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        obj = parsed as Record<string, unknown>;
      }
    } catch {
      obj = null;
    }
  }
  const mode: ScheduleMode = obj?.mode === 'ONCE' || obj?.mode === 'INTERVAL' || obj?.mode === 'CRON'
    ? obj.mode
    : 'CRON';
  const holidayPolicy: HolidayPolicy = obj?.holidayPolicy === 'SKIP' || obj?.holidayPolicy === 'NEXT_WORKDAY'
    ? obj.holidayPolicy
    : 'RUN';
  const timeZone = typeof obj?.timeZone === 'string' && obj.timeZone.trim() ? obj.timeZone.trim() : defaultTimeZone;
  const calendarCode = typeof obj?.calendarCode === 'string' && obj.calendarCode.trim() ? obj.calendarCode.trim() : null;
  const fireAt = typeof obj?.fireAt === 'string' && obj.fireAt.trim() ? obj.fireAt.trim() : null;
  const cronExpression = typeof obj?.cronExpression === 'string' && obj.cronExpression.trim()
    ? obj.cronExpression.trim()
    : mode === 'CRON' ? '0 9 * * *' : null;
  const intervalSeconds = typeof obj?.intervalSeconds === 'number' && Number.isFinite(obj.intervalSeconds)
    ? Math.round(obj.intervalSeconds)
    : mode === 'INTERVAL' ? 300 : null;
  const startAt = typeof obj?.startAt === 'string' && obj.startAt.trim() ? obj.startAt.trim() : null;
  const endAt = typeof obj?.endAt === 'string' && obj.endAt.trim() ? obj.endAt.trim() : null;
  return {mode, fireAt, cronExpression, intervalSeconds, timeZone, calendarCode, holidayPolicy, startAt, endAt};
}

export function serializeScheduleRule(rule: ScheduleRuleValue): ScheduleRuleValue {
  const base: ScheduleRuleValue = {
    mode: rule.mode,
    timeZone: rule.timeZone || 'Asia/Shanghai',
    calendarCode: rule.calendarCode || null,
    holidayPolicy: rule.calendarCode ? (rule.holidayPolicy || 'RUN') : 'RUN',
    fireAt: rule.mode === 'ONCE' ? (rule.fireAt || null) : null,
    cronExpression: rule.mode === 'CRON' ? (rule.cronExpression?.trim() || '0 9 * * *') : null,
    intervalSeconds: rule.mode === 'INTERVAL' ? (rule.intervalSeconds ?? 300) : null,
    startAt: rule.startAt || null,
    endAt: rule.endAt || null,
  };
  return base;
}

export type ParsedCronPreset = {
  preset: CronPreset;
  hour: number;
  minute: number;
  dayOfWeek: number;
  dayOfMonth: number;
};

/** Parses simple 5-field cron presets for visual editing without forcing raw cron syntax. */
export function parseCronPreset(expr?: string | null): ParsedCronPreset {
  const fallback: ParsedCronPreset = {preset: 'CUSTOM', hour: 9, minute: 0, dayOfWeek: 1, dayOfMonth: 1};
  if (!expr) return {preset: 'DAILY', hour: 9, minute: 0, dayOfWeek: 1, dayOfMonth: 1};
  const parts = expr.trim().split(/\s+/);
  if (parts.length !== 5) return fallback;
  const [minRaw, hourRaw, dom, mon, dow] = parts;
  const minute = Number(minRaw);
  const hour = Number(hourRaw);
  if (!Number.isInteger(minute) || minute < 0 || minute > 59 || !Number.isInteger(hour) || hour < 0 || hour > 23) {
    return fallback;
  }
  if (mon !== '*') return fallback;
  if (dom === '*' && dow === '*') return {preset: 'DAILY', hour, minute, dayOfWeek: 1, dayOfMonth: 1};
  if (dom === '*' && /^[0-7]$/.test(dow)) {
    const dayOfWeek = Number(dow) === 7 ? 0 : Number(dow);
    return {preset: 'WEEKLY', hour, minute, dayOfWeek, dayOfMonth: 1};
  }
  if (dow === '*' && /^([1-9]|[12]\d|3[01])$/.test(dom)) {
    return {preset: 'MONTHLY', hour, minute, dayOfWeek: 1, dayOfMonth: Number(dom)};
  }
  return fallback;
}

export function buildCronFromPreset(parsed: ParsedCronPreset, rawCustom?: string | null): string {
  const m = Math.max(0, Math.min(59, Math.round(parsed.minute)));
  const h = Math.max(0, Math.min(23, Math.round(parsed.hour)));
  if (parsed.preset === 'DAILY') return `${m} ${h} * * *`;
  if (parsed.preset === 'WEEKLY') return `${m} ${h} * * ${Math.max(0, Math.min(6, Math.round(parsed.dayOfWeek)))}`;
  if (parsed.preset === 'MONTHLY') return `${m} ${h} ${Math.max(1, Math.min(31, Math.round(parsed.dayOfMonth)))} * *`;
  return rawCustom?.trim() || `${m} ${h} * * *`;
}

export function splitInterval(seconds?: number | null): {value: number; unit: IntervalUnit} {
  const s = typeof seconds === 'number' && seconds > 0 ? Math.round(seconds) : 300;
  if (s % 86400 === 0) return {value: s / 86400, unit: 'days'};
  if (s % 3600 === 0) return {value: s / 3600, unit: 'hours'};
  if (s % 60 === 0) return {value: s / 60, unit: 'minutes'};
  return {value: s, unit: 'seconds'};
}

export function toIntervalSeconds(value: number, unit: IntervalUnit): number {
  const n = Math.max(1, Math.round(value || 1));
  if (unit === 'days') return n * 86400;
  if (unit === 'hours') return n * 3600;
  if (unit === 'minutes') return n * 60;
  return n;
}

export function formatScheduleSummary(
  raw: unknown,
  formatInstant?: (iso: string) => string,
): string {
  if (raw == null || raw === '') return '—';
  const rule = normalizeScheduleRule(raw);
  let main = '';
  if (rule.mode === 'ONCE') {
    main = rule.fireAt
      ? `单次：${formatInstant ? formatInstant(rule.fireAt) : rule.fireAt}`
      : '单次（未设时间）';
  } else if (rule.mode === 'INTERVAL') {
    const {value, unit} = splitInterval(rule.intervalSeconds);
    const label = unit === 'days' ? '天' : unit === 'hours' ? '小时' : unit === 'minutes' ? '分钟' : '秒';
    main = `每 ${value} ${label}`;
  } else {
    main = `Cron：${rule.cronExpression || '0 9 * * *'}`;
  }
  const cal = rule.calendarCode
    ? ` · 日历 ${rule.calendarCode} (${rule.holidayPolicy === 'NEXT_WORKDAY' ? '节假日顺延' : rule.holidayPolicy === 'SKIP' ? '节假日跳过' : '照常'})`
    : '';
  return `${main}${cal}`;
}
