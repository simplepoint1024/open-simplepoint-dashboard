export interface AiPageView<T> {
  content: T[];
  number: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface AgentModelOption {
  id: string;
  modelId: string;
  displayName: string;
  modelType: string;
  scopeType: string;
}

export interface AgentView {
  id: string;
  scopeType: string;
  tenantId?: string | null;
  code: string;
  name: string;
  avatarIcon?: string | null;
  description?: string | null;
  category: string;
  systemPrompt: string;
  defaultModelId?: string | null;
  defaultModelName?: string | null;
  allowedModelIds: string[];
  availableModels: AgentModelOption[];
  allowUserModelSwitch: boolean;
  defaultThinkingEffort: string;
  allowedThinkingEfforts: string[];
  allowUserThinkingSwitch: boolean;
  temperature?: number | null;
  maxOutputTokens?: number | null;
  maxToolSteps: number;
  skillCodes: string[];
  toolCodes: string[];
  autoExecuteToolCodes: string[];
  knowledgeBaseIds: string[];
  memoryEnabled: boolean;
  publishToGlobalCopilot: boolean;
  publishToPortalWidget: boolean;
  publishToApi: boolean;
  welcomeMessage?: string | null;
  suggestedPrompts: string[];
  status: string;
  enabled: boolean;
  builtin: boolean;
  createdByName?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PageContextPayload {
  domain?: string | null;
  route?: string | null;
  title?: string | null;
  entityType?: string | null;
  entityId?: string | null;
  applicationId?: string | null;
  pageId?: string | null;
  formId?: string | null;
  catalogCode?: string | null;
  sqlText?: string | null;
  extra?: Record<string, unknown> | null;
}

export interface RegisteredPageAiContext extends PageContextPayload {
  suggestedPrompts?: string[];
  preferredAgentCode?: string;
}

export interface ChatAttachment {
  objectId?: string | null;
  fileName?: string | null;
  mimeType?: string | null;
  size?: number | null;
  kind?: 'IMAGE' | 'DOCUMENT' | string | null;
  base64Data?: string | null;
}

export interface MessageAttachmentMeta {
  objectId?: string | null;
  fileName: string;
  mimeType?: string | null;
  size?: number | null;
  kind: string;
}

export interface AssistantChatCommand {
  conversationId?: string | null;
  agentCode?: string | null;
  modelDefinitionId?: string | null;
  thinkingEffort?: string | null;
  message: string;
  pageContext?: PageContextPayload | null;
  extraKnowledgeBaseIds?: string[] | null;
  attachments?: ChatAttachment[] | null;
}

export interface ToolTraceItem {
  toolCode: string;
  toolName: string;
  riskLevel: string;
  status: string;
  argumentsJson: string;
  resultPreview?: string | null;
  durationMillis: number;
}

export interface CitationItem {
  sourceType: string;
  title: string;
  snippet?: string | null;
  linkUrl?: string | null;
}

export interface ClientActionItem {
  actionType: string;
  label: string;
  payload: Record<string, unknown>;
}

export interface PendingToolActionView {
  id: string;
  conversationId: string;
  toolCode: string;
  toolName: string;
  riskLevel: string;
  argumentsJson: string;
  previewSummary?: string | null;
  status: string;
  resultJson?: string | null;
  createdAt: string;
  decidedAt?: string | null;
}

export interface ConversationMessageView {
  id: string;
  conversationId: string;
  role: string;
  content?: string | null;
  reasoningContent?: string | null;
  modelId?: string | null;
  thinkingEffort?: string | null;
  toolTraces: ToolTraceItem[];
  citations: CitationItem[];
  clientActions: ClientActionItem[];
  pendingAction?: PendingToolActionView | null;
  inputTokens?: number | null;
  outputTokens?: number | null;
  durationMillis?: number | null;
  createdAt: string;
  attachments?: MessageAttachmentMeta[] | null;
}

export interface ConversationSummaryView {
  id: string;
  title: string;
  agentId: string;
  agentCode: string;
  agentName: string;
  userName?: string | null;
  selectedModelId?: string | null;
  thinkingEffort?: string | null;
  messageCount: number;
  totalTokens: number;
  lastMessageAt: string;
  createdAt: string;
}

export interface ConversationDetailView {
  conversation: ConversationSummaryView;
  messages: ConversationMessageView[];
}

export interface AssistantTurnResult {
  conversation: ConversationSummaryView;
  assistantMessage: ConversationMessageView;
}

export interface AssistantStreamEvent {
  type: string;
  conversationId?: string | null;
  messageId?: string | null;
  delta?: string | null;
  toolTrace?: ToolTraceItem | null;
  pendingAction?: PendingToolActionView | null;
  citation?: CitationItem | null;
  clientAction?: ClientActionItem | null;
  result?: AssistantTurnResult | null;
  errorMessage?: string | null;
}

export interface UserMemoryView {
  id: string;
  agentId?: string | null;
  memoryKey: string;
  memoryValue: string;
  updatedAt: string;
}

export interface OpenCopilotEventDetail {
  prompt?: string;
  agentCode?: string;
  knowledgeBaseId?: string;
  autoSend?: boolean;
}
