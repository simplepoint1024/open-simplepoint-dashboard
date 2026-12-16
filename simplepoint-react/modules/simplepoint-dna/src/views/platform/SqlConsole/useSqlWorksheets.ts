import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import type {MouseEvent, KeyboardEvent} from 'react';
import {
  appendBoundedWorksheet,
  createPinnedSnapshot,
  createWorksheet,
  DEFAULT_SQL,
  parseStoredWorksheets,
  prependPinnedSnapshot,
  removePinnedSnapshot,
  removeWorksheetTab,
  renameWorksheetTab,
  serializeWorksheets,
  WORKSHEETS_STORAGE_KEY,
} from './sqlWorksheetState';
import type {
  PinnedResultSnapshot,
  QueryTemplateRecord,
  SqlExecutionMode,
  SqlQueryResult,
  SqlWorksheetTab,
} from './types';
import type {SqlConsoleHandoffPayload} from '../shared';

export type RenameTabState = {
  id: string;
  title: string;
};

const readStoredWorksheets = () => {
  try {
    return parseStoredWorksheets(window.localStorage.getItem(WORKSHEETS_STORAGE_KEY));
  } catch {
    return parseStoredWorksheets(null);
  }
};

export function useSqlWorksheets() {
  const initialState = useMemo(() => readStoredWorksheets(), []);
  const [worksheets, setWorksheets] = useState<SqlWorksheetTab[]>(initialState.tabs);
  const [activeTabId, setActiveTabId] = useState<string>(initialState.activeId);
  const [renameTabState, setRenameTabState] = useState<RenameTabState | null>(null);
  const [pinnedSnapshots, setPinnedSnapshots] = useState<PinnedResultSnapshot[]>([]);

  const activeTab = useMemo(
    () => worksheets.find(tab => tab.id === activeTabId) ?? worksheets[0],
    [activeTabId, worksheets],
  );

  const updateActiveTab = useCallback(
    (patch: Partial<SqlWorksheetTab>) => {
      setWorksheets(prev => prev.map(tab => (tab.id === activeTabId ? {...tab, ...patch} : tab)));
    },
    [activeTabId],
  );

  const sql = activeTab?.sql ?? DEFAULT_SQL;
  const catalogCode = activeTab?.catalogCode;
  const defaultSchema = activeTab?.defaultSchema ?? '';
  const executionMode: SqlExecutionMode = activeTab?.executionMode ?? 'FEDERATION';
  const maxRows = activeTab?.maxRows ?? 200;
  const parametersText = activeTab?.parametersText ?? '';

  const catalogCodeRef = useRef(catalogCode);
  catalogCodeRef.current = catalogCode;

  const setSql = useCallback((next: string) => updateActiveTab({sql: next}), [updateActiveTab]);
  const setCatalogCode = useCallback(
    (next: string | undefined | ((cur?: string) => string | undefined)) => {
      setWorksheets(prev =>
        prev.map(tab => {
          if (tab.id !== activeTabId) return tab;
          const resolved = typeof next === 'function' ? next(tab.catalogCode) : next;
          return {...tab, catalogCode: resolved};
        }),
      );
    },
    [activeTabId],
  );
  const setDefaultSchema = useCallback((next: string) => updateActiveTab({defaultSchema: next}), [updateActiveTab]);
  const setExecutionMode = useCallback((next: SqlExecutionMode) => updateActiveTab({executionMode: next}), [updateActiveTab]);
  const setMaxRows = useCallback((next: number | null) => updateActiveTab({maxRows: next}), [updateActiveTab]);
  const setParametersText = useCallback((next: string) => updateActiveTab({parametersText: next}), [updateActiveTab]);

  useEffect(() => {
    try {
      window.localStorage.setItem(WORKSHEETS_STORAGE_KEY, serializeWorksheets(worksheets, activeTabId));
    } catch {
      // Ignore storage quota errors
    }
  }, [activeTabId, worksheets]);

  const handleTabEdit = useCallback(
    (targetKey: string | MouseEvent | KeyboardEvent, action: 'add' | 'remove') => {
      if (action === 'add') {
        const next = createWorksheet(worksheets.length + 1, {
          catalogCode,
          defaultSchema,
          executionMode,
        });
        setWorksheets(prev => [...prev, next]);
        setActiveTabId(next.id);
        return;
      }
      if (action === 'remove' && typeof targetKey === 'string') {
        setWorksheets(prev => {
          const next = removeWorksheetTab(prev, activeTabId, targetKey);
          if (next.activeId !== activeTabId) {
            setActiveTabId(next.activeId);
          }
          return next.tabs;
        });
      }
    },
    [activeTabId, catalogCode, defaultSchema, executionMode, worksheets.length],
  );

  const commitRenameTab = useCallback(() => {
    if (renameTabState?.title.trim()) {
      setWorksheets(prev => renameWorksheetTab(prev, renameTabState.id, renameTabState.title));
    }
    setRenameTabState(null);
  }, [renameTabState]);

  const applyTemplate = useCallback(
    (tpl: QueryTemplateRecord, newTab: boolean) => {
      const nextSql = tpl.sql || '';
      if (newTab) {
        const created = createWorksheet(worksheets.length + 1, {
          title: `${tpl.name || tpl.code || 'template'}.sql`,
          sql: nextSql,
          catalogCode: tpl.catalogCode || catalogCode,
          executionMode,
        });
        setWorksheets(prev => [...prev, created]);
        setActiveTabId(created.id);
      } else {
        updateActiveTab({
          sql: nextSql,
          ...(tpl.catalogCode ? {catalogCode: tpl.catalogCode} : {}),
        });
      }
    },
    [catalogCode, executionMode, updateActiveTab, worksheets.length],
  );

  const openHandoffTab = useCallback(
    (handoff: SqlConsoleHandoffPayload) => {
      const nextTab = createWorksheet(worksheets.length + 1, {
        title: handoff.title || `query_${worksheets.length + 1}.sql`,
        sql: handoff.sql,
        catalogCode: handoff.catalogCode || catalogCodeRef.current,
        defaultSchema: handoff.defaultSchema || '',
        executionMode: handoff.executionMode || 'FEDERATION',
      });
      setWorksheets(prev => appendBoundedWorksheet(prev, nextTab));
      setActiveTabId(nextTab.id);
    },
    [worksheets.length],
  );

  const pinResult = useCallback(
    (result: SqlQueryResult, executedSql: string) => {
      const snap = createPinnedSnapshot(result, {
        tabTitle: activeTab?.title,
        existingCount: pinnedSnapshots.length,
        sql: executedSql || sql,
      });
      setPinnedSnapshots(prev => prependPinnedSnapshot(prev, snap));
    },
    [activeTab?.title, pinnedSnapshots.length, sql],
  );

  const removePinned = useCallback((id: string) => {
    setPinnedSnapshots(prev => removePinnedSnapshot(prev, id));
  }, []);

  return {
    worksheets,
    activeTabId,
    activeTab,
    setActiveTabId,
    updateActiveTab,
    sql,
    catalogCode,
    catalogCodeRef,
    defaultSchema,
    executionMode,
    maxRows,
    parametersText,
    setSql,
    setCatalogCode,
    setDefaultSchema,
    setExecutionMode,
    setMaxRows,
    setParametersText,
    handleTabEdit,
    renameTabState,
    setRenameTabState,
    commitRenameTab,
    applyTemplate,
    openHandoffTab,
    pinnedSnapshots,
    pinResult,
    removePinned,
  };
}
