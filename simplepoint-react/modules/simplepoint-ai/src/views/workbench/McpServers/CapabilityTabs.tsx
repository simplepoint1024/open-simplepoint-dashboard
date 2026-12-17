import {formatDateTime} from '@simplepoint/shared/format/temporal';
import DataTable from '@simplepoint/components/DataTable';
import type {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {Space, Tabs, Tag, Typography} from 'antd';
import {useMemo} from 'react';
import {
  formatJsonPreview,
  formatPromptArgumentsSummary,
  formatSchemaHashPreview,
  type McpCapabilityPermissions,
  type McpCapabilitySnapshotSummary,
  type McpPrompt,
  type McpResource,
  type McpResourceTemplate,
  type McpTool,
} from './capabilityModels';
import './CapabilityTabs.css';

const {Paragraph, Text} = Typography;

type SnapshotHistoryHandle = ReturnType<typeof useRemoteList<McpCapabilitySnapshotSummary>>;

export type CapabilityTabsProps = {
  t: TranslateFn;
  serverId?: string;
  loading: boolean;
  snapshotLoading: boolean;
  permissions: McpCapabilityPermissions;
  tools: McpTool[];
  resources: McpResource[];
  resourceTemplates: McpResourceTemplate[];
  prompts: McpPrompt[];
  history: SnapshotHistoryHandle;
  onCallTool: (tool: McpTool) => void;
  onReadResource: (resource: McpResource) => void;
  onGetPrompt: (prompt: McpPrompt) => void;
  onCompareSnapshot: (snapshot: McpCapabilitySnapshotSummary) => void;
};

export function CapabilityTabs({
  t,
  serverId,
  loading,
  snapshotLoading,
  permissions,
  tools,
  resources,
  resourceTemplates,
  prompts,
  history,
  onCallTool,
  onReadResource,
  onGetPrompt,
  onCompareSnapshot,
}: CapabilityTabsProps) {
  const toolColumns = useMemo(
    () => [
      {
        title: t('ai.mcp.tools.name', '工具名称'),
        dataIndex: 'name',
        width: 240,
        render: (value: string) => <Text code>{value}</Text>,
      },
      {
        title: t('ai.mcp.tools.title', '标题'),
        dataIndex: 'title',
        width: 200,
      },
      {
        title: t('ai.mcp.tools.description', '说明'),
        dataIndex: 'description',
      },
      {
        title: t('ai.mcp.tools.schema', '输入 Schema'),
        dataIndex: 'inputSchema',
        width: 140,
        render: (value: Record<string, unknown>) => (
          <Paragraph
            copyable={{text: formatJsonPreview(value, true)}}
            ellipsis={{rows: 1, expandable: false}}
            style={{marginBottom: 0}}
          >
            {formatJsonPreview(value)}
          </Paragraph>
        ),
      },
      ...(permissions.callTool
        ? [
            {
              title: t('ai.mcp.tools.action', '操作'),
              key: 'action',
              width: 110,
              render: (_value: unknown, tool: McpTool) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'callTool',
                      sort: 10,
                      text: t('ai.mcp.tools.call', '调用'),
                      type: 'link',
                      onClick: () => onCallTool(tool),
                    },
                  ]}
                />
              ),
            },
          ]
        : []),
    ],
    [onCallTool, permissions.callTool, t],
  );

  const resourceColumns = useMemo(
    () => [
      {
        title: t('ai.mcp.resources.uri', 'Resource URI'),
        dataIndex: 'uri',
        render: (value: string) => <Text code>{value}</Text>,
      },
      {
        title: t('ai.mcp.resources.name', '名称'),
        dataIndex: 'name',
        width: 180,
      },
      {
        title: t('ai.mcp.tools.description', '说明'),
        dataIndex: 'description',
      },
      {
        title: t('ai.mcp.common.mime', 'MIME'),
        dataIndex: 'mimeType',
        width: 160,
      },
      ...(permissions.readResource
        ? [
            {
              title: t('ai.mcp.tools.action', '操作'),
              key: 'action',
              width: 100,
              render: (_value: unknown, resource: McpResource) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'readResource',
                      sort: 20,
                      text: t('ai.mcp.resources.read', '读取'),
                      type: 'link',
                      onClick: () => onReadResource(resource),
                    },
                  ]}
                />
              ),
            },
          ]
        : []),
    ],
    [onReadResource, permissions.readResource, t],
  );

  const templateColumns = useMemo(
    () => [
      {
        title: t('ai.mcp.resources.template', 'URI Template'),
        dataIndex: 'uriTemplate',
        render: (value: string) => <Text code>{value}</Text>,
      },
      {
        title: t('ai.mcp.resources.name', '名称'),
        dataIndex: 'name',
        width: 180,
      },
      {
        title: t('ai.mcp.tools.description', '说明'),
        dataIndex: 'description',
      },
      {
        title: t('ai.mcp.common.mime', 'MIME'),
        dataIndex: 'mimeType',
        width: 160,
      },
    ],
    [t],
  );

  const promptColumns = useMemo(
    () => [
      {
        title: t('ai.mcp.prompts.name', 'Prompt 名称'),
        dataIndex: 'name',
        width: 240,
        render: (value: string) => <Text code>{value}</Text>,
      },
      {
        title: t('ai.mcp.tools.title', '标题'),
        dataIndex: 'title',
        width: 180,
      },
      {
        title: t('ai.mcp.tools.description', '说明'),
        dataIndex: 'description',
      },
      {
        title: t('ai.mcp.prompts.arguments', '参数'),
        dataIndex: 'arguments',
        width: 220,
        render: (value: McpPrompt['arguments']) => (
          <Text>{formatPromptArgumentsSummary(value)}</Text>
        ),
      },
      ...(permissions.getPrompt
        ? [
            {
              title: t('ai.mcp.tools.action', '操作'),
              key: 'action',
              width: 100,
              render: (_value: unknown, prompt: McpPrompt) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'getPrompt',
                      sort: 30,
                      text: t('ai.mcp.prompts.get', '获取'),
                      type: 'link',
                      onClick: () => onGetPrompt(prompt),
                    },
                  ]}
                />
              ),
            },
          ]
        : []),
    ],
    [onGetPrompt, permissions.getPrompt, t],
  );

  const snapshotColumns = useMemo(
    () =>
      history.columns([
        {
          title: t('ai.mcp.snapshots.discoveredAt', '发现时间'),
          dataIndex: 'discoveredAt',
          width: 190,
          render: (value: string) => formatDateTime(value),
        },
        {
          title: t('ai.mcp.snapshots.remoteServerName', '服务名称'),
          dataIndex: 'remoteServerName',
          width: 160,
        },
        {
          title: t('ai.mcp.snapshots.remoteServerVersion', '服务版本'),
          dataIndex: 'remoteServerVersion',
          width: 120,
        },
        {
          title: t('ai.mcp.gateway.protocol', '协议版本'),
          dataIndex: 'protocolVersion',
          width: 150,
        },
        {
          title: t('ai.mcp.snapshots.capabilityCounts', '能力数量'),
          key: 'counts',
          render: (_value: unknown, snapshot: McpCapabilitySnapshotSummary) => (
            <Space wrap>
              <Tag>
                {t('ai.mcp.capabilities.toolsCount', 'Tools（{count}）', {
                  count: snapshot.toolCount,
                })}
              </Tag>
              <Tag>
                {t('ai.mcp.capabilities.resourcesCount', 'Resources（{count}）', {
                  count: snapshot.resourceCount,
                })}
              </Tag>
              <Tag>
                {t('ai.mcp.capabilities.templatesCount', '资源模板（{count}）', {
                  count: snapshot.resourceTemplateCount,
                })}
              </Tag>
              <Tag>
                {t('ai.mcp.capabilities.promptsCount', 'Prompts（{count}）', {
                  count: snapshot.promptCount,
                })}
              </Tag>
            </Space>
          ),
        },
        {
          title: t('ai.mcp.snapshots.schemaHash', 'Schema Hash'),
          dataIndex: 'schemaHash',
          width: 190,
          ellipsis: true,
          render: (value: string) => (
            <Text code copyable={{text: value}}>
              {formatSchemaHashPreview(value)}
            </Text>
          ),
        },
        {
          title: t('ai.mcp.snapshots.active', '生效状态'),
          dataIndex: 'active',
          width: 100,
          render: (value: boolean) =>
            value ? (
              <Tag color="green">{t('ai.mcp.snapshots.current', '当前生效')}</Tag>
            ) : (
              <Tag>{t('ai.mcp.snapshots.history', '历史')}</Tag>
            ),
        },
        {
          title: t('ai.mcp.tools.action', '操作'),
          key: 'action',
          width: 110,
          render: (_value: unknown, snapshot: McpCapabilitySnapshotSummary) => (
            <TableActions
              appearance="row"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'compareSnapshot',
                  sort: 70,
                  text: t('ai.mcp.snapshots.compare', '查看差异'),
                  type: 'link',
                  disabled: snapshotLoading || !!history.error,
                  onClick: () => onCompareSnapshot(snapshot),
                },
              ]}
            />
          ),
        },
      ]),
    [history, onCompareSnapshot, snapshotLoading, t],
  );

  return (
    <Tabs
      className="ai-mcp-capability-tabs"
      items={[
        {
          key: 'tools',
          label: `${t('ai.mcp.capabilities.tools', 'Tools')} (${tools.length})`,
          children: (
            <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
              <DataTable
                fitContainer
                rowKey="name"
                loading={loading}
                columns={toolColumns}
                storageKey="ai.mcp.capabilities.tools"
                query={{
                  mode: 'local',
                  scope: 'result',
                  contextKey: serverId,
                  fields: {
                    name: {type: 'string'},
                    title: {type: 'string'},
                    description: {type: 'string'},
                  },
                }}
                dataSource={tools}
                pagination={{defaultPageSize: 50, hideOnSinglePage: true}}
              />
            </div>
          ),
        },
        {
          key: 'resources',
          label: `${t('ai.mcp.capabilities.resources', 'Resources')} (${resources.length})`,
          children: (
            <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
              <DataTable
                fitContainer
                rowKey="uri"
                storageKey="ai.mcp.capabilities.resources"
                query={{
                  mode: 'local',
                  scope: 'result',
                  contextKey: serverId,
                  fields: {
                    uri: {type: 'string'},
                    name: {type: 'string'},
                    description: {type: 'string'},
                    mimeType: {type: 'string'},
                  },
                }}
                loading={loading}
                columns={resourceColumns}
                dataSource={resources}
                pagination={{defaultPageSize: 50, hideOnSinglePage: true}}
              />
            </div>
          ),
        },
        {
          key: 'resource-templates',
          label: `${t('ai.mcp.capabilities.templates', 'Templates')} (${resourceTemplates.length})`,
          children: (
            <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
              <DataTable
                fitContainer
                rowKey="uriTemplate"
                storageKey="ai.mcp.capabilities.templates"
                query={{
                  mode: 'local',
                  scope: 'result',
                  contextKey: serverId,
                  fields: {
                    uriTemplate: {type: 'string'},
                    name: {type: 'string'},
                    description: {type: 'string'},
                    mimeType: {type: 'string'},
                  },
                }}
                loading={loading}
                dataSource={resourceTemplates}
                pagination={{defaultPageSize: 50, hideOnSinglePage: true}}
                columns={templateColumns}
              />
            </div>
          ),
        },
        {
          key: 'prompts',
          label: `${t('ai.mcp.capabilities.prompts', 'Prompts')} (${prompts.length})`,
          children: (
            <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
              <DataTable
                fitContainer
                rowKey="name"
                loading={loading}
                columns={promptColumns}
                storageKey="ai.mcp.capabilities.prompts"
                query={{
                  mode: 'local',
                  scope: 'result',
                  contextKey: serverId,
                  fields: {
                    name: {type: 'string'},
                    title: {type: 'string'},
                    description: {type: 'string'},
                  },
                }}
                dataSource={prompts}
                pagination={{defaultPageSize: 50, hideOnSinglePage: true}}
              />
            </div>
          ),
        },
        {
          key: 'snapshots',
          label: `${t('ai.mcp.snapshots.title', '发现历史')} (${history.page.page.totalElements})`,
          children: (
            <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
              <DataTable
                fitContainer
                {...history.tableProps}
                rowKey="id"
                loading={!!history.tableProps.loading || snapshotLoading}
                storageKey="ai.mcp.capabilities.snapshots"
                columns={snapshotColumns}
              />
            </div>
          ),
        },
      ]}
    />
  );
}
