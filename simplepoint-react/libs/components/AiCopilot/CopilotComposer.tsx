import {ArrowUpOutlined, PaperClipOutlined, StopOutlined} from '@ant-design/icons';
import {Input, Select, Tag, Tooltip} from 'antd';
import React, {useRef, useState} from 'react';
import {
  CHAT_ATTACHMENT_ACCEPT,
  MAX_CHAT_ATTACHMENTS,
  type PendingAttachment,
  PendingAttachmentStrip,
} from './CopilotAttachments';
import type {AgentModelOption, AgentView, RegisteredPageAiContext} from './types';

function thinkingEffortLabel(t: (key: string, fallback?: string) => string, code: string): string {
  switch (code) {
    case 'NONE':
      return t('ai.agents.thinking.NONE', '关闭思考');
    case 'LOW':
      return t('ai.agents.thinking.LOW', '轻量思考');
    case 'MEDIUM':
      return t('ai.agents.thinking.MEDIUM', '标准思考');
    case 'HIGH':
      return t('ai.agents.thinking.HIGH', '深度思考');
    default:
      return code;
  }
}

export interface CopilotComposerProps {
  compact: boolean;
  showControls: boolean;
  streaming: boolean;
  loadingInit: boolean;
  input: string;
  placeholder?: string;
  pageContext: RegisteredPageAiContext | null;
  agents: AgentView[];
  currentAgent: AgentView | null;
  selectedAgentCode: string;
  availableModels: AgentModelOption[];
  selectedModelId?: string;
  thinkingEffort: string;
  allowedThinkingEfforts: string[];
  pendingAttachments: PendingAttachment[];
  onInputChange: (val: string) => void;
  onAddFiles: (files: File[]) => void;
  onRemoveAttachment: (id: string) => void;
  onSelectAgent: (code: string) => void;
  onSelectModel: (id: string) => void;
  onSelectThinking: (effort: string) => void;
  onSend: () => void;
  onStop: () => void;
  t: (key: string, fallback?: string) => string;
}

