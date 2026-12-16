import {useCallback, useEffect, useState} from 'react';
import {
  createPortalHistory,
  recordPortalHistory,
  redoPortalHistory,
  undoPortalHistory,
  type PortalHistory,
} from './model';
import type {PortalWidgetInstance} from './types';

export interface UsePortalDesignerHistoryOptions {
  initialWidgets: readonly PortalWidgetInstance[];
  shortcutsDisabled: boolean;
  onMutate?: () => void;
}

export interface UsePortalDesignerHistoryResult {
  widgets: PortalWidgetInstance[];
  canUndo: boolean;
  canRedo: boolean;
  commitWidgets: (next: PortalWidgetInstance[]) => void;
  undo: () => void;
  redo: () => void;
  resetHistory: (next: readonly PortalWidgetInstance[]) => void;
}

/** Manages undo/redo widget history and keyboard shortcuts (Ctrl/Cmd+Z/Y) for PortalDesigner. */
export function usePortalDesignerHistory({
  initialWidgets,
  shortcutsDisabled,
  onMutate,
}: UsePortalDesignerHistoryOptions): UsePortalDesignerHistoryResult {
  const [history, setHistory] = useState<PortalHistory>(() => createPortalHistory(initialWidgets));

  const commitWidgets = useCallback(
    (next: PortalWidgetInstance[]) => {
      setHistory(prev => recordPortalHistory(prev, next));
      onMutate?.();
    },
    [onMutate],
  );

  const undo = useCallback(() => {
    setHistory(prev => undoPortalHistory(prev));
  }, []);

  const redo = useCallback(() => {
    setHistory(prev => redoPortalHistory(prev));
  }, []);

  const resetHistory = useCallback((next: readonly PortalWidgetInstance[]) => {
    setHistory(createPortalHistory(next));
  }, []);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (shortcutsDisabled) return;
      const target = event.target as HTMLElement | null;
      if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return;
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'z') {
        event.preventDefault();
        setHistory(prev => (event.shiftKey ? redoPortalHistory(prev) : undoPortalHistory(prev)));
      } else if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'y') {
        event.preventDefault();
        setHistory(prev => redoPortalHistory(prev));
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [shortcutsDisabled]);

  return {
    widgets: history.present,
    canUndo: history.past.length > 0,
    canRedo: history.future.length > 0,
    commitWidgets,
    undo,
    redo,
    resetHistory,
  };
}
