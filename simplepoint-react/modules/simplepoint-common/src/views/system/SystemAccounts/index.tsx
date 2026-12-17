import api from '@/api/index';
import {
  assignSystemIdentity,
  fetchSystemAccountCapabilities,
  type SystemAccount,
  type SystemAccountCommand,
  type SystemRole,
} from '@/api/system/system-account';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SimpleTable from '@simplepoint/components/SimpleTable';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {useData} from '@simplepoint/shared/api/methods';
import {EMPTY_QUERY_SCOPE, getQueryScopeSnapshot, subscribeQueryScope} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Space, Tag} from 'antd';
import {useCallback, useMemo, useRef, useState, useSyncExternalStore, type ComponentProps} from 'react';

const baseConfig = api['system.accounts'];
const validRoles = new Set<string>(['SYSTEM_ADMIN', 'SRE_OPS', 'SECURITY_AUDITOR']);

function canAssignSystemIdentity(rows: readonly SystemAccount[], grants?: readonly string[]): boolean {
  if (!grants?.includes('system.identity.manage') || rows.length !== 1) return false;
  const row = rows[0];
  if (typeof row?.id !== 'string' || !row.id || row.id === '***') return false;
  if (typeof row.revision !== 'number' || !Number.isSafeInteger(row.revision) || row.revision < 0) return false;
  if (!Array.isArray(row.roles) || !row.roles.every(role => validRoles.has(role))) return false;
  return true;
}

export default function SystemAccounts() {
  const scope = useSyncExternalStore(subscribeQueryScope, getQueryScopeSnapshot, () => EMPTY_QUERY_SCOPE);
  return <SystemAccountsContent key={scope} scope={scope}/>;
}

