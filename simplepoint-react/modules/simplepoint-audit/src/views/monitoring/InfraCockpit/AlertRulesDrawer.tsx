import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntApp, Space, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  createInfraAlertRule,
  deleteInfraAlertRule,
  INFRA_ALERT_RULES_ENDPOINT,
  updateInfraAlertRule,
  type AlertMetricKey,
  type AlertOperator,
  type AlertRuleRow,
  type AlertSeverity,
  type SaveAlertRulePayload,
} from '@/api/infra';
import {
  ALERT_CHANNELS,
  ALERT_METRIC_KEYS,
  ALERT_OPERATORS,
  ALERT_SEVERITIES,
  AlertSeverityBadge,
  formatAlertChannelLabel,
  formatAlertMetricLabel,
  formatAlertMetricValue,
  formatAlertOperatorLabel,
  formatAlertOperatorSymbol,
} from './alertHelpers';

export interface AlertRulesDrawerProps {
  open: boolean;
  onClose: () => void;
  t: TranslateFn;
  canManage: boolean;
  evaluating: boolean;
  refreshToken: number;
  formatTime: (value?: string | null) => string;
  onEvaluateNow: () => Promise<void>;
}

export default function AlertRulesDrawer({
  open,
  onClose,
  t,
  canManage,
  evaluating,
  refreshToken,
  formatTime,
  onEvaluateNow,
}: AlertRulesDrawerProps) {
  const {message} = AntApp.useApp();
  const active = usePageActive();
  const selected = usePageSelected();
  const list = useRemoteList<AlertRuleRow>(INFRA_ALERT_RULES_ENDPOINT, active && open);

  const formRef = useRef<SFormHandle>(null);
  const lastRefreshRef = useRef(refreshToken);
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingRow, setEditingRow] = useState<AlertRuleRow | null>(null);
  const [formData, setFormData] = useState<Record<string, unknown>>({});
  const [deletingRow, setDeletingRow] = useState<AlertRuleRow | null>(null);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState('');

  useEffect(() => {
    if (lastRefreshRef.current === refreshToken) return;
    lastRefreshRef.current = refreshToken;
    if (active && open) {
      void list.refresh();
    }
  }, [active, list, open, refreshToken]);

  const openCreate = useCallback(() => {
    setActionError('');
    setEditingRow(null);
    setFormData({
      code: '',
      name: '',
      metricKey: 'SERVICE_DOWN_COUNT',
      operator: 'GTE',
      thresholdValue: 1,
      severity: 'CRITICAL',
      cooldownMinutes: 15,
      notifyChannels: ['IN_APP'],
      webhookUrl: '',
      enabled: true,
    });
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback((row: AlertRuleRow) => {
    setActionError('');
    setEditingRow(row);
    setFormData({
      code: row.code,
      name: row.name,
      metricKey: row.metricKey,
      operator: row.operator,
      thresholdValue: row.thresholdValue,
      severity: row.severity,
      cooldownMinutes: row.cooldownMinutes,
      notifyChannels: row.notifyChannels.length > 0 ? [...row.notifyChannels] : ['IN_APP'],
      webhookUrl: row.webhookUrl ?? '',
      enabled: row.enabled,
    });
    setEditorOpen(true);
  }, []);

  const handleSave = async (values: Record<string, unknown>) => {
    setBusy(true);
    setActionError('');
    const rawChannels = Array.isArray(values.notifyChannels)
      ? values.notifyChannels.map((item) => String(item).trim()).filter(Boolean)
      : ['IN_APP'];
    const payload: SaveAlertRulePayload = {
      code: String(values.code ?? '').trim(),
      name: String(values.name ?? '').trim(),
      metricKey: String(values.metricKey ?? 'SERVICE_DOWN_COUNT') as AlertMetricKey,
      operator: String(values.operator ?? 'GTE') as AlertOperator,
      thresholdValue: Number(values.thresholdValue ?? 0),
      severity: String(values.severity ?? 'WARNING') as AlertSeverity,
      cooldownMinutes: values.cooldownMinutes != null ? Number(values.cooldownMinutes) : 15,
      notifyChannels: rawChannels.length > 0 ? rawChannels : ['IN_APP'],
      webhookUrl: values.webhookUrl ? String(values.webhookUrl).trim() : undefined,
      enabled: values.enabled !== false,
    };
    try {
      if (editingRow) {
        await updateInfraAlertRule(editingRow.id, payload);
      } else {
        await createInfraAlertRule(payload);
      }
      message.success(t('infra.alert.rule.saved', '告警规则已保存'));
      setEditorOpen(false);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '保存失败')));
    } finally {
      setBusy(false);
    }
  };

  const handleDelete = async () => {
    if (!deletingRow) return;
    setBusy(true);
    setActionError('');
    try {
      await deleteInfraAlertRule(deletingRow.id);
      message.success(t('infra.alert.rule.deleted', '告警规则已删除'));
      setDeletingRow(null);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '删除失败')));
    } finally {
      setBusy(false);
    }
  };

  const columns = useMemo<ColumnsType<AlertRuleRow>>(
    () =>
      list.columns([
        {title: t('infra.alert.rule.code', '规则编码'), dataIndex: 'code', key: 'code', width: 150},
        {title: t('infra.alert.rule.name', '规则名称'), dataIndex: 'name', key: 'name', width: 180},
        {
          title: t('infra.alert.rule.metricKey', '监控指标'),
          dataIndex: 'metricKey',
          key: 'metricKey',
          width: 170,
          render: (val: string) => <Tag color="blue">{formatAlertMetricLabel(t, val)}</Tag>,
        },
        {
          title: t('infra.alert.rule.operator', '条件'),
          dataIndex: 'operator',
          key: 'operator',
          width: 75,
          render: (val: string) => <Tag>{formatAlertOperatorSymbol(val)}</Tag>,
        },
        {
          title: t('infra.alert.rule.thresholdValue', '阈值'),
          dataIndex: 'thresholdValue',
          key: 'thresholdValue',
          width: 95,
          render: (val: number, row) => formatAlertMetricValue(row.metricKey, val),
        },
        {
          title: t('infra.alert.rule.severity', '告警级别'),
          dataIndex: 'severity',
          key: 'severity',
          width: 135,
          render: (val: string) => <AlertSeverityBadge severity={val} t={t} />,
        },
        {
          title: t('infra.alert.rule.cooldownMinutes', '冷却(分)'),
          dataIndex: 'cooldownMinutes',
          key: 'cooldownMinutes',
          width: 90,
        },
        {
          title: t('infra.alert.rule.notifyChannels', '通知通道'),
          dataIndex: 'notifyChannels',
          key: 'notifyChannels',
          width: 165,
          render: (channels: string[]) => (
            <Space size={4} wrap>
              {(channels ?? []).map((ch) => (
                <Tag key={ch} color={ch === 'WEBHOOK' ? 'purple' : 'cyan'}>
                  {formatAlertChannelLabel(t, ch)}
                </Tag>
              ))}
            </Space>
          ),
        },
        {
          title: t('infra.alert.rule.enabled', '启用状态'),
          dataIndex: 'enabled',
          key: 'enabled',
          width: 95,
          render: (val: boolean) => (
            <StatusTag
              tone={val ? 'success' : 'neutral'}
              label={val ? t('infra.common.yes', '是') : t('infra.common.no', '否')}
            />
          ),
        },
        {
          title: t('infra.alert.rule.lastTriggeredAt', '最近触发时间'),
          dataIndex: 'lastTriggeredAt',
          key: 'lastTriggeredAt',
          width: 170,
          render: (val: string | null | undefined) => formatTime(val),
        },
        {
          title: t('infra.common.actions', '操作'),
          key: 'actions',
          width: 170,
          render: (_, row) => {
            if (!canManage) return '—';
            const btns: TableButtonProps[] = [
              {
                key: 'edit',
                sort: 1,
                icon: 'EditOutlined',
                text: t('table.button.edit', '编辑'),
                disabled: !selected || busy,
                onClick: () => openEdit(row),
              },
              {
                key: 'delete',
                sort: 2,
                icon: 'DeleteOutlined',
                danger: true,
                text: t('table.button.delete', '删除'),
                disabled: !selected || busy,
                onClick: () => {
                  setActionError('');
                  setDeletingRow(row);
                },
              },
            ];
            return (
              <TableActions<AlertRuleRow>
                appearance="row"
                selectedKeys={[row.id]}
                selectedRows={[row]}
                buttons={btns}
              />
            );
          },
        },
      ]),
    [busy, canManage, formatTime, list, openEdit, selected, t],
  );

  const toolbarButtons = useMemo<TableButtonProps[]>(() => {
    if (!canManage) return [];
    return [
      {
        key: 'add',
        sort: 1,
        type: 'primary',
        icon: 'PlusOutlined',
        text: t('infra.alert.rule.action.create', '新增告警规则'),
        disabled: !selected || busy,
        onClick: openCreate,
      },
      {
        key: 'evaluate',
        sort: 2,
        icon: 'ThunderboltOutlined',
        text: t('infra.alert.rule.action.evaluate', '立即采集并评估告警'),
        loading: evaluating,
        disabled: !selected || busy || evaluating,
        onClick: () => {
          void onEvaluateNow();
        },
      },
    ];
  }, [busy, canManage, evaluating, onEvaluateNow, openCreate, selected, t]);

  const webhookRequired = Array.isArray(formData.notifyChannels) && formData.notifyChannels.includes('WEBHOOK');

  const formSchema = useMemo(
    () => ({
      type: 'object' as const,
      required: [
        'code',
        'name',
        'metricKey',
        'operator',
        'thresholdValue',
        'severity',
        ...(webhookRequired ? ['webhookUrl'] : []),
      ],
      properties: {
        code: {
          type: 'string' as const,
          minLength: 2,
          maxLength: 64,
          pattern: '^[a-zA-Z0-9._-]+$',
          title: t('infra.alert.rule.code', '规则编码'),
          description: t('infra.alert.rule.codeHint', '仅支持字母、数字、点、下划线或短横线'),
          readOnly: Boolean(editingRow),
        },
        name: {
          type: 'string' as const,
          minLength: 1,
          maxLength: 128,
          title: t('infra.alert.rule.name', '规则名称'),
        },
        metricKey: {
          type: 'string' as const,
          title: t('infra.alert.rule.metricKey', '监控指标'),
          oneOf: ALERT_METRIC_KEYS.map((key) => ({
            const: key,
            title: `${formatAlertMetricLabel(t, key)} (${key})`,
          })),
        },
        operator: {
          type: 'string' as const,
          title: t('infra.alert.rule.operator', '比较运算符'),
          oneOf: ALERT_OPERATORS.map((op) => ({
            const: op,
            title: formatAlertOperatorLabel(t, op),
          })),
        },
        thresholdValue: {
          type: 'number' as const,
          minimum: 0,
          title: t('infra.alert.rule.thresholdValue', '告警阈值'),
          description:
            formData.metricKey === 'ROUTE_ERROR_RATE'
              ? t('infra.alert.rule.thresholdPercentHint', '路由错误率按百分比计，例如 5 表示 5%')
              : t('infra.alert.rule.thresholdCountHint', '填写非负触发阈值'),
        },
        severity: {
          type: 'string' as const,
          title: t('infra.alert.rule.severity', '告警级别'),
          oneOf: ALERT_SEVERITIES.map((sev) => ({
            const: sev,
            title:
              sev === 'CRITICAL'
                ? t('infra.alert.severity.CRITICAL', '严重 (CRITICAL)')
                : t('infra.alert.severity.WARNING', '警告 (WARNING)'),
          })),
        },
        cooldownMinutes: {
          type: 'integer' as const,
          minimum: 0,
          maximum: 1440,
          default: 15,
          title: t('infra.alert.rule.cooldownMinutes', '冷却抑制时间（分钟）'),
          description: t('infra.alert.rule.cooldownHint', '范围 0–1440 分钟，冷却期内相同规则不重复触发'),
        },
        notifyChannels: {
          type: 'array' as const,
          uniqueItems: true,
          title: t('infra.alert.rule.notifyChannels', '通知通道'),
          items: {
            type: 'string' as const,
            oneOf: ALERT_CHANNELS.map((channel) => ({
              const: channel,
              title: `${formatAlertChannelLabel(t, channel)} (${channel})`,
            })),
          },
        },
        webhookUrl: {
          type: 'string' as const,
          title: t('infra.alert.rule.webhookUrl', 'Webhook 回调地址'),
          description: webhookRequired
            ? t('infra.alert.rule.webhookRequiredHint', '启用 WEBHOOK 通道时必填，仅支持合法 http/https 地址')
            : t('infra.alert.rule.webhookOptionalHint', '勾选 WEBHOOK 通知通道时生效'),
        },
        enabled: {
          type: 'boolean' as const,
          title: t('infra.alert.rule.enabled', '启用规则'),
        },
      },
    }),
    [editingRow, formData.metricKey, t, webhookRequired],
  );

  return (
    <>
      <ResourceDrawer
        open={open && selected}
        placement="right"
        defaultWidth={1040}
        minWidth={560}
        locked={busy || editorOpen || Boolean(deletingRow)}
        title={t('infra.alert.rule.drawerTitle', '基础设施告警规则管理')}
        onClose={onClose}
      >
        <div className="infra-drawer-table-shell">
          {list.error && (
            <Alert
              type="error"
              showIcon
              title={resolveApiErrorMessage(list.error, t('infra.common.loadFailed', '加载失败'))}
              action={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[{key: 'retry', sort: 1, text: t('table.retry', '重试'), onClick: list.retry}]}
                />
              }
            />
          )}
          <div className="infra-table-fill">
            <DataTable<AlertRuleRow>
              {...list.tableProps}
              fitContainer
              rowKey="id"
              defaultOrder="provided"
              selectable={false}
              columns={columns}
              scroll={{x: 'max-content'}}
              toolbarExtra={
                toolbarButtons.length > 0 ? (
                  <TableActions selectedKeys={[]} selectedRows={[]} buttons={toolbarButtons} />
                ) : undefined
              }
            />
          </div>
        </div>
      </ResourceDrawer>

      <ResourceDrawer
        open={editorOpen && selected}
        placement="right"
        defaultWidth={620}
        locked={busy}
        title={
          editingRow
            ? `${t('infra.alert.rule.drawerEdit', '编辑告警规则')} · ${editingRow.code}`
            : t('infra.alert.rule.drawerCreate', '新增告警规则')
        }
        onClose={() => setEditorOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('infra.common.cancel', '取消'),
                disabled: busy,
                onClick: () => setEditorOpen(false),
              },
              {
                key: 'submit',
                sort: 2,
                type: 'primary',
                text: t('infra.common.submit', '确认提交'),
                loading: busy,
                onClick: () => formRef.current?.submit(),
              },
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <SForm
          ref={formRef}
          hideSubmit
          disabled={busy}
          formData={formData}
          onChange={({formData: next}) => setFormData(next as Record<string, unknown>)}
          onSubmit={({formData: values}) => {
            void handleSave(values as Record<string, unknown>);
          }}
          schema={formSchema}
          uiSchema={{
            webhookUrl: {
              'ui:placeholder': 'https://hooks.example.com/infra-alerts',
            },
          }}
        />
      </ResourceDrawer>

      <DeleteConfirmation
        open={Boolean(deletingRow) && selected}
        pending={busy}
        error={actionError}
        onConfirm={() => {
          void handleDelete();
        }}
        onCancel={() => setDeletingRow(null)}
      >
        {`${t('infra.alert.rule.deleteConfirm', '确认删除该告警规则？')} ${deletingRow?.name ?? ''} (${deletingRow?.code ?? ''})`}
      </DeleteConfirmation>
    </>
  );
}
