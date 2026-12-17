import TableActions from '@simplepoint/components/Table/Actions';
import api from '@/api';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import EntitySelect from '@simplepoint/components/EntitySelect';
import {readyServerFilters} from './Runtime/runtimeQueries';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, useData} from '@simplepoint/shared/api/methods';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useOperationScope} from './Runtime/useOperationScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {normalizePage, type RawPage} from '@simplepoint/shared/types/request';
import {Alert, App, Space} from 'antd';
import {useCallback, useEffect, useRef, useState} from 'react';
import {CapabilityInvocationModals} from './CapabilityInvocationModals';
import {CapabilitySnapshotDiffModal} from './CapabilitySnapshotDiffModal';
import {CapabilityTabs} from './CapabilityTabs';
import {
  resolveCapabilityPermissions,
  type McpCapabilitiesProps,
  type McpCapabilityPermissions,
  type McpCapabilitySnapshotDetails,
  type McpCapabilitySnapshotSummary,
  type McpPrompt,
  type McpResource,
  type McpResourceTemplate,
  type McpServer,
  type McpTool,
  type SnapshotComparison,
} from './capabilityModels';
import {useCapabilityInvocation} from './useCapabilityInvocation';

const McpCapabilities = ({initialServerId}: McpCapabilitiesProps = {}) => {
  const config = api['ai-workbench.mcp-servers'];
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const operation = useOperationScope();
  const [serverId, setServerId] = useState<string | undefined>(initialServerId);
  const [snapshotComparison, setSnapshotComparison] = useState<SnapshotComparison>();
  const [snapshotLoading, setSnapshotLoading] = useState(false);
  const snapshotRequest = useRef<AbortController | undefined>(undefined);

  const permissionsQuery = useData(
    [config.baseUrl, 'workbench-permissions'],
    ({signal}) => get<McpCapabilityPermissions>(config.baseUrl + '/workbench-permissions', {}, {signal}),
    {retry: false, staleTime: 30_000, gcTime: 120_000},
  );
  const permissions = resolveCapabilityPermissions(permissionsQuery.data, permissionsQuery.error);

  const invocation = useCapabilityInvocation({
    baseUrl: config.baseUrl,
    serverId,
    permissions,
    operation,
    t,
  });

  const directory = useData(
    ['mcp-capability-directory', config.baseUrl],
    async ({signal}) => {
      const page = await get<RawPage<McpServer>>(config.baseUrl, {page: 0, size: 1, ...readyServerFilters}, {signal});
      return {firstId: normalizePage(page).content[0]?.id};
    },
    {enabled: permissions.viewCapabilities, retry: false},
  );
  const serverLoadError =
    directory.error || permissionsQuery.error
      ? resolveApiErrorMessage(
          directory.error || permissionsQuery.error,
          t('ai.mcp.tools.error.loadServers', 'MCP Server 列表加载失败'),
        )
      : undefined;

  usePageRetention(false, invocation.calling || invocation.hasOpenDialog || !!snapshotComparison);

  const capabilities = useData(
    ['mcp-capabilities', config.baseUrl, serverId],
    async ({signal}) => {
      const [tools, resources, resourceTemplates, prompts] = await Promise.all([
        get<McpTool[]>(`${config.baseUrl}/${serverId}/tools`, undefined, {signal}),
        get<McpResource[]>(`${config.baseUrl}/${serverId}/resources`, undefined, {signal}),
        get<McpResourceTemplate[]>(`${config.baseUrl}/${serverId}/resource-templates`, undefined, {signal}),
        get<McpPrompt[]>(`${config.baseUrl}/${serverId}/prompts`, undefined, {signal}),
      ]);
      return {tools, resources, resourceTemplates, prompts};
    },
    {enabled: Boolean(serverId) && permissions.viewCapabilities, retry: false},
  );
  const history = useRemoteList<McpCapabilitySnapshotSummary>(
    `${config.baseUrl}/${encodeURIComponent(serverId ?? '')}/snapshots`,
    Boolean(serverId) && permissions.viewCapabilities && operation.selected,
  );

  const tools = capabilities.data?.tools ?? [];
  const resources = capabilities.data?.resources ?? [];
  const resourceTemplates = capabilities.data?.resourceTemplates ?? [];
  const prompts = capabilities.data?.prompts ?? [];
  const loading = capabilities.isFetching;
  const capabilityLoadError =
    capabilities.error || history.error
      ? resolveApiErrorMessage(capabilities.error || history.error, t('ai.mcp.tools.error.load', 'MCP 能力快照加载失败'))
      : undefined;

  const loadCapabilities = useCallback(() => {
    void capabilities.refetch();
    history.retry();
  }, [capabilities, history]);

  useEffect(() => {
    void ensure(config.i18nNamespaces);
  }, [config.i18nNamespaces, ensure, locale]);

  useEffect(() => {
    if (initialServerId) setServerId(initialServerId);
  }, [initialServerId]);

  useEffect(() => {
    setServerId(current => current ?? directory.data?.firstId);
  }, [directory.data?.firstId]);

  useEffect(() => {
    history.reset();
    snapshotRequest.current?.abort();
    setSnapshotComparison(undefined);
    setSnapshotLoading(false);
    invocation.resetOnServerChange();
    return () => snapshotRequest.current?.abort();
  }, [serverId]);

  const loadSnapshotDetails = useCallback(
    async (summary: McpCapabilitySnapshotSummary) => {
      if (!serverId || !operation.isSelected() || !operation.current() || snapshotLoading) return;
      snapshotRequest.current?.abort();
      const request = new AbortController();
      snapshotRequest.current = request;
      setSnapshotLoading(true);
      try {
        const [current, previous] = await Promise.all([
          get<McpCapabilitySnapshotDetails>(
            `${config.baseUrl}/${encodeURIComponent(serverId)}/snapshots/${encodeURIComponent(summary.id)}`,
            undefined,
            {signal: request.signal},
          ),
          get<McpCapabilitySnapshotDetails | null>(
            `${config.baseUrl}/${encodeURIComponent(serverId)}/snapshots/${encodeURIComponent(summary.id)}/previous`,
            undefined,
            {signal: request.signal},
          ),
        ]);
        if (operation.current(request.signal)) {
          setSnapshotComparison({current, previous: previous ?? undefined});
        }
      } catch (error) {
        if (!operation.current(request.signal)) return;
        message.error(
          resolveApiErrorMessage(error, t('ai.mcp.snapshots.error.load', '能力快照详情加载失败')),
        );
      } finally {
        if (snapshotRequest.current === request && operation.current()) setSnapshotLoading(false);
      }
    },
    [config.baseUrl, message, operation, serverId, snapshotLoading, t],
  );

  return (
    <>
      <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
        <Space style={{marginBottom: 16, flexShrink: 0}}>
          <div style={{width: 320}}>
            <EntitySelect
              endpoint={config.baseUrl}
              filters={readyServerFilters}
              disabled={invocation.calling}
              allowClear={false}
              placeholder={t('ai.mcp.tools.selectServer', '选择 READY MCP Server')}
              value={serverId}
              onChange={setServerId}
            />
          </div>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'refreshCapabilities',
                sort: 40,
                text: t('ai.mcp.action.refresh', '刷新'),
                disabled: !serverId || !permissions.viewCapabilities || invocation.calling,
                loading,
                onClick: loadCapabilities,
              },
            ]}
          />
        </Space>
        {serverLoadError && (
          <Alert
            showIcon
            type="error"
            message={t('ai.mcp.tools.error.loadServers', 'MCP Server 列表加载失败')}
            description={serverLoadError}
            action={
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retryDirectory',
                    sort: 50,
                    text: t('ai.mcp.action.retry', '重试'),
                    size: 'small',
                    onClick: () => {
                      void permissionsQuery.refetch();
                      void directory.refetch();
                    },
                  },
                ]}
              />
            }
            style={{marginBottom: 16}}
          />
        )}
        {!serverLoadError && !serverId && (
          <Alert
            showIcon
            type="info"
            closable
            message={t('ai.mcp.tools.emptyServer', '请先注册并发现一个 READY MCP Server')}
            style={{marginBottom: 16}}
          />
        )}
        {capabilityLoadError && (
          <Alert
            showIcon
            type="error"
            message={t('ai.mcp.tools.error.load', 'MCP 能力快照加载失败')}
            description={capabilityLoadError}
            action={
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retryCapabilities',
                    sort: 60,
                    text: t('ai.mcp.action.retry', '重试'),
                    size: 'small',
                    onClick: loadCapabilities,
                  },
                ]}
              />
            }
            style={{marginBottom: 16}}
          />
        )}
        {serverId && !permissions.callTool && !permissions.readResource && !permissions.getPrompt && (
          <Alert
            showIcon
            type="info"
            closable
            message={t('ai.mcp.tools.readOnly', '当前以只读方式浏览能力')}
            description={t(
              'ai.mcp.tools.readOnly.description',
              '如需调用 Tool、读取 Resource 或获取 Prompt，请联系管理员授予相应操作权限。',
            )}
            style={{marginBottom: 16}}
          />
        )}
        <CapabilityTabs
          t={t}
          serverId={serverId}
          loading={loading}
          snapshotLoading={snapshotLoading}
          permissions={permissions}
          tools={tools}
          resources={resources}
          resourceTemplates={resourceTemplates}
          prompts={prompts}
          history={history}
          onCallTool={invocation.openToolDialog}
          onReadResource={invocation.openResourceDialog}
          onGetPrompt={invocation.openPromptDialog}
          onCompareSnapshot={snapshot => void loadSnapshotDetails(snapshot)}
        />
      </div>
      <CapabilityInvocationModals
        t={t}
        selected={operation.selected}
        calling={invocation.calling}
        callingTool={invocation.callingTool}
        gettingPrompt={invocation.gettingPrompt}
        resourceOpen={invocation.resourceOpen}
        readingResource={invocation.readingResource}
        resourceFormRef={invocation.resourceFormRef}
        argumentSchema={invocation.argumentSchema}
        toolArguments={invocation.toolArguments}
        advancedArguments={invocation.advancedArguments}
        argumentsJson={invocation.argumentsJson}
        argumentError={invocation.argumentError}
        result={invocation.result}
        capabilityResult={invocation.capabilityResult}
        onSwitchArgumentsMode={invocation.switchArgumentsMode}
        onToolArgumentsChange={invocation.setToolArguments}
        onArgumentsJsonChange={invocation.handleArgumentsJsonChange}
        onReadingResourceChange={invocation.setReadingResource}
        onCallTool={() => void invocation.callTool()}
        onCloseTool={invocation.closeToolDialog}
        onReadResource={() => void invocation.readResource()}
        onCloseResource={invocation.closeResourceDialog}
        onGetPrompt={() => void invocation.getPrompt()}
        onClosePrompt={invocation.closePromptDialog}
      />
      <CapabilitySnapshotDiffModal
        t={t}
        selected={operation.selected}
        comparison={snapshotComparison}
        onCancel={() => {
          snapshotRequest.current?.abort();
          setSnapshotComparison(undefined);
        }}
      />
    </>
  );
};

export default function ScopedMcpCapabilities(props: McpCapabilitiesProps) {
  const scope = useQueryScope();
  return <McpCapabilities key={JSON.stringify(scope)} {...props} />;
}
