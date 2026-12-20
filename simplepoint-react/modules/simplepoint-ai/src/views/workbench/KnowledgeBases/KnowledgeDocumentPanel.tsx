import DataTable, {type ColumnsType, type QuerySchema, type TableQueryState} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {
  AppstoreOutlined,
  FileMarkdownOutlined,
  FileTextOutlined,
  UnorderedListOutlined,
} from '@simplepoint/shared/types/icon';
import type {Page} from '@simplepoint/shared/types/request';
import {Alert, Empty, Segmented, Spin, Tag, Tooltip, Typography} from 'antd';
import React, {useMemo} from 'react';
import {
  knowledgeDocumentErrorLabel,
  knowledgeDocumentSourceLabel,
  knowledgeDocumentStatusLabel,
  knowledgeRetrievalModeLabel,
} from './labels';
import {
  documentStatusTone,
  formatBytes,
  isDocumentFailed,
  isDocumentIndexing,
  type KnowledgeBaseRow,
  type KnowledgeDocument,
} from './types';

export type DocumentViewMode = 'list' | 'card';

interface KnowledgeDocumentPanelProps {
  knowledgeBase: KnowledgeBaseRow | null;
  viewMode: DocumentViewMode;
  onViewModeChange: (mode: DocumentViewMode) => void;
  documents: Page<KnowledgeDocument>;
  querySchema?: QuerySchema;
  documentQuery: TableQueryState;
  onDocumentQueryChange: (next: TableQueryState) => void;
  page: number;
  pageSize: number;
  onPageChange: (page: number, size: number) => void;
  loading: boolean;
  error?: unknown;
  writeError: string;
  canDocuments: boolean;
  canRetrieve: boolean;
  canUpload: boolean;
  locked: boolean;
  reindexingFailed: boolean;
  onRefresh: () => void;
  onUpload: () => void;
  onAddText: () => void;
  onRetrieve: () => void;
  onEvaluate: () => void;
  onReindexFailed: () => void;
  onInspect: (doc: KnowledgeDocument) => void;
  onEditText: (doc: KnowledgeDocument) => void;
  onReindex: (doc: KnowledgeDocument) => void;
  onDelete: (doc: KnowledgeDocument) => void;
  onCreateKb: () => void;
  canCreateKb: boolean;
}

