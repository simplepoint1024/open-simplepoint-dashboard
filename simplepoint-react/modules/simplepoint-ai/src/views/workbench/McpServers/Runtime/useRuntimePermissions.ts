import api from '@/api';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useEffect} from 'react';

export type RuntimePermissions = {
  viewRuntime: boolean;
  viewNodes: boolean;
  managePools: boolean;
  manageWorkloads: boolean;
  manageSecrets: boolean;
};

export function useRuntimePermissions() {
  const config = api['ai-workbench.mcp-servers'];
  const {t, ensure, locale} = useI18n();
  const query = useData(
    [config.baseUrl, 'workbench-permissions'],
    ({signal}) =>
      get<RuntimePermissions>(`${config.baseUrl}/workbench-permissions`, undefined, {
        signal,
        notifyOnError: false,
      }),
    {retry: false, staleTime: 30_000, gcTime: 120_000},
  );

  useEffect(() => {
    void ensure(config.i18nNamespaces);
  }, [config.i18nNamespaces, ensure, locale]);

  const error = query.error
    ? resolveApiErrorMessage(query.error, t('ai.mcp.center.error.permissions', 'MCP 中心权限加载失败'))
    : undefined;

  return {
    config,
    t,
    permissions: query.error ? undefined : query.data,
    loading: query.isFetching,
    error,
    retry: () => {
      void query.refetch();
    },
  };
}
