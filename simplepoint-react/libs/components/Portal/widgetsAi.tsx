import {Empty, Space, Tag, Typography} from 'antd';
import CopilotChatPane from '../AiCopilot/CopilotChatPane';
import {openGlobalAiCopilot} from '../AiCopilot/pageContext';
import {resolvePortalText} from './model';
import PortalWidgetFrame from './PortalWidgetFrame';
import {registerPortalWidget} from './registry';
import type {PortalWidgetRendererProps} from './types';

/** Embedded Enterprise AI Agent Chat Card (`ai.agent-chat`) for Portal pages. */
export function AiAgentChatPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const agentCode = String(instance.config?.agentCode ?? 'global-copilot').trim() || 'global-copilot';
  const placeholder = String(instance.config?.placeholder ?? '').trim() || undefined;
  const showControls = instance.config?.showControls !== false;
  const quickPrompts = Array.isArray(instance.config?.quickPrompts)
    ? (instance.config.quickPrompts as string[]).map(p => String(p ?? '').trim()).filter(Boolean).slice(0, 8)
    : [];

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="RobotOutlined"
      title={title}
      extraButtons={[
        {
          key: 'openCopilot',
          sort: 1,
          icon: 'ExpandOutlined',
          text: context.t('ai.copilot.openFullPage', '全屏打开'),
          onClick: () => {
            if (!context.designMode) {
              context.navigate(`/ai/assistant?agent=${encodeURIComponent(agentCode)}`);
            }
          },
        },
        {
          key: 'openDrawer',
          sort: 0,
          icon: 'MessageOutlined',
          text: context.t('ai.copilot.title', 'AI 智能助手'),
          onClick: () => {
            if (!context.designMode) {
              openGlobalAiCopilot({agentCode});
            }
          },
        },
      ]}
    >
      {context.designMode ? (
        <div style={{padding: '16px 8px', textAlign: 'center'}}>
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={
              <Space orientation="vertical" size={4}>
                <Typography.Text strong>{title}</Typography.Text>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {context.t('ai.copilot.agentLabel', '智能体')}: {agentCode}
                </Typography.Text>
              </Space>
            }
          />
          {quickPrompts.length > 0 && (
            <Space wrap size={[6, 6]} style={{justifyContent: 'center', marginTop: 8}}>
              {quickPrompts.slice(0, 4).map((q, idx) => (
                <Tag key={idx} color="blue" style={{margin: 0}}>
                  {q}
                </Tag>
              ))}
            </Space>
          )}
        </div>
      ) : (
        <div style={{height: Math.max(340, (instance.layout?.minHeight ?? 400) - 68)}}>
          <CopilotChatPane
            surface="PORTAL"
            compact
            initialAgentCode={agentCode}
            placeholder={placeholder}
            showControls={showControls}
            quickPrompts={quickPrompts}
            onNavigate={context.navigate}
            resetKey={`${context.tenantId ?? 'none'}`}
          />
        </div>
      )}
    </PortalWidgetFrame>
  );
}

/** Registers declarative AI Portal widgets (`ai.agent-chat`). */
export function registerAiPortalWidgets() {
  registerPortalWidget('ai.agent-chat', AiAgentChatPortalWidget);
  registerPortalWidget('ai.agent-chat@1', AiAgentChatPortalWidget);
}
