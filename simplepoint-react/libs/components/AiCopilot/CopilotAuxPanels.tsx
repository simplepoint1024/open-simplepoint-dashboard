import React, {useCallback, useEffect, useState} from 'react';
import {App as AntdApp, Empty, Input, List, Space, Tag, Typography} from 'antd';
import ResourceDrawer from '../ResourceDrawer';
import TableActions from '../Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {
  deleteConversation,
  deleteUserMemory,
  fetchMyConversations,
  fetchUserMemories,
  saveUserMemory,
} from './api';
import type {ConversationSummaryView, UserMemoryView} from './types';

interface HistoryDrawerProps {
  open: boolean;
  activeConversationId?: string | null;
  onClose: () => void;
  onSelect: (conversationId: string) => void;
  onDeleted: (conversationId: string) => void;
  t: (key: string, fallback?: string) => string;
}

export const CopilotHistoryDrawer: React.FC<HistoryDrawerProps> = ({
  open,
  activeConversationId,
  onClose,
  onSelect,
  onDeleted,
  t,
}) => {
  const {message} = AntdApp.useApp();
  const [items, setItems] = useState<ConversationSummaryView[]>([]);
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const page = await fetchMyConversations(0, 30);
      setItems(page?.content ?? []);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (open) void load();
  }, [open, load]);

  const handleRemove = async (id: string) => {
    await deleteConversation(id);
    message.success(t('ai.copilot.deleted', '会话已删除'));
    setItems(prev => prev.filter(item => item.id !== id));
    onDeleted(id);
  };

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={420}
      title={t('ai.copilot.history', '历史会话')}
      onClose={onClose}
    >
      <List
        loading={loading}
        dataSource={items}
        locale={{emptyText: <Empty description={t('ai.copilot.historyEmpty', '暂无历史会话')} />}}
        renderItem={item => (
          <List.Item
            style={{
              cursor: 'pointer',
              padding: '10px 12px',
              borderRadius: 6,
              background: item.id === activeConversationId ? 'var(--ant-color-primary-bg, #e6f4ff)' : undefined,
            }}
            onClick={() => {
              onSelect(item.id);
              onClose();
            }}
            actions={[
              <TableActions
                key="del"
                appearance="row"
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'delete',
                    sort: 0,
                    icon: 'DeleteOutlined',
                    danger: true,
                    text: t('table.button.delete', '删除'),
                    onClick: () => void handleRemove(item.id),
                  },
                ]}
              />,
            ]}
          >
            <List.Item.Meta
              title={
                <Space size={6} wrap>
                  <Typography.Text strong ellipsis style={{maxWidth: 210}}>
                    {item.title}
                  </Typography.Text>
                  <Tag color="blue">{item.agentName}</Tag>
                </Space>
              }
              description={
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {formatDateTime(item.lastMessageAt)} · {item.messageCount} {t('ai.conversations.field.messageCount', '消息数')}
                </Typography.Text>
              }
            />
          </List.Item>
        )}
      />
    </ResourceDrawer>
  );
};

interface MemoryDrawerProps {
  open: boolean;
  onClose: () => void;
  t: (key: string, fallback?: string) => string;
}

export const CopilotMemoryDrawer: React.FC<MemoryDrawerProps> = ({open, onClose, t}) => {
  const {message} = AntdApp.useApp();
  const [memories, setMemories] = useState<UserMemoryView[]>([]);
  const [loading, setLoading] = useState(false);
  const [memoryKey, setMemoryKey] = useState('');
  const [memoryValue, setMemoryValue] = useState('');
  const [saving, setSaving] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setMemories(await fetchUserMemories());
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (open) void load();
  }, [open, load]);

  const handleAdd = async () => {
    if (!memoryKey.trim() || !memoryValue.trim()) return;
    setSaving(true);
    try {
      await saveUserMemory(memoryKey.trim(), memoryValue.trim());
      setMemoryKey('');
      setMemoryValue('');
      message.success(t('ai.copilot.memorySaved', '个人记忆已保存'));
      await load();
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async (id: string) => {
    await deleteUserMemory(id);
    setMemories(prev => prev.filter(m => m.id !== id));
  };

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={440}
      title={t('ai.copilot.memories', '个人记忆')}
      onClose={onClose}
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        <Input
          placeholder={t('ai.copilot.memoryKey', '记忆项（例如：常用输出格式、负责部门）')}
          value={memoryKey}
          onChange={e => setMemoryKey(e.target.value)}
        />
        <Input.TextArea
          rows={2}
          placeholder={t('ai.copilot.memoryValue', '记忆内容（例如：报表汇总默认使用表格并附风险提示）')}
          value={memoryValue}
          onChange={e => setMemoryValue(e.target.value)}
        />
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'saveMemory',
              sort: 0,
              type: 'primary',
              icon: 'PlusOutlined',
              loading: saving,
              disabled: !memoryKey.trim() || !memoryValue.trim(),
              text: t('ai.copilot.memorySave', '添加记忆'),
              onClick: () => void handleAdd(),
            },
          ]}
        />
        <List
          loading={loading}
          dataSource={memories}
          locale={{emptyText: <Empty description={t('ai.copilot.memoryEmpty', '暂无保存的个人记忆')} />}}
          renderItem={item => (
            <List.Item
              actions={[
                <TableActions
                  key="del"
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'delete',
                      sort: 0,
                      icon: 'DeleteOutlined',
                      danger: true,
                      text: t('table.button.delete', '删除'),
                      onClick: () => void handleDelete(item.id),
                    },
                  ]}
                />,
              ]}
            >
              <List.Item.Meta
                title={<Typography.Text strong>{item.memoryKey}</Typography.Text>}
                description={<Typography.Text>{item.memoryValue}</Typography.Text>}
              />
            </List.Item>
          )}
        />
      </Space>
    </ResourceDrawer>
  );
};
