import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {CheckCircleOutlined, CloseCircleOutlined} from '@simplepoint/shared/types/icon';
import {Alert, Card, Descriptions, Input, Modal, Result, Space, Spin, Tag, Typography} from 'antd';
import {
  getPlatformStatusPresentation,
  getPluginTierMeta,
  resolvePluginText,
  type PluginCatalogView,
  type PluginHealthResult,
  type PluginPreflightResult,
} from '@/api/plugins';
import {renderPreflightSeverityTag} from '../../components/pluginShared';

export interface GovernanceModalsProps {
  disableTarget: PluginCatalogView | null;
  disableReason: string;
  disableBusy: boolean;
  onDisableReasonChange: (value: string) => void;
  onCancelDisable: () => void;
  onConfirmDisable: () => void;

  uninstallTarget: PluginCatalogView | null;
  preflightLoading: boolean;
  preflightResult: PluginPreflightResult | null;
  preflightError: string | null;
  uninstallReason: string;
  uninstallBusy: boolean;
  onUninstallReasonChange: (value: string) => void;
  onCancelUninstall: () => void;
  onDisableFromPreflight: () => void;
  onConfirmUninstall: () => void;

  healthTarget: PluginCatalogView | null;
  healthLoading: boolean;
  healthResult: PluginHealthResult | null;
  healthError: string | null;
  onRecheckHealth: (plugin: PluginCatalogView) => void;
  onCloseHealth: () => void;
}

