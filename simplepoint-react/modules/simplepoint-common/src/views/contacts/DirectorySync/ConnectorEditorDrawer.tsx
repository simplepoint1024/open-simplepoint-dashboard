import type {FormValidation, RJSFSchema, UiSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {useCallback, useMemo, useRef} from 'react';
import type {DirectoryConnectorType, DirectoryConnectorView} from '@/api/directorySync';
import {
  ALL_CONNECTOR_TYPES,
  type DirectoryConnectorFormValues,
  SYNC_MODES,
  connectorTypeLabel,
  syncModeLabel,
} from './model';

interface ConnectorEditorDrawerProps {
  open: boolean;
  editing: DirectoryConnectorView | null;
  supportedTypes: readonly DirectoryConnectorType[];
  formData: DirectoryConnectorFormValues;
  saving: boolean;
  onChange: (next: DirectoryConnectorFormValues) => void;
  onSubmit: (values: DirectoryConnectorFormValues) => void;
  onClose: () => void;
}

function defaultEndpointPlaceholder(type: DirectoryConnectorType): string {
  switch (type) {
    case 'WECOM':
      return 'https://qyapi.weixin.qq.com';
    case 'DINGTALK':
      return 'https://oapi.dingtalk.com';
    case 'FEISHU':
      return 'https://open.feishu.cn';
    case 'LDAP':
      return 'ldaps://ldap.example.com:636';
  }
}

export default function ConnectorEditorDrawer({
  open,
  editing,
  supportedTypes,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: ConnectorEditorDrawerProps) {
  const {t} = useI18n();
  const pageSelected = usePageSelected();
  const formRef = useRef<SFormHandle>(null);

  const typeOptions = supportedTypes.length > 0 ? supportedTypes : ALL_CONNECTOR_TYPES;
  const connectorType = formData.connectorType;
  const isLdap = connectorType === 'LDAP';
  const isWeCom = connectorType === 'WECOM';
  const isCreating = !editing;

  const schema = useMemo<RJSFSchema>(() => {
    const required: string[] = ['code', 'name', 'connectorType', 'syncMode'];
    if (isLdap) {
      required.push('endpointUrl', 'baseDn');
    } else {
      if (isWeCom) {
        required.push('corpOrTenantId');
      } else {
        required.push('appKeyOrBindDn');
      }
      if (isCreating) {
        required.push('secret');
      }
    }

    const secretTitle = editing?.secretConfigured
      ? t('contacts.connectors.form.secretKeep', '密钥凭据（已配置 {masked}，留空保持不变）', {
          masked: editing.secretPreview ?? '****',
        })
      : isLdap
        ? t('contacts.connectors.form.bindPassword', 'Bind 密码（选填，加密存储）')
        : t('contacts.connectors.form.secret', '应用密钥 AppSecret（加密存储，永不回显）');

    return {
      type: 'object',
      required,
      properties: {
        code: {
          type: 'string',
          title: t('contacts.connectors.field.code', '连接器编码'),
          pattern: '^[A-Za-z0-9._-]{2,64}$',
          maxLength: 64,
        },
        name: {
          type: 'string',
          title: t('contacts.connectors.field.name', '连接器名称'),
          maxLength: 120,
        },
        connectorType: {
          type: 'string',
          title: t('contacts.connectors.field.type', '目录类型'),
          oneOf: typeOptions.map((type) => ({const: type, title: connectorTypeLabel(type, t)})),
        },
        endpointUrl: {
          type: 'string',
          title: isLdap
            ? t('contacts.connectors.field.ldapEndpoint', 'LDAP 服务地址 (ldap:// 或 ldaps://)')
            : t('contacts.connectors.field.endpointUrl', '接口地址（留空使用官方默认网关）'),
          maxLength: 512,
        },
        ...(!isLdap
          ? {
              corpOrTenantId: {
                type: 'string',
                title: isWeCom
                  ? t('contacts.connectors.field.corpId', '企业微信 CorpID')
                  : t('contacts.connectors.field.corpOrTenantId', '企业 / 租户 ID（选填）'),
                maxLength: 160,
              },
            }
          : {}),
        appKeyOrBindDn: {
          type: 'string',
          title: isLdap
            ? t('contacts.connectors.field.bindDn', 'Bind DN（选填）')
            : connectorType === 'DINGTALK'
              ? t('contacts.connectors.field.dingTalkAppKey', '钉钉 AppKey')
              : connectorType === 'FEISHU'
                ? t('contacts.connectors.field.feishuAppId', '飞书 App ID')
                : t('contacts.connectors.field.weComAgentId', '应用 AgentId / 标识（选填）'),
          maxLength: 255,
        },
        secret: {
          type: 'string',
          title: secretTitle,
          maxLength: 512,
        },
        ...(isLdap
          ? {
              baseDn: {
                type: 'string',
                title: t('contacts.connectors.field.baseDn', 'Base DN'),
                maxLength: 255,
              },
              userFilter: {
                type: 'string',
                title: t('contacts.connectors.field.userFilter', '用户查询过滤器（选填）'),
                maxLength: 512,
              },
              deptFilter: {
                type: 'string',
                title: t('contacts.connectors.field.deptFilter', '部门查询过滤器（选填）'),
                maxLength: 512,
              },
            }
          : {}),
        syncMode: {
          type: 'string',
          title: t('contacts.connectors.field.syncMode', '默认同步策略'),
          oneOf: SYNC_MODES.map((mode) => ({const: mode, title: syncModeLabel(mode, t)})),
        },
        fieldMappingJson: {
          type: 'string',
          title: t('contacts.connectors.field.fieldMappingJson', '自定义字段映射 JSON（选填）'),
          maxLength: 4000,
        },
        enabled: {
          type: 'boolean',
          title: t('contacts.connectors.field.enabled', '启用连接器'),
        },
      },
    };
  }, [connectorType, editing, isCreating, isLdap, isWeCom, t, typeOptions]);

  const uiSchema = useMemo<UiSchema>(
    () => ({
      code: {
        'ui:placeholder': t('contacts.connectors.placeholder.code', '例如：wecom-hq、ad-corp'),
      },
      endpointUrl: {
        'ui:placeholder': defaultEndpointPlaceholder(connectorType),
      },
      appKeyOrBindDn: {
        'ui:placeholder': isLdap ? 'cn=readonly,dc=example,dc=com' : undefined,
      },
      baseDn: {
        'ui:placeholder': 'dc=example,dc=com',
      },
      userFilter: {
        'ui:placeholder': '(objectClass=inetOrgPerson)',
      },
      deptFilter: {
        'ui:placeholder': '(objectClass=organizationalUnit)',
      },
      secret: {
        'ui:widget': 'password',
        'ui:placeholder': editing?.secretConfigured
          ? t('contacts.connectors.placeholder.secretMasked', '已配置 {masked}，留空保持原密钥', {
              masked: editing.secretPreview ?? '****',
            })
          : t('contacts.connectors.placeholder.secretNew', '输入密钥凭据（服务端加密保存）'),
        'ui:options': {autoComplete: 'new-password'},
      },
      fieldMappingJson: {
        'ui:widget': 'textarea',
        'ui:placeholder': '{"department":"ou","phone":"mobile","email":"mail"}',
        'ui:options': {rows: 3},
      },
      enabled: {'ui:widget': 'Switch'},
    }),
    [connectorType, editing, isLdap, t],
  );

  const customValidate = useCallback(
    (values: unknown, errors: FormValidation<unknown>) => {
      const data = values as Partial<DirectoryConnectorFormValues> | undefined;
      const raw = data?.fieldMappingJson?.trim();
      if (raw) {
        try {
          const parsed: unknown = JSON.parse(raw);
          const isStringMap =
            Boolean(parsed) &&
            typeof parsed === 'object' &&
            !Array.isArray(parsed) &&
            Object.values(parsed as Record<string, unknown>).every((val) => typeof val === 'string');
          if (!isStringMap) {
            const fieldError = (errors as unknown as Record<string, {addError?: (msg: string) => void}>)
              .fieldMappingJson;
            fieldError?.addError?.(
              t('contacts.connectors.error.invalidMapping', '字段映射必须为字符串键值对 JSON 对象'),
            );
          }
        } catch {
          const fieldError = (errors as unknown as Record<string, {addError?: (msg: string) => void}>).fieldMappingJson;
          fieldError?.addError?.(t('contacts.connectors.error.invalidMapping', '字段映射必须为合法的 JSON 对象'));
        }
      }
      return errors;
    },
    [t],
  );

  const visible = pageSelected && open;

  return (
    <ResourceDrawer
      open={visible}
      placement="right"
      defaultWidth={640}
      locked={saving}
      title={
        editing
          ? t('contacts.connectors.editTitle', '编辑企业目录连接器')
          : t('contacts.connectors.createTitle', '新建企业目录连接器')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('common.cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('common.save', '保存'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {visible ? (
        <SForm
          key={editing?.id ?? 'new-directory-connector'}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['contacts', 'common']}
          disabled={saving}
          schema={schema}
          uiSchema={uiSchema}
          formData={formData}
          customValidate={customValidate}
          onChange={(event) => onChange((event.formData ?? formData) as DirectoryConnectorFormValues)}
          onSubmit={(event) => onSubmit(event.formData as DirectoryConnectorFormValues)}
        />
      ) : null}
    </ResourceDrawer>
  );
}
