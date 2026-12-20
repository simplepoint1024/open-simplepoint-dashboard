import {
  ArrowRightOutlined,
  ArrowUpOutlined,
  BookOutlined,
  ExpandOutlined,
  HistoryOutlined,
  MenuUnfoldOutlined,
  PlusOutlined,
  StopOutlined,
} from '@ant-design/icons';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {RobotOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App as AntdApp, Input, Select, Tag, Tooltip} from 'antd';
import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  decidePendingToolAction,
  fetchAssistantAgents,
  fetchAssistantModels,
  fetchConversationDetail,
  streamAssistantChat,
} from './api';
import {CopilotHistoryDrawer, CopilotMemoryDrawer} from './CopilotAuxPanels';
import './CopilotChatPane.css';
import {CopilotMessageItem, type UiMessage} from './CopilotMessageItem';
import {CopilotSidebar} from './CopilotSidebar';
import {dispatchAiClientAction, getActivePageAiContext, subscribePageAiContext} from './pageContext';
import type {
  AgentModelOption,
  AgentView,
  ClientActionItem,
  ConversationMessageView,
  PendingToolActionView,
  RegisteredPageAiContext,
} from './types';

export interface CopilotChatPaneProps {
  surface?: 'COPILOT' | 'PORTAL' | 'FULL';
  initialAgentCode?: string;
  initialPrompt?: string;
  initialPromptNonce?: number;
  initialKnowledgeBaseId?: string;
  autoSendInitialPrompt?: boolean;
  compact?: boolean;
  showControls?: boolean;
  placeholder?: string;
  quickPrompts?: string[];
  onNavigate?: (path: string) => void;
  onOpenFullPage?: () => void;
  resetKey?: string;
}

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

function toUiMessage(msg: ConversationMessageView): UiMessage {
  return {
    id: msg.id,
    role: msg.role === 'USER' ? 'USER' : 'ASSISTANT',
    content: msg.content ?? '',
    reasoningContent: msg.reasoningContent ?? '',
    modelId: msg.modelId,
    thinkingEffort: msg.thinkingEffort,
    toolTraces: msg.toolTraces ?? [],
    citations: msg.citations ?? [],
    clientActions: msg.clientActions ?? [],
    pendingAction: msg.pendingAction ?? null,
    streaming: false,
  };
}

