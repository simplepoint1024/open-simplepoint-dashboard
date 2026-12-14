import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, put, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {RJSFSchema} from '@rjsf/utils';
import {Alert, App, Space, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useMemo, useRef, useState} from 'react';
import {formatBillingAmount} from './model';

export type QuotaTargetType = 'WORKSPACE' | 'API_KEY' | 'MODEL';
export type QuotaPeriod = 'DAILY' | 'MONTHLY';
export type QuotaActionMode = 'WARN' | 'BLOCK';

export type BillingQuotaView = {
  id: string;
  name: string;
  targetType: QuotaTargetType;
  targetRef?: string | null;
  period: QuotaPeriod;
  tokenLimit?: number | null;
  costLimit?: string | number | null;
  currency: string;
  actionMode: QuotaActionMode;
  enabled: boolean;
  description?: string | null;
  currentTokens: number;
  currentCost: string | number;
  breached: boolean;
  periodStart: string;
  periodEnd: string;
  updatedAt: string;
};

type QuotaDraft = {
  name?: string;
  targetType?: QuotaTargetType;
  targetRef?: string;
  period?: QuotaPeriod;
  tokenLimit?: number;
  costLimit?: number;
  currency?: string;
  actionMode?: QuotaActionMode;
  enabled?: boolean;
  description?: string;
};

