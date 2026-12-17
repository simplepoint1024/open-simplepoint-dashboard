import DataTable, {type QuerySchema, type TableQueryState} from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {transportFilters} from '@simplepoint/components/Table/query';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePage} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {normalizePage, toPagination} from '@simplepoint/shared/types/request';
import {Alert, Descriptions, Empty, Space, Spin, Tabs, Tag, Typography} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import {
  PLUGIN_PLATFORM_AUDITS_PAGE_URL,
  getExtensionTypeMeta,
  getPlatformStatusPresentation,
  getPluginTierMeta,
  pluginsApi,
  resolvePluginText,
  type PluginCatalogView,
  type PluginExtensionView,
  type PluginLifecycleAuditView,
  type PluginVersionView,
} from '@/api/plugins';
import {
  EXTENSION_LOCAL_QUERY_FIELDS,
  VERSION_LOCAL_QUERY_FIELDS,
  buildPluginAuditColumns,
} from '../../components/pluginShared';
import {buildDetailExtensionColumns, buildDetailVersionColumns} from './columns';
import './detail.css';

export interface PluginDetailDrawerProps {
  pluginId: string | null;
  detail: PluginCatalogView | null;
  loading: boolean;
  busy: boolean;
  canManagePlatform: boolean;
  activeTab: string;
  onTabChange: (tab: string) => void;
  onClose: () => void;
  onUpgrade: (plugin: PluginCatalogView) => void;
}

