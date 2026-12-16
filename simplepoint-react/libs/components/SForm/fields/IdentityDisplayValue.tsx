import {get} from '@simplepoint/shared/api/methods';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageActive} from '@simplepoint/shared/page/hooks';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {loadTenantDirectorySelection, type TenantDirectoryKind} from '../../TenantDirectorySelect';

export type DisplayIdentitySpec = {
  kind: 'user' | 'role' | 'organization' | 'tenant';
  directory?: string;
  multiple?: boolean;
};

function parseIds(value: unknown, multiple?: boolean): string[] {
  if (Array.isArray(value)) {
    return value.filter((item): item is string => typeof item === 'string' && item.trim().length > 0).map(item => item.trim());
  }
  if (typeof value !== 'string') return [];
  const trimmed = value.trim();
  if (!trimmed || trimmed === '***') return [];
  if (multiple && trimmed.startsWith('[')) {
    try {
      const parsed = JSON.parse(trimmed);
      if (Array.isArray(parsed)) {
        return parsed.filter((item): item is string => typeof item === 'string' && item.trim().length > 0).map(item => item.trim());
      }
    } catch {
      // Fallback to raw scalar token.
    }
  }
  return [trimmed];
}

type DirectoryItem = {id?: unknown; name?: unknown};

function extractDirectoryRows(result: unknown): DirectoryItem[] {
  if (Array.isArray(result)) {
    return result as DirectoryItem[];
  }
  if (result && typeof result === 'object' && 'content' in result) {
    const content = (result as {content?: unknown}).content;
    if (Array.isArray(content)) {
      return content as DirectoryItem[];
    }
  }
  return [];
}

async function resolveIdentityLabels(
  identity: DisplayIdentitySpec,
  ids: readonly string[],
  signal: AbortSignal,
): Promise<Map<string, string>> {
  const labels = new Map<string, string>();
  if (!ids.length) return labels;
  if (identity.kind === 'user') {
    try {
      const rows = await loadTenantDirectorySelection('users', ids, signal);
      for (const row of rows) {
        if (row.value && row.name?.trim()) labels.set(row.value, row.name.trim());
      }
    } catch {
      // Fallback for accounts directory or restricted members.
    }
    return labels;
  }
  if (identity.kind === 'role') {
    const kind: TenantDirectoryKind = identity.directory === 'tenant-ids' ? 'role-ids' : 'roles';
    try {
      const rows = await loadTenantDirectorySelection(kind, ids, signal);
      for (const row of rows) {
        if (row.value && row.name?.trim()) labels.set(row.value, row.name.trim());
      }
    } catch {
      // Ignore unauthorized role lookup gracefully.
    }
    return labels;
  }
  if (identity.kind === 'organization') {
    try {
      const result = await get<unknown>('/common/platform/organizations/options',
        {ids: ids.join(','), page: 0, size: Math.min(50, ids.length)}, {signal, notifyOnError: false});
      const rows = extractDirectoryRows(result);
      for (const row of rows) {
        if (typeof row?.id === 'string' && typeof row?.name === 'string' && row.name.trim()) {
          labels.set(row.id, row.name.trim());
        }
      }
    } catch {
      // Ignore unauthorized org lookup gracefully.
    }
    return labels;
  }
  if (identity.kind === 'tenant') {
    const endpoint = identity.directory === 'platform' ? '/common/platform/tenants' : '/common/current-directory/tenants';
    try {
      const result = await get<unknown>(endpoint, {page: 0, size: 50}, {signal, notifyOnError: false});
      const rows = extractDirectoryRows(result);
      for (const row of rows) {
        if (typeof row?.id === 'string' && typeof row?.name === 'string' && row.name.trim()) {
          labels.set(row.id, row.name.trim());
        }
      }
    } catch {
      // Ignore unauthorized tenant lookup gracefully.
    }
  }
  return labels;
}

/** Read-only identity display resolver for auto-filled or locked user/org/role/tenant fields. */
export default function IdentityDisplayValue({value, identity}: {value: unknown; identity: DisplayIdentitySpec}) {
  const {t} = useI18n();
  const active = usePageActive();
  const ids = parseIds(value, identity.multiple);
  const key = JSON.stringify([identity.kind, identity.directory ?? '', ids]);
  const query = useOwnedData(
    ['form-identity-display', key],
    ({signal}) => resolveIdentityLabels(identity, ids, signal),
    {enabled: active && ids.length > 0, retry: false, staleTime: 60_000},
  );
  if (!ids.length) return <>{value === '***' ? '***' : '—'}</>;
  if (active && query.isPending) return <span aria-busy="true">{t('loading', '加载中...')}</span>;
  const resolved = query.data;
  return <>{ids.map(id => resolved?.get(id) ?? id).join('、')}</>;
}
