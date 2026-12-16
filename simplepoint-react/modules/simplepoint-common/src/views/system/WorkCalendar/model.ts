export const WEEKDAY_ORDER = [
  'MONDAY',
  'TUESDAY',
  'WEDNESDAY',
  'THURSDAY',
  'FRIDAY',
  'SATURDAY',
  'SUNDAY',
] as const;

export type WeekdayKey = (typeof WEEKDAY_ORDER)[number];

const WEEKDAY_SET = new Set<string>(WEEKDAY_ORDER);

/** Parses comma-separated or array weekday input into canonical Monday-Sunday order. */
export function parseWeekendDays(value: unknown): WeekdayKey[] {
  const tokens = Array.isArray(value)
    ? value
    : typeof value === 'string'
      ? value.split(/[\s,，;；]+/)
      : [];
  const selected = new Set<WeekdayKey>();
  for (const raw of tokens) {
    if (typeof raw !== 'string') continue;
    const normalized = raw.trim().toUpperCase();
    if (WEEKDAY_SET.has(normalized)) {
      selected.add(normalized as WeekdayKey);
    }
  }
  return WEEKDAY_ORDER.filter((day) => selected.has(day));
}

/** Formats array or string weekday selection into the canonical comma-separated API value. */
export function formatWeekendDays(value: unknown): string {
  return parseWeekendDays(value).join(',');
}

type WorkCalendarSchemaProperty = {
  title?: string;
  description?: string;
  [key: string]: unknown;
};

type WorkCalendarSchema = {
  properties?: Record<string, WorkCalendarSchemaProperty>;
  [key: string]: unknown;
};

/** Converts the string weekendDays schema into a multi-select weekday array for SForm. */
export function workCalendarFormSchema<T extends WorkCalendarSchema>(
  schema: T,
  weekdayLabels: Record<WeekdayKey, string>,
): T {
  const next = structuredClone(schema);
  const prop = next.properties?.weekendDays;
  if (prop && next.properties) {
    next.properties.weekendDays = {
      type: 'array',
      title: prop.title,
      description: prop.description,
      uniqueItems: true,
      items: {
        type: 'string',
        oneOf: WEEKDAY_ORDER.map((day) => ({
          const: day,
          title: weekdayLabels[day],
        })),
      },
    };
  }
  return next;
}
