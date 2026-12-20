import SafeMarkdown from '@simplepoint/components/Portal/SafeMarkdown';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {get} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {normalizePage, type Page, type RawPage} from '@simplepoint/shared/types/request';
import {Alert, Descriptions, Empty, Space, Spin, Tabs, Tag, Typography} from 'antd';
import React, {useCallback, useEffect, useState} from 'react';
import {
  knowledgeDocumentErrorLabel,
  knowledgeDocumentSourceLabel,
  knowledgeDocumentStatusLabel,
} from './labels';
import {
  documentStatusTone,
  formatBytes,
  type KnowledgeChunkView,
  type KnowledgeDocument,
  type KnowledgeDocumentDetail,
} from './types';

interface KnowledgeInspectDrawerProps {
  open: boolean;
  baseUrl: string;
  knowledgeBaseId: string | null;
  document: KnowledgeDocument | null;
  onEditText: (detail: KnowledgeDocumentDetail) => void;
  onClose: () => void;
}

export const KnowledgeInspectDrawer: React.FC<KnowledgeInspectDrawerProps> = ({
  open,
  baseUrl,
  knowledgeBaseId,
  document,
  onEditText,
  onClose,
}) => {
  const {t, locale} = useI18n();
  const [activeTab, setActiveTab] = useState<'chunks' | 'content'>('chunks');
  const [detail, setDetail] = useState<KnowledgeDocumentDetail | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');

  const [chunkPage, setChunkPage] = useState(0);
  const [chunks, setChunks] = useState<Page<KnowledgeChunkView>>({
    content: [],
    page: {number: 0, size: 20, totalElements: 0, totalPages: 0},
  });
  const [chunksLoading, setChunksLoading] = useState(false);

  const loadDetail = useCallback(
    async (kbId: string, docId: string, signal?: AbortSignal) => {
      setDetailLoading(true);
      setDetailError('');
      try {
        const res = await get<KnowledgeDocumentDetail>(
          `${baseUrl}/${encodeURIComponent(kbId)}/documents/${encodeURIComponent(docId)}`,
          undefined,
          {signal, notifyOnError: false},
        );
        if (!signal?.aborted) setDetail(res);
      } catch {
        if (!signal?.aborted) setDetailError(t('ai.knowledge-bases.error.loadDetail', '加载文档详情失败'));
      } finally {
        if (!signal?.aborted) setDetailLoading(false);
      }
    },
    [baseUrl, t],
  );

  const loadChunks = useCallback(
    async (kbId: string, docId: string, pageNum: number, signal?: AbortSignal) => {
      setChunksLoading(true);
      try {
        const raw = await get<RawPage<KnowledgeChunkView>>(
          `${baseUrl}/${encodeURIComponent(kbId)}/documents/${encodeURIComponent(docId)}/chunks`,
          {page: pageNum, size: 20},
          {signal, notifyOnError: false},
        );
        if (!signal?.aborted) setChunks(normalizePage(raw));
      } catch {
        if (!signal?.aborted) {
          setChunks({content: [], page: {number: 0, size: 20, totalElements: 0, totalPages: 0}});
        }
      } finally {
        if (!signal?.aborted) setChunksLoading(false);
      }
    },
    [baseUrl],
  );

  useEffect(() => {
    if (!open || !knowledgeBaseId || !document?.id) return;
    setActiveTab('chunks');
    setChunkPage(0);
    setDetail(null);
    const ctrl = new AbortController();
    void loadDetail(knowledgeBaseId, document.id, ctrl.signal);
    void loadChunks(knowledgeBaseId, document.id, 0, ctrl.signal);
    return () => ctrl.abort();
  }, [open, knowledgeBaseId, document?.id, loadDetail, loadChunks]);

  const handleChunkPage = (nextPage: number) => {
    if (!knowledgeBaseId || !document?.id) return;
    setChunkPage(nextPage);
    void loadChunks(knowledgeBaseId, document.id, nextPage);
  };

  const totalChunkPages = Math.max(1, chunks.page.totalPages || 1);

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={880}
      minWidth={520}
      title={document?.name || document?.fileName || t('ai.knowledge-bases.inspectTitle', '文档详情与分块')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('common.close', '关闭'), onClick: onClose},
            ...(detail?.sourceType === 'TEXT'
              ? [
                  {
                    key: 'edit',
                    sort: 1,
                    type: 'primary' as const,
                    icon: 'EditOutlined',
                    text: t('ai.knowledge-bases.button.editText', '编辑文本内容'),
                    onClick: () => {
                      if (detail) onEditText(detail);
                    },
                  },
                ]
              : []),
          ]}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        {detailError ? <Alert type="error" showIcon title={detailError} /> : null}
        {detail ? (
          <Descriptions size="small" column={3} bordered>
            <Descriptions.Item label={t('ai.knowledge-documents.title.sourceType', '来源')}>
              {knowledgeDocumentSourceLabel(t, detail.sourceType)}
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.knowledge-documents.title.status', '状态')}>
              <StatusTag
                tone={documentStatusTone(detail.status)}
                label={knowledgeDocumentStatusLabel(t, detail.status)}
              />
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.knowledge-documents.title.chunkCount', '分块数')}>
              {detail.chunkCount ?? 0}
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.knowledge-documents.title.fileSize', '大小')}>
              {formatBytes(detail.fileSize)}
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.knowledge-documents.title.processedAt', '索引时间')} span={2}>
              {detail.processedAt ? formatDateTime(detail.processedAt, locale) : '—'}
            </Descriptions.Item>
          </Descriptions>
        ) : null}

        {detail?.errorMessage ? (
          <Alert type="warning" showIcon title={knowledgeDocumentErrorLabel(t, detail.errorMessage)} />
        ) : null}

        <Tabs
          activeKey={activeTab}
          onChange={key => setActiveTab(key as 'chunks' | 'content')}
          items={[
            {
              key: 'chunks',
              label: `${t('ai.knowledge-bases.tab.chunks', '索引分块')} (${chunks.page.totalElements})`,
              children: (
                <Spin spinning={chunksLoading}>
                  {chunks.content.length === 0 ? (
                    <Empty
                      image={Empty.PRESENTED_IMAGE_SIMPLE}
                      description={t('ai.knowledge-bases.chunksEmpty', '当前文档暂无可用分块')}
                    />
                  ) : (
                    <Space orientation="vertical" size={10} style={{width: '100%'}}>
                      {chunks.content.map(chunk => (
                        <div key={chunk.id} className="sp-kb-chunk-card">
                          <div className="sp-kb-chunk-head">
                            <Space size={6}>
                              <Tag color="blue" style={{margin: 0}}>
                                #{chunk.chunkIndex + 1}
                              </Tag>
                              <Typography.Text type="secondary" style={{fontSize: 12}}>
                                {chunk.characterCount} {t('markdown.editor.chars', '字')}
                              </Typography.Text>
                            </Space>
                            <Tag color={chunk.embeddingDimensions ? 'purple' : 'cyan'} style={{margin: 0}}>
                              {chunk.embeddingDimensions
                                ? `Vector ${chunk.embeddingDimensions}d`
                                : t('ai.knowledge-bases.mode.KEYWORD', '关键词索引')}
                            </Tag>
                          </div>
                          <SafeMarkdown content={chunk.content} compact />
                        </div>
                      ))}

                      {totalChunkPages > 1 ? (
                        <div className="sp-kb-card-pager">
                          <span>
                            {chunkPage + 1} / {totalChunkPages} ({chunks.page.totalElements})
                          </span>
                          <TableActions
                            selectedKeys={[]}
                            selectedRows={[]}
                            buttons={[
                              {
                                key: 'prev',
                                sort: 0,
                                size: 'small',
                                icon: 'LeftOutlined',
                                text: t('common.prevPage', '上一页'),
                                disabled: chunkPage <= 0 || chunksLoading,
                                onClick: () => handleChunkPage(Math.max(0, chunkPage - 1)),
                              },
                              {
                                key: 'next',
                                sort: 1,
                                size: 'small',
                                icon: 'RightOutlined',
                                text: t('common.nextPage', '下一页'),
                                disabled: chunkPage + 1 >= totalChunkPages || chunksLoading,
                                onClick: () => handleChunkPage(chunkPage + 1),
                              },
                            ]}
                          />
                        </div>
                      ) : null}
                    </Space>
                  )}
                </Spin>
              ),
            },
            {
              key: 'content',
              label: t('ai.knowledge-bases.tab.content', '全文预览'),
              children: (
                <Spin spinning={detailLoading}>
                  {detail?.extractedText ? (
                    <div
                      style={{
                        padding: 14,
                        borderRadius: 10,
                        border: '1px solid var(--ant-color-border-secondary)',
                      }}
                    >
                      <SafeMarkdown content={detail.extractedText} />
                    </div>
                  ) : (
                    <Empty
                      image={Empty.PRESENTED_IMAGE_SIMPLE}
                      description={t('ai.knowledge-bases.contentEmpty', '文档尚未提取出可预览文本')}
                    />
                  )}
                </Spin>
              ),
            },
          ]}
        />
      </Space>
    </ResourceDrawer>
  );
};
