export type ItemStatus = 'TODO' | 'IN_PROGRESS' | 'DONE' | 'CANCELLED';
export interface ChecklistEntry {id: string; title: string; done: boolean}
export interface PersonalItem {
  id: string; version: number; title: string; description: string; category: string;
  priority: number; status: ItemStatus; startAt: string | null; dueAt: string | null;
  completedAt: string | null; pinned: boolean; archived: boolean; deletedAt: string | null;
  checklist: ChecklistEntry[]; createdAt: string; updatedAt: string;
}
export interface PersonalTodo {
  id: string; version: number; title: string; content: string; priority: number;
  status: 'PENDING' | 'DONE' | 'CANCELLED'; dueAt: string | null; completedAt: string | null;
  source: string; linkPath: string | null; createdAt: string;
}
export interface PersonalMessage {
  id: string; version: number; title: string; content: string; priority: number;
  source: string; linkPath: string | null; readAt: string | null; archived: boolean; createdAt: string;
  deletedAt?: string | null;
}
export interface PersonalEvent {id: string; action: string; detail: string | null; createdAt: string}
export interface PersonalOverview {
  activeItems: number; overdueItems: number; pendingTodos: number; unreadMessages: number;
  items: PersonalItem[]; todos: PersonalTodo[]; messages: PersonalMessage[];
}
export const personalApi = '/common/personal';
/** Business deep links must never become external navigation or executable URLs. */
export function safePersonalPath(path: string | null | undefined): path is string {
  return !!path && path.startsWith('/') && !path.startsWith('//') && !/[\\\u0000-\u001f\u007f]/.test(path);
}

function normalizeInternalPath(path: string): string {
  const base = path.trim().replace(/^#/, '').split(/[?#]/, 1)[0] || '/';
  return base.length > 1 ? base.replace(/\/+$/, '') : base;
}

/** Checks whether a safe relative link resolves to a route registered in the active workspace. */
export function isAuthorizedInternalPath(
  path: string | null | undefined,
  availablePaths?: ReadonlySet<string>,
): path is string {
  if (!safePersonalPath(path)) return false;
  if (!availablePaths) return true;
  return availablePaths.has(normalizeInternalPath(path));
}

/** Extracts the target personal item ID from legacy `/my/items?item=<id>` message deep links. */
export function personalItemIdFromPath(path: string | null | undefined): string | null {
  if (!safePersonalPath(path)) return null;
  const raw = path.split('#', 1)[0];
  const queryIndex = raw.indexOf('?');
  if (queryIndex < 0) return null;
  if (normalizeInternalPath(raw.slice(0, queryIndex)) !== '/my/items') return null;
  const id = new URLSearchParams(raw.slice(queryIndex + 1)).get('item')?.trim();
  return id || null;
}
