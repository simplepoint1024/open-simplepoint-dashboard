import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';

export type ImportColumn = {fieldId: string; label: string; labelLocalization?: LocalizedText};
export type ImportTemplate = {runtime: {formId: string; formVersion: number}; columns: ImportColumn[]; maxRows: number};
export type ImportBatch = {runtime: ImportTemplate['runtime']; batchId: string; columns: string[]; rows: {key: string; cells: string[]}[]};
export type ImportResult = {row: number; status: 'READY' | 'INVALID' | 'SAVED'; retryKey?: string; issues: {column?: number | null; messageKey: string}[]};
type RowPosition = {number: number; keyStart: number; keyEnd: number};
export type ImportFile = {batch: ImportBatch; source: string; positions: RowPosition[]};
type TemplatePage = {applicationId: string; pageId: string};

const signature = 'SimplePoint CSV v2';
const limit = 2_000_000;

export class InvalidImportFile extends Error {
  readonly reason: 'format' | 'scope' | 'size';
  readonly row?: number;

  constructor(reason: InvalidImportFile['reason'], row?: number) {
    super(reason);
    this.reason = reason; this.row = row;
  }
}

const quoteCell = (value: string) => '"' + value.replace(/"/g, '""') + '"';

/** Quote every cell and neutralize formula prefixes in authored display labels. */
export function templateCsv(page: TemplatePage, template: ImportTemplate, batchId: string, keyLabel: string,
  label: (column: ImportColumn) => string): string {
  const safeLabel = (value: string) => /^[\s\uFEFF]*[=+@-]|^[\t\r\n]/u.test(value) ? "'" + value : value;
  return '\uFEFF' + [
    [signature, batchId, page.applicationId, page.pageId, template.runtime.formId, String(template.runtime.formVersion)],
    ['rowKey', ...template.columns.map(column => 'id:' + column.fieldId)],
    [keyLabel, ...template.columns.map(column => safeLabel(label(column)))],
  ].map(row => row.map(quoteCell).join(',')).join('\r\n') + '\r\n';
}

function csvRecords(source: string, maxRows: number) {
  const result: {row: string[]; position: RowPosition}[] = [];
  let number = 1, keyStart = source.startsWith('\uFEFF') ? 1 : 0, keyEnd = keyStart;
  let row: string[] = [], cell = '', quoted = false, closed = false;
  const invalid = () => new InvalidImportFile('format', number);
  const addCell = (end: number) => {
    if (row.length === 0) keyEnd = end;
    if (row.length >= 301) throw invalid();
    row.push(cell); cell = ''; closed = false;
  };
  const addRow = (end: number, nextStart: number) => {
    addCell(end);
    if (number <= 3 || row.some(value => value !== '')) result.push({row, position: {number, keyStart, keyEnd}});
    row = []; number++; keyStart = nextStart;
    if (result.length > maxRows + 3) throw new InvalidImportFile('size');
  };
  for (let i = keyStart; i < source.length; i++) {
    const ch = source[i];
    if (quoted) {
      if (ch !== '"') cell += ch;
      else if (source[i + 1] === '"') {cell += '"'; i++;}
      else {quoted = false; closed = true;}
    } else if (ch === ',') addCell(i);
    else if (ch === '\r' || ch === '\n') {
      const end = i;
      if (ch === '\r' && source[i + 1] === '\n') i++;
      addRow(end, i + 1);
    } else if (ch === '"' && !cell && !closed) quoted = true;
    else if (ch === '"' || closed) throw invalid();
    else cell += ch;
  }
  if (quoted) throw invalid();
  if (cell || closed || row.length) addRow(source.length, source.length);
  return result;
}

export function readImportFile(raw: string, page: TemplatePage, template: ImportTemplate): ImportFile {
  if (raw.length > limit) throw new InvalidImportFile('size');
  const records = csvRecords(raw, template.maxRows);
  const [metadata, columns, display, ...rows] = records;
  const meta = metadata?.row, header = columns?.row, labels = display?.row;
  if (!meta || meta.length !== 6 || (meta[0] !== signature && meta[0] !== 'SimplePoint CSV v1')
      || !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/iu.test(meta[1])) throw new InvalidImportFile('format', 1);
  const [, batchId, app, entry, formId, version] = meta;
  if (app !== page.applicationId || entry !== page.pageId || formId !== template.runtime.formId
      || version !== String(template.runtime.formVersion)) throw new InvalidImportFile('scope');
  if (!header || header[0] !== 'rowKey' || header.length < 2 || !labels || labels.length !== header.length
      || header.slice(1).some(id => !id.startsWith('id:') || id.length < 4)
      || new Set(header).size !== header.length) throw new InvalidImportFile('format', 2);
  const batch: ImportBatch = {runtime: template.runtime, batchId: meta[0] === signature ? 'v2:' + batchId : batchId, columns: header.slice(1).map(id => id.slice(3)), rows: []};
  const positions: RowPosition[] = [];
  rows.forEach(({row, position}) => {
    if (row.length !== header.length) throw new InvalidImportFile('format', position.number);
    batch.rows.push({key: row[0], cells: row.slice(1)});
    positions.push(position);
  });
  if (!batch.rows.length) throw new InvalidImportFile('format', 4);
  return {batch, source: raw, positions};
}

/** Preserve the uploaded CSV verbatim outside keys whose previous write was definitively rejected. */
export function correctionCsv(file: ImportFile, results: ImportResult[]): string {
  const keys = new Map<number, string>();
  for (const {row, status, retryKey} of results) {
    if (status === 'INVALID' && retryKey) keys.set(row, retryKey);
  }
  let offset = 0;
  const parts: string[] = [];
  file.positions.forEach(({keyStart, keyEnd}, index) => {
    const next = keys.get(index + 1);
    if (!next) return;
    parts.push(file.source.slice(offset, keyStart), quoteCell(next));
    offset = keyEnd;
  });
  return parts.join('') + file.source.slice(offset);
}
