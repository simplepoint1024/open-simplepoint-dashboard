import {request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {
  AgentModelOption,
  AgentView,
  AiPageView,
  ConversationDetailView,
  ConversationSummaryView,
} from '@simplepoint/components/AiCopilot/types';
import {contextPath} from '@/services';

export interface AiWorkbenchCapabilitiesView {
  scopeType: string;
  tenantId?: string | null;
  canCreate: boolean;
  canEdit: boolean;
  canManage: boolean;
  canDelete: boolean;
  canExecute: boolean;
}

export interface ToolView {
  id: string;
  scopeType: string;
  tenantId?: string | null;
  code: string;
  name: string;
  description?: string | null;
  sourceType: string;
  category: string;
  riskLevel: string;
  confirmationPolicy: string;
  inputSchemaJson: string;
  executionConfigJson?: string | null;
  requiredAuthority?: string | null;
  timeoutSeconds: number;
  enabled: boolean;
  builtin: boolean;
  updatedAt?: string | null;
}

export interface ToolSaveCommand {
  code: string;
  name: string;
  description?: string | null;
  sourceType?: string | null;
  category?: string | null;
  riskLevel?: string | null;
  confirmationPolicy?: string | null;
  inputSchemaJson?: string | null;
  executionConfigJson?: string | null;
  requiredAuthority?: string | null;
  timeoutSeconds?: number | null;
  enabled?: boolean | null;
}

export interface SkillView {
  id: string;
  scopeType: string;
  tenantId?: string | null;
  code: string;
  name: string;
  description?: string | null;
  category: string;
  skillVersion: string;
  status: string;
  triggerHints: string[];
  instructionsMarkdown: string;
  boundToolCodes: string[];
  boundKnowledgeBaseIds: string[];
  inputSchemaJson?: string | null;
  outputSchemaJson?: string | null;
  tags: string[];
  enabled: boolean;
  builtin: boolean;
  createdByName?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface SkillSaveCommand {
  code?: string | null;
  name: string;
  description?: string | null;
  category?: string | null;
  skillVersion?: string | null;
  status?: string | null;
  triggerHints?: string[] | null;
  instructionsMarkdown: string;
  boundToolCodes?: string[] | null;
  boundKnowledgeBaseIds?: string[] | null;
  inputSchemaJson?: string | null;
  outputSchemaJson?: string | null;
  tags?: string[] | null;
  enabled?: boolean | null;
}

export interface SkillMarkdownExportView {
  fileName: string;
  markdown: string;
}

export interface AgentSaveCommand {
  code?: string | null;
  name: string;
  avatarIcon?: string | null;
  description?: string | null;
  category?: string | null;
  systemPrompt: string;
  defaultModelId?: string | null;
  allowedModelIds?: string[] | null;
  allowUserModelSwitch?: boolean | null;
  defaultThinkingEffort?: string | null;
  allowedThinkingEfforts?: string[] | null;
  allowUserThinkingSwitch?: boolean | null;
  temperature?: number | null;
  maxOutputTokens?: number | null;
  maxToolSteps?: number | null;
  skillCodes?: string[] | null;
  toolCodes?: string[] | null;
  autoExecuteToolCodes?: string[] | null;
  knowledgeBaseIds?: string[] | null;
  memoryEnabled?: boolean | null;
  publishToGlobalCopilot?: boolean | null;
  publishToPortalWidget?: boolean | null;
  publishToApi?: boolean | null;
  welcomeMessage?: string | null;
  suggestedPrompts?: string[] | null;
  status?: string | null;
  enabled?: boolean | null;
}

const TOOLS_BASE = `${contextPath}/tools`;
const SKILLS_BASE = `${contextPath}/skills`;
const AGENTS_BASE = `${contextPath}/agents`;
const CONVERSATIONS_BASE = `${contextPath}/conversations`;

export const AI_WORKBENCH_URLS = {
  tools: TOOLS_BASE,
  skills: SKILLS_BASE,
  agents: AGENTS_BASE,
  conversations: CONVERSATIONS_BASE,
};

// Tools
export const fetchToolCapabilities = () => get<AiWorkbenchCapabilitiesView>(`${TOOLS_BASE}/capabilities`);
export const fetchAuthorizedTools = () => get<ToolView[]>(`${TOOLS_BASE}/authorized`);
export const createTool = (cmd: ToolSaveCommand) => post<ToolView>(TOOLS_BASE, cmd);
export const updateTool = (id: string, cmd: ToolSaveCommand) => put<ToolView>(`${TOOLS_BASE}/${encodeURIComponent(id)}`, cmd);
export const patchToolPolicy = (codeOrId: string, patch: {confirmationPolicy?: string; enabled?: boolean}) =>
  request<ToolView>(`${TOOLS_BASE}/${encodeURIComponent(codeOrId)}/policy`, {method: 'PATCH', json: patch});
export const testToolExecution = (code: string, args: Record<string, unknown>) =>
  post<Record<string, unknown>>(`${TOOLS_BASE}/${encodeURIComponent(code)}/test`, args);
export const deleteTool = (id: string) => request(`${TOOLS_BASE}/${encodeURIComponent(id)}`, {method: 'DELETE'});

// Skills
export const fetchSkillCapabilities = () => get<AiWorkbenchCapabilitiesView>(`${SKILLS_BASE}/capabilities`);
export const fetchAvailableSkills = () => get<SkillView[]>(`${SKILLS_BASE}/available`);
export const createSkill = (cmd: SkillSaveCommand) => post<SkillView>(SKILLS_BASE, cmd);
export const updateSkill = (id: string, cmd: SkillSaveCommand) => put<SkillView>(`${SKILLS_BASE}/${encodeURIComponent(id)}`, cmd);
export const importSkillMarkdown = (markdown: string, overwriteExisting: boolean) =>
  post<SkillView>(`${SKILLS_BASE}/import-markdown`, {markdown, overwriteExisting});
export const exportSkillMarkdown = (idOrCode: string) =>
  get<SkillMarkdownExportView>(`${SKILLS_BASE}/${encodeURIComponent(idOrCode)}/export-markdown`);
export const deleteSkill = (id: string) => request(`${SKILLS_BASE}/${encodeURIComponent(id)}`, {method: 'DELETE'});

// Agents
export const fetchAgentCapabilities = () => get<AiWorkbenchCapabilitiesView>(`${AGENTS_BASE}/capabilities`);
export const fetchAgentModels = () => get<AgentModelOption[]>(`${AGENTS_BASE}/models`);
export const createAgent = (cmd: AgentSaveCommand) => post<AgentView>(AGENTS_BASE, cmd);
export const updateAgent = (id: string, cmd: AgentSaveCommand) => put<AgentView>(`${AGENTS_BASE}/${encodeURIComponent(id)}`, cmd);
export const deleteAgent = (id: string) => request(`${AGENTS_BASE}/${encodeURIComponent(id)}`, {method: 'DELETE'});

// Knowledge Bases selector helper
export const fetchKnowledgeBaseOptions = () =>
  get<AiPageView<{id: string; name: string}>>(`${contextPath}/knowledge-bases`, {page: 0, size: 100}, {notifyOnError: false});

// Conversation Audit
export const fetchAuditConversationDetail = (id: string) =>
  get<ConversationDetailView>(`${CONVERSATIONS_BASE}/${encodeURIComponent(id)}`);
export const deleteAuditConversation = (id: string) =>
  request(`${CONVERSATIONS_BASE}/${encodeURIComponent(id)}`, {method: 'DELETE'});

export type {AgentModelOption, AgentView, ConversationDetailView, ConversationSummaryView};
