import type {SimpleTableSubmitAction} from '@simplepoint/components/SimpleTable/types';

type EditableSchemaProperty = {
  type?: string;
  format?: string;
  enum?: unknown[];
  oneOf?: Array<{const: string; title: string}>;
  allOf?: Array<Record<string, unknown>>;
  [key: string]: unknown;
};

type EditableSchema = {
  properties?: Record<string, EditableSchemaProperty>;
  required?: string[];
  [key: string]: unknown;
};

/** Enforces mandatory day-override fields and friendly enum labels for dayType. */
export function workCalendarDayFormSchema<T extends EditableSchema>(
  schema: T,
  labels: {holiday: string; workday: string},
): T {
  const next = structuredClone(schema);
  for (const field of ['calendarId', 'calendarDate', 'dayType', 'name']) {
    const property = next.properties?.[field];
    if (!property) continue;
    property.type = 'string';
    if (field === 'name') {
      property.allOf = [...(property.allOf ?? []), {pattern: '\\S'}];
    }
  }
  if (next.properties?.calendarDate) {
    next.properties.calendarDate.format = 'date';
  }
  if (next.properties?.dayType) {
    next.properties.dayType.oneOf = [
      {const: 'HOLIDAY', title: labels.holiday},
      {const: 'WORKDAY', title: labels.workday},
    ];
    delete next.properties.dayType.enum;
  }
  next.required = [
    ...new Set([
      ...(next.required ?? []),
      ...['calendarId', 'calendarDate', 'dayType', 'name'].filter(
        (field) => next.properties?.[field],
      ),
    ]),
  ];
  return next;
}

/** Binds every day override to its owning calendar and preserves record identity on edit. */
export function workCalendarDaySubmission(
  calendarId: string,
  action: SimpleTableSubmitAction,
  formData: Record<string, unknown>,
  editing: {id?: unknown} | null | undefined,
) {
  return {
    ...formData,
    calendarId,
    ...(action === 'edit' && editing?.id ? {id: editing.id} : {}),
  };
}

export type WorkCalendarImportRow = {
  calendarDate: string;
  dayType: 'HOLIDAY' | 'WORKDAY';
  name: string;
  remark?: string;
};

export const WORK_CALENDAR_IMPORT_CSV_TEMPLATE = [
  'calendarDate,dayType,name,remark',
  '2027-01-01,HOLIDAY,元旦,2027年元旦放假',
  '2027-01-03,WORKDAY,元旦调休,调休补班',
].join('\n');

export const WORK_CALENDAR_IMPORT_JSON_TEMPLATE = JSON.stringify(
  [
    {
      calendarDate: '2027-01-01',
      dayType: 'HOLIDAY',
      name: '元旦',
      remark: '2027年元旦放假',
    },
    {
      calendarDate: '2027-01-03',
      dayType: 'WORKDAY',
      name: '元旦调休',
      remark: '调休补班',
    },
  ],
  null,
  2,
);

const ISO_DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

function normalizeDayType(raw: unknown): 'HOLIDAY' | 'WORKDAY' | undefined {
  if (typeof raw !== 'string') return undefined;
  const trimmed = raw.trim();
  const upper = trimmed.toUpperCase();
  if (upper === 'HOLIDAY' || trimmed === '法定放假' || trimmed === '放假' || trimmed === '休') {
    return 'HOLIDAY';
  }
  if (upper === 'WORKDAY' || trimmed === '调休补班' || trimmed === '补班' || trimmed === '班') {
    return 'WORKDAY';
  }
  return undefined;
}

function splitDelimitedLine(line: string, delimiter: ',' | '\t'): string[] {
  const cells: string[] = [];
  let current = '';
  let inQuotes = false;
  for (let i = 0; i < line.length; i += 1) {
    const ch = line[i];
    if (ch === '"') {
      if (inQuotes && line[i + 1] === '"') {
        current += '"';
        i += 1;
      } else {
        inQuotes = !inQuotes;
      }
    } else if (ch === delimiter && !inQuotes) {
      cells.push(current.trim());
      current = '';
    } else {
      current += ch;
    }
  }
  cells.push(current.trim());
  return cells;
}

function validateImportRow(
  candidate: {calendarDate?: unknown; dayType?: unknown; name?: unknown; remark?: unknown},
  rowIndex: number,
): WorkCalendarImportRow {
  const calendarDate = typeof candidate.calendarDate === 'string' ? candidate.calendarDate.trim() : '';
  if (!ISO_DATE_RE.test(calendarDate)) {
    throw new Error(`ROW_${rowIndex}_DATE`);
  }
  const dayType = normalizeDayType(candidate.dayType);
  if (!dayType) {
    throw new Error(`ROW_${rowIndex}_TYPE`);
  }
  const name = typeof candidate.name === 'string' ? candidate.name.trim() : '';
  if (!name) {
    throw new Error(`ROW_${rowIndex}_NAME`);
  }
  const remark = typeof candidate.remark === 'string' && candidate.remark.trim()
    ? candidate.remark.trim()
    : undefined;
  return remark ? {calendarDate, dayType, name, remark} : {calendarDate, dayType, name};
}

/**
 * Parses bulk work-calendar day imports from either JSON array or CSV/TSV text.
 * Supports optional header rows and Chinese aliases for HOLIDAY/WORKDAY.
 */
export function parseWorkCalendarImportText(raw: string): WorkCalendarImportRow[] {
  const trimmed = raw.trim();
  if (!trimmed) {
    throw new Error('EMPTY');
  }
  if (trimmed.startsWith('[') || trimmed.startsWith('{')) {
    let parsed: unknown;
    try {
      parsed = JSON.parse(trimmed);
    } catch {
      throw new Error('INVALID_FORMAT');
    }
    if (!Array.isArray(parsed) || parsed.length === 0) {
      throw new Error('INVALID_FORMAT');
    }
    return parsed.map((entry, idx) => {
      if (!entry || typeof entry !== 'object') {
        throw new Error(`ROW_${idx + 1}_FORMAT`);
      }
      return validateImportRow(entry as Record<string, unknown>, idx + 1);
    });
  }

  const lines = trimmed
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.length > 0 && !line.startsWith('#'));
  if (lines.length === 0) {
    throw new Error('EMPTY');
  }

  const items: WorkCalendarImportRow[] = [];
  lines.forEach((line, index) => {
    const delimiter: ',' | '\t' = line.includes('\t') && !line.includes(',') ? '\t' : ',';
    const cells = splitDelimitedLine(line, delimiter);
    if (
      index === 0 &&
      (cells[0]?.toLowerCase() === 'calendardate' || cells[0] === '日期')
    ) {
      return;
    }
    if (cells.length < 3) {
      throw new Error(`ROW_${index + 1}_FORMAT`);
    }
    items.push(
      validateImportRow(
        {
          calendarDate: cells[0],
          dayType: cells[1],
          name: cells[2],
          remark: cells[3],
        },
        index + 1,
      ),
    );
  });

  if (items.length === 0) {
    throw new Error('EMPTY');
  }
  return items;
}
