import api from '@/api';
import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post, put} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {type TableSchema, useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Modal, Typography} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {formatBillingAmount} from '../Billing/model';

type QuotaTargetType = 'WORKSPACE' | 'API_KEY' | 'MODEL';
type QuotaPeriod = 'DAILY' | 'MONTHLY';
type QuotaActionMode = 'WARN' | 'BLOCK';

type BillingQuotaView = {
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

const config = api['ai-workbench.billing'];
const tableName = 'ai-workbench-billing-quotas';
const pageBaseUrl = `${config.quotasUrl}/page`;

const defaultDraft = (): QuotaDraft => ({
  targetType: 'WORKSPACE',
  period: 'MONTHLY',
  currency: 'USD',
  actionMode: 'BLOCK',
  enabled: true,
});

function QuotasSession() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const selected = usePageSelected();
  const scope = useQueryScope();
  const queryClient = useQueryClient();
  const operation = useOperationScope(pageBaseUrl);
  const permissions = useSchema(pageBaseUrl, {staleTime: 30_000, retry: false});

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [editing, setEditing] = useState<BillingQuotaView | null>(null);
  const [draft, setDraft] = useState<QuotaDraft>(defaultDraft);
  const [formError, setFormError] = useState('');
  const [deleting, setDeleting] = useState<BillingQuotaView | null>(null);
  const deletingRef = useRef<BillingQuotaView | null>(null);
  const [deleteError, setDeleteError] = useState('');
  const [rootLocked, setRootLocked] = useState(false);
  const rootLockRef = useRef(false);

  const locked = drawerOpen || Boolean(deleting) || operation.busy || rootLocked;
  usePageRetention(!locked, locked);

  useEffect(() => {
    void ensure(config.i18nNamespaces);
  }, [ensure, locale]);

  const granted = useCallback(
    (key: string) =>
      !permissions.error && Boolean(permissions.data?.buttons.some(button => button.key === key)),
    [permissions.data, permissions.error],
  );

  const handleInteractionLockChange = useCallback((nextLocked: boolean) => {
    rootLockRef.current = nextLocked;
    setRootLocked(nextLocked);
  }, []);

  const handleReadAccessDenied = useCallback(() => {
    setDrawerOpen(false);
    setEditing(null);
    setFormError('');
    deletingRef.current = null;
    setDeleting(null);
    setDeleteError('');
  }, []);

  const invalidateList = useCallback(() => {
    void queryClient.invalidateQueries({
      queryKey: scopedQueryKey(scope, [pageBaseUrl, tableName]),
    });
  }, [queryClient, scope]);

  const formSchema = useMemo<RJSFSchema>(
    () => ({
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
    }),
    [t],
  );

  const schemaTransform = useCallback(
    (schema: TableSchema) => {
      const next = structuredClone(schema ?? {});
      const props = next.properties ?? {};
      if (props.targetType) {
        props.targetType.oneOf = [
          {const: 'WORKSPACE', title: t('ai.billing.quota.target.WORKSPACE', '当前工作空间')},
          {const: 'API_KEY', title: t('ai.billing.quota.target.API_KEY', '指定 API Key')},
          {const: 'MODEL', title: t('ai.billing.quota.target.MODEL', '指定模型')},
        ];
      }
      if (props.period) {
        props.period.oneOf = [
          {const: 'DAILY', title: t('ai.billing.quota.period.DAILY', '每日 (UTC)')},
          {const: 'MONTHLY', title: t('ai.billing.quota.period.MONTHLY', '每月 (UTC)')},
        ];
      }
      if (props.actionMode) {
        props.actionMode.oneOf = [
          {const: 'BLOCK', title: t('ai.billing.quota.action.BLOCK_SHORT', '硬拦截 429')},
          {const: 'WARN', title: t('ai.billing.quota.action.WARN_SHORT', '软告警')},
        ];
      }
      return next;
    },
    [t],
  );

  const openCreate = useCallback(() => {
    if (
      !operation.current() ||
      !operation.isSelected() ||
      operation.isBusy() ||
      rootLockRef.current ||
      drawerOpen ||
      deletingRef.current ||
      !granted('add')
    ) {
      return;
    }
    setEditing(null);
    setDraft(defaultDraft());
    setFormError('');
    setDrawerOpen(true);
  }, [drawerOpen, granted, operation]);

  const openEdit = useCallback(
    (rows: BillingQuotaView[]) => {
      const row = rows?.[0];
      if (
        !operation.current() ||
        !operation.isSelected() ||
        operation.isBusy() ||
        rootLockRef.current ||
        drawerOpen ||
        deletingRef.current ||
        !granted('edit') ||
        rows.length !== 1 ||
        !hasRecordIdentity(row)
      ) {
        return;
      }
      const captured = structuredClone(row);
      setEditing(captured);
      setDraft({
        name: captured.name,
        targetType: captured.targetType,
        targetRef: captured.targetRef ?? undefined,
        period: captured.period,
        tokenLimit: captured.tokenLimit ?? undefined,
        costLimit: captured.costLimit != null ? Number(captured.costLimit) : undefined,
        currency: captured.currency,
        actionMode: captured.actionMode,
        enabled: captured.enabled,
        description: captured.description ?? undefined,
      });
      setFormError('');
      setDrawerOpen(true);
    },
    [drawerOpen, granted, operation],
  );

  const openDelete = useCallback(
    (rows: BillingQuotaView[]) => {
      const row = rows?.[0];
      if (
        !operation.current() ||
        !operation.isSelected() ||
        operation.isBusy() ||
        rootLockRef.current ||
        drawerOpen ||
        deletingRef.current ||
        !granted('delete') ||
        rows.length !== 1 ||
        !hasRecordIdentity(row)
      ) {
        return;
      }
      const captured = structuredClone(row);
      deletingRef.current = captured;
      setDeleting(captured);
      setDeleteError('');
    },
    [drawerOpen, granted, operation],
  );

  const closeDelete = useCallback(() => {
    if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
    deletingRef.current = null;
    setDeleting(null);
    setDeleteError('');
  }, [operation]);

  const handleSave = useCallback(
    async (values: QuotaDraft) => {
      const actionKey = editing ? 'edit' : 'add';
      if (!drawerOpen || !granted(actionKey)) return;
      const req = operation.begin();
      if (!req) return;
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
          await put<BillingQuotaView>(`${config.quotasUrl}/${encodeURIComponent(editing.id)}`, payload, {
            signal: req.signal,
            notifyOnError: false,
          });
        } else {
          await post<BillingQuotaView>(config.quotasUrl, payload, {
            signal: req.signal,
            notifyOnError: false,
          });
        }
        if (!operation.current(req.signal)) return;
        setDrawerOpen(false);
        setEditing(null);
        setDraft(defaultDraft());
        if (operation.isSelected()) {
          message.success(t('ai.billing.quota.saved', 'AI 预算配额已保存'));
        }
        invalidateList();
      } catch (reason) {
        if (operation.current(req.signal)) {
          setFormError(resolveApiErrorMessage(reason, t('ai.billing.quota.saveFailed', 'AI 预算配额保存失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [drawerOpen, editing, granted, invalidateList, message, operation, t],
  );

  const handleConfirmDelete = useCallback(async () => {
    const captured = deletingRef.current;
    if (!captured || !granted('delete')) return;
    const req = operation.begin();
    if (!req) return;
    setDeleteError('');
    try {
      await request<void>(`${config.quotasUrl}/${encodeURIComponent(captured.id)}`, {
        method: 'DELETE',
        signal: req.signal,
        notifyOnError: false,
      });
      if (!operation.current(req.signal) || deletingRef.current !== captured) return;
      deletingRef.current = null;
      setDeleting(null);
      if (operation.isSelected()) {
        message.success(t('ai.billing.quota.deleted', 'AI 预算配额已删除'));
      }
      invalidateList();
    } catch (reason) {
      if (operation.current(req.signal)) {
        setDeleteError(resolveApiErrorMessage(reason, t('ai.billing.quota.deleteFailed', 'AI 预算配额删除失败')));
      }
    } finally {
      operation.finish(req);
    }
  }, [granted, invalidateList, message, operation, t]);

  const customButtonEvents = useMemo<
    Record<string, (keys: Key[], rows: BillingQuotaView[], button: TableButtonProps) => void>
  >(
    () => ({
      add: () => openCreate(),
      edit: (_keys, rows) => openEdit(rows),
      delete: (_keys, rows) => openDelete(rows),
    }),
    [openCreate, openDelete, openEdit],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: BillingQuotaView[]) => {
      if (
        !selected ||
        drawerOpen ||
        deletingRef.current ||
        operation.isBusy() ||
        rootLockRef.current ||
        !granted(String(button.key))
      ) {
        return true;
      }
      if (button.key === 'edit' || button.key === 'delete') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]);
      }
      return false;
    },
    [drawerOpen, granted, operation, selected],
  );

  const columnOverrides = useMemo(
    () => ({
      name: {width: 180, ellipsis: true},
      targetType: {
        width: 190,
        render: (_value: unknown, row: BillingQuotaView) => {
          if (row.targetType === 'WORKSPACE') {
            return t('ai.billing.quota.target.WORKSPACE', '当前工作空间');
          }
          const prefix =
            row.targetType === 'API_KEY'
              ? t('ai.billing.quota.target.API_KEY', '指定 API Key')
              : t('ai.billing.quota.target.MODEL', '指定模型');
          return `${prefix}: ${row.targetRef ?? '—'}`;
        },
      },
      period: {
        width: 120,
        render: (value: unknown) =>
          value === 'DAILY'
            ? t('ai.billing.quota.period.DAILY', '每日 (UTC)')
            : t('ai.billing.quota.period.MONTHLY', '每月 (UTC)'),
      },
      currentTokens: {
        width: 190,
        render: (_value: unknown, row: BillingQuotaView) =>
          row.tokenLimit != null
            ? `${row.currentTokens.toLocaleString()} / ${row.tokenLimit.toLocaleString()}`
            : `${row.currentTokens.toLocaleString()} / ∞`,
      },
      currentCost: {
        width: 220,
        render: (_value: unknown, row: BillingQuotaView) =>
          row.costLimit != null
            ? `${formatBillingAmount(row.currentCost, row.currency, locale)} / ${formatBillingAmount(row.costLimit, row.currency, locale)}`
            : `${formatBillingAmount(row.currentCost, row.currency, locale)} / ∞`,
      },
      actionMode: {
        width: 130,
        render: (value: unknown) => (
          <StatusTag
            label={
              value === 'BLOCK'
                ? t('ai.billing.quota.action.BLOCK_SHORT', '硬拦截 429')
                : t('ai.billing.quota.action.WARN_SHORT', '软告警')
            }
            tone={value === 'BLOCK' ? 'error' : 'warning'}
          />
        ),
      },
      breached: {
        width: 110,
        render: (_value: unknown, row: BillingQuotaView) => (
          <StatusTag
            label={
              !row.enabled
                ? t('ai.billing.quota.status.disabled', '已停用')
                : row.breached
                  ? t('ai.billing.quota.status.breached', '已超限')
                  : t('ai.billing.quota.status.ok', '正常')
            }
            tone={!row.enabled ? 'neutral' : row.breached ? 'error' : 'success'}
          />
        ),
      },
      updatedAt: {
        width: 180,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
    }),
    [locale, t],
  );

  return (
    <div
      className="ai-billing-quotas"
      style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}
    >
      <SimpleTable<BillingQuotaView>
        baseUrl={pageBaseUrl}
        name={tableName}
        i18nNamespaces={config.i18nNamespaces}
        rowActions
        schemaStaleTime={30_000}
        allowTabEviction={!locked}
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        customButtonEvents={customButtonEvents}
        isButtonDisabled={isButtonDisabled}
        onInteractionLockChange={handleInteractionLockChange}
        onReadAccessDenied={handleReadAccessDenied}
        rowSelection={{
          isRowSelectable: () => !drawerOpen && !deletingRef.current && !operation.isBusy() && !rootLockRef.current,
        }}
      />

      <ResourceDrawer
        rootClassName="ai-billing-quota-drawer"
        placement="right"
        open={drawerOpen}
        title={editing ? t('ai.billing.quota.edit', '编辑预算配额') : t('ai.billing.quota.create', '新增配额')}
        defaultWidth={520}
        minWidth={380}
        locked={operation.busy}
        onClose={() => {
          if (!operation.isBusy()) {
            setDrawerOpen(false);
            setEditing(null);
            setFormError('');
          }
        }}
      >
        <div style={{flex: 1, minHeight: 0, overflow: 'auto'}}>
          {formError ? <Alert type="error" showIcon title={formError} style={{marginBottom: 12}} /> : null}
          <SForm
            schema={formSchema}
            uiSchema={{
              description: {'ui:widget': 'textarea'},
              'ui:submitButtonOptions': {submitText: t('ai.billing.quota.save', '保存配额')},
            }}
            formData={draft}
            disabled={operation.busy}
            submitLoading={operation.busy}
            submitDisabled={operation.busy}
            onChange={(event: {formData?: QuotaDraft}) => {
              if (!operation.isBusy()) setDraft(event.formData ?? {});
            }}
            onSubmit={(event: {formData?: QuotaDraft}) => void handleSave(event.formData ?? {})}
          />
        </div>
      </ResourceDrawer>

      {deleting && selected ? (
        <Modal
          wrapClassName="ai-billing-quota-delete"
          open
          destroyOnHidden
          title={t('table.confirmDeleteTitle', '确认删除')}
          closable={!operation.busy}
          maskClosable={!operation.busy}
          keyboard={!operation.busy}
          onCancel={closeDelete}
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
                  onClick: closeDelete,
                },
                {
                  key: 'confirm',
                  sort: 2,
                  type: 'primary',
                  danger: true,
                  text: t('table.button.delete', '删除'),
                  loading: operation.busy,
                  disabled: !granted('delete'),
                  onClick: () => {
                    void handleConfirmDelete();
                  },
                },
              ]}
            />
          }
        >
          <Typography.Paragraph style={{marginBottom: deleteError ? 12 : 0}}>
            {t('table.confirmDeleteContent', '确定要删除选中的 {count} 条数据吗？', {count: 1})}{' '}
            <Typography.Text strong>{deleting.name}</Typography.Text>
          </Typography.Paragraph>
          {deleteError ? <Alert type="error" showIcon title={deleteError} /> : null}
        </Modal>
      ) : null}
    </div>
  );
}

export default function Quotas() {
  const scope = useQueryScope();
  return <QuotasSession key={JSON.stringify(scope)} />;
}
