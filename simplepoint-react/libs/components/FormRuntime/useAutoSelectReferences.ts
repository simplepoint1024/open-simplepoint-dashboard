import {useContext, useEffect, useRef} from 'react';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {ReferenceRuntimeContext} from '../FormComponents/Reference/RuntimeContext';
import {referenceContextReady, referenceSearchContext} from '../FormComponents/Reference/inputs';
import type {ApplicationFormDocument} from './contracts';
import type {MappingEditor} from './referenceMapping/Context';
import type {FormValues} from './sceneState';
import type {RecordState} from './recordTableModel';

/**
 * Automatically populates parent reference fields declaring {@code autoSelectSingle} during record
 * creation, including read-only locked fields rendered through {@code DisplayValue}.
 */
export function useAutoSelectReferences({
  document,
  values,
  recordState,
  enabled,
  mapping,
  onSelect,
}: {
  document: ApplicationFormDocument;
  values: FormValues;
  recordState?: RecordState;
  enabled: boolean;
  mapping?: MappingEditor;
  onSelect: (fieldId: string, targetId: string | null) => void;
}) {
  const sources = useContext(ReferenceRuntimeContext);
  const selected = usePageSelected();
  const attemptedRef = useRef<Map<string, string>>(new Map());
  const prevContextRef = useRef<Map<string, string | undefined>>(new Map());
  const callbacksRef = useRef({mapping, onSelect, values});
  callbacksRef.current = {mapping, onSelect, values};

  const candidates = document.fields
    .filter(field => field.reference?.autoSelectSingle === true)
    .map(field => {
      const ref = field.reference!;
      const context = referenceSearchContext(ref, {fields: values});
      const contextKey = JSON.stringify(context);
      return {
        fieldId: field.fieldId,
        relationId: ref.relationId,
        contextual: Boolean(ref.contextual),
        searchable: ref.searchable !== false,
        mappingWritable: ref.mappingWritable !== false,
        mapped: Boolean(ref.mappings?.some(item => item.mode !== 'LIVE')),
        ready: referenceContextReady(ref, context),
        contextKey,
        value: values[field.fieldId],
      };
    });

  const signature = JSON.stringify(candidates.map(item => [
    item.fieldId, item.relationId, item.ready, item.contextKey, item.value ?? null,
    item.searchable, item.mappingWritable, item.mapped,
  ]));

  useEffect(() => {
    if (!selected || !enabled || recordState !== undefined || !sources || !candidates.length) return;
    if (callbacksRef.current.mapping?.busy) return;
    const controllers: AbortController[] = [];

    for (const item of candidates) {
      const prevContext = prevContextRef.current.get(item.fieldId);
      const contextChanged = prevContext !== undefined && prevContext !== item.contextKey;
      prevContextRef.current.set(item.fieldId, item.contextKey);

      if (!item.ready || !item.searchable || !item.mappingWritable) continue;
      if (item.mapped && !callbacksRef.current.mapping) continue;

      const binding = sources(item.relationId, item.contextKey ? JSON.parse(item.contextKey) : undefined);
      const search = binding?.source.search;
      if (!binding || !search) continue;

      const autoKey = `${binding.endpoint}|${item.relationId}|${item.contextKey ?? ''}`;
      const empty = item.value == null || item.value === '';
      const shouldFill = empty && attemptedRef.current.get(item.fieldId) !== autoKey;
      const shouldRefresh = !empty && item.contextual && contextChanged;
      if (!shouldFill && !shouldRefresh) continue;

      const controller = new AbortController();
      controllers.push(controller);
      let settled = false;
      attemptedRef.current.set(item.fieldId, autoKey);

      void (async () => {
        try {
          const result = await search('', 0, 2, controller.signal, {});
          if (controller.signal.aborted) return;
          settled = true;
          const rows = Array.isArray(result.content) ? result.content : [];
          const total = typeof result.page === 'object' && result.page != null
            ? result.page.totalElements : result.totalElements ?? rows.length;
          const currentValue = callbacksRef.current.values[item.fieldId];
          if (total === 1 && rows.length === 1) {
            const single = binding.source.option(rows[0])?.value;
            if (single && single !== currentValue) {
              if (item.mapped) {
                callbacksRef.current.mapping?.change({fieldId: item.fieldId}, single, undefined, {silent: true});
              } else {
                callbacksRef.current.onSelect(item.fieldId, single);
              }
            }
          } else if (shouldRefresh && total === 0 && currentValue != null && currentValue !== '') {
            if (item.mapped) {
              callbacksRef.current.mapping?.change({fieldId: item.fieldId}, null, undefined, {silent: true});
            } else {
              callbacksRef.current.onSelect(item.fieldId, null);
            }
          }
        } catch {
          if (!controller.signal.aborted) settled = true;
        }
      })();
      controller.signal.addEventListener('abort', () => {
        if (!settled && attemptedRef.current.get(item.fieldId) === autoKey) {
          attemptedRef.current.delete(item.fieldId);
        }
      });
      if (item.mapped) {
        // Mapping editor owns one in-flight observation lease at a time; run the next mapped field after it completes.
        break;
      }
    }

    return () => {
      controllers.forEach(controller => controller.abort());
    };
  }, [selected, enabled, recordState, sources, signature, mapping?.busy]);
}