export const CopilotComposer: React.FC<CopilotComposerProps> = ({
  compact,
  showControls,
  streaming,
  loadingInit,
  input,
  placeholder,
  pageContext,
  agents,
  currentAgent,
  selectedAgentCode,
  availableModels,
  selectedModelId,
  thinkingEffort,
  allowedThinkingEfforts,
  pendingAttachments,
  onInputChange,
  onAddFiles,
  onRemoveAttachment,
  onSelectAgent,
  onSelectModel,
  onSelectThinking,
  onSend,
  onStop,
  t,
}) => {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const dragDepthRef = useRef(0);
  const [dragging, setDragging] = useState(false);

  const canAttachMore = !streaming && pendingAttachments.length < MAX_CHAT_ATTACHMENTS;
  const canSend = Boolean(input.trim()) || pendingAttachments.length > 0;

  const handleDragEnter = (e: React.DragEvent<HTMLDivElement>) => {
    if (!e.dataTransfer.types.includes('Files')) return;
    e.preventDefault();
    dragDepthRef.current += 1;
    setDragging(true);
  };

  const handleDragOver = (e: React.DragEvent<HTMLDivElement>) => {
    if (!e.dataTransfer.types.includes('Files')) return;
    e.preventDefault();
    e.dataTransfer.dropEffect = 'copy';
  };

  const handleDragLeave = (e: React.DragEvent<HTMLDivElement>) => {
    if (!e.dataTransfer.types.includes('Files')) return;
    e.preventDefault();
    dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
    if (dragDepthRef.current === 0) setDragging(false);
  };

  const handleDrop = (e: React.DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    dragDepthRef.current = 0;
    setDragging(false);
    if (streaming) return;
    const droppedFiles = Array.from(e.dataTransfer.files ?? []);
    if (droppedFiles.length > 0) {
      onAddFiles(droppedFiles);
    }
  };

  const handlePaste = (e: React.ClipboardEvent<HTMLTextAreaElement>) => {
    if (streaming) return;
    const pastedFiles = Array.from(e.clipboardData?.files ?? []);
    if (pastedFiles.length > 0) {
      onAddFiles(pastedFiles);
    }
  };

  return (
    <div className="sp-ag-composer-wrap">
      <div
        className={`sp-ag-composer${dragging ? ' dragging' : ''}`}
        onDragEnter={handleDragEnter}
        onDragOver={handleDragOver}
        onDragLeave={handleDragLeave}
        onDrop={handleDrop}
      >
        {pageContext?.title ? (
          <div className="sp-ag-composer-context">
            <Tag color="geekblue" style={{margin: 0, fontSize: 11, lineHeight: '16px'}}>
              {pageContext.domain || 'PAGE'}
            </Tag>
            <span>
              {t('ai.copilot.contextPrefix', '当前上下文')}: {pageContext.title}
            </span>
          </div>
        ) : null}

        <PendingAttachmentStrip
          attachments={pendingAttachments}
          disabled={streaming}
          onRemove={onRemoveAttachment}
          removeLabel={t('ai.copilot.attachments.remove', '移除附件')}
        />

        <div className="sp-ag-composer-input">
          <Input.TextArea
            autoSize={{minRows: compact ? 1 : 2, maxRows: 6}}
            value={input}
            disabled={streaming}
            placeholder={
              placeholder ||
              t('ai.copilot.placeholder', '向 AI 提问、分析业务数据、查阅规章制度或生成 SQL...')
            }
            onChange={e => onInputChange(e.target.value)}
            onPaste={handlePaste}
            onPressEnter={e => {
              if (!e.shiftKey && !e.nativeEvent.isComposing) {
                e.preventDefault();
                if (canSend) onSend();
              }
            }}
          />
        </div>

        <div className="sp-ag-composer-bar">
          <div className="sp-ag-composer-pills">
            <input
              ref={fileInputRef}
              type="file"
              multiple
              accept={CHAT_ATTACHMENT_ACCEPT}
              style={{display: 'none'}}
              onChange={e => {
                const selected = Array.from(e.target.files ?? []);
                if (selected.length > 0) {
                  onAddFiles(selected);
                }
                e.target.value = '';
              }}
            />
            <Tooltip
              title={t(
                'ai.copilot.attachments.tooltip',
                '上传图片或文档附件（最多 5 个，单个不超过 5 MB，支持拖拽）',
              )}
            >
              <button
                type="button"
                className="sp-ag-attach-btn"
                aria-label={t('ai.copilot.attachments.upload', '上传附件')}
                disabled={!canAttachMore}
                onClick={() => fileInputRef.current?.click()}
              >
                <PaperClipOutlined />
                {pendingAttachments.length > 0 ? (
                  <span className="sp-ag-attach-count">{pendingAttachments.length}</span>
                ) : null}
              </button>
            </Tooltip>

            {showControls ? (
              <>
                <Select
                  size="small"
                  variant="borderless"
                  popupMatchSelectWidth={false}
                  style={{minWidth: 118, maxWidth: 180}}
                  value={currentAgent?.code ?? selectedAgentCode}
                  loading={loadingInit}
                  disabled={streaming || agents.length === 0}
                  aria-label={t('ai.copilot.agentLabel', '智能体')}
                  options={agents.map(a => ({value: a.code, label: a.name}))}
                  onChange={onSelectAgent}
                />
                <Select
                  size="small"
                  variant="borderless"
                  popupMatchSelectWidth={false}
                  style={{minWidth: 126, maxWidth: 200}}
                  value={selectedModelId}
                  disabled={
                    streaming ||
                    availableModels.length === 0 ||
                    (currentAgent ? !currentAgent.allowUserModelSwitch : false)
                  }
                  placeholder={t('ai.copilot.modelLabel', '模型')}
                  aria-label={t('ai.copilot.modelLabel', '模型')}
                  options={availableModels.map(m => ({value: m.id, label: m.displayName || m.modelId}))}
                  onChange={onSelectModel}
                />
                <Select
                  size="small"
                  variant="borderless"
                  popupMatchSelectWidth={false}
                  style={{minWidth: 92}}
                  value={thinkingEffort}
                  disabled={streaming || (currentAgent ? !currentAgent.allowUserThinkingSwitch : false)}
                  aria-label={t('ai.copilot.thinkingLabel', '思考')}
                  options={allowedThinkingEfforts.map(code => ({
                    value: code,
                    label: thinkingEffortLabel(t, code),
                  }))}
                  onChange={onSelectThinking}
                />
              </>
            ) : null}
          </div>

          <div className="sp-ag-composer-send-group">
            {!compact ? (
              <span className="sp-ag-composer-hint">
                {dragging
                  ? t('ai.copilot.attachments.dropHint', '松开即可添加附件')
                  : t('ai.copilot.enterHint', 'Enter 发送 · Shift+Enter 换行')}
              </span>
            ) : null}
            {streaming ? (
              <Tooltip title={t('ai.copilot.stop', '停止')}>
                <button
                  type="button"
                  className="sp-ag-send-btn stop"
                  aria-label={t('ai.copilot.stop', '停止')}
                  onClick={onStop}
                >
                  <StopOutlined />
                </button>
              </Tooltip>
            ) : (
              <Tooltip title={t('ai.copilot.send', '发送')}>
                <button
                  type="button"
                  className="sp-ag-send-btn"
                  aria-label={t('ai.copilot.send', '发送')}
                  disabled={!canSend}
                  onClick={onSend}
                >
                  <ArrowUpOutlined />
                </button>
              </Tooltip>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
