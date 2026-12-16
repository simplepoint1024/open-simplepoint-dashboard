import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';

export {formatDateTime} from '@simplepoint/shared/format/temporal';

export type SqlDiagnosticStage =
  | 'PARSE'
  | 'VALIDATE'
  | 'POLICY'
  | 'EXECUTION'
  | 'CONNECTION'
  | 'TIMEOUT'
  | 'CANCELLED';

export type SqlDiagnosticDetail = {
  stage?: SqlDiagnosticStage | string;
  errorCode?: string;
  messageKey?: string;
  detail?: string;
  line?: number | null;
  column?: number | null;
  endLine?: number | null;
  endColumn?: number | null;
  sqlState?: string | null;
  vendorCode?: number | null;
  pushedSqls?: string[];
  hint?: string | null;
};

export type SqlDiagnosticError = {
  summary: string;
  code?: string;
  messageKey?: string;
  status?: number;
  diagnostic?: SqlDiagnosticDetail | null;
};

export const SQL_CONSOLE_ROUTE = '/dna/federation/sql-console';
export const SQL_CONSOLE_HANDOFF_KEY = 'sp.dna.sqlConsole.handoff.v1';
export const SQL_CONSOLE_HANDOFF_EVENT = 'sp-dna-sql-console-handoff';

export type SqlConsoleHandoffPayload = {
  catalogCode?: string;
  sql: string;
  defaultSchema?: string;
  executionMode?: 'FEDERATION' | 'NATIVE';
  title?: string;
  autoRun?: boolean;
  timestamp?: number;
};

const isPlainObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const GENERIC_DNA_BAD_REQUEST_MESSAGES = new Set([
  '请求参数无效',
  'invalid request',
  'bad request',
]);

const extractSpecificDnaMessage = (data: unknown): string | undefined => {
  if (!isPlainObject(data)) return undefined;
  const rawMessage = typeof data.message === 'string' ? data.message.trim() : '';
  if (!rawMessage) return undefined;
  if (GENERIC_DNA_BAD_REQUEST_MESSAGES.has(rawMessage.toLowerCase())) return undefined;
  if (data.code === 'DNA_INVALID_REQUEST' || typeof data.diagnostic === 'object') {
    return rawMessage;
  }
  return undefined;
};

const parseDiagnosticDetail = (raw: unknown): SqlDiagnosticDetail | null => {
  if (!isPlainObject(raw)) return null;
  const pushedSqls = Array.isArray(raw.pushedSqls)
    ? raw.pushedSqls.filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
    : [];
  return {
    stage: typeof raw.stage === 'string' ? raw.stage : undefined,
    errorCode: typeof raw.errorCode === 'string' ? raw.errorCode : undefined,
    messageKey: typeof raw.messageKey === 'string' ? raw.messageKey : undefined,
    detail: typeof raw.detail === 'string' ? raw.detail : undefined,
    line: typeof raw.line === 'number' ? raw.line : null,
    column: typeof raw.column === 'number' ? raw.column : null,
    endLine: typeof raw.endLine === 'number' ? raw.endLine : null,
    endColumn: typeof raw.endColumn === 'number' ? raw.endColumn : null,
    sqlState: typeof raw.sqlState === 'string' ? raw.sqlState : null,
    vendorCode: typeof raw.vendorCode === 'number' ? raw.vendorCode : null,
    pushedSqls,
    hint: typeof raw.hint === 'string' ? raw.hint : null,
  };
};

export const resolveSqlDiagnosticError = (error: unknown, fallback: string): SqlDiagnosticError => {
  if (isHttpError(error)) {
    const data = error.data;
    if (isPlainObject(data)) {
      const diagnostic = parseDiagnosticDetail(data.diagnostic);
      const specificMessage = extractSpecificDnaMessage(data);
      const summary = specificMessage
        || diagnostic?.detail
        || resolveApiErrorMessage(error, fallback);
      return {
        summary,
        code: typeof data.code === 'string' ? data.code : diagnostic?.errorCode,
        messageKey: typeof data.messageKey === 'string' ? data.messageKey : diagnostic?.messageKey,
        status: error.status,
        diagnostic,
      };
    }
    return {
      summary: resolveApiErrorMessage(error, fallback),
      status: error.status,
      diagnostic: null,
    };
  }
  if (error instanceof Error && error.message) {
    return {summary: error.message, diagnostic: null};
  }
  return {summary: fallback, diagnostic: null};
};

export const resolveErrorMessage = (error: unknown, fallback: string) => {
  if (isHttpError(error)) {
    const data = error.data;
    if (isPlainObject(data)) {
      const diagnostic = parseDiagnosticDetail(data.diagnostic);
      const specific = extractSpecificDnaMessage(data);
      if (specific) {
        return specific;
      }
      if (diagnostic?.detail) {
        return diagnostic.detail;
      }
    }
    return resolveApiErrorMessage(error, fallback);
  }
  if (error instanceof Error && error.message) {
    return error.message;
  }
  return fallback;
};

export const stashSqlConsoleHandoff = (payload: SqlConsoleHandoffPayload) => {
  try {
    const enriched: SqlConsoleHandoffPayload = {
      ...payload,
      timestamp: Date.now(),
    };
    window.sessionStorage.setItem(SQL_CONSOLE_HANDOFF_KEY, JSON.stringify(enriched));
    window.dispatchEvent(new CustomEvent(SQL_CONSOLE_HANDOFF_EVENT, {detail: enriched}));
  } catch {
    // Ignore storage quota or private-mode failures.
  }
};

export const consumeSqlConsoleHandoff = (): SqlConsoleHandoffPayload | null => {
  try {
    const raw = window.sessionStorage.getItem(SQL_CONSOLE_HANDOFF_KEY);
    if (!raw) return null;
    window.sessionStorage.removeItem(SQL_CONSOLE_HANDOFF_KEY);
    const parsed = JSON.parse(raw) as SqlConsoleHandoffPayload;
    if (!parsed || typeof parsed.sql !== 'string') return null;
    return parsed;
  } catch {
    return null;
  }
};

export const copyTextToClipboard = async (text: string): Promise<boolean> => {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Fallback below
  }
  try {
    const textarea = document.createElement('textarea');
    textarea.value = text;
    textarea.style.position = 'fixed';
    textarea.style.opacity = '0';
    document.body.appendChild(textarea);
    textarea.select();
    const ok = document.execCommand('copy');
    textarea.remove();
    return ok;
  } catch {
    return false;
  }
};
