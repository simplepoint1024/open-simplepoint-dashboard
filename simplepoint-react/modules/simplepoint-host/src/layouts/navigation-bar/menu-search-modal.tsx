import type {RouteInfo} from '@/store/routes';
import {hasVisibleNavigation} from '@/store/routes/visibility';

export interface OpenTabSearchItem {
  path: string;
  label: string;
  icon?: string;
}

export interface MenuSearchEntry {
  id: string;
  path: string;
  label: string;
  breadcrumbs: string[];
  icon?: string;
  openedTab: boolean;
}

type TranslateFn = (key: string, fallback: string) => string;

function resolveParentLabel(m: RouteInfo, t: TranslateFn): string {
  return t(m.title || '', m.label || m.title || '');
}

function resolveLeafLabel(item: RouteInfo, t: TranslateFn): string {
  return t(item.title || '', item.label || item.title || '');
}

function collectRouteEntries(
  nodes: RouteInfo[],
  trail: string[],
  t: TranslateFn,
  out: MenuSearchEntry[],
): void {
  for (const node of nodes) {
    const children = node.children ?? [];
    if (children.length > 0) {
      const childOut: MenuSearchEntry[] = [];
      const parentTitle = resolveParentLabel(node, t);
      const nextTrail = parentTitle ? [...trail, parentTitle] : trail;
      collectRouteEntries(children, nextTrail, t, childOut);
      if (!hasVisibleNavigation(node, childOut.length)) continue;
      out.push(...childOut);
      continue;
    }
    if (!hasVisibleNavigation(node, 0)) continue;
    if (node.routeKind === 'divider' || !node.path || node.disabled) continue;
    const label = resolveLeafLabel(node, t) || node.path;
    out.push({
      id: `menu:${node.uuid ?? node.id ?? node.path}`,
      path: node.path,
      label,
      breadcrumbs: trail,
      icon: node.icon,
      openedTab: false,
    });
  }
}

/** Builds searchable menu & open-tab entries with resolved localized titles and breadcrumb trails. */
export function buildMenuSearchEntries(
  menus: RouteInfo[],
  openTabs: OpenTabSearchItem[],
  t: TranslateFn,
): MenuSearchEntry[] {
  const leafEntries: MenuSearchEntry[] = [];
  collectRouteEntries(menus, [], t, leafEntries);

  const byPath = new Map<string, MenuSearchEntry>();
  for (const entry of leafEntries) {
    if (!byPath.has(entry.path)) {
      byPath.set(entry.path, entry);
    }
  }

  const result: MenuSearchEntry[] = [];
  const seen = new Set<string>();

  for (const tab of openTabs) {
    if (!tab.path || seen.has(tab.path)) continue;
    seen.add(tab.path);
    const matched = byPath.get(tab.path);
    result.push({
      id: `tab:${tab.path}`,
      path: tab.path,
      label: tab.label || matched?.label || tab.path,
      breadcrumbs: matched?.breadcrumbs ?? [],
      icon: tab.icon ?? matched?.icon,
      openedTab: true,
    });
  }

  for (const entry of leafEntries) {
    if (seen.has(entry.path)) continue;
    seen.add(entry.path);
    result.push(entry);
  }

  return result;
}

function subsequenceScore(text: string, query: string): number {
  let qi = 0;
  let consecutive = 0;
  let bonus = 0;
  for (let i = 0; i < text.length && qi < query.length; i += 1) {
    if (text[i] === query[qi]) {
      qi += 1;
      consecutive += 1;
      bonus += consecutive;
    } else {
      consecutive = 0;
    }
  }
  return qi === query.length ? 10 + Math.min(bonus, 25) : 0;
}

function scoreMenuEntry(entry: MenuSearchEntry, queryLower: string, tokens: string[]): number {
  const label = entry.label.toLowerCase();
  const path = entry.path.toLowerCase();
  const breadcrumb = entry.breadcrumbs.join(' / ').toLowerCase();
  const combined = `${label} ${breadcrumb} ${path}`;

  if (label === queryLower) return 120 + (entry.openedTab ? 5 : 0);
  if (label.startsWith(queryLower)) return 100 + (entry.openedTab ? 5 : 0);
  if (label.includes(queryLower)) return 85 + (entry.openedTab ? 5 : 0);
  if (breadcrumb.includes(queryLower)) return 65 + (entry.openedTab ? 5 : 0);
  if (path.includes(queryLower)) return 55 + (entry.openedTab ? 5 : 0);

  if (tokens.length > 1 && tokens.every(token => combined.includes(token))) {
    return 50 + (entry.openedTab ? 5 : 0);
  }

  const subLabel = subsequenceScore(label, queryLower);
  if (subLabel > 0) return subLabel + (entry.openedTab ? 3 : 0);

  const subPath = subsequenceScore(path, queryLower);
  return subPath > 0 ? Math.max(1, subPath - 5) : 0;
}

/** Client-side fuzzy matcher over authorized menus and open tabs (title, breadcrumbs, path). */
export function filterMenuSearchEntries(entries: MenuSearchEntry[], rawQuery: string, limit = 12): MenuSearchEntry[] {
  const query = rawQuery.trim().toLowerCase();
  if (!query) {
    return entries.slice(0, limit);
  }
  const tokens = query.split(/\s+/).filter(Boolean);
  return entries
    .map(entry => ({entry, score: scoreMenuEntry(entry, query, tokens)}))
    .filter(item => item.score > 0)
    .sort((a, b) => b.score - a.score || a.entry.label.localeCompare(b.entry.label))
    .slice(0, limit)
    .map(item => item.entry);
}
