import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';

export type Directory = {id: string; parentId?: string | null; name: LocalizedText; icon?: string; sort?: number};
export type Page = {id: string; directoryId?: string | null; name: LocalizedText; sort?: number};
export type Navigation = {tenantParentCode?: string | null; name: LocalizedText; directories: Directory[]; pages: Page[]; description?: string};
export type MenuEntry = {key: string; id: string; parent: string | null; sort: number; name: LocalizedText} &
  ({kind: 'directory'; value: Directory} | {kind: 'page'; value: Page});

export function menuEntries(navigation: Navigation, pageOrder: ReadonlyMap<string, number>): MenuEntry[] {
  return [
    ...navigation.directories.map((value, index) => ({kind: 'directory' as const, value, id: value.id,
      key: 'directory:' + value.id, parent: value.parentId ?? null, sort: value.sort ?? index, name: value.name})),
    ...navigation.pages.map((value, index) => ({kind: 'page' as const, value, id: value.id,
      key: 'page:' + value.id, parent: value.directoryId ?? null, sort: value.sort ?? pageOrder.get(value.id) ?? index, name: value.name})),
  ].sort((left, right) => left.sort - right.sort);
}

export function containsDirectory(entries: MenuEntry[], ancestor: string, parent: string | null): boolean {
  const parents = new Map(entries.filter(item => item.kind === 'directory').map(item => [item.id, item.parent]));
  const seen = new Set<string>();
  for (let cursor = parent; cursor && !seen.has(cursor); cursor = parents.get(cursor) ?? null) {
    if (cursor === ancestor) return true;
    seen.add(cursor);
  }
  return false;
}

/** Changes only the affected sibling orders. The authored order includes both pages and folders. */
export function moveMenuEntry(navigation: Navigation, entries: MenuEntry[], key: string, parent: string | null,
  sibling?: {key: string; after: boolean}): Navigation | undefined {
  const entry = entries.find(item => item.key === key);
  if (!entry || (parent && !entries.some(item => item.kind === 'directory' && item.id === parent))
    || (entry.kind === 'directory' && containsDirectory(entries, entry.id, parent))) return;
  const target = entries.filter(item => item.parent === parent && item.key !== key);
  const index = sibling ? target.findIndex(item => item.key === sibling.key) : target.length;
  if (index < 0) return;
  target.splice(index + (sibling?.after ? 1 : 0), 0, {...entry, parent});
  const previous = entries.filter(item => item.parent === entry.parent);
  if (entry.parent === parent && target.every((item, position) => item.key === previous[position]?.key)) return navigation;

  const changed = new Map<string, {parent: string | null; sort: number}>();
  target.forEach((item, sort) => changed.set(item.key, {parent, sort}));
  if (entry.parent !== parent) previous.filter(item => item.key !== key)
    .forEach((item, sort) => changed.set(item.key, {parent: item.parent, sort}));

  const directories = navigation.directories.map(item => {
    const value = changed.get('directory:' + item.id);
    return value ? {...item, parentId: value.parent, sort: value.sort} : item;
  });
  const parents = new Map(directories.map(item => [item.id, item.parentId]));
  for (const directory of directories) {
    let depth = 0;
    for (let id: string | null | undefined = directory.id; id; id = parents.get(id)) {
      if (++depth > 7) return;
    }
  }
  return {...navigation, directories, pages: navigation.pages.map(item => {
    const value = changed.get('page:' + item.id);
    return value ? {...item, directoryId: value.parent, sort: value.sort} : item;
  })};
}
