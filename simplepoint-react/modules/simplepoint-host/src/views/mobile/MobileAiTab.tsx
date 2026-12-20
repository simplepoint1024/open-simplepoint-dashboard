import CopilotChatPane from '@simplepoint/components/AiCopilot/CopilotChatPane';
import React from 'react';

export interface MobileAiTabProps {
  scopeKey: string;
  initialPrompt?: string;
  initialPromptNonce?: number;
  autoSendInitialPrompt?: boolean;
  onNavigate: (path: string) => void;
}

export const MobileAiTab: React.FC<MobileAiTabProps> = ({
  scopeKey,
  initialPrompt,
  initialPromptNonce,
  autoSendInitialPrompt,
  onNavigate,
}) => (
  <div className="sp-m-body-ai">
    <CopilotChatPane
      surface="COPILOT"
      compact
      initialPrompt={initialPrompt}
      initialPromptNonce={initialPromptNonce}
      autoSendInitialPrompt={autoSendInitialPrompt}
      onNavigate={onNavigate}
      resetKey={scopeKey}
    />
  </div>
);

export default MobileAiTab;
