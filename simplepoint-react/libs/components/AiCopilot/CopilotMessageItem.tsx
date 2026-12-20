import {
  BulbOutlined,
  CheckOutlined,
  CopyOutlined,
  DownOutlined,
  LinkOutlined,
  RightOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import {RobotOutlined} from '@simplepoint/shared/types/icon';
import {Card, Input, Space, Spin, Tag, Typography} from 'antd';
import React, {useCallback, useState} from 'react';
import SafeMarkdown from '../Portal/SafeMarkdown';
import StatusTag from '../StatusTag';
import TableActions from '../Table/Actions';
import {MessageAttachmentBadges, type UiAttachmentMeta} from './CopilotAttachments';
import type {CitationItem, ClientActionItem, PendingToolActionView, ToolTraceItem} from './types';

export interface UiMessage {
  id: string;
  role: 'USER' | 'ASSISTANT';
  content: string;
  reasoningContent: string;
  modelId?: string | null;
  thinkingEffort?: string | null;
  toolTraces: ToolTraceItem[];
  citations: CitationItem[];
  clientActions: ClientActionItem[];
  pendingAction?: PendingToolActionView | null;
  attachments?: UiAttachmentMeta[];
  streaming?: boolean;
}

const RISK_TONES: Record<string, 'success' | 'warning' | 'error' | 'neutral'> = {
  READ: 'success',
  WRITE: 'warning',
  DESTRUCTIVE: 'error',
  HIGH_RISK: 'error',
};

interface CopilotMessageItemProps {
  msg: UiMessage;
  agentName: string;
  editingActionArgs: Record<string, string>;
  decidingActionId: string | null;
  onChangeActionArgs: (actionId: string, value: string) => void;
  onHitlDecision: (action: PendingToolActionView, decision: 'APPROVE' | 'REJECT') => void;
  onClientAction: (action: ClientActionItem) => void;
  onNavigate?: (path: string) => void;
  t: (key: string, fallback?: string) => string;
}

function ThoughtAccordion({
  reasoning,
  effort,
  streaming,
  t,
}: {
  reasoning: string;
  effort?: string | null;
  streaming?: boolean;
  t: (key: string, fallback?: string) => string;
}) {
  const [expanded, setExpanded] = useState(false);

  return (
    <div className="sp-ag-thought">
      <button type="button" className="sp-ag-thought-toggle" onClick={() => setExpanded(prev => !prev)}>
        <span className="sp-ag-thought-title">
          {streaming ? <span className="sp-ag-thought-pulse" /> : <BulbOutlined />}
          <span>{t('ai.copilot.thinkingSection', '思考过程')}</span>
          {effort ? <Tag style={{margin: 0, fontSize: 11, lineHeight: '16px'}}>{effort}</Tag> : null}
        </span>
        {expanded ? <DownOutlined style={{fontSize: 10}} /> : <RightOutlined style={{fontSize: 10}} />}
      </button>
      {expanded ? <div className="sp-ag-thought-content">{reasoning}</div> : null}
    </div>
  );
}

function ToolStepItem({trace}: {trace: ToolTraceItem}) {
  const [open, setOpen] = useState(false);
  const dotClass =
    trace.status === 'SUCCESS' ? 'success' : trace.status === 'PENDING_CONFIRM' ? 'warning' : 'error';

  return (
    <div className="sp-ag-step-item">
      <button type="button" className="sp-ag-step-header" onClick={() => setOpen(prev => !prev)}>
        <span className="sp-ag-step-left">
          <span className={`sp-ag-step-dot ${dotClass}`} />
          <ThunderboltOutlined style={{color: 'var(--ant-color-primary)', fontSize: 12}} />
          <Typography.Text strong style={{fontSize: 12}}>
            {trace.toolName || trace.toolCode}
          </Typography.Text>
          <StatusTag tone={RISK_TONES[trace.riskLevel] ?? 'neutral'} label={trace.riskLevel} />
        </span>
        <Space size={6}>
          <Typography.Text type="secondary" style={{fontSize: 11}}>
            {trace.durationMillis}ms
          </Typography.Text>
          {open ? <DownOutlined style={{fontSize: 10}} /> : <RightOutlined style={{fontSize: 10}} />}
        </Space>
      </button>
      {open ? (
        <div className="sp-ag-step-detail">
          {trace.argumentsJson ? `Args:\n${trace.argumentsJson}\n\n` : ''}
          {trace.resultPreview ? `Result:\n${trace.resultPreview}` : trace.status}
        </div>
      ) : null}
    </div>
  );
}

export const CopilotMessageItem: React.FC<CopilotMessageItemProps> = ({
  msg,
  agentName,
  editingActionArgs,
  decidingActionId,
  onChangeActionArgs,
  onHitlDecision,
  onClientAction,
  onNavigate,
  t,
}) => {
  const [copied, setCopied] = useState(false);

  const handleCopyReply = useCallback(async () => {
    if (!msg.content) return;
    try {
      await navigator.clipboard.writeText(msg.content);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1600);
    } catch {
      // Ignore clipboard failures gracefully.
    }
  }, [msg.content]);

  if (msg.role === 'USER') {
    return (
      <div className="sp-ag-msg-row-user">
        <div className="sp-ag-msg-user-stack">
          <MessageAttachmentBadges attachments={msg.attachments} />
          {msg.content ? <div className="sp-ag-msg-user-bubble">{msg.content}</div> : null}
        </div>
      </div>
    );
  }

  return (
    <div className="sp-ag-msg-row-assistant">
      <div className="sp-ag-asst-avatar" aria-hidden="true">
        <RobotOutlined />
      </div>
      <div className="sp-ag-asst-body">
        <div className="sp-ag-asst-meta">
          <span className="sp-ag-asst-name">{agentName}</span>
          {msg.thinkingEffort && msg.thinkingEffort !== 'NONE' ? (
            <span>· {msg.thinkingEffort}</span>
          ) : null}
        </div>

        {msg.reasoningContent ? (
          <ThoughtAccordion
            reasoning={msg.reasoningContent}
            effort={msg.thinkingEffort}
            streaming={msg.streaming && !msg.content}
            t={t}
          />
        ) : null}

        {msg.toolTraces.length > 0 ? (
          <div className="sp-ag-steps">
            {msg.toolTraces.map((trace, i) => (
              <ToolStepItem key={`${trace.toolCode}-${i}`} trace={trace} />
            ))}
          </div>
        ) : null}

        <div className="sp-ag-asst-markdown">
          {msg.content ? (
            <SafeMarkdown content={msg.content} onNavigate={onNavigate} />
          ) : msg.streaming ? (
            <div className="sp-ag-streaming-dots">
              <Spin size="small" />
              <span>{t('ai.copilot.thinkingStreaming', '正在思考并生成回复...')}</span>
            </div>
          ) : null}
        </div>

        {msg.pendingAction && msg.pendingAction.status === 'PENDING' ? (
          <Card
            size="small"
            style={{borderRadius: 12, borderColor: 'var(--ant-color-warning-border)'}}
            title={
              <Space size={6}>
                <StatusTag tone="warning" label={t('ai.copilot.hitlTitle', '需要您确认工具写操作')} />
                <Typography.Text strong>{msg.pendingAction.toolName}</Typography.Text>
              </Space>
            }
          >
            <Space orientation="vertical" size={8} style={{width: '100%'}}>
              <Input.TextArea
                rows={4}
                style={{fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', fontSize: 12}}
                value={editingActionArgs[msg.pendingAction.id] ?? msg.pendingAction.argumentsJson}
                onChange={e => onChangeActionArgs(msg.pendingAction!.id, e.target.value)}
              />
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'approve',
                    sort: 0,
                    type: 'primary',
                    icon: 'CheckOutlined',
                    loading: decidingActionId === msg.pendingAction.id,
                    text: t('ai.copilot.hitlApprove', '确认执行'),
                    onClick: () => onHitlDecision(msg.pendingAction!, 'APPROVE'),
                  },
                  {
                    key: 'reject',
                    sort: 1,
                    danger: true,
                    icon: 'CloseOutlined',
                    disabled: decidingActionId === msg.pendingAction.id,
                    text: t('ai.copilot.hitlReject', '取消拒绝'),
                    onClick: () => onHitlDecision(msg.pendingAction!, 'REJECT'),
                  },
                ]}
              />
            </Space>
          </Card>
        ) : null}

        {msg.clientActions.length > 0 ? (
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={msg.clientActions.map((act, idx) => ({
              key: `client-${idx}`,
              sort: idx,
              size: 'small',
              type: 'primary',
              icon: 'ThunderboltOutlined',
              text: act.label,
              onClick: () => onClientAction(act),
            }))}
          />
        ) : null}

        {msg.citations.length > 0 ? (
          <div className="sp-ag-citations">
            <Typography.Text type="secondary" style={{fontSize: 11.5}}>
              {t('ai.copilot.citationsSection', '参考来源')}:
            </Typography.Text>
            {msg.citations.map((cit, idx) => (
              <span
                key={idx}
                className={`sp-ag-citation-chip${cit.linkUrl && onNavigate ? ' clickable' : ''}`}
                onClick={() => cit.linkUrl && onNavigate?.(cit.linkUrl)}
              >
                <LinkOutlined style={{fontSize: 11}} />
                <span>{cit.title}</span>
              </span>
            ))}
          </div>
        ) : null}

        {!msg.streaming && msg.content ? (
          <div className="sp-ag-msg-footer">
            <button type="button" className="sp-ag-msg-copy-btn" onClick={() => void handleCopyReply()}>
              {copied ? <CheckOutlined /> : <CopyOutlined />}
              <span>{copied ? t('common.copied', '已复制') : t('common.copy', '复制')}</span>
            </button>
          </div>
        ) : null}
      </div>
    </div>
  );
};