export default function GovernanceModals({
  disableTarget,
  disableReason,
  disableBusy,
  onDisableReasonChange,
  onCancelDisable,
  onConfirmDisable,
  uninstallTarget,
  preflightLoading,
  preflightResult,
  preflightError,
  uninstallReason,
  uninstallBusy,
  onUninstallReasonChange,
  onCancelUninstall,
  onDisableFromPreflight,
  onConfirmUninstall,
  healthTarget,
  healthLoading,
  healthResult,
  healthError,
  onRecheckHealth,
  onCloseHealth,
}: GovernanceModalsProps) {
  const {t, locale} = useI18n();
  const selected = usePageSelected();

  return (
    <>
      <Modal
        open={Boolean(disableTarget) && selected}
        title={t('plugins.governance.disableModalTitle', '确认平台级停用插件')}
        destroyOnHidden
        mask={{closable: false}}
        closable={!disableBusy}
        keyboard={!disableBusy}
        onCancel={() => {
          if (!disableBusy) onCancelDisable();
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancelDisable',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: disableBusy,
                onClick: onCancelDisable,
              },
              {
                key: 'confirmDisable',
                sort: 2,
                type: 'primary',
                danger: true,
                icon: 'PauseCircleOutlined',
                text: t('plugins.action.confirmDisable', '确认停用'),
                loading: disableBusy,
                onClick: onConfirmDisable,
              },
            ]}
          />
        }
      >
        {disableTarget ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <Alert
              type="warning"
              showIcon
              title={`停用后将阻断新租户安装，并暂停「${resolvePluginText(disableTarget.nameLocalization, disableTarget.name, locale)}」的扩展点发现`}
              description={
                disableTarget.activeTenantCount > 0
                  ? `当前仍有 ${disableTarget.activeTenantCount} 个租户处于启用状态，历史单据将自动降级为只读摘要展示。`
                  : '历史数据与版本快照将完整保留，您可随时重新启用。'
              }
            />
            <Input.TextArea
              rows={2}
              maxLength={240}
              value={disableReason}
              onChange={(event) => onDisableReasonChange(event.target.value)}
              placeholder="可选：填写平台停用原因（将写入生命周期审计日志）"
              disabled={disableBusy}
            />
          </Space>
        ) : null}
      </Modal>

      <Modal
        open={Boolean(uninstallTarget) && selected}
        width={640}
        title={
          uninstallTarget
            ? `平台卸载影响面预检 · ${resolvePluginText(uninstallTarget.nameLocalization, uninstallTarget.name, locale)}`
            : '平台卸载影响面预检'
        }
        destroyOnHidden
        mask={{closable: false}}
        closable={!uninstallBusy && !preflightLoading}
        keyboard={!uninstallBusy && !preflightLoading}
        onCancel={() => {
          if (!uninstallBusy && !preflightLoading) onCancelUninstall();
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancelUninstall',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: uninstallBusy || preflightLoading,
                onClick: onCancelUninstall,
              },
              ...(uninstallTarget?.platformStatus === 'ENABLED' && preflightResult && !preflightResult.hasBlockers
                ? [
                    {
                      key: 'disableFirst',
                      sort: 2,
                      type: 'primary' as const,
                      icon: 'PauseCircleOutlined',
                      text: t('plugins.governance.action.disableFirst', '先停用插件'),
                      loading: uninstallBusy,
                      disabled: preflightLoading,
                      onClick: onDisableFromPreflight,
                    },
                  ]
                : []),
              {
                key: 'confirmUninstall',
                sort: 3,
                type: 'primary',
                danger: true,
                icon: 'DeleteOutlined',
                text: t('plugins.governance.action.confirmUninstall', '确认安全软卸载'),
                loading: uninstallBusy,
                disabled:
                  preflightLoading ||
                  Boolean(preflightError) ||
                  !preflightResult ||
                  !preflightResult.canUninstall ||
                  uninstallTarget?.platformStatus === 'ENABLED',
                onClick: onConfirmUninstall,
              },
            ]}
          />
        }
      >
        {preflightLoading ? (
          <div style={{padding: 36, textAlign: 'center'}}>
            <Spin />
            <div style={{marginTop: 12}}>
              <Typography.Text type="secondary">正在执行跨租户启用状态与在途业务引用守卫检查...</Typography.Text>
            </div>
          </div>
        ) : preflightError ? (
          <Alert type="error" showIcon title="无法完成卸载预检" description={preflightError} />
        ) : preflightResult && uninstallTarget ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            {preflightResult.hasBlockers ? (
              <Alert
                type="error"
                showIcon
                title="存在阻塞引用，已拦截平台卸载"
                description="请先处理下方标红的阻塞项（例如引导活跃租户停用/卸载或完结在途审批引用）后再重试。"
              />
            ) : uninstallTarget.platformStatus === 'ENABLED' ? (
              <Alert
                type="warning"
                showIcon
                title="无在途阻塞引用，但卸载前需先执行平台停用 (DISABLE)"
                description="请点击下方「先停用插件」，停用后即可立即确认执行平台软卸载。"
              />
            ) : (
              <Alert
                type={preflightResult.items.some((item) => item.severity === 'WARN') ? 'warning' : 'success'}
                showIcon
                title="影响面预检通过，可执行平台安全软卸载"
                description="软卸载将禁用所有扩展点索引并保留历史版本快照与只读归档摘要，在冷却期结束前不会物理清理数据。"
              />
            )}

            <Space orientation="vertical" size={8} style={{width: '100%'}}>
              {preflightResult.items.map((item, idx) => (
                <Card
                  key={`${item.targetType}-${item.targetId ?? idx}`}
                  size="small"
                  styles={{body: {padding: '10px 12px'}}}
                >
                  <Space orientation="vertical" size={4} style={{width: '100%'}}>
                    <Space size={8} wrap>
                      {renderPreflightSeverityTag(item.severity, t)}
                      <Tag>{item.targetType}</Tag>
                      {item.targetName ? <Typography.Text strong>{item.targetName}</Typography.Text> : null}
                    </Space>
                    <Typography.Text>{item.message}</Typography.Text>
                  </Space>
                </Card>
              ))}
            </Space>

            {preflightResult.canUninstall && uninstallTarget.platformStatus !== 'ENABLED' ? (
              <Input.TextArea
                rows={2}
                maxLength={240}
                value={uninstallReason}
                onChange={(event) => onUninstallReasonChange(event.target.value)}
                placeholder="可选：填写平台卸载原因（将连同预检快照写入审计日志）"
                disabled={uninstallBusy}
              />
            ) : null}
          </Space>
        ) : null}
      </Modal>

      <Modal
        open={Boolean(healthTarget) && selected}
        width={560}
        title={
          healthTarget
            ? `运行健康探测 · ${resolvePluginText(healthTarget.nameLocalization, healthTarget.name, locale)}`
            : '运行健康探测'
        }
        destroyOnHidden
        mask={{closable: false}}
        closable={!healthLoading}
        keyboard={!healthLoading}
        onCancel={() => {
          if (!healthLoading) onCloseHealth();
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              ...(healthTarget
                ? [
                    {
                      key: 'recheckHealth',
                      sort: 1,
                      icon: 'ReloadOutlined',
                      text: t('plugins.governance.action.recheckHealth', '重新探测'),
                      loading: healthLoading,
                      onClick: () => onRecheckHealth(healthTarget),
                    },
                  ]
                : []),
              {
                key: 'closeHealth',
                sort: 2,
                type: 'primary',
                text: t('close', '关闭'),
                disabled: healthLoading,
                onClick: onCloseHealth,
              },
            ]}
          />
        }
      >
        {healthLoading ? (
          <div style={{padding: 36, textAlign: 'center'}}>
            <Spin />
            <div style={{marginTop: 10}}>
              <Typography.Text type="secondary">正在探测插件运行状态...</Typography.Text>
            </div>
          </div>
        ) : healthError ? (
          <Alert type="error" showIcon title="健康检查请求失败" description={healthError} />
        ) : healthResult ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <Result
              status={healthResult.healthy ? 'success' : 'error'}
              icon={healthResult.healthy ? <CheckCircleOutlined /> : <CloseCircleOutlined />}
              title={healthResult.healthy ? '插件运行健康' : '插件健康检查异常'}
              subTitle={healthResult.message}
              style={{padding: '12px 0 4px'}}
            />
            <Descriptions size="small" column={2} bordered>
              <Descriptions.Item label="插件标识">
                <Typography.Text code>{healthResult.pluginId}</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label="运行层级">
                <Tag color={getPluginTierMeta(healthResult.tier).color}>
                  {getPluginTierMeta(healthResult.tier).label}
                </Tag>
              </Descriptions.Item>
              <Descriptions.Item label="平台状态">
                <StatusTag {...getPlatformStatusPresentation(healthResult.platformStatus)} />
              </Descriptions.Item>
              <Descriptions.Item label="探测耗时">{healthResult.latencyMs} ms</Descriptions.Item>
              {healthResult.endpoint ? (
                <Descriptions.Item label="探测端点" span={2}>
                  <Typography.Text code>{healthResult.endpoint}</Typography.Text>
                </Descriptions.Item>
              ) : null}
              {healthResult.httpStatus != null ? (
                <Descriptions.Item label="HTTP 状态码">
                  <Tag color={healthResult.healthy ? 'success' : 'error'}>{healthResult.httpStatus}</Tag>
                </Descriptions.Item>
              ) : null}
              <Descriptions.Item label="探测时间" span={healthResult.httpStatus != null ? 1 : 2}>
                {healthResult.checkedAt ? formatDateTime(healthResult.checkedAt, locale) : '—'}
              </Descriptions.Item>
            </Descriptions>
          </Space>
        ) : null}
      </Modal>
    </>
  );
}
