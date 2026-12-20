import CopilotChatPane from '@simplepoint/components/AiCopilot/CopilotChatPane';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useMemo} from 'react';
import {useLocation, useNavigate} from 'react-router';

/** Full-page Antigravity-style Enterprise AI Assistant workspace (`/ai/assistant`). */
const AiAssistantPage = () => {
  const scope = useQueryScope();
  const location = useLocation();
  const navigate = useNavigate();

  const params = useMemo(() => new URLSearchParams(location.search), [location.search]);
  const initialAgentCode = params.get('agent') || undefined;
  const initialPrompt = params.get('prompt') || undefined;
  const initialKnowledgeBaseId = params.get('knowledgeBaseId') || undefined;

  return (
    <div style={{height: 'calc(100vh - 116px)', minHeight: 540, display: 'flex', flexDirection: 'column'}}>
      <CopilotChatPane
        surface="FULL"
        initialAgentCode={initialAgentCode}
        initialPrompt={initialPrompt}
        initialKnowledgeBaseId={initialKnowledgeBaseId}
        autoSendInitialPrompt={Boolean(initialPrompt)}
        onNavigate={path => void navigate(path)}
        resetKey={JSON.stringify(scope)}
      />
    </div>
  );
};

export default AiAssistantPage;
