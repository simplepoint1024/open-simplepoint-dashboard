import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, put, useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {SafetyCertificateOutlined, SettingOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App, Card, Input, Modal, Space, Switch, Tabs, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import api from '../../../api';
import {
  buildBooleanTogglePayload,
  buildCreateSettingPayload,
  buildSettingSchema,
  buildUpdateSettingPayload,
  defaultCreateSettingFormValues,
  isBooleanEnabled,
  mergeAuthPolicies,
  parseEnumOptions,
  toEditSettingFormValues,
  type AuthSecurityPolicySnapshot,
  type SystemSettingCategory,
  type SystemSettingFormValues,
  type SystemSettingValueType,
  type SystemSettingView,
} from './model';

const baseConfig = api['system.settings'];

type ConfirmAction = {
  kind: 'reset' | 'delete';
  row: SystemSettingView;
};

function SystemSettingsView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [category, setCategory] = useState<'ALL' | SystemSettingCategory>('ALL');
  const [searchInput, setSearchInput] = useState('');
  const [keyword, setKeyword] = useState('');

  const [policies, setPolicies] = useState<AuthSecurityPolicySnapshot>({
    emailVerify: false,
    phoneVerify: false,
    enforce2fa: false,
  });

  const settingsQuery = useData(
    [baseConfig.baseUrl, 'list', category, keyword],
    ({signal}) =>
      get<SystemSettingView[]>(
        baseConfig.baseUrl,
        {
          ...(category === 'ALL' ? {} : {category}),
          ...(keyword ? {keyword} : {}),
        },
        {signal},
      ),
    {retry: false},
  );

  useEffect(() => {
    if (settingsQuery.data?.length) {
      setPolicies(prev => mergeAuthPolicies(prev, settingsQuery.data ?? []));
    }
  }, [settingsQuery.data]);

  const [togglingKey, setTogglingKey] = useState<string | null>(null);
  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<SystemSettingView | null>(null);
  const [formData, setFormData] = useState<SystemSettingFormValues>(defaultCreateSettingFormValues);
  const [saving, setSaving] = useState(false);
  const formRef = useRef<SFormHandle>(null);

  const [pendingConfirm, setPendingConfirm] = useState<ConfirmAction | null>(null);
  const [confirmBusy, setConfirmBusy] = useState(false);

  const categoryLabels = useMemo<Record<SystemSettingCategory, string>>(
    () => ({
      AUTH: t('systemSettings.category.REGISTRATION', '用户注册'),
      SECURITY: t('systemSettings.category.SECURITY', '安全策略'),
      GENERAL: t('systemSettings.category.GENERAL', '基础配置'),
      NOTIFICATION: t('systemSettings.category.MAIL', '邮件服务'),
      MOBILE: t('systemSettings.category.MOBILE', '移动端'),
    }),
    [t],
  );

  const resolveCategoryLabel = useCallback(
    (value: string) => {
      switch (value.toUpperCase()) {
        case 'AUTH':
        case 'REGISTRATION':
          return t('systemSettings.category.REGISTRATION', '用户注册');
        case 'SECURITY':
          return t('systemSettings.category.SECURITY', '安全策略');
        case 'GENERAL':
          return t('systemSettings.category.GENERAL', '基础配置');
        case 'NOTIFICATION':
        case 'MAIL':
          return t('systemSettings.category.MAIL', '邮件服务');
        case 'MOBILE':
          return t('systemSettings.category.MOBILE', '移动端');
        case 'INTEGRATION':
          return t('systemSettings.category.INTEGRATION', '第三方集成');
        case 'CUSTOM':
          return t('systemSettings.category.CUSTOM', '自定义');
        default:
          return value;
      }
    },
    [t],
  );

  const valueTypeLabels = useMemo<Record<SystemSettingValueType, string>>(
    () => ({
      BOOLEAN: t('systemSettings.type.BOOLEAN', '布尔开关'),
      STRING: t('systemSettings.type.STRING', '文本'),
      INTEGER: t('systemSettings.type.INTEGER', '整数'),
      DECIMAL: t('systemSettings.type.DECIMAL', '小数'),
      ENUM: t('systemSettings.type.ENUM', '枚举'),
      JSON: t('systemSettings.type.JSON', 'JSON 对象'),
      SECRET: t('systemSettings.type.SECRET', '密钥密文'),
    }),
    [t],
  );

  const openCreate = useCallback(() => {
    setEditing(null);
    setFormData(defaultCreateSettingFormValues());
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback((row: SystemSettingView) => {
    setEditing(row);
    setFormData(toEditSettingFormValues(row));
    setEditorOpen(true);
  }, []);

  const closeEditor = useCallback(() => {
    if (saving) return;
    setEditorOpen(false);
    setEditing(null);
  }, [saving]);

  const handleToggleBoolean = useCallback(
    async (row: SystemSettingView, checked: boolean) => {
      if (togglingKey) return;
      setTogglingKey(row.settingKey);
      try {
        const updated = await put<SystemSettingView>(
          `${baseConfig.baseUrl}/${encodeURIComponent(row.settingKey)}`,
          buildBooleanTogglePayload(row, checked),
        );
        if (updated) {
          setPolicies(prev => mergeAuthPolicies(prev, [updated]));
        }
        message.success(t('systemSettings.saved', '系统配置已保存'));
        void settingsQuery.refetch();
      } catch (reason) {
        message.error(resolveApiErrorMessage(reason, t('systemSettings.saveFailed', '保存系统配置失败')));
      } finally {
        setTogglingKey(null);
      }
    },
    [message, settingsQuery, t, togglingKey],
  );

  const handleSave = useCallback(
    async (values: SystemSettingFormValues) => {
      if (saving) return;
      setSaving(true);
      try {
        let saved: SystemSettingView | undefined;
        if (editing) {
          saved = await put<SystemSettingView>(
            `${baseConfig.baseUrl}/${encodeURIComponent(editing.settingKey)}`,
            buildUpdateSettingPayload(values, editing),
          );
        } else {
          saved = await post<SystemSettingView>(baseConfig.baseUrl, buildCreateSettingPayload(values));
        }
        if (saved) {
          setPolicies(prev => mergeAuthPolicies(prev, [saved]));
        }
        message.success(t('systemSettings.saved', '系统配置已保存'));
        setEditorOpen(false);
        setEditing(null);
        void settingsQuery.refetch();
      } catch (reason) {
        message.error(resolveApiErrorMessage(reason, t('systemSettings.saveFailed', '保存系统配置失败')));
      } finally {
        setSaving(false);
      }
    },
    [editing, message, saving, settingsQuery, t],
  );

  const handleConfirm = useCallback(async () => {
    if (!pendingConfirm || confirmBusy) return;
    setConfirmBusy(true);
    try {
      const encodedKey = encodeURIComponent(pendingConfirm.row.settingKey);
      if (pendingConfirm.kind === 'reset') {
        const updated = await post<SystemSettingView>(`${baseConfig.baseUrl}/${encodedKey}/reset`, {});
        if (updated) {
          setPolicies(prev => mergeAuthPolicies(prev, [updated]));
        }
        message.success(t('systemSettings.resetSuccess', '已恢复默认值'));
      } else {
        await request<void>(`${baseConfig.baseUrl}/${encodedKey}`, {method: 'DELETE'});
        message.success(t('systemSettings.deleted', '系统配置项已删除'));
      }
      setPendingConfirm(null);
      void settingsQuery.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('systemSettings.saveFailed', '保存系统配置失败')));
    } finally {
      setConfirmBusy(false);
    }
  }, [confirmBusy, message, pendingConfirm, settingsQuery, t]);

  const activeValueType: SystemSettingValueType = editing?.valueType ?? formData.valueType ?? 'STRING';
  const activeSensitive = Boolean(editing?.sensitive || formData.sensitive || activeValueType === 'SECRET');

  const formSchema = useMemo(
    () =>
      buildSettingSchema({
        labels: {
          key: t('systemSettings.field.key', '配置键'),
          name: t('systemSettings.field.name', '配置名称'),
          category: t('systemSettings.field.category', '所属分类'),
          valueType: t('systemSettings.field.valueType', '值类型'),
          value: t('systemSettings.field.value', '当前值'),
          defaultValue: t('systemSettings.field.defaultValue', '默认值'),
          description: t('systemSettings.field.description', '配置说明'),
          optionsJson: t('systemSettings.field.optionsJson', '枚举选项（JSON）'),
          sensitive: t('systemSettings.field.sensitive', '敏感密文'),
          publicReadable: t('systemSettings.field.publicReadable', '允许公开读取'),
          sortOrder: t('systemSettings.field.sortOrder', '排序号'),
          secretPlaceholder: t('systemSettings.secretPlaceholder', '留空表示保持原有密文不变'),
          categories: categoryLabels,
          valueTypes: valueTypeLabels,
        },
        isEdit: Boolean(editing),
        valueType: activeValueType,
        optionsJson: formData.optionsJson,
        sensitive: activeSensitive,
      }),
    [activeSensitive, activeValueType, categoryLabels, editing, formData.optionsJson, t, valueTypeLabels],
  );

  const formUiSchema = useMemo(() => {
    const isEnumSelectable = activeValueType === 'ENUM' && parseEnumOptions(formData.optionsJson).length > 0;
    const valueUi =
      activeValueType === 'BOOLEAN'
        ? {'ui:widget': 'Switch'}
        : activeValueType === 'JSON'
          ? {'ui:widget': 'textarea', 'ui:options': {rows: 4}}
          : activeValueType === 'SECRET' || activeSensitive
            ? {
                'ui:widget': 'password',
                'ui:placeholder': editing
                  ? t('systemSettings.secretPlaceholder', '留空表示保持原有密文不变')
                  : undefined,
                'ui:options': {autoComplete: 'new-password'},
              }
            : isEnumSelectable
              ? {'ui:widget': 'SelectWidget'}
              : {};

    return {
      category: {'ui:widget': 'SelectWidget'},
      valueType: {'ui:widget': 'SelectWidget'},
      description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
      optionsJson: {
        'ui:widget': 'textarea',
        'ui:options': {rows: 3},
        'ui:placeholder': '[{"label":"选项一","value":"opt1"}]',
      },
      value: valueUi,
      defaultValue: valueUi,
      sensitive: {'ui:widget': 'Switch', 'ui:disabled': activeValueType === 'SECRET'},
      publicReadable: {'ui:widget': 'Switch', 'ui:disabled': activeSensitive},
    };
  }, [activeSensitive, activeValueType, editing, formData.optionsJson, t]);

  const columns = useMemo<ColumnsType<SystemSettingView>>(
    () => [
      {
        title: t('systemSettings.field.key', '配置键'),
        dataIndex: 'settingKey',
        key: 'settingKey',
        width: 260,
        render: (key: string) => <Typography.Text code>{key}</Typography.Text>,
      },
      {
        title: t('systemSettings.field.name', '配置名称'),
        dataIndex: 'name',
        key: 'name',
        width: 240,
        render: (name: string, row: SystemSettingView) => (
          <div>
            <Typography.Text strong>{name}</Typography.Text>
            {row.description ? (
              <div>
                <Typography.Text type="secondary" ellipsis={{tooltip: row.description}} style={{maxWidth: 220}}>
                  {row.description}
                </Typography.Text>
              </div>
            ) : null}
          </div>
        ),
      },
      {
        title: t('systemSettings.field.category', '所属分类'),
        dataIndex: 'category',
        key: 'category',
        width: 115,
        render: (value: string) => <Tag color="blue">{resolveCategoryLabel(value)}</Tag>,
      },
      {
        title: t('systemSettings.field.valueType', '值类型'),
        dataIndex: 'valueType',
        key: 'valueType',
        width: 115,
        render: (type: SystemSettingValueType) => <Tag>{valueTypeLabels[type] ?? type}</Tag>,
      },
      {
        title: t('systemSettings.field.value', '当前值'),
        dataIndex: 'value',
        key: 'value',
        width: 220,
        render: (_value: string | null | undefined, row: SystemSettingView) => {
          if (row.valueType === 'BOOLEAN') {
            const enabled = isBooleanEnabled(row.value, row.defaultValue);
            return (
              <Space size={8}>
                <Switch
                  checked={enabled}
                  loading={togglingKey === row.settingKey}
                  disabled={Boolean(togglingKey)}
                  aria-label={row.name}
                  onChange={checked => {
                    void handleToggleBoolean(row, checked);
                  }}
                />
                <StatusTag
                  label={
                    enabled
                      ? t('systemSettings.badge.enabled', '已开启')
                      : t('systemSettings.badge.disabled', '未开启')
                  }
                  tone={enabled ? 'success' : 'neutral'}
                />
              </Space>
            );
          }
          if (row.valueType === 'SECRET' || row.sensitive) {
            return (
              <Space size={6}>
                <Tag color="purple">{t('systemSettings.badge.sensitive', '已脱敏')}</Tag>
                <Typography.Text type="secondary">{row.hasValue ? '******' : '—'}</Typography.Text>
              </Space>
            );
          }
          if (row.valueType === 'ENUM') {
            const opts = parseEnumOptions(row.optionsJson);
            const matched = opts.find(item => item.value === row.value);
            const display = matched ? `${matched.label} (${matched.value})` : row.value ?? row.defaultValue ?? '—';
            return <Typography.Text ellipsis={{tooltip: display}}>{display}</Typography.Text>;
          }
          const display = row.value ?? row.defaultValue ?? '—';
          return <Typography.Text ellipsis={{tooltip: display}}>{display}</Typography.Text>;
        },
      },
      {
        title: t('systemSettings.field.source', '来源'),
        dataIndex: 'builtIn',
        key: 'builtIn',
        width: 105,
        render: (builtIn: boolean) => (
          <Tag color={builtIn ? 'geekblue' : 'cyan'}>
            {builtIn
              ? t('systemSettings.badge.builtIn', '系统内置')
              : t('systemSettings.badge.custom', '自定义')}
          </Tag>
        ),
      },
      {
        title: t('systemSettings.field.updatedAt', '最近更新'),
        dataIndex: 'updatedAt',
        key: 'updatedAt',
        width: 175,
        render: (value?: string | null) => (value ? formatDateTime(value, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 260,
        fixed: 'right',
        render: (_value: unknown, row: SystemSettingView) => (
          <TableActions<SystemSettingView>
            appearance="row"
            selectedKeys={[row.settingKey]}
            selectedRows={[row]}
            isButtonDisabled={button => {
              if (togglingKey === row.settingKey) return true;
              if (button.key === 'delete') return row.builtIn;
              return false;
            }}
            buttons={[
              {
                key: 'edit',
                sort: 1,
                icon: 'EditOutlined',
                text: t('systemSettings.action.edit', '编辑'),
              },
              {
                key: 'reset',
                sort: 2,
                icon: 'RollbackOutlined',
                text: t('systemSettings.action.reset', '恢复默认'),
              },
              {
                key: 'delete',
                sort: 3,
                icon: 'DeleteOutlined',
                text: t('systemSettings.action.delete', '删除'),
                danger: true,
              },
            ]}
            onButtonEvents={{
              edit: () => openEdit(row),
              reset: () => setPendingConfirm({kind: 'reset', row}),
              delete: () => setPendingConfirm({kind: 'delete', row}),
            }}
          />
        ),
      },
    ],
    [handleToggleBoolean, locale, openEdit, resolveCategoryLabel, t, togglingKey, valueTypeLabels],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      <div>
        <Typography.Title level={4} style={{margin: 0}}>
          <Space size={8}>
            <SettingOutlined />
            <span>{t('systemSettings.title', '系统设置')}</span>
          </Space>
        </Typography.Title>
        <Typography.Text type="secondary">
          {t(
            'systemSettings.subtitle',
            '集中维护不同数据类型的平台级系统配置项，包括注册校验与强制两步验证安全策略。',
          )}
        </Typography.Text>
      </div>

      <Card size="small">
        <Space wrap size={[16, 8]} style={{alignItems: 'center'}}>
          <Space size={6}>
            <SafetyCertificateOutlined />
            <Typography.Text strong>
              {t('systemSettings.securityBannerTitle', '当前生效的认证与安全强制策略')}
            </Typography.Text>
          </Space>
          <Space size={6}>
            <Typography.Text>{t('systemSettings.policy.emailVerify', '注册强制验证邮箱')}</Typography.Text>
            <StatusTag
              label={
                policies.emailVerify
                  ? t('systemSettings.badge.enabled', '已开启')
                  : t('systemSettings.badge.disabled', '未开启')
              }
              tone={policies.emailVerify ? 'success' : 'neutral'}
            />
          </Space>
          <Space size={6}>
            <Typography.Text>{t('systemSettings.policy.phoneVerify', '注册强制验证手机')}</Typography.Text>
            <StatusTag
              label={
                policies.phoneVerify
                  ? t('systemSettings.badge.enabled', '已开启')
                  : t('systemSettings.badge.disabled', '未开启')
              }
              tone={policies.phoneVerify ? 'success' : 'neutral'}
            />
          </Space>
          <Space size={6}>
            <Typography.Text>{t('systemSettings.policy.enforce2fa', '全员强制开启 2FA')}</Typography.Text>
            <StatusTag
              label={
                policies.enforce2fa
                  ? t('systemSettings.badge.enabled', '已开启')
                  : t('systemSettings.badge.disabled', '未开启')
              }
              tone={policies.enforce2fa ? 'success' : 'neutral'}
            />
          </Space>
        </Space>
      </Card>

      <Tabs
        activeKey={category}
        onChange={key => setCategory(key as 'ALL' | SystemSettingCategory)}
        style={{marginBottom: 0}}
        items={[
          {key: 'ALL', label: t('systemSettings.category.all', '全部')},
          {key: 'AUTH', label: categoryLabels.AUTH},
          {key: 'SECURITY', label: categoryLabels.SECURITY},
          {key: 'GENERAL', label: categoryLabels.GENERAL},
          {key: 'NOTIFICATION', label: categoryLabels.NOTIFICATION},
          {key: 'MOBILE', label: categoryLabels.MOBILE},
        ]}
      />

      <Space wrap style={{justifyContent: 'space-between', width: '100%'}}>
        <Input.Search
          allowClear
          value={searchInput}
          placeholder={t('systemSettings.searchPlaceholder', '搜索配置键、名称或说明')}
          style={{width: 320}}
          onChange={event => {
            const next = event.target.value;
            setSearchInput(next);
            if (!next) setKeyword('');
          }}
          onSearch={value => setKeyword(value.trim())}
        />
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'create',
              sort: 1,
              type: 'primary',
              icon: 'PlusOutlined',
              text: t('systemSettings.action.create', '新增配置项'),
              onClick: openCreate,
            },
            {
              key: 'refresh',
              sort: 2,
              icon: 'ReloadOutlined',
              text: t('systemSettings.action.refresh', '刷新'),
              loading: settingsQuery.isFetching,
              onClick: () => {
                void settingsQuery.refetch();
              },
            },
          ]}
        />
      </Space>

      {settingsQuery.error ? (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(settingsQuery.error, t('systemSettings.loadFailed', '加载系统配置失败'))}
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<SystemSettingView>
          rowKey="settingKey"
          fitContainer
          defaultOrder="provided"
          selectable={false}
          storageKey="system.settings"
          columns={columns}
          dataSource={settingsQuery.data ?? []}
          loading={settingsQuery.isFetching}
          scroll={{x: 1460}}
        />
      </div>

      <Modal
        open={editorOpen}
        title={
          editing
            ? t('systemSettings.modal.editTitle', '编辑系统配置项')
            : t('systemSettings.modal.createTitle', '新增系统配置项')
        }
        width={680}
        destroyOnHidden
        mask={{closable: false}}
        closable={!saving}
        keyboard={!saving}
        onCancel={closeEditor}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: saving,
                onClick: closeEditor,
              },
              {
                key: 'save',
                sort: 2,
                type: 'primary',
                icon: 'SaveOutlined',
                text: t('ok', '确定'),
                loading: saving,
                onClick: () => {
                  formRef.current?.submit();
                },
              },
            ]}
          />
        }
      >
        {editorOpen ? (
          <SForm
            key={editing?.settingKey ?? `new-setting-${formData.valueType}`}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['settings', 'common']}
            schema={formSchema}
            uiSchema={formUiSchema}
            formData={formData}
            disabled={saving}
            onChange={event => {
              const next = (event.formData ?? defaultCreateSettingFormValues()) as SystemSettingFormValues;
              if (!editing && next.valueType !== formData.valueType) {
                next.value = next.valueType === 'BOOLEAN' ? false : next.valueType === 'INTEGER' ? 0 : '';
                next.defaultValue = next.valueType === 'BOOLEAN' ? false : next.valueType === 'INTEGER' ? 0 : '';
                if (next.valueType === 'SECRET') {
                  next.sensitive = true;
                  next.publicReadable = false;
                }
              }
              if (next.sensitive || next.valueType === 'SECRET') {
                next.publicReadable = false;
              }
              setFormData(next);
            }}
            onSubmit={event => {
              void handleSave(event.formData as SystemSettingFormValues);
            }}
          />
        ) : null}
      </Modal>

      <Modal
        open={Boolean(pendingConfirm)}
        title={
          pendingConfirm?.kind === 'reset'
            ? t('systemSettings.action.reset', '恢复默认')
            : t('table.confirmDeleteTitle', '确认删除')
        }
        destroyOnHidden
        mask={{closable: false}}
        closable={!confirmBusy}
        keyboard={!confirmBusy}
        onCancel={() => {
          if (!confirmBusy) setPendingConfirm(null);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: confirmBusy,
                onClick: () => setPendingConfirm(null),
              },
              {
                key: 'confirm',
                sort: 2,
                type: 'primary',
                danger: pendingConfirm?.kind === 'delete',
                text:
                  pendingConfirm?.kind === 'reset'
                    ? t('systemSettings.action.reset', '恢复默认')
                    : t('systemSettings.action.delete', '删除'),
                loading: confirmBusy,
                onClick: () => {
                  void handleConfirm();
                },
              },
            ]}
          />
        }
      >
        {pendingConfirm ? (
          <Typography.Paragraph style={{marginBottom: 0}}>
            {pendingConfirm.kind === 'reset'
              ? t('systemSettings.confirmReset', '确认将“{name}”恢复为默认值吗？', {
                  name: pendingConfirm.row.name,
                })
              : t('systemSettings.confirmDelete', '确认删除自定义配置项“{name}”吗？', {
                  name: pendingConfirm.row.name,
                })}
          </Typography.Paragraph>
        ) : null}
      </Modal>
    </div>
  );
}

export default function SystemSettingsPage() {
  return <SystemSettingsView key={JSON.stringify(useQueryScope())} />;
}
