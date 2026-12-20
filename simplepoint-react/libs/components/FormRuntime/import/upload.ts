import type {ImportResult} from './csv';

/** Mirrors FormRecordImport.MAX_UPLOAD_BYTES on the server (5 MiB). */
export const MAX_IMPORT_UPLOAD_BYTES = 5 * 1024 * 1024;

export const IMPORT_FILE_ACCEPT =
  '.xlsx,.csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,text/csv';

export type ImportFileKind = 'xlsx' | 'csv' | 'unsupported';

export function classifyImportFilename(filename: string): ImportFileKind {
  const lower = filename.trim().toLowerCase();
  if (lower.endsWith('.xlsx')) return 'xlsx';
  if (lower.endsWith('.csv')) return 'csv';
  return 'unsupported';
}

export function isSignedTemplateCsv(headText: string): boolean {
  const cleaned = headText.startsWith('\uFEFF') ? headText.slice(1) : headText;
  const firstLine = cleaned.split(/\r?\n/, 1)[0] ?? '';
  const firstCell = firstLine.split(',', 1)[0]?.trim() ?? '';
  const unquoted =
    firstCell.startsWith('"') && firstCell.endsWith('"') && firstCell.length >= 2
      ? firstCell.slice(1, -1).replace(/""/g, '"')
      : firstCell;
  return unquoted === 'SimplePoint CSV v2' || unquoted === 'SimplePoint CSV v1';
}

export function sanitizeDownloadFilename(raw: string, fallback: string): string {
  const base = raw
    .trim()
    .replace(/^.*[/\\]/, '')
    .replace(/[<>:"/\\|?*\u0000-\u001f]+/g, '_')
    .trim();
  return base || fallback;
}

/** Extracts an RFC 5987 / quoted attachment filename from a Content-Disposition header. */
export function parseContentDispositionFilename(header: string | null | undefined, fallback: string): string {
  if (!header) return sanitizeDownloadFilename(fallback, 'import-template.xlsx');
  const utf8Match = /filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)/i.exec(header);
  if (utf8Match?.[1]) {
    try {
      const decoded = decodeURIComponent(utf8Match[1].trim());
      if (decoded.trim()) return sanitizeDownloadFilename(decoded, fallback);
    } catch {
      // Fall back to standard filename parameter when percent-encoding is malformed.
    }
  }
  const quotedMatch = /filename\s*=\s*"([^"]+)"/i.exec(header);
  if (quotedMatch?.[1]) {
    return sanitizeDownloadFilename(quotedMatch[1], fallback);
  }
  const bareMatch = /filename\s*=\s*([^;\s]+)/i.exec(header);
  if (bareMatch?.[1]) {
    return sanitizeDownloadFilename(bareMatch[1], fallback);
  }
  return sanitizeDownloadFilename(fallback, 'import-template.xlsx');
}

/** Converts a 1-based spreadsheet column number into its Excel letter (1 -> A, 27 -> AA). */
export function spreadsheetColumnLetter(oneBasedPosition: number): string {
  if (!Number.isInteger(oneBasedPosition) || oneBasedPosition < 1) return '';
  let current = oneBasedPosition;
  let letters = '';
  while (current > 0) {
    const remainder = (current - 1) % 26;
    letters = String.fromCharCode(65 + remainder) + letters;
    current = Math.floor((current - 1) / 26);
  }
  return letters;
}

export function buildImportUploadFormData(file: File): FormData {
  const formData = new FormData();
  formData.append('file', file);
  return formData;
}

export function triggerBlobDownload(blob: Blob, filename: string): void {
  const href = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = href;
  anchor.download = filename;
  anchor.style.display = 'none';
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(href), 1500);
}

export function summarizeImportResults(results: readonly ImportResult[]): {
  total: number;
  ready: number;
  saved: number;
  invalid: number;
} {
  let ready = 0;
  let saved = 0;
  let invalid = 0;
  for (const row of results) {
    if (row.status === 'READY') ready += 1;
    else if (row.status === 'SAVED') saved += 1;
    else if (row.status === 'INVALID') invalid += 1;
  }
  return {total: results.length, ready, saved, invalid};
}
