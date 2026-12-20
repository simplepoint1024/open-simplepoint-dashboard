import {ArrowRightOutlined} from '@ant-design/icons';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {RobotOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App as AntdApp} from 'antd';
import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  decidePendingToolAction,
  fetchAssistantAgents,
  fetchAssistantModels,
  fetchConversationDetail,
  streamAssistantChat,
} from './api';
import {
  type PendingAttachment,
  readFilesAsAttachments,
  toChatAttachment,
  toUiAttachmentMeta,
} from './CopilotAttachments';
import {CopilotHistoryDrawer, CopilotMemoryDrawer} from './CopilotAuxPanels';
import './CopilotChatPane.css';
import {CopilotComposer} from './CopilotComposer';
import {CopilotMessageItem, type UiMessage} from './CopilotMessageItem';
import {CopilotSidebar} from './CopilotSidebar';
import {CopilotTopBar} from './CopilotTopBar';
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
    attachments: msg.attachments ?? [],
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
  const [pendingAttachments, setPendingAttachments] = useState<PendingAttachment[]>([]);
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
    setPendingAttachments([]);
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
    setPendingAttachments([]);
    setErrorText(null);
  }, []);

  const handleAddFiles = useCallback(
    async (files: File[]) => {
      const {added, errors} = await readFilesAsAttachments(files, pendingAttachments.length, t);
      if (added.length > 0) {
        setPendingAttachments(prev => [...prev, ...added].slice(0, 5));
      }
      if (errors.length > 0) {
        message.warning(errors[0]);
      }
    },
    [message, pendingAttachments.length, t],
  );

  const handleRemoveAttachment = useCallback((id: string) => {
    setPendingAttachments(prev => prev.filter(item => item.id !== id));
  }, []);

  const sendPrompt = useCallback(
    async (overrideText?: string, overrideAgent?: string) => {
      const rawText = (overrideText ?? input).trim();
      const attachmentsToSend = overrideText ? [] : pendingAttachments;
      if ((!rawText && attachmentsToSend.length === 0) || streaming) return;
      const text = rawText || t('ai.copilot.attachments.defaultPrompt', '请分析附件内容。');
      const agentCode = overrideAgent || currentAgent?.code || selectedAgentCode || 'global-copilot';
      const controller = new AbortController();
      abortRef.current = controller;
      setStreaming(true);
      setErrorText(null);
      if (!overrideText) {
        setInput('');
        setPendingAttachments([]);
      }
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
          attachments: attachmentsToSend.map(toUiAttachmentMeta),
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
            attachments: attachmentsToSend.length > 0 ? attachmentsToSend.map(toChatAttachment) : null,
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
      pendingAttachments,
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
        setPendingAttachments([]);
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

  const shellClass = ['sp-ag-shell', `surface-${surface.toLowerCase()}`, compact ? 'compact' : '']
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
          <CopilotTopBar
            surface={surface}
            sidebarOpen={sidebarOpen}
            agentDisplayName={agentDisplayName}
            conversationTitle={conversationTitle}
            onOpenSidebar={() => setSidebarOpen(true)}
            onNewChat={startNewChat}
            onOpenHistory={() => setHistoryOpen(true)}
            onOpenMemory={() => setMemoryOpen(true)}
            onOpenFullPage={onOpenFullPage}
            t={t}
          />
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

        <CopilotComposer
          compact={compact}
          showControls={showControls}
          streaming={streaming}
          loadingInit={loadingInit}
          input={input}
          placeholder={placeholder}
          pageContext={pageContext}
          agents={agents}
          currentAgent={currentAgent}
          selectedAgentCode={selectedAgentCode}
          availableModels={availableModels}
          selectedModelId={selectedModelId}
          thinkingEffort={thinkingEffort}
          allowedThinkingEfforts={allowedThinkingEfforts}
          pendingAttachments={pendingAttachments}
          onInputChange={setInput}
          onAddFiles={files => void handleAddFiles(files)}
          onRemoveAttachment={handleRemoveAttachment}
          onSelectAgent={val => {
            setSelectedAgentCode(val);
            startNewChat();
          }}
          onSelectModel={setSelectedModelId}
          onSelectThinking={setThinkingEffort}
          onSend={() => void sendPrompt()}
          onStop={() => abortRef.current?.abort()}
          t={t}
        />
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