export const KnowledgeDocumentPanel: React.FC<KnowledgeDocumentPanelProps> = ({
  knowledgeBase,
  viewMode,
  onViewModeChange,
  documents,
  querySchema,
  documentQuery,
  onDocumentQueryChange,
  page,
  pageSize,
  onPageChange,
  loading,
  error,
  writeError,
  canDocuments,
  canRetrieve,
  canUpload,
  locked,
  reindexingFailed,
  onRefresh,
  onUpload,
  onAddText,
  onRetrieve,
  onEvaluate,
  onReindexFailed,
  onInspect,
  onEditText,
  onReindex,
  onDelete,
  onCreateKb,
  canCreateKb,
}) => {
  const {t, locale} = useI18n();

  const failedCount = useMemo(
    () => documents.content.filter(doc => isDocumentFailed(doc.status)).length,
    [documents.content],
  );

  const buildRowActions = (record: KnowledgeDocument, iconOnly = false) => [
    {
      key: 'inspect',
      sort: 0,
      size: 'small' as const,
      icon: 'EyeOutlined',
      iconOnly,
      text: t('ai.knowledge-bases.button.inspect', '查看分块'),
      title: t('ai.knowledge-bases.button.inspect', '查看详情与分块'),
      disabled: locked || !canDocuments,
      onClick: () => onInspect(record),
    },
    ...(record.sourceType === 'TEXT'
      ? [
          {
            key: 'editText',
            sort: 1,
            size: 'small' as const,
            icon: 'EditOutlined',
            iconOnly,
            text: t('table.button.edit', '编辑'),
            title: t('ai.knowledge-bases.button.editText', '编辑文本内容'),
            disabled: locked || !canDocuments || isDocumentIndexing(record.status),
            onClick: () => onEditText(record),
          },
        ]
      : []),
    {
      key: 'reindex',
      sort: 2,
      size: 'small' as const,
      icon: 'ReloadOutlined',
      iconOnly,
      text: t('ai.knowledge-bases.button.reindex', '重建'),
      title: t('ai.knowledge-bases.button.reindex', '重建索引'),
      disabled: locked || !canDocuments || isDocumentIndexing(record.status),
      onClick: () => onReindex(record),
    },
    {
      key: 'delete',
      sort: 3,
      size: 'small' as const,
      icon: 'DeleteOutlined',
      iconOnly,
      danger: true,
      text: t('table.button.delete', '删除'),
      title: t('table.button.delete', '删除'),
      disabled: locked || !canDocuments,
      onClick: () => onDelete(record),
    },
  ];

  const columns = useMemo<ColumnsType<KnowledgeDocument>>(
    () => [
      {
        title: t('ai.knowledge-documents.title.name', '文档名称'),
        dataIndex: 'name',
        key: 'name',
        ellipsis: true,
        render: (value: string, record) => (
          <Typography.Link onClick={() => onInspect(record)}>
            {value || record.fileName || record.id}
          </Typography.Link>
        ),
      },
      {
        title: t('ai.knowledge-documents.title.sourceType', '来源'),
        dataIndex: 'sourceType',
        key: 'sourceType',
        width: 96,
        render: (value: string) => (
          <Tag color={value === 'TEXT' ? 'geekblue' : 'default'}>
            {knowledgeDocumentSourceLabel(t, value)}
          </Tag>
        ),
      },
      {
        title: t('ai.knowledge-documents.title.fileSize', '大小'),
        dataIndex: 'fileSize',
        key: 'fileSize',
        width: 96,
        render: formatBytes,
      },
      {
        title: t('ai.knowledge-documents.title.status', '状态'),
        dataIndex: 'status',
        key: 'status',
        width: 108,
        render: (value: string, record) => {
          const tag = (
            <StatusTag tone={documentStatusTone(value)} label={knowledgeDocumentStatusLabel(t, value)} />
          );
          return record.errorMessage ? (
            <Tooltip title={knowledgeDocumentErrorLabel(t, record.errorMessage)}>{tag}</Tooltip>
          ) : (
            tag
          );
        },
      },
      {
        title: t('ai.knowledge-documents.title.chunkCount', '分块数'),
        dataIndex: 'chunkCount',
        key: 'chunkCount',
        width: 84,
      },
      {
        title: t('ai.knowledge-documents.title.processedAt', '索引时间'),
        dataIndex: 'processedAt',
        key: 'processedAt',
        width: 162,
        render: (value?: string) => (value ? formatDateTime(value, locale) : '—'),
      },
      {
        title: t('table.action', '操作'),
        key: 'actions',
        width: 240,
        render: (_, record) => (
          <TableActions
            appearance="row"
            selectedKeys={[record.id]}
            selectedRows={[record]}
            buttons={buildRowActions(record, false)}
          />
        ),
      },
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [t, locale, locked, canDocuments],
  );

  const filteredColumns = useMemo(() => {
    if (!querySchema) return columns;
    return columns.filter(
      col => !('dataIndex' in col) || !col.dataIndex || Boolean(querySchema.properties[String(col.dataIndex)]),
    );
  }, [columns, querySchema]);

  if (!knowledgeBase) {
    return (
      <section className="sp-kb-main">
        <div style={{margin: 'auto', padding: 32, textAlign: 'center'}}>
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={t('ai.knowledge-bases.selectPrompt', '请从左侧选择一个知识库，或新建知识库开始管理文档')}
          >
            {canCreateKb ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'createFirstKb',
                    sort: 0,
                    type: 'primary',
                    icon: 'PlusOutlined',
                    text: t('ai.knowledge-bases.button.create', '新建知识库'),
                    onClick: onCreateKb,
                  },
                ]}
              />
            ) : null}
          </Empty>
        </div>
      </section>
    );
  }

  const totalPages = Math.max(1, documents.page.totalPages || 1);
  const currentPage = page + 1;

  return (
    <section className="sp-kb-main">
      <div className="sp-kb-main-header">
        <div className="sp-kb-main-info">
          <div className="sp-kb-main-title-row">
            <span className="sp-kb-main-title">{knowledgeBase.name}</span>
            {knowledgeBase.code ? <Tag style={{margin: 0}}>{knowledgeBase.code}</Tag> : null}
            <Tag color="blue" style={{margin: 0}}>
              {knowledgeRetrievalModeLabel(t, knowledgeBase.retrievalMode)}
            </Tag>
            <StatusTag
              tone={knowledgeBase.enabled ? 'success' : 'neutral'}
              label={knowledgeBase.enabled ? t('ai.common.enabled', '已启用') : t('ai.common.disabled', '已禁用')}
            />
          </div>
          <div className="sp-kb-main-sub">
            {t('ai.knowledge-bases.summaryStats', '{docs} 篇文档 · {chunks} 个分块 · 分块 {size}/{overlap}', {
              docs: documents.page.totalElements || knowledgeBase.documentCount || 0,
              chunks: knowledgeBase.chunkCount ?? 0,
              size: knowledgeBase.chunkSize ?? 1000,
              overlap: knowledgeBase.chunkOverlap ?? 150,
            })}
            {knowledgeBase.description ? ` · ${knowledgeBase.description}` : ''}
          </div>
        </div>

        <div className="sp-kb-main-tools">
          <Segmented
            size="small"
            value={viewMode}
            onChange={val => onViewModeChange(val as DocumentViewMode)}
            options={[
              {value: 'list', label: t('ai.knowledge-bases.view.list', '列表'), icon: <UnorderedListOutlined />},
              {value: 'card', label: t('ai.knowledge-bases.view.card', '卡片'), icon: <AppstoreOutlined />},
            ]}
          />
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              ...(canDocuments
                ? [
                    {
                      key: 'upload',
                      sort: 0,
                      type: 'primary' as const,
                      size: 'small' as const,
                      icon: 'UploadOutlined',
                      text: t('ai.knowledge-bases.documents.upload', '上传文档'),
                      disabled: locked || !canUpload || !knowledgeBase.enabled,
                      onClick: onUpload,
                    },
                    {
                      key: 'addText',
                      sort: 1,
                      size: 'small' as const,
                      icon: 'FileAddOutlined',
                      text: t('ai.knowledge-bases.documents.addText', '新增文本'),
                      disabled: locked || !knowledgeBase.enabled,
                      onClick: onAddText,
                    },
                  ]
                : []),
              ...(canDocuments && failedCount > 0
                ? [
                    {
                      key: 'reindexFailed',
                      sort: 2,
                      size: 'small' as const,
                      icon: 'RedoOutlined',
                      text: t('ai.knowledge-bases.button.reindexFailed', '重试失败 ({count})', {
                        count: failedCount,
                      }),
                      loading: reindexingFailed,
                      disabled: locked || !knowledgeBase.enabled,
                      onClick: onReindexFailed,
                    },
                  ]
                : []),
              ...(canRetrieve
                ? [
                    {
                      key: 'retrieve',
                      sort: 3,
                      size: 'small' as const,
                      icon: 'SearchOutlined',
                      text: t('ai.knowledge-bases.button.retrieve', '检索测试'),
                      disabled: locked || !knowledgeBase.enabled,
                      onClick: onRetrieve,
                    },
                    {
                      key: 'evaluate',
                      sort: 4,
                      size: 'small' as const,
                      icon: 'ExperimentOutlined',
                      text: t('ai.knowledge-bases.eval.button', '召回评测'),
                      disabled: locked || !knowledgeBase.enabled,
                      onClick: onEvaluate,
                    },
                  ]
                : []),
              {
                key: 'refresh',
                sort: 5,
                size: 'small',
                icon: 'ReloadOutlined',
                iconOnly: true,
                text: t('table.refresh', '刷新'),
                title: t('table.refresh', '刷新'),
                disabled: locked || loading,
                onClick: onRefresh,
              },
            ]}
          />
        </div>
      </div>

      <div className="sp-kb-main-body">
        {error ? (
          <Alert
            type="error"
            showIcon
            title={t('ai.knowledge-bases.error.loadDocuments', '文档列表加载失败')}
            action={
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retry',
                    sort: 0,
                    size: 'small',
                    text: t('table.retry', '重试'),
                    onClick: onRefresh,
                  },
                ]}
              />
            }
          />
        ) : null}

        {writeError ? <Alert type="error" showIcon title={writeError} /> : null}

        {viewMode === 'list' ? (
          <DataTable
            fitContainer
            rowKey="id"
            storageKey="ai.knowledge-documents"
            size="small"
            loading={loading}
            columns={filteredColumns}
            dataSource={error ? [] : documents.content}
            query={
              querySchema
                ? {
                    mode: 'remote',
                    schema: querySchema,
                    state: documentQuery,
                    onChange: next => {
                      if (!locked) onDocumentQueryChange(next);
                    },
                  }
                : undefined
            }
            refresh={locked ? undefined : onRefresh}
            pagination={{
              current: currentPage,
              pageSize,
              total: documents.page.totalElements,
              showSizeChanger: true,
              disabled: locked,
              onChange: (nextPage, nextSize) => {
                if (!locked) onPageChange(nextPage - 1, nextSize);
              },
            }}
          />
        ) : (
          <>
            <div className="sp-kb-doc-cards-wrap">
              {loading && documents.content.length === 0 ? (
                <div style={{padding: 48, textAlign: 'center'}}>
                  <Spin />
                </div>
              ) : documents.content.length === 0 ? (
                <div style={{padding: 48}}>
                  <Empty
                    image={Empty.PRESENTED_IMAGE_SIMPLE}
                    description={t('ai.knowledge-bases.documents.empty', '当前知识库暂无文档，请上传文件或新增 Markdown 文本')}
                  />
                </div>
              ) : (
                <div className="sp-kb-doc-grid">
                  {documents.content.map(doc => (
                    <div key={doc.id} className="sp-kb-doc-card">
                      <div className="sp-kb-doc-card-head">
                        <div className="sp-kb-doc-icon">
                          {doc.sourceType === 'TEXT' ? <FileMarkdownOutlined /> : <FileTextOutlined />}
                        </div>
                        <div style={{minWidth: 0, flex: 1}}>
                          <div
                            className="sp-kb-doc-title"
                            title={doc.name || doc.fileName}
                            onClick={() => onInspect(doc)}
                          >
                            {doc.name || doc.fileName || doc.id}
                          </div>
                          <div className="sp-kb-doc-meta" style={{marginTop: 6}}>
                            <StatusTag
                              tone={documentStatusTone(doc.status)}
                              label={knowledgeDocumentStatusLabel(t, doc.status)}
                            />
                            <Tag style={{margin: 0, fontSize: 11}}>
                              {knowledgeDocumentSourceLabel(t, doc.sourceType)}
                            </Tag>
                          </div>
                        </div>
                      </div>

                      <div className="sp-kb-doc-meta">
                        <span>
                          {t('ai.knowledge-documents.title.chunkCount', '分块数')}: {doc.chunkCount ?? 0}
                        </span>
                        <span>·</span>
                        <span>{formatBytes(doc.fileSize)}</span>
                        {doc.processedAt ? (
                          <>
                            <span>·</span>
                            <span>{formatDateTime(doc.processedAt, locale)}</span>
                          </>
                        ) : null}
                      </div>

                      {doc.errorMessage ? (
                        <Typography.Text type="danger" style={{fontSize: 11.5}}>
                          {knowledgeDocumentErrorLabel(t, doc.errorMessage)}
                        </Typography.Text>
                      ) : null}

                      <div className="sp-kb-doc-card-foot">
                        <Typography.Link style={{fontSize: 12}} onClick={() => onInspect(doc)}>
                          {t('ai.knowledge-bases.button.inspect', '查看分块')}
                        </Typography.Link>
                        <TableActions
                          appearance="row"
                          selectedKeys={[doc.id]}
                          selectedRows={[doc]}
                          buttons={buildRowActions(doc, true)}
                        />
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>

            <div className="sp-kb-card-pager">
              <span>
                {t('ai.knowledge-bases.cardPagerInfo', '第 {page} / {totalPages} 页 · 共 {total} 篇文档', {
                  page: currentPage,
                  totalPages,
                  total: documents.page.totalElements,
                })}
              </span>
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'prevPage',
                    sort: 0,
                    size: 'small',
                    icon: 'LeftOutlined',
                    text: t('common.prevPage', '上一页'),
                    disabled: locked || loading || page <= 0,
                    onClick: () => onPageChange(Math.max(0, page - 1), pageSize),
                  },
                  {
                    key: 'nextPage',
                    sort: 1,
                    size: 'small',
                    icon: 'RightOutlined',
                    text: t('common.nextPage', '下一页'),
                    disabled: locked || loading || currentPage >= totalPages,
                    onClick: () => onPageChange(page + 1, pageSize),
                  },
                ]}
              />
            </div>
          </>
        )}
      </div>
    </section>
  );
};