export default function PluginDetailDrawer({
  pluginId,
  detail,
  loading,
  busy,
  canManagePlatform,
  activeTab,
  onTabChange,
  onClose,
  onUpgrade,
}: PluginDetailDrawerProps) {
  const {t, locale} = useI18n();
  const selected = usePageSelected();
  const [auditState, setAuditState] = useState<TableQueryState>({filters: {}});
  const [auditPagination, setAuditPagination] = useState({
    page: 0,
    size: DEFAULT_TABLE_PAGE_SIZE,
  });

  useEffect(() => {
    setAuditState({filters: {}});
    setAuditPagination({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  }, [pluginId]);

  const auditsTabActive = selected && Boolean(pluginId) && activeTab === 'audits';
  const auditSchemaQuery = useSchema(PLUGIN_PLATFORM_AUDITS_PAGE_URL, {
    enabled: auditsTabActive,
    retry: false,
  });
  const auditSchema = auditSchemaQuery.data?.schema?.['x-query']
    ? (auditSchemaQuery.data.schema as unknown as QuerySchema)
    : undefined;
  const auditSchemaError =
    auditSchemaQuery.error ??
    (auditSchemaQuery.data && !auditSchema
      ? new Error(t('plugins.audits.loadFailed', '加载插件生命周期审计日志失败'))
      : undefined);

  const auditsPageQuery = usePage<PluginLifecycleAuditView>(
    ['plugins', 'platform', 'detail-audits', pluginId, auditState, auditPagination],
    ({signal}) =>
      pluginsApi.queryPlatformAuditsPage(
        {
          ...transportFilters(auditState.filters),
          pluginId: pluginId ?? '',
          ...auditPagination,
          ...(auditState.sort ? {sort: auditState.sort} : {}),
        },
        signal,
      ),
    {enabled: auditsTabActive && Boolean(auditSchema), retry: false},
  );

  const auditsPage =
    auditsPageQuery.data ??
    normalizePage<PluginLifecycleAuditView>({
      content: [],
      totalElements: 0,
      number: auditPagination.page,
      size: auditPagination.size,
    });

  const extensionColumns = useMemo(() => buildDetailExtensionColumns(), []);
  const versionColumns = useMemo(() => buildDetailVersionColumns(locale), [locale]);
  const auditColumns = useMemo(
    () =>
      buildPluginAuditColumns({
        locale,
        t,
        includePluginColumn: false,
        includeOperatorIdColumn: false,
      }),
    [locale, t],
  );

  const activeManifest = useMemo(() => detail?.versions.find((v) => v.active)?.manifest ?? null, [detail]);
  const remoteExposes = useMemo(
    () => (detail?.extensions ?? []).filter((ext) => Boolean(ext.remoteComponent)),
    [detail],
  );

  const canUpgradeDetail =
    canManagePlatform &&
    Boolean(detail) &&
    detail!.platformStatus !== 'UNINSTALLED' &&
    detail!.platformStatus !== 'PURGED';

  return (
    <ResourceDrawer
      rootClassName="plugin-governance-detail-drawer"
      placement="right"
      defaultWidth={880}
      open={Boolean(pluginId)}
      title={
        detail
          ? `${resolvePluginText(detail.nameLocalization, detail.name, locale)} (${detail.pluginId})`
          : t('plugins.governance.detailDrawerTitle', '插件详情与扩展点索引')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            ...(canUpgradeDetail && detail
              ? [
                  {
                    key: 'upgradeVersion',
                    sort: 1,
                    icon: 'RocketOutlined',
                    text: t('plugins.governance.action.releaseVersion', '发布新版本'),
                    disabled: busy,
                    onClick: () => onUpgrade(detail),
                  },
                ]
              : []),
            {
              key: 'closeDetail',
              sort: 2,
              text: t('close', '关闭'),
              onClick: onClose,
            },
          ]}
        />
      }
    >
      {loading && !detail ? (
        <div style={{padding: 48, textAlign: 'center'}}>
          <Spin />
        </div>
      ) : detail ? (
        <div
          style={{
            display: 'flex',
            flexDirection: 'column',
            gap: 14,
            flex: 1,
            minHeight: 0,
            overflow: 'auto',
          }}
        >
          <Descriptions size="small" column={2} bordered style={{flexShrink: 0}}>
            <Descriptions.Item label="插件标识">
              <Typography.Text code copyable>
                {detail.pluginId}
              </Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label="当前版本">
              <Tag color="blue">v{detail.currentVersion}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label="运行层级">
              <Tag color={getPluginTierMeta(detail.tier).color}>
                {getPluginTierMeta(detail.tier).badge} · {getPluginTierMeta(detail.tier).label}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label="平台状态">
              <StatusTag {...getPlatformStatusPresentation(detail.platformStatus)} />
            </Descriptions.Item>
            <Descriptions.Item label="发行厂商">{detail.vendor || '—'}</Descriptions.Item>
            <Descriptions.Item label="启用租户数">{detail.activeTenantCount}</Descriptions.Item>
            <Descriptions.Item label="卸载策略">
              {detail.uninstallPolicyMode === 'STRICT_BLOCK'
                ? '严格阻断 (STRICT_BLOCK)'
                : `归档降级 (冷却期 ${detail.allowPurgeAfterDays} 天)`}
            </Descriptions.Item>
            <Descriptions.Item label="作用域">
              <Space size={4} wrap>
                {(detail.scopes ?? []).map((scope) => (
                  <Tag key={scope}>{scope}</Tag>
                ))}
              </Space>
            </Descriptions.Item>
            {detail.remoteEndpoint ? (
              <Descriptions.Item label="远程端点" span={2}>
                <Typography.Text code copyable>
                  {detail.remoteEndpoint}
                </Typography.Text>
              </Descriptions.Item>
            ) : null}
            {detail.frontendRemoteName || detail.frontendRemoteEntry ? (
              <>
                <Descriptions.Item label={t('plugins.governance.detail.mfRemoteName', '远端 MF 名称')}>
                  <Typography.Text code>{detail.frontendRemoteName || '—'}</Typography.Text>
                </Descriptions.Item>
                <Descriptions.Item label={t('plugins.governance.detail.mfVersion', 'MF 协议 / 版本')}>
                  <Space size={6} wrap>
                    <Tag color="purple">MF {activeManifest?.frontendMfVersion || '2.0'}</Tag>
                    {detail.frontendRemoteVersion ? <Tag>v{detail.frontendRemoteVersion}</Tag> : null}
                  </Space>
                </Descriptions.Item>
                <Descriptions.Item label={t('plugins.governance.detail.mfEntryUrl', '远端 MF 入口 URL')} span={2}>
                  <Typography.Text code copyable>
                    {detail.frontendRemoteEntry || '—'}
                  </Typography.Text>
                </Descriptions.Item>
                {activeManifest?.frontendRemoteIntegrity ? (
                  <Descriptions.Item label={t('plugins.governance.detail.mfIntegrity', 'SRI 完整性摘要')} span={2}>
                    <Typography.Text code copyable style={{fontSize: 12}}>
                      {activeManifest.frontendRemoteIntegrity}
                    </Typography.Text>
                  </Descriptions.Item>
                ) : null}
                <Descriptions.Item
                  label={t('plugins.governance.detail.mfActiveExposes', '已声明远端导出组件')}
                  span={2}
                >
                  {remoteExposes.length > 0 ? (
                    <Space size={[6, 6]} wrap>
                      {remoteExposes.map((ext) => {
                        const meta = getExtensionTypeMeta(ext.extensionType);
                        return (
                          <Tag key={ext.id} color={meta.color} style={{marginInlineEnd: 0}}>
                            {meta.shortLabel} · {ext.extensionKey} → {ext.remoteComponent}
                          </Tag>
                        );
                      })}
                    </Space>
                  ) : (
                    <Typography.Text type="secondary">暂未声明 remoteComponent 导出项</Typography.Text>
                  )}
                </Descriptions.Item>
              </>
            ) : null}
            <Descriptions.Item label="业务摘要" span={2}>
              {resolvePluginText(detail.summaryLocalization, detail.summary, locale) || '—'}
            </Descriptions.Item>
          </Descriptions>

          <Tabs
            className="sp-plugin-detail-tabs"
            activeKey={activeTab}
            onChange={onTabChange}
            items={[
              {
                key: 'extensions',
                label: `扩展点索引 (${detail.extensions.length})`,
                children: (
                  <div className="sp-plugin-detail-table-pane">
                    <DataTable<PluginExtensionView>
                      fitContainer
                      storageKey="platform.plugin-governance.detail-extensions"
                      rowKey="id"
                      size="small"
                      selectable={false}
                      settings={false}
                      cards={false}
                      defaultOrder="provided"
                      pagination={false}
                      query={{
                        mode: 'local',
                        scope: 'complete',
                        fields: EXTENSION_LOCAL_QUERY_FIELDS,
                      }}
                      scroll={{x: 'max-content'}}
                      dataSource={detail.extensions}
                      columns={extensionColumns}
                    />
                  </div>
                ),
              },
              {
                key: 'versions',
                label: `版本历史 (${detail.versions.length})`,
                children: (
                  <div className="sp-plugin-detail-table-pane">
                    <DataTable<PluginVersionView>
                      fitContainer
                      storageKey="platform.plugin-governance.detail-versions"
                      rowKey="id"
                      size="small"
                      selectable={false}
                      settings={false}
                      cards={false}
                      defaultOrder="provided"
                      pagination={false}
                      query={{
                        mode: 'local',
                        scope: 'complete',
                        fields: VERSION_LOCAL_QUERY_FIELDS,
                      }}
                      scroll={{x: 'max-content'}}
                      dataSource={detail.versions}
                      columns={versionColumns}
                    />
                  </div>
                ),
              },
              {
                key: 'audits',
                label: '审计轨迹',
                children: (
                  <div className="sp-plugin-detail-table-pane" style={{gap: 12}}>
                    {auditSchemaError ? (
                      <Alert
                        type="error"
                        showIcon
                        style={{flexShrink: 0}}
                        title={t('plugins.audits.loadFailed', '加载插件生命周期审计日志失败')}
                        description={resolveApiErrorMessage(auditSchemaError)}
                        action={
                          <TableActions
                            selectedKeys={[]}
                            selectedRows={[]}
                            buttons={[
                              {
                                key: 'retryAuditSchema',
                                sort: 1,
                                text: t('action.retry', '重试'),
                                loading: auditSchemaQuery.isFetching,
                                onClick: () => {
                                  void auditSchemaQuery.refetch();
                                },
                              },
                            ]}
                          />
                        }
                      />
                    ) : auditSchema ? (
                      <>
                        {auditsPageQuery.error ? (
                          <Alert
                            type="error"
                            showIcon
                            style={{flexShrink: 0}}
                            title={t('plugins.audits.loadFailed', '加载插件生命周期审计日志失败')}
                            description={resolveApiErrorMessage(auditsPageQuery.error)}
                            action={
                              <TableActions
                                selectedKeys={[]}
                                selectedRows={[]}
                                buttons={[
                                  {
                                    key: 'retryAuditsPage',
                                    sort: 1,
                                    text: t('action.retry', '重试'),
                                    loading: auditsPageQuery.isFetching,
                                    onClick: () => {
                                      void auditsPageQuery.refetch();
                                    },
                                  },
                                ]}
                              />
                            }
                          />
                        ) : null}
                        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
                          <DataTable<PluginLifecycleAuditView>
                            fitContainer
                            storageKey="platform.plugin-governance.detail-audits"
                            rowKey="id"
                            size="small"
                            selectable={false}
                            settings={false}
                            cards={false}
                            defaultOrder="provided"
                            loading={auditsPageQuery.isFetching || auditSchemaQuery.isFetching}
                            dataSource={auditsPageQuery.error ? [] : auditsPage.content}
                            columns={auditColumns}
                            scroll={{x: 'max-content'}}
                            refresh={() => {
                              void auditsPageQuery.refetch();
                            }}
                            query={{
                              mode: 'remote',
                              schema: auditSchema,
                              state: auditState,
                              onChange: (next) => {
                                setAuditState(next);
                                setAuditPagination((prev) => ({...prev, page: 0}));
                              },
                            }}
                            pagination={{
                              ...toPagination(auditsPage),
                              current: auditPagination.page + 1,
                              pageSize: auditPagination.size,
                              showSizeChanger: true,
                              onChange: (page, size) => setAuditPagination({page: page - 1, size}),
                            }}
                          />
                        </div>
                      </>
                    ) : auditSchemaQuery.isFetching ? (
                      <div style={{padding: 36, textAlign: 'center'}}>
                        <Spin />
                      </div>
                    ) : null}
                  </div>
                ),
              },
            ]}
          />
        </div>
      ) : (
        <Empty description="未找到插件详情" />
      )}
    </ResourceDrawer>
  );
}
