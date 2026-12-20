import {isHttpError} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';

export type SearchCategoryKey =
  | 'navigation'
  | 'policy'
  | 'announcement'
  | 'news'
  | 'contact'
  | 'approval'
  | 'knowledge';

export interface SearchResultItem {
  id: string;
  category: SearchCategoryKey;
  title: string;
  snippet?: string;
  path: string;
  icon?: string;
  badge?: string;
  openedTab?: boolean;
  timestamp?: string;
}

export interface SearchSection {
  key: SearchCategoryKey;
  items: SearchResultItem[];
}

const RECENT_STORAGE_KEY = 'sp.globalSearch.recent';
const MAX_RECENT_QUERIES = 6;
const UNIFIED_FALLBACK_TTL_MS = 60_000;

let unifiedSearchFallbackUntil = 0;

export function readRecentSearchQueries(): string[] {
  try {
    const raw = localStorage.getItem(RECENT_STORAGE_KEY);
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
      .slice(0, MAX_RECENT_QUERIES);
  } catch {
    // Ignore storage read failures in restricted browser environments.
    return [];
  }
}

export function saveRecentSearchQuery(query: string): string[] {
  const normalized = query.trim();
  if (!normalized) return readRecentSearchQueries();
  const next = [normalized, ...readRecentSearchQueries().filter(item => item !== normalized)].slice(
    0,
    MAX_RECENT_QUERIES,
  );
  try {
    localStorage.setItem(RECENT_STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Ignore storage quota errors when persisting recent search queries.
  }
  return next;
}

export function clearRecentSearchQueries(): void {
  try {
    localStorage.removeItem(RECENT_STORAGE_KEY);
  } catch {
    // Ignore storage cleanup errors in restricted environments.
  }
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value && typeof value === 'object' && !Array.isArray(value) ? (value as Record<string, unknown>) : null;
}

function asString(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined;
}

function extractArray(payload: unknown): Record<string, unknown>[] {
  if (Array.isArray(payload)) {
    return payload.map(asRecord).filter((item): item is Record<string, unknown> => item !== null);
  }
  const obj = asRecord(payload);
  if (!obj) return [];
  const inner = obj.content ?? obj.items ?? obj.records ?? obj.results ?? obj.data;
  if (Array.isArray(inner)) {
    return inner.map(asRecord).filter((item): item is Record<string, unknown> => item !== null);
  }
  const nested = asRecord(obj.data);
  if (nested) {
    return extractArray(nested);
  }
  return [];
}

function normalizeCategoryKey(raw?: string): SearchCategoryKey | null {
  const value = (raw ?? '').trim().toLowerCase();
  if (!value) return null;
  if (value.includes('polic') || value.includes('regulation') || value === '规章制度') return 'policy';
  if (value.includes('announce') || value.includes('notice') || value === '通知公告') return 'announcement';
  if (value.includes('news') || value.includes('article') || value === '新闻动态') return 'news';
  if (value.includes('contact') || value.includes('member') || value.includes('user') || value === '通讯录成员') {
    return 'contact';
  }
  if (
    value.includes('approval') ||
    value.includes('workflow') ||
    value.includes('todo') ||
    value.includes('task') ||
    value.includes('inbox') ||
    value === '审批待办'
  ) {
    return 'approval';
  }
  if (value.includes('knowledge') || value.includes('kb') || value.includes('doc') || value === '知识库') {
    return 'knowledge';
  }
  if (value.includes('nav') || value.includes('menu') || value.includes('route')) return 'navigation';
  return null;
}

function defaultRouteForCategory(category: SearchCategoryKey): string {
  switch (category) {
    case 'policy':
      return '/content/policies';
    case 'announcement':
      return '/content/announcements';
    case 'news':
      return '/content/news';
    case 'contact':
      return '/contacts/directory';
    case 'approval':
      return '/my/todos';
    case 'knowledge':
      return '/ai/workbench/knowledge-bases';
    case 'navigation':
      return '/dashboard';
  }
}

function normalizeSafeRoute(candidate: string | undefined, category: SearchCategoryKey): string {
  if (!candidate) return defaultRouteForCategory(category);
  const trimmed = candidate.trim();
  if (trimmed.startsWith('#/')) return trimmed.slice(1);
  if (trimmed.startsWith('/') && !trimmed.startsWith('//')) return trimmed;
  return defaultRouteForCategory(category);
}

function mapGenericRecord(
  record: Record<string, unknown>,
  fallbackCategory: SearchCategoryKey,
  idx: number,
): SearchResultItem | null {
  const category = normalizeCategoryKey(asString(record.category) ?? asString(record.type)) ?? fallbackCategory;
  const title =
    asString(record.title) ??
    asString(record.name) ??
    asString(record.instanceTitle) ??
    asString(record.taskName) ??
    asString(record.code);
  if (!title) return null;

  const id = asString(record.id) ?? asString(record.userId) ?? asString(record.taskId) ?? `${category}-${idx}`;
  const snippet =
    asString(record.snippet) ??
    asString(record.subtitle) ??
    asString(record.summary) ??
    asString(record.description) ??
    asString(record.documentNumber) ??
    asString(record.definitionName) ??
    [asString(record.orgName), asString(record.jobTitle)].filter(Boolean).join(' · ');
  const badge =
    asString(record.badge) ??
    asString(record.versionLabel) ??
    asString(record.channel) ??
    asString(record.status);
  const path = normalizeSafeRoute(
    asString(record.path) ?? asString(record.url) ?? asString(record.route),
    category,
  );
  const timestamp =
    asString(record.updatedAt) ?? asString(record.publishAt) ?? asString(record.createdAt) ?? asString(record.time);

  return {
    id: `${category}:${id}`,
    category,
    title,
    snippet: snippet || undefined,
    path,
    badge,
    timestamp,
  };
}

function parseUnifiedSearchPayload(payload: unknown): SearchSection[] {
  const root = asRecord(payload);
  if (!root) return [];
  const data = asRecord(root.data) ?? root;
  const grouped = new Map<SearchCategoryKey, SearchResultItem[]>();

  const pushItem = (item: SearchResultItem | null) => {
    if (!item) return;
    const list = grouped.get(item.category) ?? [];
    list.push(item);
    grouped.set(item.category, list);
  };

  const categories = data.categories ?? data.groups ?? data.sections;
  if (Array.isArray(categories)) {
    for (const rawSection of categories) {
      const sectionObj = asRecord(rawSection);
      if (!sectionObj) continue;
      const cat =
        normalizeCategoryKey(
          asString(sectionObj.key) ??
            asString(sectionObj.category) ??
            asString(sectionObj.type) ??
            asString(sectionObj.label),
        ) ?? 'policy';
      const items = extractArray(sectionObj.items ?? sectionObj.results ?? sectionObj.content);
      items.forEach((item, idx) => pushItem(mapGenericRecord(item, cat, idx)));
    }
  }

  const flat = data.items ?? data.results ?? data.hits;
  if (Array.isArray(flat)) {
    flat.forEach((entry, idx) => {
      const obj = asRecord(entry);
      if (!obj) return;
      const cat = normalizeCategoryKey(asString(obj.category) ?? asString(obj.type)) ?? 'policy';
      pushItem(mapGenericRecord(obj, cat, idx));
    });
  }

  const directMappings: Array<[string, SearchCategoryKey]> = [
    ['policies', 'policy'],
    ['announcements', 'announcement'],
    ['news', 'news'],
    ['contacts', 'contact'],
    ['members', 'contact'],
    ['approvals', 'approval'],
    ['todos', 'approval'],
    ['tasks', 'approval'],
    ['workflows', 'approval'],
    ['knowledge', 'knowledge'],
    ['knowledgeBases', 'knowledge'],
  ];
  for (const [field, cat] of directMappings) {
    if (data[field]) {
      extractArray(data[field]).forEach((item, idx) => pushItem(mapGenericRecord(item, cat, idx)));
    }
  }

  const order: SearchCategoryKey[] = ['policy', 'announcement', 'news', 'contact', 'approval', 'knowledge'];
  return order
    .map(key => ({key, items: grouped.get(key) ?? []}))
    .filter(section => section.items.length > 0);
}

const silentOptions = (signal?: AbortSignal) => ({
  notifyOnError: false,
  signal,
  timeoutMs: 8000,
});

async function safeGetArray(
  url: string,
  params: Record<string, string | number>,
  signal?: AbortSignal,
): Promise<Record<string, unknown>[]> {
  try {
    const res = await get<unknown>(url, params, silentOptions(signal));
    return extractArray(res);
  } catch {
    // Ignore 403/404 or module-unavailable failures per category during fallback fan-out.
    return [];
  }
}

async function fetchApprovalFallback(query: string, signal?: AbortSignal): Promise<Record<string, unknown>[]> {
  try {
    const res = await get<unknown>(
      '/workflow/center/inbox',
      {keyword: query, page: 0, size: 5},
      silentOptions(signal),
    );
    const items = extractArray(res);
    if (items.length > 0) return items;
  } catch {
    // Fall back to canonical workflow pending-task endpoint when /workflow/center/inbox is unavailable.
  }
  return safeGetArray('/workflow/tasks/pending', {keyword: query, page: 0, size: 5}, signal);
}

async function fetchFallbackCategories(query: string, signal?: AbortSignal): Promise<SearchSection[]> {
  const [policies, announcements, news, contacts, approvals, knowledge] = await Promise.all([
    safeGetArray('/common/content/policies', {title: query, page: 0, size: 5}, signal),
    safeGetArray('/common/content/announcements', {title: query, page: 0, size: 5}, signal),
    safeGetArray('/common/content/news', {title: query, page: 0, size: 5}, signal),
    safeGetArray('/common/contacts/members', {keyword: query, page: 0, size: 5}, signal),
    fetchApprovalFallback(query, signal),
    safeGetArray('/ai/workbench/knowledge-bases', {name: query, page: 0, size: 5}, signal),
  ]);

  const sections: SearchSection[] = [
    {
      key: 'policy',
      items: policies
        .map((rec, idx) => mapGenericRecord(rec, 'policy', idx))
        .filter((item): item is SearchResultItem => item !== null),
    },
    {
      key: 'announcement',
      items: announcements
        .map((rec, idx) => mapGenericRecord(rec, 'announcement', idx))
        .filter((item): item is SearchResultItem => item !== null),
    },
    {
      key: 'news',
      items: news
        .map((rec, idx) => mapGenericRecord(rec, 'news', idx))
        .filter((item): item is SearchResultItem => item !== null),
    },
    {
      key: 'contact',
      items: contacts
        .map((rec, idx): SearchResultItem | null => {
          const name = asString(rec.name);
          if (!name) return null;
          const nickname = asString(rec.nickname);
          const snippet = [asString(rec.orgName), asString(rec.jobTitle), asString(rec.workLocation)]
            .filter(Boolean)
            .join(' · ');
          return {
            id: `contact:${asString(rec.userId) ?? idx}`,
            category: 'contact',
            title: nickname && nickname !== name ? `${name} (${nickname})` : name,
            snippet: snippet || undefined,
            path: '/contacts/directory',
            badge: rec.departmentLeader === true ? '负责人' : undefined,
          };
        })
        .filter((item): item is SearchResultItem => item !== null),
    },
    {
      key: 'approval',
      items: approvals
        .map((rec, idx): SearchResultItem | null => {
          const title = asString(rec.instanceTitle) ?? asString(rec.title) ?? asString(rec.name);
          if (!title) return null;
          const taskId = asString(rec.taskId) ?? asString(rec.id);
          const snippet = [asString(rec.definitionName), asString(rec.taskName) ?? asString(rec.name)]
            .filter(Boolean)
            .join(' · ');
          return {
            id: `approval:${taskId ?? idx}`,
            category: 'approval',
            title,
            snippet: snippet || undefined,
            path: taskId ? `/my/todos?task=${encodeURIComponent(taskId)}` : '/my/todos',
            badge: asString(rec.instanceStatus) ?? asString(rec.outcome),
            timestamp: asString(rec.createdAt),
          };
        })
        .filter((item): item is SearchResultItem => item !== null),
    },
    {
      key: 'knowledge',
      items: knowledge
        .map((rec, idx) => mapGenericRecord(rec, 'knowledge', idx))
        .filter((item): item is SearchResultItem => item !== null),
    },
  ];

  return sections.filter(section => section.items.length > 0);
}

/**
 * Executes unified server search via `GET /common/search?q=<encoded>&limit=6`,
 * automatically falling back to bounded per-domain endpoints if `/common/search` returns 404/501.
 */
export async function fetchUnifiedServerSearch(
  query: string,
  signal?: AbortSignal,
): Promise<SearchSection[]> {
  const trimmed = query.trim();
  if (!trimmed) return [];

  const now = Date.now();
  if (now >= unifiedSearchFallbackUntil) {
    try {
      const payload = await get<unknown>(
        `/common/search?q=${encodeURIComponent(trimmed)}&limit=6`,
        undefined,
        silentOptions(signal),
      );
      if (signal?.aborted) return [];
      return parseUnifiedSearchPayload(payload);
    } catch (error) {
      if (signal?.aborted) return [];
      if (isHttpError(error) && (error.status === 404 || error.status === 405 || error.status === 501)) {
        unifiedSearchFallbackUntil = Date.now() + UNIFIED_FALLBACK_TTL_MS;
      } else if (isHttpError(error) && (error.status === 401 || error.status === 403)) {
        return [];
      }
      // Fall through to per-category fan-out fallback.
    }
  }

  if (signal?.aborted) return [];
  return fetchFallbackCategories(trimmed, signal);
}
