import type {FormValidation, RJSFSchema, UiSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {CheckCircleOutlined} from '@simplepoint/shared/types/icon';
import {Card, Descriptions, Space, Tag, Typography, theme} from 'antd';
import {useEffect, useMemo, useRef, useState} from 'react';
import {
  getPluginTierMeta,
  resolvePluginText,
  type TenantPluginActionRequest,
  type TenantPluginView,
} from '@/api/plugins';
import {groupExtensionsByType} from '../../components/pluginShared';

interface InstallFormValues {
  configJson?: string;
  reason?: string;
}

const INSTALL_FORM_SCHEMA: RJSFSchema = {
  type: 'object',
  properties: {
    configJson: {
      type: 'string',
      title: '工作空间插件配置 JSON（可选）',
      description: '可选传入合法 JSON 对象作为工作空间初始化配置，留空则采用默认配置',
    },
    reason: {
      type: 'string',
      title: '安装说明（可选）',
      maxLength: 240,
    },
  },
};

const INSTALL_FORM_UI_SCHEMA: UiSchema = {
  configJson: {
    'ui:widget': 'textarea',
    'ui:options': {rows: 4},
    'ui:placeholder': '{"enabled": true}',
  },
  reason: {
    'ui:widget': 'textarea',
    'ui:options': {rows: 2},
    'ui:placeholder': '可选：填写安装原因或业务用途（将写入工作空间审计日志）',
  },
};

function validateInstallForm(data: unknown, errors: FormValidation): FormValidation {
  const form = (data ?? {}) as Partial<InstallFormValues>;
  const raw = form.configJson?.trim();
  if (raw) {
    try {
      const parsed: unknown = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        errors.configJson?.addError('配置 JSON 必须是合法的 JSON 对象（以 { 开头）');
      }
    } catch {
      errors.configJson?.addError('JSON 格式不正确，请检查引号、逗号与括号');
    }
  }
  return errors;
}

export interface InstallPluginDrawerProps {
  target: TenantPluginView | null;
  submitting: boolean;
  onClose: () => void;
  onConfirm: (payload: TenantPluginActionRequest) => void;
}

export default function InstallPluginDrawer({target, submitting, onClose, onConfirm}: InstallPluginDrawerProps) {
  const {t, locale} = useI18n();
  const {token} = theme.useToken();
  const formRef = useRef<SFormHandle>(null);
  const [formData, setFormData] = useState<InstallFormValues>({});

  useEffect(() => {
    setFormData({
      configJson: target?.configJson ?? '',
      reason: '',
    });
  }, [target]);

  const capabilityGroups = useMemo(() => (target ? groupExtensionsByType(target.extensions) : []), [target]);

  return (
    <ResourceDrawer
      rootClassName="tenant-plugin-install-drawer"
      placement="right"
      defaultWidth={600}
      open={Boolean(target)}
      locked={submitting}
      title={
        target
          ? `${t('plugins.center.installDrawerTitle', '安装并配置插件')} · ${resolvePluginText(target.nameLocalization, target.name, locale)}`
          : t('plugins.center.installDrawerTitle', '安装并配置插件')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancelInstall',
              sort: 1,
              text: t('cancel', '取消'),
              disabled: submitting,
              onClick: onClose,
            },
            {
              key: 'confirmInstall',
              sort: 2,
              type: 'primary',
              icon: 'CloudDownloadOutlined',
              text: t('plugins.center.action.confirmInstall', '确认一键安装'),
              loading: submitting,
              onClick: () => {
                formRef.current?.submit();
              },
            },
          ]}
        />
      }
    >
      {target ? (
        <Space orientation="vertical" size={14} style={{width: '100%'}}>
          <Descriptions size="small" column={2} bordered>
            <Descriptions.Item label="插件标识">
              <Typography.Text code>{target.pluginId}</Typography.Text>
            </Descriptions.Item>
            <Descriptions.Item label="目标版本">
              <Tag color="blue">v{target.availableVersion}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label="运行层级">
              <Tag color={getPluginTierMeta(target.tier).color}>{getPluginTierMeta(target.tier).label}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label="发行厂商">{target.vendor || '—'}</Descriptions.Item>
            <Descriptions.Item label="能力说明" span={2}>
              {resolvePluginText(target.summaryLocalization, target.summary, locale) ||
                '安装完成后无需重启系统，即可在对应业务页面中使用插件扩展能力。'}
            </Descriptions.Item>
          </Descriptions>

          <div>
            <Typography.Text strong>安装后将自动开启以下扩展能力：</Typography.Text>
            {capabilityGroups.length > 0 ? (
              <Space orientation="vertical" size={8} style={{width: '100%', marginTop: 8}}>
                {capabilityGroups.map((group) => (
                  <Card key={group.type} size="small" styles={{body: {padding: '10px 12px'}}}>
                    <Space orientation="vertical" size={4} style={{width: '100%'}}>
                      <Space size={6}>
                        <CheckCircleOutlined style={{color: token.colorSuccess}} />
                        <Tag color={group.meta.color}>{group.meta.label}</Tag>
                        <Typography.Text type="secondary" style={{fontSize: 12}}>
                          共 {group.items.length} 项
                        </Typography.Text>
                      </Space>
                      <Typography.Text style={{fontSize: 13}}>
                        {group.items.map((item) => item.title).join(' · ')}
                      </Typography.Text>
                    </Space>
                  </Card>
                ))}
              </Space>
            ) : (
              <Typography.Paragraph type="secondary" style={{marginTop: 6, marginBottom: 0}}>
                该插件将激活其声明的菜单与基础业务服务能力。
              </Typography.Paragraph>
            )}
          </div>

          <SForm
            key={`install-${target.pluginId}`}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['plugins', 'common']}
            schema={INSTALL_FORM_SCHEMA}
            uiSchema={INSTALL_FORM_UI_SCHEMA}
            formData={formData}
            disabled={submitting}
            onChange={(event) => setFormData((event.formData ?? {}) as InstallFormValues)}
            customValidate={validateInstallForm}
            onSubmit={(event) => {
              const values = (event.formData ?? {}) as InstallFormValues;
              onConfirm({
                configJson: values.configJson?.trim() || undefined,
                reason: values.reason?.trim() || undefined,
              });
            }}
          />
        </Space>
      ) : null}
    </ResourceDrawer>
  );
}
