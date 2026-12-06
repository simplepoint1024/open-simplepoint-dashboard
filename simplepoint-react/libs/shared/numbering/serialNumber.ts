export type SerialNumberMode = 'UUID' | 'SNOWFLAKE' | 'CUSTOM';
export type SerialNumberReset = 'NEVER' | 'YEAR' | 'MONTH' | 'DAY';
export type SerialNumberRule = {version: 1} & (
  | {mode: 'UUID' | 'SNOWFLAKE'}
  | {mode: 'CUSTOM'; expression: string; reset: SerialNumberReset; zone: string; start: number}
);
export type SerialNumberDraft = {mode?: SerialNumberMode; expression?: string; reset?: SerialNumberReset; zone?: string; start?: number};

export const defaultSerialNumber: SerialNumberRule = {version: 1, mode: 'UUID'};
export const serialNumberLength = 120;
export const customNumberPreset = (reset: SerialNumberReset = 'DAY', zone = 'UTC'): Extract<SerialNumberRule, {mode: 'CUSTOM'}> => ({
  version: 1, mode: 'CUSTOM', reset, zone, start: 1,
  expression: {NEVER: 'DOC-{seq:6}', YEAR: 'DOC-{date:yyyy}-{seq:5}',
    MONTH: 'DOC-{date:yyyyMM}-{seq:5}', DAY: 'DOC-{date:yyyyMMdd}-{seq:4}'}[reset],
});

type Segment = {kind: 'text' | 'date' | 'sequence'; text: string};
const datePrecision = new Map([
  ['yyyy', 1], ['yyyyMM', 2], ['yyyyMMdd', 3], ['yyyy-MM', 2], ['yyyy-MM-dd', 3],
  ['yyyyMMddHHmmss', 3], ['yyyyMMddHHmm', 3], ['yyMM', 0], ['yyMMdd', 0],
]);
const resetPrecision = {NEVER: 0, YEAR: 1, MONTH: 2, DAY: 3};

export const validSerialLiteral = (text: string) => !/[^\p{L}\p{N} _./-]/u.test(text);

function parse(expression: string, reset: SerialNumberReset, maxLength: number) {
  if (!expression.trim() || expression.length > 240) throw new Error('expression');
  let offset = 0, sequence = 0, date = 0;
  const parts: Segment[] = [];
  const literal = (text: string) => {
    if (!validSerialLiteral(text)) throw new Error('literal');
    if (text) parts.push({kind: 'text', text});
  };
  for (const match of expression.matchAll(/\{([^{}]{1,32})\}/g)) {
    literal(expression.slice(offset, match.index));
    const token = match[1];
    if (token === token.trim() && /^seq:(?:[1-9]|1[0-8])$/.test(token)) {
      sequence++;
      parts.push({kind: 'sequence', text: token.slice(4)});
    } else {
      const pattern = token.slice(5), precision = datePrecision.get(pattern);
      if (!token.startsWith('date:') || precision === undefined) throw new Error('token');
      date = Math.max(date, precision);
      parts.push({kind: 'date', text: pattern});
    }
    offset = match.index + match[0].length;
  }
  literal(expression.slice(offset));
  if (sequence !== 1 || date < resetPrecision[reset] || parts.length > 16
    || parts.reduce((length, part) => length + (part.kind === 'sequence' ? 19 : Array.from(part.text).length), 0) > maxLength) {
    throw new Error('format');
  }
  return parts;
}

/** Produces two examples from virtual inputs and never addresses a real counter. */
export function previewSerialNumber(draft: SerialNumberDraft, at = new Date(), maxLength = serialNumberLength) {
  if (draft.mode === 'UUID' && maxLength >= 36) return {rule: {version: 1, mode: 'UUID'} as const,
    samples: ['8ed449e6-6638-40c5-aaa5-17d66ea35ae7', 'f67a96df-e15f-4c69-980d-cc10d21e229c']};
  if (draft.mode === 'SNOWFLAKE' && maxLength >= 19) {
    const tick = BigInt(Math.max(0, at.valueOf() - Date.UTC(2015, 0, 1))) << 22n;
    return {rule: {version: 1, mode: 'SNOWFLAKE'} as const, samples: [String(tick), String(tick + 1n)]};
  }
  const {mode, expression, reset, zone, start} = draft;
  if (mode !== 'CUSTOM' || !expression || !reset || !zone || zone.length > 64 || start == null
    || !Number.isInteger(start) || start < 1 || start > 999_999_999) return undefined;
  try {
    const pattern = parse(expression, reset, Math.min(maxLength, serialNumberLength));
    const formatter = new Intl.DateTimeFormat('en-GB', {timeZone: zone, calendar: 'gregory', numberingSystem: 'latn',
      year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'});
    const date = Object.fromEntries(formatter.formatToParts(at).map(part => [part.type, part.value]));
    const dates: Record<string, string> = {yyyy: date.year, yy: date.year.slice(-2), MM: date.month,
      dd: date.day, HH: date.hour, mm: date.minute, ss: date.second};
    const render = (value: number) => pattern.map(part => {
      if (part.kind === 'sequence') return String(value).padStart(Number(part.text), '0');
      if (part.kind === 'date') return part.text.replace(/yyyy|yy|MM|dd|HH|mm|ss/g, key => dates[key]);
      return part.text;
    }).join('');
    return {rule: {version: 1, mode, expression, reset, zone, start} as const, samples: [render(start), render(start + 1)]};
  } catch {
    return undefined;
  }
}

export const serialDateFormats = [...datePrecision.keys()];
export type SerialFormatInput =
  | {kind: 'expression'; expression: string}
  | {kind: 'parts'; prefix: string; date: string; separator: string; width: number};

/** Switch to the visual editor only when the full expression round-trips. */
export function serialFormatInput(expression: string): SerialFormatInput {
  const match = /^([^{}]*)(?:\{date:([^{}]+)\}([^{}]*))?\{seq:([1-9]|1[0-8])\}$/u.exec(expression);
  if (!match || match[0] !== expression || (match[2] && !datePrecision.has(match[2]))) return {kind: 'expression', expression};
  return {kind: 'parts', prefix: match[1], date: match[2] ?? '', separator: match[3] ?? '', width: Number(match[4])};
}

export function serialExpression(input: SerialFormatInput): string {
  if (input.kind === 'expression') return input.expression;
  const date = input.date ? `{date:${input.date}}${input.separator}` : '';
  return `${input.prefix}${date}{seq:${input.width}}`;
}

export function serialPresetFormat(reset: SerialNumberReset): SerialFormatInput {
  return serialFormatInput(reset === 'NEVER' ? '{seq:6}' : customNumberPreset(reset).expression);
}
