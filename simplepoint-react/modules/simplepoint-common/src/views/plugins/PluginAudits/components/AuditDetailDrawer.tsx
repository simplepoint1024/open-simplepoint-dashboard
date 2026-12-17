import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Descriptions, Space, Tag, Typography, theme} from 'antd';
import {formatAuditAction, type PluginLifecycleAuditView} from '@/api/plugins';
import {formatPrettyJson, renderStatusTransition} from '../../components/pluginShared';

export interface AuditDetailDrawerProps {
  record: PluginLifecycleAuditView | null;
  onClose: () => void;
}

export default function AuditDetailDrawer({record, onClose}: AuditDetailDrawerProps) {
  const {t, locale} = useI18n();
  const {token} = theme.useToken();

  const preflightJson = record?.preflightSnapshotJson ? formatPrettyJson(record.preflightSnapshotJson) : '';
  const payloadJson = record ? JSON.stringify(record, null, 2) : '';

  return (
    <ResourceDrawer
      rootClassName="plugin-audit-detail-drawer"
      placement="right"
      defaultWidth={680}
      open={Boolean(record)}
      title={t('plugins.audits.detailTitle', '插件生命周期审计详情')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'closeAuditDetail',
              sort: 1,
              text: t('close', '关闭'),
              onClick: onClose,
            },
          ]}
        />
      }
    >
      {record ? (
        <Space orientation="vertical" size={16} style={{width: '100%'}}>
          <Descriptions size="small" column={2} bordered>
            <Descriptions.Item label={t('plugins.audits.pluginId', '插件标识')} span={2}>
              <Typography.Text code copyable>
                {record.pluginId}
              </Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.action', '生命周期动作')}>
              <Tag>{formatAuditAction(record.action)}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.version', '版本')}>
              {record.version ? <Tag>v{record.version}</Tag> : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.scopeType', '作用域')}>
              <Tag color={record.scopeType === 'PLATFORM' ? 'blue' : 'purple'}>
                {record.scopeType === 'PLATFORM'
                  ? t('plugins.audits.scope.platform', '平台级')
                  : t('plugins.audits.scope.tenant', '租户级')}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.tenantId', '租户标识')}>
              {record.tenantId ? <Typography.Text code>{record.tenantId}</Typography.Text> : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.transition', '状态变迁')} span={2}>
              {renderStatusTransition(record)}
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.operatorName', '操作人')}>
              {record.operatorName || '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.operatorId', '操作人 ID')}>
              {record.operatorId ? <Typography.Text code>{record.operatorId}</Typography.Text> : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.createdAt', '时间')} span={2}>
              {record.createdAt ? formatDateTime(record.createdAt, locale) : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('plugins.audits.reason', '说明 / 原因')} span={2}>
              {record.reason || '—'}
            </Descriptions.Item>
          </Descriptions>

          {preflightJson ? (
            <div>
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  marginBottom: 6,
                }}
              >
                <Typography.Text strong>{t('plugins.audits.preflightSnapshot', '卸载预检快照 (JSON)')}</Typography.Text>
                <Typography.Text copyable={{text: preflightJson}} style={{fontSize: 12}}>
                  {t('plugins.action.copyJson', '复制 JSON')}
                </Typography.Text>
              </div>
              <pre
                style={{
                  margin: 0,
                  padding: 12,
                  borderRadius: token.borderRadius,
                  border: `1px solid ${token.colorBorderSecondary}`,
                  background: token.colorFillAlter,
                  fontSize: 12,
                  lineHeight: 1.5,
                  overflow: 'auto',
                  maxHeight: 280,
                  fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
                }}
              >
                {preflightJson}
              </pre>
            </div>
          ) : null}

          <div>
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                marginBottom: 6,
              }}
            >
              <Typography.Text strong>{t('plugins.audits.rawPayload', '完整审计载荷 (JSON)')}</Typography.Text>
              <Typography.Text copyable={{text: payloadJson}} style={{fontSize: 12}}>
                {t('plugins.action.copyJson', '复制 JSON')}
              </Typography.Text>
            </div>
            <pre
              style={{
                margin: 0,
                padding: 12,
                borderRadius: token.borderRadius,
                border: `1px solid ${token.colorBorderSecondary}`,
                background: token.colorFillAlter,
                fontSize: 12,
                lineHeight: 1.5,
                overflow: 'auto',
                maxHeight: 300,
                fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
              }}
            >
              {payloadJson}
            </pre>
          </div>
        </Space>
      ) : null}
    </ResourceDrawer>
  );
}
