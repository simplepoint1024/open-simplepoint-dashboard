import SForm from '@simplepoint/components/SForm/Lazy';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import type {
  SimpleTableBeforeSubmitContext,
  SimpleTableFormContext,
  SimpleTableSubmitAction,
} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema, type TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Modal, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState, type Key} from 'react';
import api from '../../../api';
import {
  applySettingTableSchema,
  buildCreateSettingPayload,
  buildSettingSchema,
  buildSettingUiSchema,
  buildUpdateSettingPayload,
  canDeleteSetting,
  canResetSetting,
  defaultCreateSettingFormValues,
  isBooleanEnabled,
  normalizeSettingDraftChange,
  parseEnumOptions,
  toEditSettingFormValues,
  type SettingFormLabels,
  type SystemSettingCategory,
  type SystemSettingFormValues,
  type SystemSettingRow,
  type SystemSettingValueType,
  type SystemSettingView,
} from './model';

const baseConfig = api['system.settings'];
const pageBaseUrl = `${baseConfig.baseUrl}/page`;

type ConfirmAction = {
  kind: 'reset' | 'delete';
  row: SystemSettingRow;
};

function SystemSettingsSession() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryScope = useQueryScope();
  const queryClient = useQueryClient();
  const operation = useOperationScope(pageBaseUrl);
  const permissions = useSchema(pageBaseUrl, {staleTime: 30_000, retry: false});

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [editingRecord, setEditingRecord] = useState<SystemSettingRow | null>(null);
  const [rootLocked, setRootLocked] = useState(false);
  const rootLockRef = useRef(false);
  const [pendingConfirm, setPendingConfirm] = useState<ConfirmAction | null>(null);
  const pendingConfirmRef = useRef<ConfirmAction | null>(null);
  const [confirmError, setConfirmError] = useState<string>();

  const blocked = Boolean(pendingConfirm) || operation.busy || rootLocked || drawerOpen;
  usePageRetention(!blocked, blocked);

  const handleInteractionLockChange = useCallback((locked: boolean) => {
    rootLockRef.current = locked;
    setRootLocked(locked);
  }, []);

  const handleReadAccessDenied = useCallback(() => {
    pendingConfirmRef.current = null;
    setPendingConfirm(null);
    setConfirmError(undefined);
  }, []);

  const granted = useCallback(
    (key: string) => !permissions.error && Boolean(permissions.data?.buttons.some((button) => button.key === key)),
    [permissions.data, permissions.error],
  );

  const categoryLabels = useMemo<Record<SystemSettingCategory, string>>(
    () => ({
      AUTH: t('systemSettings.category.REGISTRATION', '用户注册'),
      SECURITY: t('systemSettings.category.SECURITY', '安全策略'),
      GENERAL: t('systemSettings.category.GENERAL', '基础配置'),
      NOTIFICATION: t('nav.notifications', '通知中心'),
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
          return t('nav.notifications', '通知中心');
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

  const formLabels = useMemo<SettingFormLabels>(
    () => ({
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
    }),
    [categoryLabels, t, valueTypeLabels],
  );

  const initialCreateValues = useMemo(() => defaultCreateSettingFormValues(), []);

  const schemaTransform = useCallback(
    (schema: TableSchema) => applySettingTableSchema(schema, categoryLabels, valueTypeLabels),
    [categoryLabels, valueTypeLabels],
  );

  const loadEditingRecord = useCallback(
    async (record: SystemSettingRow, signal: AbortSignal): Promise<SystemSettingRow> => {
      const fresh = await get<SystemSettingView>(
        `${baseConfig.baseUrl}/${encodeURIComponent(record.settingKey)}`,
        undefined,
        {signal, notifyOnError: false},
      );
      const target = fresh ?? record;
      return {
        ...target,
        ...toEditSettingFormValues(target),
      };
    },
    [],
  );

  const handleSubmit = useCallback(
    async (
      action: SimpleTableSubmitAction,
      values: SystemSettingFormValues,
      currentEditing: SystemSettingRow | null,
      context: SimpleTableBeforeSubmitContext<SystemSettingFormValues, SystemSettingRow>,
    ) => {
      if (pendingConfirmRef.current || !granted(action) || (action === 'edit' && !currentEditing)) {
        throw new Error(t('table.actionUnavailable', '此操作暂不可用，请刷新页面后重试'));
      }
      const saved =
        action === 'edit' && currentEditing
          ? await put<SystemSettingView>(
              `${baseConfig.baseUrl}/${encodeURIComponent(currentEditing.settingKey)}`,
              buildUpdateSettingPayload(values, currentEditing),
              {signal: context.signal, notifyOnError: false},
            )
          : await post<SystemSettingView>(baseConfig.baseUrl, buildCreateSettingPayload(values), {
              signal: context.signal,
              notifyOnError: false,
            });
      if (operation.current(context.signal) && operation.isSelected()) {
        message.success(t('systemSettings.saved', '系统配置已保存'));
      }
      return saved;
    },
    [granted, message, operation.current, operation.isSelected, t],
  );

  const openConfirm = useCallback(
    (kind: 'reset' | 'delete', rows: SystemSettingRow[]) => {
      if (
        !operation.current() ||
        !operation.isSelected() ||
        operation.isBusy() ||
        rootLockRef.current ||
        drawerOpen ||
        pendingConfirmRef.current ||
        !granted(kind) ||
        rows.length !== 1 ||
        !hasRecordIdentity(rows[0])
      ) {
        return;
      }
      if (kind === 'delete' && !canDeleteSetting(rows[0])) return;
      if (kind === 'reset' && !canResetSetting(rows[0])) return;
      const captured: ConfirmAction = {kind, row: structuredClone(rows[0])};
      pendingConfirmRef.current = captured;
      setPendingConfirm(captured);
      setConfirmError(undefined);
    },
    [drawerOpen, granted, operation.current, operation.isBusy, operation.isSelected],
  );

  const closeConfirm = useCallback(() => {
    if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
    pendingConfirmRef.current = null;
    setPendingConfirm(null);
    setConfirmError(undefined);
  }, [operation.current, operation.isBusy, operation.isSelected]);

  const handleConfirm = useCallback(async () => {
    const captured = pendingConfirmRef.current;
    if (!captured || !granted(captured.kind)) return;
    if (captured.kind === 'delete' && !canDeleteSetting(captured.row)) return;
    if (captured.kind === 'reset' && !canResetSetting(captured.row)) return;
    const req = operation.begin();
    if (!req) return;
    setConfirmError(undefined);
    try {
      const encodedKey = encodeURIComponent(captured.row.settingKey);
      if (captured.kind === 'reset') {
        await post<SystemSettingView>(
          `${baseConfig.baseUrl}/${encodedKey}/reset`,
          {},
          {signal: req.signal, notifyOnError: false},
        );
      } else {
        await request<void>(`${baseConfig.baseUrl}/${encodedKey}`, {
          method: 'DELETE',
          signal: req.signal,
          notifyOnError: false,
        });
      }
      if (!operation.current(req.signal) || pendingConfirmRef.current !== captured) return;
      pendingConfirmRef.current = null;
      setPendingConfirm(null);
      if (operation.isSelected()) {
        message.success(
          captured.kind === 'reset'
            ? t('systemSettings.resetSuccess', '已恢复默认值')
            : t('systemSettings.deleted', '系统配置项已删除'),
        );
      }
      void queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, [pageBaseUrl, baseConfig.name]),
      });
    } catch (reason) {
      if (operation.current(req.signal)) {
        setConfirmError(resolveApiErrorMessage(reason, t('systemSettings.saveFailed', '保存系统配置失败')));
      }
    } finally {
      operation.finish(req);
    }
  }, [
    granted,
    message,
    operation.begin,
    operation.current,
    operation.finish,
    operation.isSelected,
    queryClient,
    queryScope,
    t,
  ]);

  const customButtonEvents = useMemo<
    Record<string, (keys: Key[], rows: SystemSettingRow[], button: TableButtonProps) => void>
  >(
    () => ({
      reset: (_keys, rows) => openConfirm('reset', rows),
      delete: (_keys, rows) => openConfirm('delete', rows),
    }),
    [openConfirm],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: SystemSettingRow[]) => {
      if (
        !operation.selected ||
        pendingConfirmRef.current ||
        operation.isBusy() ||
        rootLockRef.current ||
        !granted(String(button.key))
      ) {
        return true;
      }
      switch (button.key) {
        case 'edit':
          return rows.length !== 1 || !hasRecordIdentity(rows[0]);
        case 'reset':
          return rows.length !== 1 || !hasRecordIdentity(rows[0]) || !canResetSetting(rows[0]);
        case 'delete':
          return rows.length !== 1 || !hasRecordIdentity(rows[0]) || !canDeleteSetting(rows[0]);
        default:
          return false;
      }
    },
    [granted, operation.isBusy, operation.selected, pendingConfirm, rootLocked],
  );

  const columnOverrides = useMemo(
    () => ({
      settingKey: {
        width: 250,
        render: (value: unknown) => <Typography.Text code>{String(value ?? '')}</Typography.Text>,
      },
      name: {
        width: 240,
        render: (value: unknown, row: SystemSettingRow) => (
          <div>
            <Typography.Text strong>{String(value ?? '')}</Typography.Text>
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
      category: {
        width: 120,
        render: (value: unknown) => <Tag color="blue">{resolveCategoryLabel(String(value ?? ''))}</Tag>,
      },
      valueType: {
        width: 115,
        render: (value: unknown) => {
          const type = String(value ?? '') as SystemSettingValueType;
          return <Tag>{valueTypeLabels[type] ?? type}</Tag>;
        },
      },
      value: {
        width: 200,
        render: (_value: unknown, row: SystemSettingRow) => {
          if (row.valueType === 'BOOLEAN') {
            const enabled = isBooleanEnabled(row.value, row.defaultValue);
            return (
              <StatusTag
                label={
                  enabled ? t('systemSettings.badge.enabled', '已开启') : t('systemSettings.badge.disabled', '未开启')
                }
                tone={enabled ? 'success' : 'neutral'}
              />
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
            const raw = row.value == null ? undefined : String(row.value);
            const matched = opts.find((item) => item.value === raw);
            const display = matched
              ? `${matched.label} (${matched.value})`
              : (raw ?? (row.defaultValue == null ? '—' : String(row.defaultValue)));
            return <Typography.Text ellipsis={{tooltip: display}}>{display}</Typography.Text>;
          }
          const display =
            row.value != null ? String(row.value) : row.defaultValue != null ? String(row.defaultValue) : '—';
          return <Typography.Text ellipsis={{tooltip: display}}>{display}</Typography.Text>;
        },
      },
      builtIn: {
        width: 110,
        render: (value: unknown) => {
          const builtIn = Boolean(value);
          return (
            <Tag color={builtIn ? 'geekblue' : 'cyan'}>
              {builtIn ? t('systemSettings.badge.builtIn', '系统内置') : t('systemSettings.badge.custom', '自定义')}
            </Tag>
          );
        },
      },
      publicReadable: {
        width: 120,
      },
      updatedAt: {
        width: 175,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
    }),
    [locale, resolveCategoryLabel, t, valueTypeLabels],
  );

  const renderForm = useCallback(
    (ctx: SimpleTableFormContext<SystemSettingFormValues, SystemSettingRow>) => {
      const isEdit = Boolean(ctx.editingRecord);
      const draft = ctx.formData;
      const activeValueType: SystemSettingValueType = ctx.editingRecord?.valueType ?? draft.valueType ?? 'STRING';
      const activeSensitive = Boolean(ctx.editingRecord?.sensitive || draft.sensitive || activeValueType === 'SECRET');
      const schema = buildSettingSchema({
        labels: formLabels,
        isEdit,
        valueType: activeValueType,
        optionsJson: draft.optionsJson,
        sensitive: activeSensitive,
      });
      const uiSchema = buildSettingUiSchema({
        isEdit,
        valueType: activeValueType,
        optionsJson: draft.optionsJson,
        sensitive: activeSensitive,
        secretPlaceholder: formLabels.secretPlaceholder,
      });

      return (
        <SForm
          key={ctx.editingRecord?.settingKey ?? `new-setting-${activeValueType}`}
          i18nNamespaces={['settings', 'common']}
          schema={schema}
          uiSchema={uiSchema}
          formData={draft}
          disabled={ctx.disabled}
          readonly={ctx.readOnly}
          submitLoading={ctx.submitting}
          onChange={(event, id) => {
            const next = (event.formData ?? defaultCreateSettingFormValues()) as SystemSettingFormValues;
            ctx.onChange(normalizeSettingDraftChange(next, draft, isEdit), {dirty: id !== undefined});
          }}
          onSubmit={(event) => {
            void ctx.onSubmit(event.formData as SystemSettingFormValues);
          }}
        />
      );
    },
    [formLabels],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<SystemSettingRow, SystemSettingFormValues, SystemSettingRow>
        baseUrl={pageBaseUrl}
        name={baseConfig.name}
        i18nNamespaces={baseConfig.i18nNamespaces}
        rowActions
        schemaStaleTime={30_000}
        allowTabEviction={!pendingConfirm && !operation.busy}
        confirmDiscard
        drawerWidth={600}
        drawerTitle={
          editingRecord
            ? t('systemSettings.modal.editTitle', '编辑系统配置项')
            : t('systemSettings.modal.createTitle', '新增系统配置项')
        }
        drawerOpen={drawerOpen}
        onDrawerOpenChange={(open) => {
          setDrawerOpen(open);
          if (!open) setEditingRecord(null);
        }}
        editingRecord={editingRecord}
        onEditingRecordChange={(record) => setEditingRecord((record as SystemSettingRow | null) ?? null)}
        onInteractionLockChange={handleInteractionLockChange}
        onReadAccessDenied={handleReadAccessDenied}
        initialValues={initialCreateValues}
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        loadEditingRecord={loadEditingRecord}
        renderForm={renderForm}
        onSubmit={handleSubmit}
        customButtonEvents={customButtonEvents}
        isButtonDisabled={isButtonDisabled}
        rowSelection={{
          isRowSelectable: () => !pendingConfirmRef.current && !operation.isBusy() && !rootLockRef.current,
        }}
        submitRefreshTargets={{page: true, schema: false}}
        deleteRefreshTargets={{page: true, schema: false}}
      />
      {pendingConfirm && operation.selected ? (
        <Modal
          open
          title={
            pendingConfirm.kind === 'reset'
              ? t('systemSettings.action.reset', '恢复默认')
              : t('table.confirmDeleteTitle', '确认删除')
          }
          destroyOnHidden
          mask={{closable: false}}
          closable={!operation.busy}
          keyboard={!operation.busy}
          onCancel={closeConfirm}
          footer={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'cancel',
                  sort: 1,
                  text: t('cancel', '取消'),
                  disabled: operation.busy,
                  onClick: closeConfirm,
                },
                {
                  key: 'confirm',
                  sort: 2,
                  type: 'primary',
                  danger: pendingConfirm.kind === 'delete',
                  text:
                    pendingConfirm.kind === 'reset'
                      ? t('systemSettings.action.reset', '恢复默认')
                      : t('systemSettings.action.delete', '删除'),
                  loading: operation.busy,
                  disabled: !granted(pendingConfirm.kind),
                  onClick: () => {
                    void handleConfirm();
                  },
                },
              ]}
            />
          }
        >
          <Typography.Paragraph style={{marginBottom: confirmError ? 12 : 0}}>
            {pendingConfirm.kind === 'reset'
              ? t('systemSettings.confirmReset', '确认将“{name}”恢复为默认值吗？', {
                  name: pendingConfirm.row.name,
                })
              : t('systemSettings.confirmDelete', '确认删除自定义配置项“{name}”吗？', {
                  name: pendingConfirm.row.name,
                })}
          </Typography.Paragraph>
          {confirmError ? <Alert type="error" showIcon title={confirmError} /> : null}
        </Modal>
      ) : null}
    </div>
  );
}

export default function SystemSettingsPage() {
  return <SystemSettingsSession key={JSON.stringify(useQueryScope())} />;
}