function SystemAccountsContent({scope}: {scope: string}) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const [selected, setSelected] = useState<SystemAccount>();
  const [saving, setSaving] = useState(false);
  const savingRef = useRef(false);
  const [tableRevision, setTableRevision] = useState(0);
  const formRef = useRef<SFormHandle>(null);
  const [formData, setFormData] = useState<Partial<SystemAccountCommand>>({});
  const capabilities = useData(['systemAccountCapabilities', scope], fetchSystemAccountCapabilities);

  usePageRetention(!selected && !saving, !!selected || saving);

  const openIdentity = useCallback((account?: SystemAccount) => {
    if (!account || !pageSelected || savingRef.current) return;
    setSelected(account);
    setFormData({roles: account.roles ?? []});
  }, [pageSelected]);

  const closeDrawer = useCallback(() => {
    if (savingRef.current) return;
    setSelected(undefined);
    setFormData({});
  }, []);

  const roleLabels = useMemo<Record<SystemRole, string>>(() => ({
    SYSTEM_ADMIN: t('system-accounts.role.SYSTEM_ADMIN', '系统管理员'),
    SRE_OPS: t('system-accounts.role.SRE_OPS', 'SRE 运维工程师'),
    SECURITY_AUDITOR: t('system-accounts.role.SECURITY_AUDITOR', '安全审计员'),
  }), [t]);

  const roleColors: Record<SystemRole, string> = {
    SYSTEM_ADMIN: 'volcano',
    SRE_OPS: 'geekblue',
    SECURITY_AUDITOR: 'gold',
  };

  const schema = useMemo<ComponentProps<typeof SForm>['schema']>(() => ({
    type: 'object',
    required: [
      'roles',
      'reason',
      'confirmationPassword',
      ...(capabilities.data?.twoFactorEnabled ? ['confirmationCode'] : []),
    ],
    properties: {
      roles: {
        type: 'array',
        title: t('system-accounts.roles', '系统运维角色'),
        uniqueItems: true,
        items: {
          type: 'string',
          enum: ['SYSTEM_ADMIN', 'SRE_OPS', 'SECURITY_AUDITOR'],
          enumNames: [
            roleLabels.SYSTEM_ADMIN,
            roleLabels.SRE_OPS,
            roleLabels.SECURITY_AUDITOR,
          ],
        },
      },
      reason: {
        type: 'string',
        title: t('platform-accounts.reason', '操作原因'),
        pattern: '\\S',
        maxLength: 500,
      },
      confirmationPassword: {
        type: 'string',
        title: t('platform-accounts.confirmPassword', '你的当前账号密码（二次验证）'),
        minLength: 1,
      },
      ...(capabilities.data?.twoFactorEnabled
        ? {
            confirmationCode: {
              type: 'string',
              title: t('platform-accounts.confirmCode', '你的动态验证码'),
              pattern: '^[0-9]{6}$',
              maxLength: 6,
            },
          }
        : {}),
    },
  }), [capabilities.data?.twoFactorEnabled, roleLabels, t]);

  const customButtonEvents = useMemo<Record<string, (
    selectedRowKeys: React.Key[],
    selectedRows: SystemAccount[],
    props: TableButtonProps,
  ) => void>>(() => ({
    'config.system-identity': (_keys, rows) => openIdentity(rows[0]),
  }), [openIdentity]);

  const columnOverrides = useMemo(() => ({
    name: {width: 180},
    email: {width: 240},
    enabled: {width: 120},
    roles: {
      width: 340,
      sorter: false,
      filterDropdown: undefined,
      render: (_value: SystemAccount['roles'], row: SystemAccount) => (
        <Space wrap size={[4, 4]}>
          {row.superAdmin === true && <Tag color="red">{t('platform-accounts.root', '超级管理员')}</Tag>}
          {Array.isArray(row.roles)
            ? row.roles.map(role => (
                <Tag key={role} color={roleColors[role] ?? 'default'}>
                  {roleLabels[role] ?? role}
                </Tag>
              ))
            : row.roles ?? '-'}
          {row.superAdmin !== true && Array.isArray(row.roles) && row.roles.length === 0 ? '-' : null}
        </Space>
      ),
    },
  }), [roleLabels, t]);

  const save = async (values: SystemAccountCommand) => {
    if (
      scope !== getQueryScopeSnapshot()
      || savingRef.current
      || !selected
      || !canAssignSystemIdentity([selected], capabilities.data?.permissions)
    ) {
      return;
    }
    savingRef.current = true;
    setSaving(true);
    try {
      await assignSystemIdentity(selected.id, {
        ...values,
        roles: Array.isArray(values.roles) ? values.roles : [],
        revision: selected.revision,
      });
      setSelected(undefined);
      setFormData({});
      setTableRevision(value => value + 1);
      await capabilities.refetch();
      message.success(t('system-accounts.saved', '系统角色已更新，变更将在后续请求生效'));
    } catch {
      setFormData(current => ({...current, confirmationPassword: '', confirmationCode: ''}));
      message.error(t('platform-accounts.failed', '操作失败，请检查权限、身份验证或刷新后的账号版本'));
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 16}}>
      {capabilities.error ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={t('system-accounts.loadFailed', '系统运维账号加载失败，请确认已切换至系统工作台且拥有权限')}
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
        <SimpleTable
          key={tableRevision}
          {...baseConfig}
          allowTabEviction={!selected && !saving}
          customButtonEvents={customButtonEvents}
          columnOverrides={columnOverrides}
          rowSelection={{isRowSelectable: () => !selected && !saving}}
          isButtonDisabled={(button, _keys, rows) => {
            if (capabilities.error || selected || saving || !pageSelected) return true;
            if (button.key === 'config.system-identity') {
              return !canAssignSystemIdentity(rows as SystemAccount[], capabilities.data?.permissions);
            }
            return false;
          }}
        />
      </div>
      <ResourceDrawer
        rootClassName="system-account-identity-drawer"
        placement="right"
        defaultWidth={560}
        minWidth={380}
        open={!!selected && pageSelected}
        locked={saving}
        title={t('system-accounts.assign', '授予/撤销系统运维身份')}
        onClose={closeDrawer}
        footer={(
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 0,
                text: t('cancel', '取消'),
                disabled: saving,
                onClick: closeDrawer,
              },
              {
                key: 'save',
                sort: 1,
                type: 'primary',
                text: t('ok', '确定'),
                loading: saving,
                disabled: saving,
                onClick: () => formRef.current?.submit(),
              },
            ]}
          />
        )}
      >
        {selected && (
          <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
            <Alert
              type="warning"
              showIcon
              title={t(
                'system-accounts.warning',
                'SYSTEM_ADMIN 拥有全部系统运维管理权限；SRE_OPS 拥有监控、存储、调度与数据底座运维权限；SECURITY_AUDITOR 仅拥有安全审计与只读排查权限。',
              )}
            />
            <SForm
              key={selected.id}
              ref={formRef}
              hideSubmit
              schema={schema}
              uiSchema={{
                reason: {'ui:widget': 'textarea'},
                roles: {'ui:widget': 'select'},
                confirmationPassword: {'ui:widget': 'password', 'ui:options': {autoComplete: 'current-password'}},
                confirmationCode: {'ui:options': {autoComplete: 'one-time-code'}},
              }}
              formData={formData}
              disabled={saving}
              onChange={event => setFormData(event.formData ?? {})}
              onSubmit={event => void save(event.formData as SystemAccountCommand)}
            />
          </div>
        )}
      </ResourceDrawer>
    </div>
  );
}
