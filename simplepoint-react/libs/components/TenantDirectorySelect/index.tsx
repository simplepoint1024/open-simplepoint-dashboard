import {useMemo} from 'react';
import EntitySelect, {type EntitySelectProps, type EntitySelectSource} from '../EntitySelect';
import type {EntityOption} from '../EntitySelect/query';
import {get} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {tenantDirectoryLookupBatches, tenantRoleAuthoritySelectable} from './query';

export type TenantDirectoryKind = 'users' | 'roles' | 'role-ids';
type DirectoryProps<P> = P extends EntitySelectProps ? Omit<P, 'endpoint' | 'source' | 'filters'> : never;
export type TenantDirectorySelectProps = DirectoryProps<EntitySelectProps> & {
  kind: TenantDirectoryKind;
  excludeAdmin?: boolean;
};

type DirectoryItem = {id: string; name: string; value: string};
export async function loadTenantDirectorySelection(kind: TenantDirectoryKind, ids: readonly string[], signal: AbortSignal) {
  const items: DirectoryItem[] = [];
  for (const values of tenantDirectoryLookupBatches(ids)) {
    items.push(...await get<DirectoryItem[]>(`/common/tenant-directory/${kind}/selected`,
      {values: values.join(',')}, {signal, notifyOnError: false}));
  }
  return items;
}

const option = (row: Record<string, unknown>, unnamed: string): EntityOption | undefined =>
  typeof row.value === 'string' && row.value
    ? {value: row.value, label: typeof row.name === 'string' && row.name.trim() ? row.name.trim() : unnamed}
    : undefined;

/** User IDs and role directories use the same authorized, paged, scope-keyed selector. */
export default function TenantDirectorySelect({kind, excludeAdmin = false, ...props}: TenantDirectorySelectProps) {
  const {t, locale} = useI18n();
  const endpoint = `/common/tenant-directory/${kind}`;
  const source = useMemo<EntitySelectSource>(() => {
    const toOption = (row: Record<string, unknown>): EntityOption | undefined => {
      const item = option(row, kind === 'users' ? t('form.userPicker.unnamed', '未设置姓名或邮箱') : String(row.value ?? ''));
      if (item && kind === 'roles' && !tenantRoleAuthoritySelectable(item.value)) return {...item, disabled: true,
        title: t('form.remoteSelect.roleUnsupported', '此角色权限标识无法安全用于流程：含逗号、首尾空白、控制字符或长度超限')};
      return item;
    };
    return {
      key: JSON.stringify(['tenant-directory', kind, excludeAdmin, locale]),
      searchParams: (keyword, page, size) => ({
        keyword: keyword.trim(), page, size,
        ...(kind === 'role-ids' && excludeAdmin ? {excludeAdmin: 'true'} : {}),
      }),
      option: toOption,
      resolve: async (ids, signal) => (await loadTenantDirectorySelection(kind, ids, signal)).flatMap(item => {
        const resolved = toOption(item);
        return resolved ? [resolved] : [];
      }),
    };
  }, [endpoint, kind, excludeAdmin, locale, t]);
  return <EntitySelect {...props} endpoint={endpoint} source={source}/>;
}
