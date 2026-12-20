import {
  BookOutlined,
  DeleteOutlined,
  MenuFoldOutlined,
  PlusOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import {App as AntdApp, Empty, Input, Spin, Tooltip} from 'antd';
import React, {useCallback, useEffect, useMemo, useState} from 'react';
import {deleteConversation, fetchMyConversations} from './api';
import type {ConversationSummaryView} from './types';

interface CopilotSidebarProps {
  activeConversationId: string | null;
  refreshToken: number;
  resetKey?: string;
  onNewChat: () => void;
  onSelectConversation: (conversationId: string) => void;
  onDeletedConversation: (conversationId: string) => void;
  onOpenMemories: () => void;
  onCollapse: () => void;
  t: (key: string, fallback?: string) => string;
}

interface ThreadGroup {
  key: string;
  label: string;
  items: ConversationSummaryView[];
}

function groupThreadsByRecency(
  items: ConversationSummaryView[],
  t: (key: string, fallback?: string) => string,
): ThreadGroup[] {
  const now = new Date();
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const sevenDaysAgo = startOfToday - 6 * 24 * 60 * 60 * 1000;

  const today: ConversationSummaryView[] = [];
  const week: ConversationSummaryView[] = [];
  const older: ConversationSummaryView[] = [];

  for (const item of items) {
    const ts = item.lastMessageAt ? Date.parse(item.lastMessageAt) : 0;
    if (ts >= startOfToday) {
      today.push(item);
    } else if (ts >= sevenDaysAgo) {
      week.push(item);
    } else {
      older.push(item);
    }
  }

  const groups: ThreadGroup[] = [];
  if (today.length > 0) groups.push({key: 'today', label: t('ai.copilot.groupToday', '今天'), items: today});
  if (week.length > 0) groups.push({key: 'week', label: t('ai.copilot.groupWeek', '最近 7 天'), items: week});
  if (older.length > 0) groups.push({key: 'older', label: t('ai.copilot.groupOlder', '更早'), items: older});
  return groups;
}

export const CopilotSidebar: React.FC<CopilotSidebarProps> = ({
  activeConversationId,
  refreshToken,
  resetKey,
  onNewChat,
  onSelectConversation,
  onDeletedConversation,
  onOpenMemories,
  onCollapse,
  t,
}) => {
  const {message} = AntdApp.useApp();
  const [items, setItems] = useState<ConversationSummaryView[]>([]);
  const [loading, setLoading] = useState(false);
  const [keyword, setKeyword] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const page = await fetchMyConversations(0, 50);
      setItems(page?.content ?? []);
    } catch {
      // Degrade gracefully when offline or unauthorized.
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load, refreshToken, resetKey]);

  const filtered = useMemo(() => {
    const q = keyword.trim().toLowerCase();
    if (!q) return items;
    return items.filter(
      item =>
        (item.title ?? '').toLowerCase().includes(q) ||
        (item.agentName ?? '').toLowerCase().includes(q),
    );
  }, [items, keyword]);

  const groups = useMemo(() => groupThreadsByRecency(filtered, t), [filtered, t]);

  const handleRemove = async (e: React.MouseEvent, id: string) => {
    e.stopPropagation();
    try {
      await deleteConversation(id);
      setItems(prev => prev.filter(item => item.id !== id));
      onDeletedConversation(id);
      message.success(t('ai.copilot.deleted', '会话已删除'));
    } catch {
      message.error(t('common.deleteFailed', '删除失败'));
    }
  };

  return (
    <aside className="sp-ag-sidebar" aria-label={t('ai.copilot.history', '历史会话')}>
      <div className="sp-ag-sidebar-header">
        <button type="button" className="sp-ag-new-btn" onClick={onNewChat}>
          <PlusOutlined />
          <span>{t('ai.copilot.newChat', '新对话')}</span>
        </button>
        <Tooltip title={t('nav.collapse', '收起')}>
          <button
            type="button"
            className="sp-ag-icon-btn"
            aria-label={t('nav.collapse', '收起')}
            onClick={onCollapse}
          >
            <MenuFoldOutlined />
          </button>
        </Tooltip>
      </div>

      <div className="sp-ag-sidebar-search">
        <Input
          size="small"
          allowClear
          prefix={<SearchOutlined style={{color: 'var(--ant-color-text-tertiary)'}} />}
          placeholder={t('ai.copilot.searchHistory', '搜索会话...')}
          value={keyword}
          onChange={e => setKeyword(e.target.value)}
        />
      </div>

      <div className="sp-ag-thread-list">
        {loading && items.length === 0 ? (
          <div style={{padding: 24, textAlign: 'center'}}>
            <Spin size="small" />
          </div>
        ) : groups.length === 0 ? (
          <div style={{padding: '28px 8px'}}>
            <Empty
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              description={t('ai.copilot.historyEmpty', '暂无历史会话')}
            />
          </div>
        ) : (
          groups.map(group => (
            <div key={group.key}>
              <div className="sp-ag-thread-group-label">{group.label}</div>
              {group.items.map(item => (
                <div
                  key={item.id}
                  role="button"
                  tabIndex={0}
                  className={`sp-ag-thread-item${item.id === activeConversationId ? ' active' : ''}`}
                  onClick={() => onSelectConversation(item.id)}
                  onKeyDown={e => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      onSelectConversation(item.id);
                    }
                  }}
                >
                  <div className="sp-ag-thread-item-main">
                    <div className="sp-ag-thread-title" title={item.title}>
                      {item.title || t('ai.copilot.untitled', '新对话')}
                    </div>
                    <div className="sp-ag-thread-meta">
                      <span>{item.agentName}</span>
                      <span>·</span>
                      <span>
                        {item.messageCount} {t('ai.conversations.field.messageCount', '消息')}
                      </span>
                    </div>
                  </div>
                  <button
                    type="button"
                    className="sp-ag-thread-del"
                    aria-label={t('table.button.delete', '删除')}
                    title={t('table.button.delete', '删除')}
                    onClick={e => void handleRemove(e, item.id)}
                  >
                    <DeleteOutlined />
                  </button>
                </div>
              ))}
            </div>
          ))
        )}
      </div>

      <div className="sp-ag-sidebar-footer">
        <button type="button" className="sp-ag-sidebar-footer-btn" onClick={onOpenMemories}>
          <BookOutlined />
          <span>{t('ai.copilot.memories', '个人记忆')}</span>
        </button>
        <span style={{fontSize: 11, color: 'var(--ant-color-text-tertiary)'}}>{items.length}</span>
      </div>
    </aside>
  );
};