export default function QuotaPanel({quotasUrl, selected}: {quotasUrl: string; selected: boolean}) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [editing, setEditing] = useState<BillingQuotaView | null>(null);
  const [draft, setDraft] = useState<QuotaDraft>({
    targetType: 'WORKSPACE',
    period: 'MONTHLY',
    currency: 'USD',
    actionMode: 'BLOCK',
    enabled: true,
  });
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState('');
  const busyRef = useRef(false);

  const query = useData(
    [quotasUrl],
    ({signal}) => get<BillingQuotaView[]>(quotasUrl, undefined, {signal}),
    {enabled: selected, retry: false},
  );

  const schema = useMemo<RJSFSchema>(() => ({
    type: 'object',
    required: ['name', 'targetType', 'period', 'currency', 'actionMode'],
    properties: {
      name: {type: 'string', title: t('ai.billing.quota.name', '配额名称'), minLength: 1, maxLength: 128},
      targetType: {
        type: 'string',
        title: t('ai.billing.quota.targetType', '管控维度'),
        default: 'WORKSPACE',
        oneOf: [
          {const: 'WORKSPACE', title: t('ai.billing.quota.target.WORKSPACE', '当前工作空间')},
          {const: 'API_KEY', title: t('ai.billing.quota.target.API_KEY', '指定 API Key')},
          {const: 'MODEL', title: t('ai.billing.quota.target.MODEL', '指定模型')},
        ],
      },
      targetRef: {
        type: 'string',
        title: t('ai.billing.quota.targetRef', '目标标识（API Key ID 或模型 ID）'),
        maxLength: 256,
      },
      period: {
        type: 'string',
        title: t('ai.billing.quota.period', '统计周期'),
        default: 'MONTHLY',
        oneOf: [
          {const: 'DAILY', title: t('ai.billing.quota.period.DAILY', '每日 (UTC)')},
          {const: 'MONTHLY', title: t('ai.billing.quota.period.MONTHLY', '每月 (UTC)')},
        ],
      },
      tokenLimit: {type: 'integer', title: t('ai.billing.quota.tokenLimit', 'Token 上限'), minimum: 0},
      costLimit: {type: 'number', title: t('ai.billing.quota.costLimit', '费用上限'), minimum: 0},
      currency: {
        type: 'string',
        title: t('ai.billing.quota.currency', '币种'),
        default: 'USD',
        oneOf: [
          {const: 'USD', title: 'USD'},
          {const: 'CNY', title: 'CNY'},
          {const: 'EUR', title: 'EUR'},
        ],
      },
      actionMode: {
        type: 'string',
        title: t('ai.billing.quota.actionMode', '超限策略'),
        default: 'BLOCK',
        oneOf: [
          {const: 'BLOCK', title: t('ai.billing.quota.action.BLOCK', '硬拦截（返回 HTTP 429）')},
          {const: 'WARN', title: t('ai.billing.quota.action.WARN', '软告警（记录日志放行）')},
        ],
      },
      enabled: {type: 'boolean', title: t('ai.billing.quota.enabled', '启用'), default: true},
      description: {type: 'string', title: t('ai.billing.quota.description', '备注说明'), maxLength: 512},
    },
  }), [t]);

  const openCreate = () => {
    setEditing(null);
    setDraft({
      targetType: 'WORKSPACE',
      period: 'MONTHLY',
      currency: 'USD',
      actionMode: 'BLOCK',
      enabled: true,
    });
    setFormError('');
    setDrawerOpen(true);
  };

  const openEdit = (row: BillingQuotaView) => {
    setEditing(row);
    setDraft({
      name: row.name,
      targetType: row.targetType,
      targetRef: row.targetRef ?? undefined,
      period: row.period,
      tokenLimit: row.tokenLimit ?? undefined,
      costLimit: row.costLimit != null ? Number(row.costLimit) : undefined,
      currency: row.currency,
      actionMode: row.actionMode,
      enabled: row.enabled,
      description: row.description ?? undefined,
    });
    setFormError('');
    setDrawerOpen(true);
  };

  const handleSave = async (values: QuotaDraft) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    setFormError('');
    try {
      const payload = {
        name: values.name?.trim(),
        targetType: values.targetType ?? 'WORKSPACE',
        targetRef: values.targetType === 'WORKSPACE' ? null : values.targetRef?.trim() || null,
        period: values.period ?? 'MONTHLY',
        tokenLimit: values.tokenLimit ?? null,
        costLimit: values.costLimit ?? null,
        currency: values.currency ?? 'USD',
        actionMode: values.actionMode ?? 'BLOCK',
        enabled: values.enabled !== false,
        description: values.description?.trim() || null,
      };
      if (editing) {
        await put<BillingQuotaView>(`${quotasUrl}/${encodeURIComponent(editing.id)}`, payload);
      } else {
        await post<BillingQuotaView>(quotasUrl, payload);
      }
      setDrawerOpen(false);
      setEditing(null);
      message.success(t('ai.billing.quota.saved', 'AI 预算配额已保存'));
      void query.refetch();
    } catch (reason) {
      setFormError(resolveApiErrorMessage(reason, t('ai.billing.quota.saveFailed', 'AI 预算配额保存失败')));
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  };

  const handleDelete = async (row: BillingQuotaView) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    try {
      await request<void>(`${quotasUrl}/${encodeURIComponent(row.id)}`, {method: 'DELETE'});
      message.success(t('ai.billing.quota.deleted', 'AI 预算配额已删除'));
      void query.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('ai.billing.quota.deleteFailed', 'AI 预算配额删除失败')));
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  };

  const columns = useMemo<ColumnsType<BillingQuotaView>>(() => [
    {title: t('ai.billing.quota.name', '配额名称'), dataIndex: 'name', width: 180, ellipsis: true},
    {
      title: t('ai.billing.quota.targetType', '管控维度'),
      key: 'target',
      width: 170,
      render: (_, r) =>
        r.targetType === 'WORKSPACE'
          ? t('ai.billing.quota.target.WORKSPACE', '当前工作空间')
          : `${r.targetType}: ${r.targetRef ?? '—'}`,
    },
    {
      title: t('ai.billing.quota.period', '统计周期'),
      dataIndex: 'period',
      width: 110,
      render: v => (v === 'DAILY' ? t('ai.billing.quota.period.DAILY', '每日 (UTC)') : t('ai.billing.quota.period.MONTHLY', '每月 (UTC)')),
    },
    {
      title: t('ai.billing.quota.tokenUsage', 'Token 用量 / 上限'),
      key: 'tokens',
      width: 180,
      render: (_, r) =>
        r.tokenLimit != null ? `${r.currentTokens.toLocaleString()} / ${r.tokenLimit.toLocaleString()}` : `${r.currentTokens.toLocaleString()} / ∞`,
    },
    {
      title: t('ai.billing.quota.costUsage', '费用消耗 / 上限'),
      key: 'cost',
      width: 210,
      render: (_, r) =>
        r.costLimit != null
          ? `${formatBillingAmount(r.currentCost, r.currency, locale)} / ${formatBillingAmount(r.costLimit, r.currency, locale)}`
          : `${formatBillingAmount(r.currentCost, r.currency, locale)} / ∞`,
    },
    {
      title: t('ai.billing.quota.actionMode', '超限策略'),
      dataIndex: 'actionMode',
      width: 120,
      render: v => (
        <StatusTag
          label={v === 'BLOCK' ? t('ai.billing.quota.action.BLOCK_SHORT', '硬拦截 429') : t('ai.billing.quota.action.WARN_SHORT', '软告警')}
          tone={v === 'BLOCK' ? 'error' : 'warning'}
        />
      ),
    },
    {
      title: t('ai.billing.quota.state', '实时状态'),
      key: 'state',
      width: 110,
      render: (_, r) => (
        <StatusTag
          label={!r.enabled ? t('ai.billing.quota.status.disabled', '已停用') : r.breached ? t('ai.billing.quota.status.breached', '已超限') : t('ai.billing.quota.status.ok', '正常')}
          tone={!r.enabled ? 'neutral' : r.breached ? 'error' : 'success'}
        />
      ),
    },
    {
      title: t('ai.billing.quota.actions', '操作'),
      key: 'actions',
      width: 130,
      fixed: 'right',
      render: (_, row) => (
        <TableActions
          appearance="row"
          selectedKeys={[row.id]}
          selectedRows={[row]}
          isButtonDisabled={() => busy}
          buttons={[
            {key: 'edit', sort: 1, text: t('table.button.edit', '编辑'), type: 'link'},
            {key: 'delete', sort: 2, text: t('table.button.delete', '删除'), type: 'link', danger: true},
          ]}
          onButtonEvents={{
            edit: () => openEdit(row),
            delete: () => void handleDelete(row),
          }}
        />
      ),
    },
  ], [busy, locale, t]);

  return (
    <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
      <Alert
        type="info"
        showIcon
        title={t('ai.billing.quota.hintTitle', '网关级实时预算配额控制')}
        description={t(
          'ai.billing.quota.hintDesc',
          '为工作空间、指定 API Key 或模型配置每日 / 每月 Token 与费用上限。硬拦截模式超限后，兼容网关将立即返回 HTTP 429 阻断后续计费调用。',
        )}
      />
      {query.error && (
        <Alert type="error" showIcon title={resolveApiErrorMessage(query.error, t('ai.billing.quota.loadFailed', '加载预算配额失败'))} />
      )}
      <DataTable<BillingQuotaView>
        rowKey="id"
        storageKey="ai.billing.quotas"
        columns={columns}
        dataSource={query.data ?? []}
        loading={query.isFetching}
        pagination={false}
        scroll={{x: 1160}}
        toolbarExtra={
          <Space wrap>
            <Typography.Text strong>{t('ai.billing.quota.listTitle', '预算配额策略')}</Typography.Text>
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {key: 'refresh', sort: 1, icon: 'ReloadOutlined', text: t('ai.billing.action.refresh', '刷新'), loading: query.isFetching},
                {key: 'create', sort: 2, icon: 'PlusOutlined', type: 'primary', text: t('ai.billing.quota.create', '新增配额')},
              ]}
              onButtonEvents={{
                refresh: () => void query.refetch(),
                create: openCreate,
              }}
            />
          </Space>
        }
      />

      <ResourceDrawer
        open={drawerOpen}
        title={editing ? t('ai.billing.quota.edit', '编辑预算配额') : t('ai.billing.quota.create', '新增配额')}
        defaultWidth={520}
        minWidth={380}
        locked={busy}
        onClose={() => { if (!busyRef.current) setDrawerOpen(false); }}
      >
        {formError && <Alert type="error" showIcon title={formError} style={{marginBottom: 12}} />}
        <SForm
          schema={schema}
          uiSchema={{
            description: {'ui:widget': 'textarea'},
            'ui:submitButtonOptions': {submitText: t('ai.billing.quota.save', '保存配额')},
          }}
          formData={draft}
          submitLoading={busy}
          submitDisabled={busy}
          onChange={(e: {formData?: QuotaDraft}) => setDraft(e.formData ?? {})}
          onSubmit={(e: {formData?: QuotaDraft}) => void handleSave(e.formData ?? {})}
        />
      </ResourceDrawer>
    </div>
  );
}
