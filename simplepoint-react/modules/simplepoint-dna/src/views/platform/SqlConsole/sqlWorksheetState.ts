import {extractSqlParameters, formatRowAsSqlInsert, type ParameterValueType} from './sqlConsoleParameters.ts';
import {resultCsv} from './sqlConsoleUtils.ts';
import type {
  JdbcDataSourceOption,
  PinnedResultSnapshot,
  SqlQueryResult,
  SqlWorksheetTab,
} from './types.ts';

export const DEFAULT_SQL = 'SELECT 1;';
export const WORKSHEETS_STORAGE_KEY = 'sp.dna.sqlConsole.worksheets.v1';
export const MAX_WORKSHEETS = 12;
export const MAX_PINNED_SNAPSHOTS = 8;

export type RememberedParameter = {
  value: string;
  valueType: ParameterValueType;
};

export type ParameterPromptField = {
  key: string;
  label: string;
  kind: 'named' | 'positional';
  value: string;
  valueType: ParameterValueType;
};

export type LocalExportFormat = 'CSV' | 'JSON' | 'SQL';

export type LocalExportArtifact = {
  content: string;
  mime: string;
  fileName: string;
};

export function createWorksheet(index: number, seed?: Partial<SqlWorksheetTab>): SqlWorksheetTab {
  return {
    id: seed?.id || `ws-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    title: seed?.title || `console_${index}.sql`,
    sql: seed?.sql ?? DEFAULT_SQL,
    catalogCode: seed?.catalogCode,
    defaultSchema: seed?.defaultSchema ?? '',
    executionMode: seed?.executionMode ?? 'FEDERATION',
    maxRows: seed?.maxRows !== undefined ? seed.maxRows : 200,
    parametersText: seed?.parametersText ?? '',
  };
}

export function parseStoredWorksheets(raw: string | null): {tabs: SqlWorksheetTab[]; activeId: string} {
  if (raw) {
    try {
      const parsed = JSON.parse(raw) as {tabs?: Partial<SqlWorksheetTab>[]; activeId?: string};
      if (Array.isArray(parsed.tabs) && parsed.tabs.length > 0) {
        const sanitized: SqlWorksheetTab[] = parsed.tabs.slice(0, MAX_WORKSHEETS).map((tab, idx) => ({
          id: typeof tab.id === 'string' && tab.id ? tab.id : `ws-${idx + 1}`,
          title: typeof tab.title === 'string' && tab.title ? tab.title : `console_${idx + 1}.sql`,
          sql: typeof tab.sql === 'string' ? tab.sql : DEFAULT_SQL,
          catalogCode: typeof tab.catalogCode === 'string' ? tab.catalogCode : undefined,
          defaultSchema: typeof tab.defaultSchema === 'string' ? tab.defaultSchema : '',
          executionMode: tab.executionMode === 'NATIVE' ? 'NATIVE' : 'FEDERATION',
          maxRows: typeof tab.maxRows === 'number' ? tab.maxRows : 200,
          parametersText: typeof tab.parametersText === 'string' ? tab.parametersText : '',
        }));
        const activeId = typeof parsed.activeId === 'string' && sanitized.some(tab => tab.id === parsed.activeId)
          ? parsed.activeId
          : sanitized[0].id;
        return {tabs: sanitized, activeId};
      }
    } catch {
      // Fallback to single worksheet
    }
  }
  const first = createWorksheet(1, {title: 'console.sql'});
  return {tabs: [first], activeId: first.id};
}

export function serializeWorksheets(tabs: SqlWorksheetTab[], activeId: string): string {
  return JSON.stringify({tabs, activeId});
}

export function renameWorksheetTab(tabs: SqlWorksheetTab[], id: string, nextTitle: string): SqlWorksheetTab[] {
  const trimmed = nextTitle.trim();
  if (!trimmed) {
    return tabs;
  }
  return tabs.map(tab => (tab.id === id ? {...tab, title: trimmed} : tab));
}

export function removeWorksheetTab(
  tabs: SqlWorksheetTab[],
  activeId: string,
  targetId: string,
): {tabs: SqlWorksheetTab[]; activeId: string} {
  if (tabs.length <= 1) {
    return {tabs, activeId};
  }
  const index = tabs.findIndex(item => item.id === targetId);
  if (index === -1) {
    return {tabs, activeId};
  }
  const nextTabs = tabs.filter(item => item.id !== targetId);
  if (targetId !== activeId) {
    return {tabs: nextTabs, activeId};
  }
  const fallback = nextTabs[Math.max(0, index - 1)] ?? nextTabs[0];
  return {tabs: nextTabs, activeId: fallback.id};
}

export function appendBoundedWorksheet(
  tabs: SqlWorksheetTab[],
  nextTab: SqlWorksheetTab,
  maxTabs = MAX_WORKSHEETS,
): SqlWorksheetTab[] {
  if (maxTabs <= 1) {
    return [nextTab];
  }
  return [...tabs.slice(-(maxTabs - 1)), nextTab];
}

export function createPinnedSnapshot(
  result: SqlQueryResult,
  options: {
    tabTitle?: string;
    existingCount: number;
    sql: string;
    id?: string;
    pinnedAt?: string;
  },
): PinnedResultSnapshot {
  return {
    id: options.id ?? `pin-${Date.now()}`,
    title: `${options.tabTitle || 'result'} #${options.existingCount + 1}`,
    pinnedAt: options.pinnedAt ?? new Date().toISOString(),
    sqlPreview: options.sql.replace(/\s+/g, ' ').trim().slice(0, 120),
    result,
  };
}

