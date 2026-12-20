import {request} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import type {
  AgentModelOption,
  AgentView,
  AiPageView,
  AssistantChatCommand,
  AssistantStreamEvent,
  AssistantTurnResult,
  ConversationDetailView,
  ConversationSummaryView,
  UserMemoryView,
} from './types';

const ASSISTANT_BASE = '/ai/assistant';

export async function fetchAssistantAgents(surface?: string, signal?: AbortSignal): Promise<AgentView[]> {
  const res = await get<AgentView[]>(
    `${ASSISTANT_BASE}/agents`,
    surface ? {surface} : undefined,
    {signal, notifyOnError: false},
  );
  return Array.isArray(res) ? res : [];
}

export async function fetchAssistantModels(signal?: AbortSignal): Promise<AgentModelOption[]> {
  const res = await get<AgentModelOption[]>(`${ASSISTANT_BASE}/models`, undefined, {signal, notifyOnError: false});
  return Array.isArray(res) ? res : [];
}

export async function fetchMyConversations(page = 0, size = 20): Promise<AiPageView<ConversationSummaryView>> {
  return get<AiPageView<ConversationSummaryView>>(`${ASSISTANT_BASE}/conversations`, {page, size});
}

export async function fetchConversationDetail(conversationId: string): Promise<ConversationDetailView> {
  return get<ConversationDetailView>(`${ASSISTANT_BASE}/conversations/${encodeURIComponent(conversationId)}`);
}

export async function deleteConversation(conversationId: string): Promise<void> {
  await request(`${ASSISTANT_BASE}/conversations/${encodeURIComponent(conversationId)}`, {method: 'DELETE'});
}

export async function decidePendingToolAction(
  actionId: string,
  decision: 'APPROVE' | 'REJECT',
  modifiedArgumentsJson?: string,
): Promise<AssistantTurnResult> {
  return post<AssistantTurnResult>(`${ASSISTANT_BASE}/actions/${encodeURIComponent(actionId)}/decision`, {
    decision,
    modifiedArgumentsJson,
  });
}

export async function fetchUserMemories(): Promise<UserMemoryView[]> {
  const res = await get<UserMemoryView[]>(`${ASSISTANT_BASE}/memories`, undefined, {notifyOnError: false});
  return Array.isArray(res) ? res : [];
}

export async function saveUserMemory(memoryKey: string, memoryValue: string, agentId?: string | null): Promise<UserMemoryView> {
  return post<UserMemoryView>(`${ASSISTANT_BASE}/memories`, {agentId: agentId ?? null, memoryKey, memoryValue});
}

export async function deleteUserMemory(id: string): Promise<void> {
  await request(`${ASSISTANT_BASE}/memories/${encodeURIComponent(id)}`, {method: 'DELETE'});
}

/** Streams a multi-step ReAct agent turn over SSE, emitting reasoning, tool traces, HITL requests, citations, and text deltas. */
export async function streamAssistantChat(
  command: AssistantChatCommand,
  onEvent: (event: AssistantStreamEvent) => void,
  signal: AbortSignal,
): Promise<void> {
  const response = await post<Response>(`${ASSISTANT_BASE}/chat/stream`, command, {
    responseType: 'response',
    timeoutMs: 310_000,
    signal,
    notifyOnError: false,
  });
  if (!response.body) {
    throw new Error('SSE stream body unavailable');
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let dataLines: string[] = [];
  let done = false;

  const flush = () => {
    const raw = dataLines.join('\n').trim();
    dataLines = [];
    if (!raw || raw === '[DONE]') return;
    try {
      const parsed = JSON.parse(raw) as AssistantStreamEvent;
      if (parsed && typeof parsed === 'object' && typeof parsed.type === 'string') {
        onEvent(parsed);
      }
    } catch {
      // Ignore malformed trailing SSE heartbeat chunks.
    }
  };

  const onAbort = () => {
    void reader.cancel().catch(() => undefined);
  };
  signal.addEventListener('abort', onAbort, {once: true});
  try {
    while (!done) {
      const chunk = await reader.read();
      done = chunk.done;
      signal.throwIfAborted();
      buffer += decoder.decode(chunk.value, {stream: !done});
      let start = 0;
      for (let i = 0; i < buffer.length; i++) {
        const ch = buffer[i];
        if (ch !== '\r' && ch !== '\n') continue;
        if (ch === '\r' && i === buffer.length - 1 && !done) break;
        const line = buffer.slice(start, i);
        if (!line) {
          flush();
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).replace(/^ /, ''));
        }
        if (ch === '\r' && buffer[i + 1] === '\n') i++;
        start = i + 1;
      }
      buffer = buffer.slice(start);
    }
    if (dataLines.length > 0) flush();
  } finally {
    signal.removeEventListener('abort', onAbort);
    if (!done) await reader.cancel().catch(() => undefined);
    reader.releaseLock();
  }
}
