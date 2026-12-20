import {createContext, useContext, useEffect, useRef, useState, type ReactNode} from 'react';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import type {DesignDocument} from '../contracts';
import type {FormRelationField} from '../relationContracts';
import {sameDesignValue} from '../draftState';
import {DesignerRelationContext} from './Context';
import type {DesignerRelationDirectory, RelationTargetMetadata} from './catalog';
import {applyRelationEdit, fieldRelation, relationSourceField, RelationEditError} from './model';
import {compileRelationDraft, relationDraft, type RelationDraft} from './edit';

export type InlineRelationState = {
  directory?: DesignerRelationDirectory;
  source: FormRelationField;
  draft: RelationDraft;
  metadata?: RelationTargetMetadata;
  loading: boolean;
  metadataError: boolean;
  retired: boolean;
  disabled: boolean;
  status: 'synced' | 'incomplete' | 'error';
  statusMessage: string;
  updateDraft: (updater: (current: RelationDraft) => RelationDraft) => void;
  discardIncomplete: () => void;
  retryMetadata: () => void;
};

export const InlineRelationContext = createContext<InlineRelationState | undefined>(undefined);

type ProviderProps = {
  document: DesignDocument;
  source: FormRelationField;
  disabled: boolean;
  onDocumentChange: (document: DesignDocument) => void;
  children: ReactNode;
};

/**
 * Shared inline authoring session across the 3 reference inspector tabs
 * ("数据来源" / "筛选校验" / "自动带出"). Valid changes commit immediately to designer
 * history; incomplete edits (e.g. target switched without label field, or blank
 * filter/mapping rows) remain buffered locally with clear inline guidance until complete.
 */
export function InlineRelationProvider({document, source, disabled, onDocumentChange, children}: ProviderProps) {
  const {t} = useI18n();
  const selected = usePageSelected();
  const directory = useContext(DesignerRelationContext);
  const currentRelation = fieldRelation(document, source);
  const currentField = relationSourceField(document, source);
  const retired = Boolean(currentRelation?.retiredByCollectionId);

  const [draft, setDraft] = useState<RelationDraft>(() => relationDraft(currentRelation));
  const [status, setStatus] = useState<'synced' | 'incomplete' | 'error'>('synced');
  const [statusMessage, setStatusMessage] = useState('');

  const lastSyncedRelationRef = useRef(structuredClone(currentRelation));
  const draftRef = useRef(draft);
  draftRef.current = draft;

  useEffect(() => {
    if (!sameDesignValue(currentRelation, lastSyncedRelationRef.current)) {
      lastSyncedRelationRef.current = structuredClone(currentRelation);
      const synced = relationDraft(currentRelation);
      draftRef.current = synced;
      setDraft(synced);
      setStatus('synced');
      setStatusMessage('');
    }
  }, [currentRelation]);

  usePageRetention(status === 'synced', status !== 'synced');

  const query = useOwnedData(
    ['form-relation-target', directory?.key, directory?.endpoint, draft.target],
    ({signal}) => directory!.describe(draft.target!, signal),
    {
      enabled: selected && Boolean(directory && draft.target && !retired),
      retry: false,
      staleTime: 0,
      gcTime: 0,
      refetchOnMount: 'always',
      refetchOnWindowFocus: 'always',
    },
  );

  // Returning tabs must reauthorize before exposing target fields or allowing commits.
  const metadata = selected && !query.isFetching && !query.error ? query.data : undefined;
  const locked = disabled || !selected || retired;

  const describeIncomplete = (next: RelationDraft): string => {
    if (!next.target) {
      return t('app.relation.inlinePickTarget', '请选择目标业务表单。');
    }
    if (!next.labelFieldId) {
      return t('app.relation.inlinePickLabel', '请选择「显示名称字段」，选完后自动生效。');
    }
    if (next.candidate && !next.candidate.children?.length && !next.candidate.field) {
      return t('app.relation.inlineCompleteCandidate', '已开启固定筛选，请至少添加一条筛选条件后自动生效。');
    }
    if (next.qualification && !next.qualification.children?.length && !next.qualification.field) {
      return t('app.relation.inlineCompleteQualification', '已开启提交复验，请至少添加一条校验条件后自动生效。');
    }
    if (
      next.contextFilters.some(
        (item) =>
          !item.value.targetFieldId ||
          (!item.value.sourceFieldId && item.value.source !== 'ORGANIZATION' && item.value.source !== 'CURRENT_USER'),
      )
    ) {
      return t('app.relation.inlineCompleteContext', '请补全联动筛选中的条件取值与目标字段，选完后自动生效。');
    }
    if (next.mappings?.some((item) => !item.targetFieldId || !item.destinationFieldId)) {
      return t('app.relation.inlineCompleteMapping', '请补全自动带出规则中的目标字段与填充字段，选完后自动生效。');
    }
    return t('app.relation.inlineIncomplete', '当前有未补全的筛选或带出配置，完善后自动生效。');
  };

  const tryCommit = (next: RelationDraft, activeMetadata: RelationTargetMetadata | undefined) => {
    if (!next.target || !activeMetadata || !currentField) {
      if (next.target && !next.labelFieldId) {
        setStatus('incomplete');
        setStatusMessage(describeIncomplete(next));
      } else {
        setStatus('synced');
        setStatusMessage('');
      }
      return;
    }
    try {
      const compiled = compileRelationDraft(next, source, activeMetadata, document);
      const nextDocument = applyRelationEdit(document, source, currentField, currentRelation, compiled);
      lastSyncedRelationRef.current = structuredClone(compiled);
      setStatus('synced');
      setStatusMessage('');
      onDocumentChange(nextDocument);
    } catch (error) {
      if (error instanceof RelationEditError && error.code === 'conflict') {
        setStatus('error');
        setStatusMessage(t('app.designer.dataConflict', '该定义已发生变化，请重新编辑。'));
      } else {
        setStatus('incomplete');
        setStatusMessage(describeIncomplete(next));
      }
    }
  };

  const updateDraft = (updater: (current: RelationDraft) => RelationDraft) => {
    if (locked) return;
    const next = updater(draftRef.current);
    draftRef.current = next;
    setDraft(next);
    const matchingMetadata =
      metadata &&
      next.target &&
      metadata.target.applicationId === next.target.applicationId &&
      metadata.target.formId === next.target.formId &&
      metadata.target.accessResourceId === next.target.accessResourceId
        ? metadata
        : undefined;
    tryCommit(next, matchingMetadata);
  };

  const discardIncomplete = () => {
    const restored = relationDraft(currentRelation);
    draftRef.current = restored;
    setDraft(restored);
    setStatus('synced');
    setStatusMessage('');
  };

  return (
    <InlineRelationContext.Provider
      value={{
        directory,
        source,
        draft,
        metadata,
        loading: Boolean(draft.target && query.isFetching),
        metadataError: Boolean(draft.target && query.error),
        retired,
        disabled: locked,
        status,
        statusMessage,
        updateDraft,
        discardIncomplete,
        retryMetadata: () => {
          if (!locked) void query.refetch();
        },
      }}
    >
      {children}
    </InlineRelationContext.Provider>
  );
}
