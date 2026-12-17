import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Typography} from 'antd';
import {useMemo, useRef} from 'react';
import {
  REMOTE_UI_SCHEMA,
  buildRemoteSchema,
  defaultRemoteFormValues,
  validateRemoteForm,
  type RemotePluginFormValues,
} from './schemas';

export interface RegisterRemoteDrawerProps {
  open: boolean;
  saving: boolean;
  formData: RemotePluginFormValues;
  onFormDataChange: (next: RemotePluginFormValues) => void;
  onClose: () => void;
  onSubmit: (values: RemotePluginFormValues) => void;
}

export default function RegisterRemoteDrawer({
  open,
  saving,
  formData,
  onFormDataChange,
  onClose,
  onSubmit,
}: RegisterRemoteDrawerProps) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);
  const schema = useMemo(() => buildRemoteSchema(t), [t]);

  return (
    <ResourceDrawer
      rootClassName="plugin-register-remote-drawer"
      placement="right"
      defaultWidth={640}
      open={open}
      locked={saving}
      title={t('plugins.governance.remoteDrawerTitle', '注册远程热插拔插件 (Tier 2)')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancelRemote',
              sort: 1,
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'submitRemote',
              sort: 2,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('plugins.governance.action.confirmRegister', '确认注册'),
              loading: saving,
              onClick: () => {
                formRef.current?.submit();
              },
            },
          ]}
        />
      }
    >
      {open ? (
        <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            远程端点必须为合法 HTTPS 地址（内网/环回地址受 SSRF 安全守卫拦截）；如需热加载远端 UI
            组件，请成对填写远端微前端名称与入口地址。
          </Typography.Text>
          <SForm
            key="register-remote-plugin"
            ref={formRef}
            hideSubmit
            i18nNamespaces={['plugins', 'common']}
            schema={schema}
            uiSchema={REMOTE_UI_SCHEMA}
            formData={formData}
            disabled={saving}
            onChange={(event) => {
              onFormDataChange((event.formData ?? defaultRemoteFormValues()) as RemotePluginFormValues);
            }}
            customValidate={validateRemoteForm}
            onSubmit={(event) => {
              onSubmit(event.formData as RemotePluginFormValues);
            }}
          />
        </div>
      ) : null}
    </ResourceDrawer>
  );
}