export function prependPinnedSnapshot(
  snapshots: PinnedResultSnapshot[],
  snapshot: PinnedResultSnapshot,
  maxSnapshots = MAX_PINNED_SNAPSHOTS,
): PinnedResultSnapshot[] {
  return [snapshot, ...snapshots].slice(0, maxSnapshots);
}

export function removePinnedSnapshot(
  snapshots: PinnedResultSnapshot[],
  id: string,
): PinnedResultSnapshot[] {
  return snapshots.filter(item => item.id !== id);
}

export function buildParameterPromptFields(
  sql: string,
  memory: ReadonlyMap<string, RememberedParameter>,
): ParameterPromptField[] {
  const detected = extractSqlParameters(sql);
  if (detected.named.length === 0 && detected.positionalCount === 0) {
    return [];
  }
  return [
    ...detected.named.map(name => {
      const remembered = memory.get(`named:${name}`);
      return {
        key: name,
        label: `:${name}`,
        kind: 'named' as const,
        value: remembered?.value ?? '',
        valueType: remembered?.valueType ?? 'string',
      };
    }),
    ...Array.from({length: detected.positionalCount}, (_, idx) => {
      const key = `pos:${idx + 1}`;
      const remembered = memory.get(key);
      return {
        key,
        label: `? (#${idx + 1})`,
        kind: 'positional' as const,
        value: remembered?.value ?? '',
        valueType: remembered?.valueType ?? 'string',
      };
    }),
  ];
}

export function buildLocalExportArtifact(
  format: LocalExportFormat,
  queryResult: SqlQueryResult,
): LocalExportArtifact {
  if (format === 'CSV') {
    return {
      content: resultCsv(queryResult.columns, queryResult.rows),
      mime: 'text/csv;charset=utf-8',
      fileName: 'result.csv',
    };
  }
  if (format === 'JSON') {
    return {
      content: JSON.stringify(
        {columns: queryResult.columns, rows: queryResult.rows, truncated: queryResult.truncated},
        null,
        2,
      ),
      mime: 'application/json',
      fileName: 'result.json',
    };
  }
  return {
    content: queryResult.rows.map(row => formatRowAsSqlInsert('export_table', queryResult.columns, row)).join('\n'),
    mime: 'text/sql;charset=utf-8',
    fileName: 'result.sql',
  };
}

export function resolveDataSourceLabel(dataSource: JdbcDataSourceOption): string {
  const primary = dataSource.name || dataSource.code || dataSource.id;
  const secondary = dataSource.code && dataSource.code !== primary ? ` (${dataSource.code})` : '';
  const product = dataSource.databaseProductName ? ` - ${dataSource.databaseProductName}` : '';
  return `${primary}${secondary}${product}`;
}

export function resolveEnvironmentTagColor(environment?: string): 'red' | 'orange' | 'blue' | undefined {
  if (environment === 'PROD') return 'red';
  if (environment === 'STAGING') return 'orange';
  if (environment === 'TEST') return 'blue';
  return undefined;
}
