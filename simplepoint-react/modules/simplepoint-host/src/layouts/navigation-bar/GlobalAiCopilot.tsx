import CopilotChatPane from '@simplepoint/components/AiCopilot/CopilotChatPane';
import {
  SP_OPEN_AI_COPILOT_EVENT,
  openGlobalAiCopilot,
  type OpenCopilotEventDetail,
} from '@simplepoint/components/AiCopilot';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@/layouts/i18n/useI18n.ts';
import {getRoleId} from '@/store/role';
import {getTenantId} from '@/store/tenant';
import React, {useCallback, useEffect, useState} from 'react';

/** Persistent top-bar AI Copilot button rendered via platform TableActions (no raw AntD Button). */
export const GlobalAiCopilotButton: React.FC = () => {
  const {t} = useI18n();
  const label = `${t('ai.copilot.title', 'AI 智能助手')} (${t('ai.copilot.shortcutHint', 'Ctrl/Cmd + J')})`;
  return (
    <TableActions
      selectedKeys={[]}
      selectedRows={[]}
      buttons={[
        {
          key: 'aiCopilot',
          sort: 0,
          type: 'text',
          size: 'small',
          icon: 'RobotOutlined',
          iconOnly: true,
          text: label,
          title: label,
          onClick: () => openGlobalAiCopilot(),
          style: {width: 28, height: 28, padding: 0, borderRadius: 4},
        },
      ]}
    />
  );
};

/** Persistent Host Global AI Copilot Drawer with Cmd/Ctrl+J toggle & workspace isolation. */
export const GlobalAiCopilotDrawer: React.FC<{navigate: (path: string) => void}> = ({navigate}) => {
  const {t} = useI18n();
  const [open, setOpen] = useState(false);
  const [agentCode, setAgentCode] = useState<string | undefined>(undefined);
  const [prompt, setPrompt] = useState<string | undefined>(undefined);
  const [promptNonce, setPromptNonce] = useState(0);
  const [autoSend, setAutoSend] = useState(false);
  const [knowledgeBaseId, setKnowledgeBaseId] = useState<string | undefined>(undefined);
  const [scopeKey, setScopeKey] = useState(() => `${getTenantId() ?? 'none'}:${getRoleId(getTenantId()) ?? 'all'}`);

  // Reset active Copilot session & abort any SSE stream on tenant or role switch.
  useEffect(() => {
    const syncScope = () => {
      const tid = getTenantId();
      setScopeKey(`${tid ?? 'none'}:${getRoleId(tid) ?? 'all'}`);
    };
    window.addEventListener('sp-set-tenant', syncScope);
    window.addEventListener('sp-set-role', syncScope);
    return () => {
      window.removeEventListener('sp-set-tenant', syncScope);
      window.removeEventListener('sp-set-role', syncScope);
    };
  }, []);

  // Listen to Ctrl/Cmd+J shortcut and cross-MFE sp-open-ai-copilot / simplepoint:open-ai-copilot events.
  useEffect(() => {
    const onKeydown = (e: KeyboardEvent) => {
      if (e.isComposing || e.keyCode === 229) return;
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'j') {
        e.preventDefault();
        setOpen(prev => !prev);
      }
    };
    const onOpenEvent = (event: Event) => {
      const detail = (event as CustomEvent<OpenCopilotEventDetail | undefined>).detail;
      if (detail?.agentCode) setAgentCode(detail.agentCode);
      if (detail?.knowledgeBaseId !== undefined) setKnowledgeBaseId(detail.knowledgeBaseId);
      if (detail?.prompt) {
        setPrompt(detail.prompt);
        setAutoSend(Boolean(detail.autoSend));
        setPromptNonce(n => n + 1);
      }
      setOpen(true);
    };
    window.addEventListener('keydown', onKeydown);
    window.addEventListener(SP_OPEN_AI_COPILOT_EVENT, onOpenEvent);
    window.addEventListener('simplepoint:open-ai-copilot', onOpenEvent);
    return () => {
      window.removeEventListener('keydown', onKeydown);
      window.removeEventListener(SP_OPEN_AI_COPILOT_EVENT, onOpenEvent);
      window.removeEventListener('simplepoint:open-ai-copilot', onOpenEvent);
    };
  }, []);

  const handleOpenFullPage = useCallback(() => {
    setOpen(false);
    const params = new URLSearchParams();
    if (agentCode) params.set('agent', agentCode);
    const suffix = params.toString();
    navigate(suffix ? `/ai/assistant?${suffix}` : '/ai/assistant');
  }, [agentCode, navigate]);

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={580}
      title={t('ai.copilot.title', 'AI 智能助手')}
      onClose={() => setOpen(false)}
    >
      <div style={{flex: 1, minHeight: 0, height: 'calc(100vh - 108px)', display: 'flex', flexDirection: 'column', margin: -16}}>
        <CopilotChatPane
          surface="COPILOT"
          initialAgentCode={agentCode}
          initialPrompt={prompt}
          initialPromptNonce={promptNonce}
          initialKnowledgeBaseId={knowledgeBaseId}
          autoSendInitialPrompt={autoSend}
          onNavigate={path => {
            setOpen(false);
            navigate(path);
          }}
          onOpenFullPage={handleOpenFullPage}
          resetKey={scopeKey}
        />
      </div>
    </ResourceDrawer>
  );
};
