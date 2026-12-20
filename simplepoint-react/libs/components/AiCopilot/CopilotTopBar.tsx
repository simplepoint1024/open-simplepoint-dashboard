import {
  BookOutlined,
  ExpandOutlined,
  HistoryOutlined,
  MenuUnfoldOutlined,
  PlusOutlined,
} from '@ant-design/icons';
import {RobotOutlined} from '@simplepoint/shared/types/icon';
import {Tooltip} from 'antd';
import React from 'react';

export interface CopilotTopBarProps {
  surface: 'COPILOT' | 'PORTAL' | 'FULL';
  sidebarOpen: boolean;
  agentDisplayName: string;
  conversationTitle: string;
  onOpenSidebar: () => void;
  onNewChat: () => void;
  onOpenHistory: () => void;
  onOpenMemory: () => void;
  onOpenFullPage?: () => void;
  t: (key: string, fallback?: string) => string;
}

export const CopilotTopBar: React.FC<CopilotTopBarProps> = ({
  surface,
  sidebarOpen,
  agentDisplayName,
  conversationTitle,
  onOpenSidebar,
  onNewChat,
  onOpenHistory,
  onOpenMemory,
  onOpenFullPage,
  t,
}) => (
  <div className="sp-ag-topbar">
    <div className="sp-ag-topbar-left">
      {surface === 'FULL' && !sidebarOpen ? (
        <Tooltip title={t('ai.copilot.history', '历史会话')}>
          <button
            type="button"
            className="sp-ag-icon-btn"
            aria-label={t('ai.copilot.history', '历史会话')}
            onClick={onOpenSidebar}
          >
            <MenuUnfoldOutlined />
          </button>
        </Tooltip>
      ) : null}
      <span className="sp-ag-agent-pill">
        <RobotOutlined />
        <span>{agentDisplayName}</span>
      </span>
      {conversationTitle ? <span className="sp-ag-topbar-title">{conversationTitle}</span> : null}
    </div>

    <div className="sp-ag-topbar-right">
      <Tooltip title={t('ai.copilot.newChat', '新对话')}>
        <button
          type="button"
          className="sp-ag-icon-btn"
          aria-label={t('ai.copilot.newChat', '新对话')}
          onClick={onNewChat}
        >
          <PlusOutlined />
        </button>
      </Tooltip>
      {surface !== 'FULL' ? (
        <Tooltip title={t('ai.copilot.history', '历史会话')}>
          <button
            type="button"
            className="sp-ag-icon-btn"
            aria-label={t('ai.copilot.history', '历史会话')}
            onClick={onOpenHistory}
          >
            <HistoryOutlined />
          </button>
        </Tooltip>
      ) : null}
      <Tooltip title={t('ai.copilot.memories', '个人记忆')}>
        <button
          type="button"
          className="sp-ag-icon-btn"
          aria-label={t('ai.copilot.memories', '个人记忆')}
          onClick={onOpenMemory}
        >
          <BookOutlined />
        </button>
      </Tooltip>
      {onOpenFullPage ? (
        <Tooltip title={t('ai.copilot.openFullPage', '在全屏工作台打开')}>
          <button
            type="button"
            className="sp-ag-icon-btn"
            aria-label={t('ai.copilot.openFullPage', '在全屏工作台打开')}
            onClick={onOpenFullPage}
          >
            <ExpandOutlined />
          </button>
        </Tooltip>
      ) : null}
    </div>
  </div>
);
