import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, Card, Input, Modal, Space, Spin, Tag, Typography} from 'antd';
import {resolvePluginText, type PluginPreflightResult, type TenantPluginView} from '@/api/plugins';
import {renderPreflightSeverityTag} from '../../components/pluginShared';

export interface TenantLifecycleModalsProps {
  suspendTarget: TenantPluginView | null;
  suspendReason: string;
  suspendBusy: boolean;
  onSuspendReasonChange: (value: string) => void;
  onCancelSuspend: () => void;
  onConfirmSuspend: () => void;

  uninstallTarget: TenantPluginView | null;
  preflightLoading: boolean;
  preflightResult: PluginPreflightResult | null;
  preflightError: string | null;
  uninstallReason: string;
  uninstallBusy: boolean;
  onUninstallReasonChange: (value: string) => void;
  onCancelUninstall: () => void;
  onConfirmUninstall: () => void;
}

export default function TenantLifecycleModals({
  suspendTarget,
  suspendReason,
  suspendBusy,
  onSuspendReasonChange,
  onCancelSuspend,
  onConfirmSuspend,
  uninstallTarget,
  preflightLoading,
  preflightResult,
  preflightError,
  uninstallReason,
  uninstallBusy,
  onUninstallReasonChange,
  onCancelUninstall,
  onConfirmUninstall,
}: TenantLifecycleModalsProps) {
  const {t, locale} = useI18n();
  const selected = usePageSelected();
  const uninstallHasWarnings = Boolean(preflightResult?.items.some((item) => item.severity === 'WARN'));

  return (
    <>
      <Modal
        open={Boolean(suspendTarget) && selected}
        title={t('plugins.center.suspendModalTitle', '确认停用工作空间插件')}
        destroyOnHidden
        mask={{closable: false}}
        closable={!suspendBusy}
        keyboard={!suspendBusy}
        onCancel={() => {
          if (!suspendBusy) onCancelSuspend();
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancelSuspend',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: suspendBusy,
                onClick: onCancelSuspend,
              },
              {
                key: 'confirmSuspend',
                sort: 2,
                type: 'primary',
                danger: true,
                icon: 'PauseCircleOutlined',
                text: t('plugins.action.confirmDisable', '确认停用'),
                loading: suspendBusy,
                onClick: onConfirmSuspend,
              },
            ]}
          />
        }
      >
        {suspendTarget ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <Alert
              type="warning"
              showIcon
              title={`停用「${resolvePluginText(suspendTarget.nameLocalization, suspendTarget.name, locale)}」后，将暂时隐藏工作空间内相关扩展入口`}
              description="所有已提交的历史业务单据与数据均完整保留并支持只读查看，您可随时点击「恢复启用」立即恢复。"
            />
            <Input.TextArea
              rows={2}
              maxLength={240}
              value={suspendReason}
              onChange={(event) => onSuspendReasonChange(event.target.value)}
              placeholder="可选：填写停用原因"
              disabled={suspendBusy}
            />
          </Space>
        ) : null}
      </Modal>

      <Modal
        open={Boolean(uninstallTarget) && selected}
        width={620}
        title={
          uninstallTarget
            ? `安全卸载预检 · ${resolvePluginText(uninstallTarget.nameLocalization, uninstallTarget.name, locale)}`
            : '安全卸载预检'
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
                key: 'closeUninstall',
                sort: 1,
                text: preflightResult?.hasBlockers ? t('plugins.action.understood', '我知道了') : t('cancel', '取消'),
                disabled: uninstallBusy || preflightLoading,
                onClick: onCancelUninstall,
              },
              ...(!preflightResult?.hasBlockers
                ? [
                    {
                      key: 'confirmSafeUninstall',
                      sort: 2,
                      type: 'primary' as const,
                      danger: true,
                      icon: 'DeleteOutlined',
                      text: t('plugins.center.action.confirmUninstall', '确认安全卸载'),
                      loading: uninstallBusy,
                      disabled:
                        preflightLoading ||
                        Boolean(preflightError) ||
                        !preflightResult ||
                        !preflightResult.canUninstall,
                      onClick: onConfirmUninstall,
                    },
                  ]
                : []),
            ]}
          />
        }
      >
        {preflightLoading ? (
          <div style={{padding: 36, textAlign: 'center'}}>
            <Spin />
            <div style={{marginTop: 12}}>
              <Typography.Text type="secondary">
                正在检查工作空间在途审批单据与业务引用，确保卸载安全无损...
              </Typography.Text>
            </div>
          </div>
        ) : preflightError ? (
          <Alert type="error" showIcon title="安全卸载预检失败" description={preflightError} />
        ) : preflightResult ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            {preflightResult.hasBlockers ? (
              <Alert
                type="error"
                showIcon
                title="检测到在途业务阻塞项，已自动阻止卸载"
                description="为防止审批流异常或业务数据不一致（例如存在未完结的发票预占额度），请先处理下方阻塞项后再执行卸载。"
              />
            ) : (
              <Alert
                type={uninstallHasWarnings ? 'warning' : 'success'}
                showIcon
                title={
                  uninstallHasWarnings
                    ? '预检存在注意项，请确认降级影响后继续卸载'
                    : '安全卸载预检通过，不会造成历史数据丢失'
                }
                description="卸载后将收回工作空间的插件菜单、组件及扩展权限；所有已提交的历史单据自动降级为只读摘要展示，历史归档完整保留。"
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

            {preflightResult.canUninstall && !preflightResult.hasBlockers ? (
              <Input.TextArea
                rows={2}
                maxLength={240}
                value={uninstallReason}
                onChange={(event) => onUninstallReasonChange(event.target.value)}
                placeholder="可选：填写卸载原因（将记录到工作空间审计日志）"
                disabled={uninstallBusy}
              />
            ) : null}
          </Space>
        ) : null}
      </Modal>
    </>
  );
}
