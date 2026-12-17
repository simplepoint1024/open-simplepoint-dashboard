import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Descriptions, Space, Tag, Typography, theme} from 'antd';
import {useMemo} from 'react';
import {
  getPluginTierMeta,
  getTenantStatusPresentation,
  resolvePluginText,
  type PluginExtensionView,
  type TenantPluginView,
} from '@/api/plugins';
import {EXTENSION_LOCAL_QUERY_FIELDS, formatPrettyJson} from '../../components/pluginShared';
import {buildTenantDetailExtensionColumns} from './columns';

export interface TenantPluginDetailDrawerProps {
  plugin: TenantPluginView | null;
  actionButtons: TableButtonProps[];
  onClose: () => void;
}

export default function TenantPluginDetailDrawer({plugin, actionButtons, onClose}: TenantPluginDetailDrawerProps) {
  const {t, locale} = useI18n();
  const {token} = theme.useToken();
  const extensionColumns = useMemo(() => buildTenantDetailExtensionColumns(), []);
  const formattedConfig = plugin?.configJson ? formatPrettyJson(plugin.configJson) : '';

  return (
    <ResourceDrawer
      rootClassName="tenant-plugin-detail-drawer"
      placement="right"
      defaultWidth={760}
      open={Boolean(plugin)}
      title={
        plugin
          ? resolvePluginText(plugin.nameLocalization, plugin.name, locale)
          : t('plugins.center.detailDrawerTitle', '插件详情')
      }
      onClose={onClose}
      footer={
        plugin ? (
          <TableActions
            selectedKeys={[plugin.pluginId]}
            selectedRows={[plugin]}
            buttons={[
              ...actionButtons.filter((btn) => btn.key !== 'detail'),
              {
                key: 'closeDetail',
                sort: 99,
                text: t('close', '关闭'),
                onClick: onClose,
              },
            ]}
          />
        ) : null
      }
    >
      {plugin ? (
        <Space orientation="vertical" size={14} style={{width: '100%'}}>
          <Descriptions size="small" column={2} bordered>
            <Descriptions.Item label="插件名称">
              <Typography.Text strong>
                {resolvePluginText(plugin.nameLocalization, plugin.name, locale)}
              </Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label="工作空间状态">
              <StatusTag {...getTenantStatusPresentation(plugin.activationStatus)} />
            </Descriptions.Item>
            <Descriptions.Item label="插件标识">
              <Typography.Text code>{plugin.pluginId}</Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label="运行层级">
              <Tag color={getPluginTierMeta(plugin.tier).color}>{getPluginTierMeta(plugin.tier).label}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label="当前版本">
              <Tag>v{plugin.installedVersion || plugin.availableVersion}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label="发行厂商">{plugin.vendor || '—'}</Descriptions.Item>
            {plugin.activatedAt ? (
              <Descriptions.Item label="启用时间">{formatDateTime(plugin.activatedAt, locale)}</Descriptions.Item>
            ) : null}
            {plugin.suspendedAt ? (
              <Descriptions.Item label="停用时间">{formatDateTime(plugin.suspendedAt, locale)}</Descriptions.Item>
            ) : null}
            <Descriptions.Item label="业务说明" span={2}>
              {resolvePluginText(plugin.summaryLocalization, plugin.summary, locale) || '—'}
            </Descriptions.Item>
          </Descriptions>

          {formattedConfig ? (
            <div>
              <Typography.Text strong style={{display: 'block', marginBottom: 6}}>
                工作空间配置快照 (JSON)
              </Typography.Text>
              <pre
                style={{
                  margin: 0,
                  padding: 10,
                  borderRadius: token.borderRadius,
                  border: `1px solid ${token.colorBorderSecondary}`,
                  background: token.colorFillAlter,
                  fontSize: 12,
                  overflow: 'auto',
                  maxHeight: 160,
                  fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
                }}
              >
                {formattedConfig}
              </pre>
            </div>
          ) : null}

          <div>
            <Typography.Text strong style={{display: 'block', marginBottom: 8}}>
              包含的扩展能力（{plugin.extensions.length} 项）
            </Typography.Text>
            <div style={{height: 340, display: 'flex', flexDirection: 'column', minHeight: 0}}>
              <DataTable<PluginExtensionView>
                fitContainer
                storageKey="tenant.plugin-center.detail-extensions"
                rowKey="id"
                size="small"
                selectable={false}
                settings={false}
                cards={false}
                pagination={false}
                defaultOrder="provided"
                query={{
                  mode: 'local',
                  scope: 'complete',
                  fields: EXTENSION_LOCAL_QUERY_FIELDS,
                }}
                scroll={{x: 'max-content'}}
                dataSource={plugin.extensions}
                columns={extensionColumns}
              />
            </div>
          </div>
        </Space>
      ) : null}
    </ResourceDrawer>
  );
}
