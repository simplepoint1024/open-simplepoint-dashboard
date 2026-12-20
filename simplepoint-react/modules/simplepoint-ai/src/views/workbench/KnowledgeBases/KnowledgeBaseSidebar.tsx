import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DatabaseOutlined, FileTextOutlined, SearchOutlined} from '@simplepoint/shared/types/icon';
import {Empty, Input, Spin, Tag} from 'antd';
import React, {useEffect, useRef} from 'react';
import {knowledgeRetrievalModeLabel} from './labels';
import type {KnowledgeBaseRow} from './types';

interface KnowledgeBaseSidebarProps {
  items: KnowledgeBaseRow[];
  totalElements: number;
  selectedId: string | null;
  keyword: string;
  loading: boolean;
  loadingMore: boolean;
  hasMore: boolean;
  canCreate: boolean;
  canEdit: boolean;
  canDelete: boolean;
  canRetrieve: boolean;
  locked: boolean;
  onKeywordChange: (value: string) => void;
  onSelect: (kb: KnowledgeBaseRow) => void;
  onLoadMore: () => void;
  onRefresh: () => void;
  onCreate: () => void;
  onEdit: (kb: KnowledgeBaseRow) => void;
  onRetrieve: (kb: KnowledgeBaseRow) => void;
  onDelete: (kb: KnowledgeBaseRow) => void;
}