export const CopilotChatPane: React.FC<CopilotChatPaneProps> = ({
  surface = 'COPILOT',
  initialAgentCode,
  initialPrompt,
  initialPromptNonce,
  initialKnowledgeBaseId,
  autoSendInitialPrompt = false,
  compact = false,
  showControls = true,
  placeholder,
  quickPrompts,
  onNavigate,
  onOpenFullPage,
  resetKey,
}) => {
  const {t, ensure, locale} = useI18n();
  useEffect(() => {
    void ensure(['ai-agent', 'ai-common', 'common']);
  }, [ensure, locale]);
  const {message} = AntdApp.useApp();

  const [agents, setAgents] = useState<AgentView[]>([]);
  const [globalModels, setGlobalModels] = useState<AgentModelOption[]>([]);
  const [loadingInit, setLoadingInit] = useState(true);
  const [selectedAgentCode, setSelectedAgentCode] = useState<string>(initialAgentCode || 'global-copilot');
  const [selectedModelId, setSelectedModelId] = useState<string | undefined>(undefined);
  const [thinkingEffort, setThinkingEffort] = useState<string>('MEDIUM');
  const [conversationId, setConversationId] = useState<string | null>(null);
  const [conversationTitle, setConversationTitle] = useState<string>('');
  const [messages, setMessages] = useState<UiMessage[]>([]);
  const [input, setInput] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [errorText, setErrorText] = useState<string | null>(null);
  const [sidebarOpen, setSidebarOpen] = useState(surface === 'FULL');
  const [sidebarRefresh, setSidebarRefresh] = useState(0);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [memoryOpen, setMemoryOpen] = useState(false);
  const [pageContext, setPageContext] = useState<RegisteredPageAiContext | null>(() => getActivePageAiContext());
  const [editingActionArgs, setEditingActionArgs] = useState<Record<string, string>>({});
  const [decidingActionId, setDecidingActionId] = useState<string | null>(null);

  const abortRef = useRef<AbortController | null>(null);
  const scrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => subscribePageAiContext(setPageContext), []);

  useEffect(() => {
    abortRef.current?.abort();
    abortRef.current = null;
    setStreaming(false);
    setConversationId(null);
    setConversationTitle('');
    setMessages([]);
    setErrorText(null);
  }, [resetKey]);

  useEffect(() => {
    const controller = new AbortController();
    setLoadingInit(true);
    Promise.all([
      fetchAssistantAgents(surface === 'FULL' ? undefined : surface, controller.signal),
      fetchAssistantModels(controller.signal),
    ])
      .then(([agentList, modelList]) => {
        if (controller.signal.aborted) return;
        setAgents(agentList);
        setGlobalModels(modelList);
        const preferred =
          (initialAgentCode && agentList.find(a => a.code === initialAgentCode)?.code) ||
          (pageContext?.preferredAgentCode && agentList.find(a => a.code === pageContext.preferredAgentCode)?.code) ||
          agentList[0]?.code ||
          'global-copilot';
        setSelectedAgentCode(preferred);
      })
      .catch(() => {
        // Silent degrade if AI service is unavailable or user lacks permission.
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoadingInit(false);
      });
    return () => controller.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [surface, resetKey]);

  const currentAgent = useMemo(
    () => agents.find(a => a.code === selectedAgentCode) ?? agents[0] ?? null,
    [agents, selectedAgentCode],
  );

  const availableModels = useMemo(() => {
    if (currentAgent?.availableModels && currentAgent.availableModels.length > 0) {
      return currentAgent.availableModels;
    }
    return globalModels;
  }, [currentAgent, globalModels]);

  const allowedThinkingEfforts = useMemo(() => {
    const list = currentAgent?.allowedThinkingEfforts;
    return list && list.length > 0 ? list : ['NONE', 'LOW', 'MEDIUM', 'HIGH'];
  }, [currentAgent]);

  useEffect(() => {
    if (!currentAgent) return;
    setSelectedModelId(prev => {
      if (prev && availableModels.some(m => m.id === prev || m.modelId === prev)) return prev;
      return currentAgent.defaultModelId || availableModels[0]?.id;
    });
    setThinkingEffort(prev => {
      if (allowedThinkingEfforts.includes(prev)) return prev;
      return currentAgent.defaultThinkingEffort || allowedThinkingEfforts[0] || 'MEDIUM';
    });
  }, [currentAgent, availableModels, allowedThinkingEfforts]);

  useEffect(() => {
    if (initialAgentCode && agents.some(a => a.code === initialAgentCode)) {
      setSelectedAgentCode(initialAgentCode);
    }
  }, [initialAgentCode, agents]);

  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [messages]);

  useEffect(() => () => abortRef.current?.abort(), []);

  const startNewChat = useCallback(() => {
    abortRef.current?.abort();
    abortRef.current = null;
    setStreaming(false);
    setConversationId(null);
    setConversationTitle('');
    setMessages([]);
    setErrorText(null);
  }, []);

  const sendPrompt = useCallback(
    async (overrideText?: string, overrideAgent?: string) => {
      const text = (overrideText ?? input).trim();
      if (!text || streaming) return;
      const agentCode = overrideAgent || currentAgent?.code || selectedAgentCode || 'global-copilot';
      const controller = new AbortController();
      abortRef.current = controller;
      setStreaming(true);
      setErrorText(null);
      if (!overrideText) setInput('');
      if (!conversationTitle) {
        setConversationTitle(text.slice(0, 42));
      }

      const userMsgId = `user-${Date.now()}`;
      const assistantMsgId = `asst-${Date.now() + 1}`;
      setMessages(prev => [
        ...prev,
        {
          id: userMsgId,
          role: 'USER',
          content: text,
          reasoningContent: '',
          toolTraces: [],
          citations: [],
          clientActions: [],
        },
        {
          id: assistantMsgId,
          role: 'ASSISTANT',
          content: '',
          reasoningContent: '',
          modelId: selectedModelId,
          thinkingEffort,
          toolTraces: [],
          citations: [],
          clientActions: [],
          streaming: true,
        },
      ]);

      const updateAsst = (updater: (m: UiMessage) => UiMessage) => {
        setMessages(prev => prev.map(m => (m.id === assistantMsgId ? updater(m) : m)));
      };

      try {
        await streamAssistantChat(
          {
            conversationId,
            agentCode,
            modelDefinitionId: selectedModelId ?? null,
            thinkingEffort,
            message: text,
            pageContext: pageContext
              ? {
                  domain: pageContext.domain,
                  route: pageContext.route,
                  title: pageContext.title,
                  entityType: pageContext.entityType,
                  entityId: pageContext.entityId,
                  applicationId: pageContext.applicationId,
                  pageId: pageContext.pageId,
                  formId: pageContext.formId,
                  catalogCode: pageContext.catalogCode,
                  sqlText: pageContext.sqlText,
                  extra: pageContext.extra,
                }
              : null,
            extraKnowledgeBaseIds: initialKnowledgeBaseId ? [initialKnowledgeBaseId] : null,
          },
          event => {
            if (event.conversationId) {
              setConversationId(event.conversationId);
            }
            if (event.type === 'reasoning_delta' && event.delta) {
              updateAsst(m => ({...m, reasoningContent: m.reasoningContent + event.delta}));
            } else if (event.type === 'text_delta' && event.delta) {
              updateAsst(m => ({...m, content: m.content + event.delta}));
            } else if (event.type === 'tool_trace' && event.toolTrace) {
              updateAsst(m => ({...m, toolTraces: [...m.toolTraces, event.toolTrace!]}));
            } else if (event.type === 'citation' && event.citation) {
              updateAsst(m => ({...m, citations: [...m.citations, event.citation!]}));
            } else if (event.type === 'client_action' && event.clientAction) {
              updateAsst(m => ({...m, clientActions: [...m.clientActions, event.clientAction!]}));
            } else if (event.type === 'hitl_required' && event.pendingAction) {
              updateAsst(m => ({...m, pendingAction: event.pendingAction}));
            } else if (event.type === 'done' && event.result) {
              setConversationId(event.result.conversation.id);
              if (event.result.conversation.title) {
                setConversationTitle(event.result.conversation.title);
              }
              const finalMsg = toUiMessage(event.result.assistantMessage);
              setMessages(prev => prev.map(m => (m.id === assistantMsgId ? finalMsg : m)));
              setSidebarRefresh(n => n + 1);
            } else if (event.type === 'error') {
              const msg = event.errorMessage || t('ai.agent.error.executionFailed', '智能体执行失败');
              setErrorText(msg);
              updateAsst(m => ({...m, streaming: false, content: m.content || msg}));
            }
          },
          controller.signal,
        );
      } catch (err) {
        if (!controller.signal.aborted) {
          const errMsg = err instanceof Error ? err.message : t('ai.agent.error.executionFailed', '智能体执行失败');
          setErrorText(errMsg);
          updateAsst(m => ({...m, streaming: false, content: m.content || errMsg}));
        }
      } finally {
        if (abortRef.current === controller) {
          abortRef.current = null;
        }
        setStreaming(false);
        updateAsst(m => ({...m, streaming: false}));
      }
    },
    [
      conversationId,
      conversationTitle,
      currentAgent,
      initialKnowledgeBaseId,
      input,
      pageContext,
      selectedAgentCode,
      selectedModelId,
      streaming,
      t,
      thinkingEffort,
    ],
  );

  const lastHandledNonce = useRef<number | undefined>(undefined);
  useEffect(() => {
    if (!initialPrompt || loadingInit) return;
    if (initialPromptNonce !== undefined && lastHandledNonce.current === initialPromptNonce) return;
    lastHandledNonce.current = initialPromptNonce;
    if (autoSendInitialPrompt) {
      void sendPrompt(initialPrompt, initialAgentCode);
    } else {
      setInput(initialPrompt);
    }
  }, [initialPrompt, initialPromptNonce, autoSendInitialPrompt, initialAgentCode, loadingInit, sendPrompt]);

  const handleLoadConversation = useCallback(
    async (id: string) => {
      try {
        const detail = await fetchConversationDetail(id);
        setConversationId(detail.conversation.id);
        setConversationTitle(detail.conversation.title ?? '');
        if (detail.conversation.agentCode) setSelectedAgentCode(detail.conversation.agentCode);
        if (detail.conversation.selectedModelId) setSelectedModelId(detail.conversation.selectedModelId);
        if (detail.conversation.thinkingEffort) setThinkingEffort(detail.conversation.thinkingEffort);
        setMessages((detail.messages ?? []).map(toUiMessage));
        setErrorText(null);
      } catch {
        message.error(t('ai.agent.error.notFound', '会话不存在'));
      }
    },
    [message, t],
  );

  const handleHitlDecision = useCallback(
    async (action: PendingToolActionView, decision: 'APPROVE' | 'REJECT') => {
      setDecidingActionId(action.id);
      try {
        const editedArgs = editingActionArgs[action.id];
        const result = await decidePendingToolAction(action.id, decision, editedArgs);
        setConversationId(result.conversation.id);
        setMessages(prev => [
          ...prev.map(m =>
            m.pendingAction?.id === action.id
              ? {...m, pendingAction: {...action, status: decision === 'APPROVE' ? 'EXECUTED' : 'REJECTED'}}
              : m,
          ),
          toUiMessage(result.assistantMessage),
        ]);
        setSidebarRefresh(n => n + 1);
        message.success(
          decision === 'APPROVE'
            ? t('ai.copilot.hitlApproved', '已批准执行')
            : t('ai.copilot.hitlRejected', '已拒绝执行'),
        );
      } catch (err) {
        message.error(err instanceof Error ? err.message : t('ai.agent.error.actionInvalid', '待确认操作处理失败'));
      } finally {
        setDecidingActionId(null);
      }
    },
    [editingActionArgs, message, t],
  );

  const handleClientAction = useCallback(
    (action: ClientActionItem) => {
      if (action.actionType === 'NAVIGATE' && typeof action.payload?.path === 'string' && onNavigate) {
        onNavigate(action.payload.path);
        return;
      }
      dispatchAiClientAction(action);
      message.success(t('ai.copilot.clientActionApplied', '已应用到当前工作区'));
    },
    [message, onNavigate, t],
  );

  const displayedQuickPrompts = useMemo(() => {
    if (quickPrompts && quickPrompts.length > 0) return quickPrompts;
    if (pageContext?.suggestedPrompts && pageContext.suggestedPrompts.length > 0) {
      return pageContext.suggestedPrompts;
    }
    return currentAgent?.suggestedPrompts ?? [];
  }, [quickPrompts, pageContext, currentAgent]);

  const shellClass = [
    'sp-ag-shell',
    `surface-${surface.toLowerCase()}`,
    compact ? 'compact' : '',
  ]
    .filter(Boolean)
    .join(' ');

  const agentDisplayName = currentAgent?.name || t('ai.copilot.title', 'AI 智能助手');

  return (
    <div className={shellClass}>
      {surface === 'FULL' && sidebarOpen ? (
        <CopilotSidebar
          activeConversationId={conversationId}
          refreshToken={sidebarRefresh}
          resetKey={resetKey}
          onNewChat={startNewChat}
          onSelectConversation={id => void handleLoadConversation(id)}
          onDeletedConversation={id => {
            if (id === conversationId) startNewChat();
          }}
          onOpenMemories={() => setMemoryOpen(true)}
          onCollapse={() => setSidebarOpen(false)}
          t={t}
        />
      ) : null}

      <div className="sp-ag-main">
        {showControls ? (
          <div className="sp-ag-topbar">
            <div className="sp-ag-topbar-left">
              {surface === 'FULL' && !sidebarOpen ? (
                <Tooltip title={t('ai.copilot.history', '历史会话')}>
                  <button
                    type="button"
                    className="sp-ag-icon-btn"
                    aria-label={t('ai.copilot.history', '历史会话')}
                    onClick={() => setSidebarOpen(true)}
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
                  onClick={startNewChat}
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
                    onClick={() => setHistoryOpen(true)}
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
                  onClick={() => setMemoryOpen(true)}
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
        ) : null}

        {errorText ? (
          <Alert
            type="error"
            showIcon
            closable
            title={errorText}
            onClose={() => setErrorText(null)}
            style={{margin: '10px 16px 0'}}
          />
        ) : null}

        <div ref={scrollRef} className="sp-ag-stream">
          {messages.length === 0 ? (
            <div className="sp-ag-welcome">
              <div className="sp-ag-welcome-badge">
                <RobotOutlined />
              </div>
              <h2 className="sp-ag-welcome-title">{agentDisplayName}</h2>
              <p className="sp-ag-welcome-desc">
                {currentAgent?.welcomeMessage ||
                  t('ai.copilot.placeholder', '输入问题，例如查询制度规范、分析业务应用数据或生成只读 SQL...')}
              </p>
              {displayedQuickPrompts.length > 0 ? (
                <div className="sp-ag-prompt-grid">
                  {displayedQuickPrompts.slice(0, compact ? 3 : 4).map((q, idx) => (
                    <button key={idx} type="button" className="sp-ag-prompt-card" onClick={() => void sendPrompt(q)}>
                      <span>{q}</span>
                      <ArrowRightOutlined className="sp-ag-prompt-card-arrow" />
                    </button>
                  ))}
                </div>
              ) : null}
            </div>
          ) : (
            <div className="sp-ag-stream-inner">
              {messages.map(msg => (
                <CopilotMessageItem
                  key={msg.id}
                  msg={msg}
                  agentName={agentDisplayName}
                  editingActionArgs={editingActionArgs}
                  decidingActionId={decidingActionId}
                  onChangeActionArgs={(actionId, val) =>
                    setEditingActionArgs(prev => ({...prev, [actionId]: val}))
                  }
                  onHitlDecision={(action, decision) => void handleHitlDecision(action, decision)}
                  onClientAction={handleClientAction}
                  onNavigate={onNavigate}
                  t={t}
                />
              ))}
            </div>
          )}
        </div>

        <div className="sp-ag-composer-wrap">
          <div className="sp-ag-composer">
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

            <div className="sp-ag-composer-input">
              <Input.TextArea
                autoSize={{minRows: compact ? 1 : 2, maxRows: 6}}
                value={input}
                disabled={streaming}
                placeholder={
                  placeholder ||
                  t('ai.copilot.placeholder', '向 AI 提问、分析业务数据、查阅规章制度或生成 SQL...')
                }
                onChange={e => setInput(e.target.value)}
                onPressEnter={e => {
                  if (!e.shiftKey && !e.nativeEvent.isComposing) {
                    e.preventDefault();
                    void sendPrompt();
                  }
                }}
              />
            </div>

            <div className="sp-ag-composer-bar">
              {showControls ? (
                <div className="sp-ag-composer-pills">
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
                    onChange={val => {
                      setSelectedAgentCode(val);
                      startNewChat();
                    }}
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
                    onChange={setSelectedModelId}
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
                    onChange={setThinkingEffort}
                  />
                </div>
              ) : null}

              <div className="sp-ag-composer-send-group">
                {!compact ? (
                  <span className="sp-ag-composer-hint">
                    {t('ai.copilot.enterHint', 'Enter 发送 · Shift+Enter 换行')}
                  </span>
                ) : null}
                {streaming ? (
                  <Tooltip title={t('ai.copilot.stop', '停止')}>
                    <button
                      type="button"
                      className="sp-ag-send-btn stop"
                      aria-label={t('ai.copilot.stop', '停止')}
                      onClick={() => abortRef.current?.abort()}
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
                      disabled={!input.trim()}
                      onClick={() => void sendPrompt()}
                    >
                      <ArrowUpOutlined />
                    </button>
                  </Tooltip>
                )}
              </div>
            </div>
          </div>
        </div>
      </div>

      <CopilotHistoryDrawer
        open={historyOpen}
        activeConversationId={conversationId}
        onClose={() => setHistoryOpen(false)}
        onSelect={id => void handleLoadConversation(id)}
        onDeleted={id => {
          if (id === conversationId) startNewChat();
        }}
        t={t}
      />
      <CopilotMemoryDrawer open={memoryOpen} onClose={() => setMemoryOpen(false)} t={t} />
    </div>
  );
};

export default CopilotChatPane;
