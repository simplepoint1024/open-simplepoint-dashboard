import api from '@/api';
import type {QuerySchema, TableQueryState} from '@simplepoint/components/DataTable';
import {transportFilters} from '@simplepoint/components/Table/query';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {del, get, post, put, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {usePagePolling} from '@simplepoint/shared/page/usePagePolling';
import {normalizePage, type RawPage} from '@simplepoint/shared/types/request';
import {App} from 'antd';
import type {UploadFile} from 'antd/es/upload/interface';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {localizeWorkbenchOperationError} from '../workbenchErrorCodes';
import {KnowledgeBaseSidebar} from './KnowledgeBaseSidebar';
import './KnowledgeBases.css';
import {type DocumentViewMode, KnowledgeDocumentPanel} from './KnowledgeDocumentPanel';
import {
  KbDeleteConfirmations,
  KbFormDrawer,
  KbRetrieveDrawer,
  KbTextDocDrawer,
  KbUploadDrawer,
} from './KnowledgeDrawers';
import {KnowledgeEvalDrawer} from './KnowledgeEvalDrawer';
import {KnowledgeInspectDrawer} from './KnowledgeInspectDrawer';
import {
  defaultKbFormValues,
  EMPTY_DOCUMENTS_PAGE,
  useKbRetrieve,
  useKnowledgeBaseList,
} from './useKnowledgeBaseList';
import {
  isDocumentIndexing,
  type KnowledgeBaseRow,
  type KnowledgeDocument,
  type KnowledgeDocumentDetail,
} from './types';

function KnowledgeBasesSession() {
  const baseConfig = api['ai-workbench.knowledge-bases'];
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope();

  useEffect(() => {
    void ensure(baseConfig.i18nNamespaces);
  }, [baseConfig.i18nNamespaces, ensure, locale]);

  // Server schema & derived button capabilities
  const kbSchemaQuery = useSchema(baseConfig.baseUrl, {retry: false, staleTime: 30_000});
  const buttons = kbSchemaQuery.data?.buttons ?? [];
  const canCreate = !kbSchemaQuery.error && buttons.some(b => b.key === 'add');
  const canEdit = !kbSchemaQuery.error && buttons.some(b => b.key === 'edit');
  const canDelete = !kbSchemaQuery.error && buttons.some(b => b.key === 'del');
  const canDocuments = !kbSchemaQuery.error && buttons.some(b => b.key === 'documents');
  const canRetrieve = !kbSchemaQuery.error && buttons.some(b => b.key === 'retrieve');

  // Left sidebar: infinite-scroll KB cards
  const notifyKbError = useCallback((msg: string) => {
    message.error(msg);
  }, [message]);
  const {
    keyword,
    setKeyword,
    kbItems,
    kbTotal,
    kbHasMore,
    kbLoading,
    kbLoadingMore,
    selectedKb,
    setSelectedKb,
    refreshKbList,
    loadMoreKbs,
  } = useKnowledgeBaseList({
    baseUrl: baseConfig.baseUrl,
    pageSelected,
    t,
    onError: notifyKbError,
  });

  // Right panel: linked documents (List / Card toggle)
  const [viewMode, setViewMode] = useState<DocumentViewMode>('list');
  const [docPage, setDocPage] = useState(0);
  const [docSize, setDocSize] = useState(50);
  const [docQuery, setDocQuery] = useState<TableQueryState>({filters: {}});
  const [writeError, setWriteError] = useState('');
  const [reindexingFailed, setReindexingFailed] = useState(false);

  const selectedKbId = selectedKb?.id ?? null;
  const documentsEndpoint = selectedKbId
    ? `${baseConfig.baseUrl}/${encodeURIComponent(selectedKbId)}/documents`
    : '';

  const documentsSchema = useSchema(documentsEndpoint, {
    enabled: Boolean(selectedKbId) && canDocuments && pageSelected,
    retry: false,
  });
  const querySchema = documentsSchema.data?.schema?.['x-query']
    ? (documentsSchema.data.schema as unknown as QuerySchema)
    : undefined;

  const documentsPageQuery = useData(
    ['knowledge-documents-split', baseConfig.baseUrl, selectedKbId, docPage, docSize, docQuery],
    async ({signal}) =>
      normalizePage(
        await get<RawPage<KnowledgeDocument>>(
          documentsEndpoint,
          {
            ...transportFilters(docQuery.filters),
            page: docPage,
            size: docSize,
            ...(docQuery.sort ? {sort: docQuery.sort} : {}),
          },
          {signal},
        ),
      ),
    {enabled: Boolean(selectedKbId) && canDocuments && Boolean(querySchema) && pageSelected, retry: false},
  );

  const limitsQuery = useData(
    ['knowledge-document-limits', baseConfig.baseUrl],
    ({signal}) => get<{maxUploadBytes: number}>(`${baseConfig.baseUrl}/document-limits`, undefined, {signal}),
    {enabled: canDocuments && pageSelected, retry: false, staleTime: 30_000},
  );

  const documents = documentsPageQuery.data ?? EMPTY_DOCUMENTS_PAGE;
  const documentsLoading = documentsSchema.isFetching || documentsPageQuery.isFetching;
  const documentsError = documentsSchema.error ?? documentsPageQuery.error;

  const refreshDocuments = useCallback(async () => {
    if (!selectedKbId) return;
    if (!querySchema || documentsSchema.error) await documentsSchema.refetch();
    else await documentsPageQuery.refetch();
  }, [documentsPageQuery, documentsSchema, querySchema, selectedKbId]);

  const handleSelectKb = useCallback((kb: KnowledgeBaseRow) => {
    setSelectedKb(kb);
    setDocPage(0);
    setDocQuery({filters: {}});
    setWriteError('');
  }, []);

  // Drawers & deletion states
  const [kbDrawerOpen, setKbDrawerOpen] = useState(false);
  const [editingKb, setEditingKb] = useState<KnowledgeBaseRow | null>(null);
  const [kbFormData, setKbFormData] = useState<Record<string, unknown>>(defaultKbFormValues);
  const [kbSaving, setKbSaving] = useState(false);
  const [kbFormError, setKbFormError] = useState('');

  const [uploadOpen, setUploadOpen] = useState(false);
  const [uploadFiles, setUploadFiles] = useState<UploadFile[]>([]);
  const [uploading, setUploading] = useState(false);
  const [uploadError, setUploadError] = useState('');

  const [textOpen, setTextOpen] = useState(false);
  const [editingTextDocId, setEditingTextDocId] = useState<string | null>(null);
  const [textFormData, setTextFormData] = useState<Record<string, unknown>>({});
  const [textSaving, setTextSaving] = useState(false);
  const [textError, setTextError] = useState('');

  const [inspectDoc, setInspectDoc] = useState<KnowledgeDocument | null>(null);

  const notifyEmpty = useCallback((msg: string) => {
    message.info(msg);
  }, [message]);
  const {
    retrieveOpen,
    setRetrieveOpen,
    retrieveTargetKb,
    retrieveValues,
    setRetrieveValues,
    retrieving,
    retrieveResult,
    retrieveError,
    openRetrieveForKb,
    handleRetrieve,
  } = useKbRetrieve({baseUrl: baseConfig.baseUrl, t, onEmpty: notifyEmpty});
  const [evalOpen, setEvalOpen] = useState(false);

  const [deletingKb, setDeletingKb] = useState<KnowledgeBaseRow | null>(null);
  const [deletingDoc, setDeletingDoc] = useState<KnowledgeDocument | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);

  const hasOverlay =
    kbDrawerOpen ||
    uploadOpen ||
    textOpen ||
    Boolean(inspectDoc) ||
    retrieveOpen ||
    evalOpen ||
    Boolean(deletingKb) ||
    Boolean(deletingDoc);
  const locked =
    kbSaving || uploading || textSaving || retrieving || deleteBusy || reindexingFailed || operation.busy;
  usePageRetention(!hasOverlay && !locked, hasOverlay || locked);

  // Auto-poll documents while any job is indexing
  const hasIndexing = useMemo(
    () => documents.content.some(doc => isDocumentIndexing(doc.status)),
    [documents.content],
  );
  const pollActive = useCallback(async () => {
    await refreshDocuments();
    refreshKbList();
  }, [refreshDocuments, refreshKbList]);
  usePagePolling(pollActive, Boolean(selectedKbId) && hasIndexing && !hasOverlay && !locked, 2500);

  // KB CRUD Handlers
  const openCreateKb = () => {
    setEditingKb(null);
    setKbFormData(defaultKbFormValues());
    setKbFormError('');
    setKbDrawerOpen(true);
  };

  const openEditKb = (kb: KnowledgeBaseRow) => {
    setEditingKb(kb);
    setKbFormData({...defaultKbFormValues(), ...kb});
    setKbFormError('');
    setKbDrawerOpen(true);
  };

  const handleSaveKb = async (values: Record<string, unknown>) => {
    setKbSaving(true);
    setKbFormError('');
    try {
      if (editingKb) {
        const updated = await put<KnowledgeBaseRow>(
          baseConfig.baseUrl,
          {...values, id: editingKb.id},
          {notifyOnError: false},
        );
        setSelectedKb(updated);
        message.success(t('common.updated', '已更新'));
      } else {
        const created = await post<KnowledgeBaseRow>(baseConfig.baseUrl, values, {notifyOnError: false});
        setSelectedKb(created);
        message.success(t('common.created', '已创建'));
      }
      setKbDrawerOpen(false);
      refreshKbList();
    } catch (err) {
      setKbFormError(
        localizeWorkbenchOperationError(t, err, {
          key: 'ai.error.operationFailed',
          fallback: '保存知识库失败，请检查参数后重试',
        }),
      );
    } finally {
      setKbSaving(false);
    }
  };

  const handleConfirmDeleteKb = async () => {
    if (!deletingKb) return;
    setDeleteBusy(true);
    try {
      await del(baseConfig.baseUrl, deletingKb.id, {notifyOnError: false});
      message.success(t('table.deleteSuccess', '删除成功'));
      if (selectedKb?.id === deletingKb.id) setSelectedKb(null);
      setDeletingKb(null);
      refreshKbList();
    } catch (err) {
      message.error(
        localizeWorkbenchOperationError(t, err, {
          key: 'ai.error.operationFailed',
          fallback: '知识库删除失败',
        }),
      );
    } finally {
      setDeleteBusy(false);
    }
  };

  // Document Handlers
  const handleUpload = async () => {
    const target = uploadFiles[0]?.originFileObj as File | undefined;
    if (!selectedKb || !target) return;
    const maxBytes = limitsQuery.data?.maxUploadBytes;
    if (maxBytes && target.size > maxBytes) {
      setUploadError(t('ai.knowledge-bases.error.upload', '文件超过最大大小限制'));
      return;
    }
    const formData = new FormData();
    formData.append('file', target);
    setUploading(true);
    setUploadError('');
    try {
      await request<KnowledgeDocument>(
        `${baseConfig.baseUrl}/${encodeURIComponent(selectedKb.id)}/documents/upload`,
        {method: 'POST', body: formData, notifyOnError: false},
      );
      message.success(t('ai.knowledge-bases.success.upload', '文档已进入索引队列'));
      setUploadOpen(false);
      setUploadFiles([]);
      setDocPage(0);
      await refreshDocuments();
      refreshKbList();
    } catch (err) {
      setUploadError(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.upload', '文档上传失败')));
    } finally {
      setUploading(false);
    }
  };

  const openAddTextDoc = () => {
    setEditingTextDocId(null);
    setTextFormData({name: '', content: ''});
    setTextError('');
    setTextOpen(true);
  };

  const openEditTextDocFromRow = async (doc: KnowledgeDocument) => {
    if (!selectedKb) return;
    try {
      const detail = await get<KnowledgeDocumentDetail>(
        `${baseConfig.baseUrl}/${encodeURIComponent(selectedKb.id)}/documents/${encodeURIComponent(doc.id)}`,
      );
      setEditingTextDocId(detail.id);
      setTextFormData({name: detail.name ?? '', content: detail.extractedText ?? ''});
      setTextError('');
      setTextOpen(true);
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.loadDetail', '加载文档失败')));
    }
  };

  const openEditTextDocFromDetail = (detail: KnowledgeDocumentDetail) => {
    setInspectDoc(null);
    setEditingTextDocId(detail.id);
    setTextFormData({name: detail.name ?? '', content: detail.extractedText ?? ''});
    setTextError('');
    setTextOpen(true);
  };

  const handleSaveTextDoc = async (values: Record<string, unknown>) => {
    if (!selectedKb) return;
    setTextSaving(true);
    setTextError('');
    try {
      if (editingTextDocId) {
        await put<KnowledgeDocument>(
          `${baseConfig.baseUrl}/${encodeURIComponent(selectedKb.id)}/documents/${encodeURIComponent(editingTextDocId)}/text`,
          values,
          {notifyOnError: false},
        );
        message.success(t('ai.knowledge-bases.success.reindex', '文档已更新并提交重新索引'));
      } else {
        await post<KnowledgeDocument>(
          `${baseConfig.baseUrl}/${encodeURIComponent(selectedKb.id)}/documents/text`,
          values,
          {notifyOnError: false},
        );
        message.success(t('ai.knowledge-bases.success.text', '文本文档已进入索引队列'));
      }
      setTextOpen(false);
      setEditingTextDocId(null);
      setTextFormData({});
      setDocPage(0);
      await refreshDocuments();
      refreshKbList();
    } catch (err) {
      setTextError(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.addText', '保存文本文档失败')));
    } finally {
      setTextSaving(false);
    }
  };

  const handleReindexDoc = async (doc: KnowledgeDocument) => {
    if (!selectedKb) return;
    setWriteError('');
    try {
      await post(
        `${baseConfig.baseUrl}/${encodeURIComponent(selectedKb.id)}/documents/${encodeURIComponent(doc.id)}/reindex`,
        {},
        {notifyOnError: false},
      );
      message.success(t('ai.knowledge-bases.success.reindex', '重新索引任务已提交'));
      await refreshDocuments();
    } catch (err) {
      setWriteError(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.reindex', '重新索引失败')));
    }
  };

  const handleReindexFailed = async () => {
    if (!selectedKb) return;
    setReindexingFailed(true);
    setWriteError('');
    try {
      const res = await post<{reindexedCount?: number}>(
        `${baseConfig.baseUrl}/${encodeURIComponent(selectedKb.id)}/documents/reindex-failed`,
        {},
        {notifyOnError: false},
      );
      message.success(
        t('ai.knowledge-bases.success.reindexFailed', '已提交 {count} 篇失败文档重新索引', {
          count: res?.reindexedCount ?? 0,
        }),
      );
      await refreshDocuments();
    } catch (err) {
      setWriteError(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.reindex', '批量重试失败')));
    } finally {
      setReindexingFailed(false);
    }
  };

  const handleConfirmDeleteDoc = async () => {
    if (!selectedKb || !deletingDoc) return;
    setDeleteBusy(true);
    try {
      await del(
        `${baseConfig.baseUrl}/${encodeURIComponent(selectedKb.id)}/documents`,
        deletingDoc.id,
        {notifyOnError: false},
      );
      message.success(t('table.deleteSuccess', '删除成功'));
      setDeletingDoc(null);
      await refreshDocuments();
      refreshKbList();
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.deleteDocument', '文档删除失败')));
    } finally {
      setDeleteBusy(false);
    }
  };

  return (
    <div className="sp-kb-workspace">
      <KnowledgeBaseSidebar
        items={kbItems}
        totalElements={kbTotal}
        selectedId={selectedKbId}
        keyword={keyword}
        loading={kbLoading}
        loadingMore={kbLoadingMore}
        hasMore={kbHasMore}
        canCreate={canCreate}
        canEdit={canEdit}
        canDelete={canDelete}
        canRetrieve={canRetrieve}
        locked={locked}
        onKeywordChange={setKeyword}
        onSelect={handleSelectKb}
        onLoadMore={loadMoreKbs}
        onRefresh={refreshKbList}
        onCreate={openCreateKb}
        onEdit={openEditKb}
        onRetrieve={openRetrieveForKb}
        onDelete={setDeletingKb}
      />

      <KnowledgeDocumentPanel
        knowledgeBase={selectedKb}
        viewMode={viewMode}
        onViewModeChange={setViewMode}
        documents={documents}
        querySchema={querySchema}
        documentQuery={docQuery}
        onDocumentQueryChange={next => {
          setDocQuery(next);
          setDocPage(0);
        }}
        page={docPage}
        pageSize={docSize}
        onPageChange={(nextPage, nextSize) => {
          setDocPage(nextPage);
          setDocSize(nextSize);
        }}
        loading={documentsLoading}
        error={documentsError}
        writeError={writeError}
        canDocuments={canDocuments}
        canRetrieve={canRetrieve}
        canUpload={Boolean(limitsQuery.data?.maxUploadBytes) && !limitsQuery.error}
        locked={locked}
        reindexingFailed={reindexingFailed}
        onRefresh={() => void refreshDocuments()}
        onUpload={() => {
          setUploadFiles([]);
          setUploadError('');
          setUploadOpen(true);
        }}
        onAddText={openAddTextDoc}
        onRetrieve={() => {
          if (selectedKb) openRetrieveForKb(selectedKb);
        }}
        onEvaluate={() => {
          if (selectedKb) setEvalOpen(true);
        }}
        onReindexFailed={() => void handleReindexFailed()}
        onInspect={setInspectDoc}
        onEditText={doc => void openEditTextDocFromRow(doc)}
        onReindex={doc => void handleReindexDoc(doc)}
        onDelete={setDeletingDoc}
        onCreateKb={openCreateKb}
        canCreateKb={canCreate}
      />

      <KbFormDrawer
        open={kbDrawerOpen && pageSelected}
        editing={editingKb}
        schema={kbSchemaQuery.data?.schema}
        baseUrl={baseConfig.baseUrl}
        formData={kbFormData}
        saving={kbSaving}
        error={kbFormError}
        onChange={setKbFormData}
        onSubmit={values => void handleSaveKb(values)}
        onClose={() => {
          if (!kbSaving) setKbDrawerOpen(false);
        }}
      />

      <KbUploadDrawer
        open={uploadOpen && pageSelected}
        files={uploadFiles}
        maxUploadBytes={limitsQuery.data?.maxUploadBytes}
        uploading={uploading}
        error={uploadError}
        onFilesChange={setUploadFiles}
        onUpload={() => void handleUpload()}
        onClose={() => {
          if (!uploading) setUploadOpen(false);
        }}
      />

      <KbTextDocDrawer
        open={textOpen && pageSelected}
        editingId={editingTextDocId}
        formData={textFormData}
        saving={textSaving}
        error={textError}
        onChange={setTextFormData}
        onSubmit={values => void handleSaveTextDoc(values)}
        onClose={() => {
          if (!textSaving) setTextOpen(false);
        }}
      />

      <KnowledgeInspectDrawer
        open={Boolean(inspectDoc) && pageSelected}
        baseUrl={baseConfig.baseUrl}
        knowledgeBaseId={selectedKbId}
        document={inspectDoc}
        onEditText={openEditTextDocFromDetail}
        onClose={() => setInspectDoc(null)}
      />

      <KbRetrieveDrawer
        open={retrieveOpen && pageSelected}
        knowledgeBase={retrieveTargetKb}
        formData={retrieveValues}
        retrieving={retrieving}
        result={retrieveResult}
        error={retrieveError}
        onChange={setRetrieveValues}
        onSubmit={values => void handleRetrieve(values)}
        onClose={() => {
          if (!retrieving) setRetrieveOpen(false);
        }}
      />

      <KnowledgeEvalDrawer
        open={evalOpen}
        knowledgeBase={selectedKb}
        documents={documents.content}
        baseUrl={baseConfig.baseUrl}
        onClose={() => setEvalOpen(false)}
      />

      <KbDeleteConfirmations
        deletingKb={deletingKb}
        deletingDoc={deletingDoc}
        deleteBusy={deleteBusy}
        onCancelKb={() => {
          if (!deleteBusy) setDeletingKb(null);
        }}
        onConfirmKb={() => void handleConfirmDeleteKb()}
        onCancelDoc={() => {
          if (!deleteBusy) setDeletingDoc(null);
        }}
        onConfirmDoc={() => void handleConfirmDeleteDoc()}
      />
    </div>
  );
}

export default function KnowledgeBases() {
  const scope = useQueryScope();
  return <KnowledgeBasesSession key={JSON.stringify(scope)} />;
}