export const KnowledgeBaseSidebar: React.FC<KnowledgeBaseSidebarProps> = ({
  items,
  totalElements,
  selectedId,
  keyword,
  loading,
  loadingMore,
  hasMore,
  canCreate,
  canEdit,
  canDelete,
  canRetrieve,
  locked,
  onKeywordChange,
  onSelect,
  onLoadMore,
  onRefresh,
  onCreate,
  onEdit,
  onRetrieve,
  onDelete,
}) => {
  const {t} = useI18n();
  const listRef = useRef<HTMLDivElement | null>(null);
  const sentinelRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const root = listRef.current;
    const target = sentinelRef.current;
    if (!root || !target || !hasMore || loading || loadingMore) return;
    const observer = new IntersectionObserver(
      entries => {
        if (entries.some(entry => entry.isIntersecting)) {
          onLoadMore();
        }
      },
      {root, rootMargin: '120px', threshold: 0.01},
    );
    observer.observe(target);
    return () => observer.disconnect();
  }, [hasMore, loading, loadingMore, onLoadMore, items.length]);

  return (
    <aside className="sp-kb-sidebar" aria-label={t('ai.knowledge-bases.entity.title', '知识库列表')}>
      <div className="sp-kb-sidebar-top">
        <Input
          allowClear
          size="small"
          prefix={<SearchOutlined style={{color: 'var(--ant-color-text-tertiary)'}} />}
          placeholder={t('ai.knowledge-bases.searchPlaceholder', '搜索知识库名称...')}
          value={keyword}
          onChange={e => onKeywordChange(e.target.value)}
        />
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            ...(canCreate
              ? [
                  {
                    key: 'createKb',
                    sort: 0,
                    type: 'primary' as const,
                    size: 'small' as const,
                    icon: 'PlusOutlined',
                    iconOnly: true,
                    text: t('ai.knowledge-bases.button.create', '新建知识库'),
                    title: t('ai.knowledge-bases.button.create', '新建知识库'),
                    disabled: locked,
                    onClick: onCreate,
                  },
                ]
              : []),
            {
              key: 'refreshKb',
              sort: 1,
              size: 'small',
              icon: 'ReloadOutlined',
              iconOnly: true,
              text: t('table.refresh', '刷新'),
              title: t('table.refresh', '刷新'),
              disabled: loading || locked,
              onClick: onRefresh,
            },
          ]}
        />
      </div>

      <div ref={listRef} className="sp-kb-sidebar-list">
        {loading && items.length === 0 ? (
          <div style={{padding: 36, textAlign: 'center'}}>
            <Spin />
          </div>
        ) : items.length === 0 ? (
          <div style={{padding: '40px 12px'}}>
            <Empty
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              description={t('ai.knowledge-bases.empty', '暂无知识库')}
            />
          </div>
        ) : (
          <>
            {items.map(kb => {
              const active = kb.id === selectedId;
              const modeColor =
                kb.retrievalMode === 'HYBRID'
                  ? 'blue'
                  : kb.retrievalMode === 'VECTOR'
                    ? 'purple'
                    : 'cyan';
              return (
                <div
                  key={kb.id}
                  role="button"
                  tabIndex={0}
                  className={`sp-kb-card${active ? ' active' : ''}`}
                  onClick={() => onSelect(kb)}
                  onKeyDown={e => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      onSelect(kb);
                    }
                  }}
                >
                  <div className="sp-kb-card-head">
                    <span className="sp-kb-card-title">{kb.name || kb.code || kb.id}</span>
                    <StatusTag
                      tone={kb.enabled ? 'success' : 'neutral'}
                      label={kb.enabled ? t('ai.common.enabled', '已启用') : t('ai.common.disabled', '已禁用')}
                    />
                  </div>

                  <div className="sp-kb-card-badges">
                    {kb.code ? (
                      <span className="sp-kb-card-code" title={kb.code}>
                        {kb.code}
                      </span>
                    ) : null}
                    <Tag color={modeColor} style={{margin: 0, fontSize: 11, lineHeight: '18px'}}>
                      {knowledgeRetrievalModeLabel(t, kb.retrievalMode)}
                    </Tag>
                  </div>

                  {kb.description ? <div className="sp-kb-card-desc">{kb.description}</div> : null}

                  <div
                    className="sp-kb-card-foot"
                    onClick={e => e.stopPropagation()}
                    onKeyDown={e => e.stopPropagation()}
                  >
                    <div className="sp-kb-card-stats">
                      <span>
                        <FileTextOutlined style={{marginRight: 3}} />
                        {kb.documentCount ?? 0}
                      </span>
                      <span>
                        <DatabaseOutlined style={{marginRight: 3}} />
                        {kb.chunkCount ?? 0}
                      </span>
                    </div>

                    <div className="sp-kb-card-actions">
                      <TableActions
                        appearance="row"
                        selectedKeys={[kb.id]}
                        selectedRows={[kb]}
                        buttons={[
                          ...(canRetrieve
                            ? [
                                {
                                  key: 'retrieve',
                                  sort: 0,
                                  size: 'small' as const,
                                  icon: 'SearchOutlined',
                                  iconOnly: true,
                                  text: t('ai.knowledge-bases.button.retrieve', '检索测试'),
                                  title: t('ai.knowledge-bases.button.retrieve', '检索测试'),
                                  disabled: locked || !kb.enabled,
                                  onClick: () => onRetrieve(kb),
                                },
                              ]
                            : []),
                          ...(canEdit
                            ? [
                                {
                                  key: 'edit',
                                  sort: 1,
                                  size: 'small' as const,
                                  icon: 'EditOutlined',
                                  iconOnly: true,
                                  text: t('table.button.edit', '编辑'),
                                  title: t('table.button.edit', '编辑'),
                                  disabled: locked,
                                  onClick: () => onEdit(kb),
                                },
                              ]
                            : []),
                          ...(canDelete
                            ? [
                                {
                                  key: 'delete',
                                  sort: 2,
                                  size: 'small' as const,
                                  icon: 'DeleteOutlined',
                                  iconOnly: true,
                                  danger: true,
                                  text: t('table.button.delete', '删除'),
                                  title: t('table.button.delete', '删除'),
                                  disabled: locked,
                                  onClick: () => onDelete(kb),
                                },
                              ]
                            : []),
                        ]}
                      />
                    </div>
                  </div>
                </div>
              );
            })}

            <div ref={sentinelRef} className="sp-kb-scroll-sentinel">
              {loadingMore ? (
                <Spin size="small" />
              ) : hasMore ? (
                <span>{t('ai.knowledge-bases.scrollMore', '向下滚动加载更多...')}</span>
              ) : (
                <span>
                  {t('ai.knowledge-bases.loadedAll', '已加载全部 {count} 个知识库', {
                    count: totalElements || items.length,
                  })}
                </span>
              )}
            </div>
          </>
        )}
      </div>
    </aside>
  );
};
