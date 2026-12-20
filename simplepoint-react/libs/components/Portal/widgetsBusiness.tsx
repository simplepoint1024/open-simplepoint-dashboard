import {get, post} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Alert, App, Empty, Input, Modal, Progress, Skeleton, Space, Tabs, Tag, Typography} from 'antd';
import {lazy, Suspense, useCallback, useEffect, useMemo, useState} from 'react';
import {detailPayload} from '../FormComponents/Detail/payload';
import type {ApplicationFormRuntimeView} from '../FormRuntime/contracts';
import {
  editableFieldIds,
  editableValues,
  runtimeIdentity,
  type FormRecordMutation,
} from '../FormRuntime/recordTableModel';
import ResourceDrawer from '../ResourceDrawer';
import StatusTag, {type StatusTone} from '../StatusTag';
import TableActions from '../Table/Actions';
import PortalWidgetFrame from './PortalWidgetFrame';
import {resolvePortalText} from './model';
import {PortalWidgetHost} from './registry';
import type {
  PortalPresetFilterItem,
  PortalQuickCreateItem,
  PortalTabItem,
  PortalWidgetInstance,
  PortalWidgetRendererProps,
} from './types';

const PublishedFormRuntime = lazy(() => import('../FormRuntime/Published'));

type ApprovalTabKey = 'pending' | 'started' | 'copied' | 'completed';

interface WorkflowApprovalRow {
  id: string;
  taskId?: string;
  instanceId?: string;
  title?: string;
  name?: string;
  processName?: string;
  processDefinitionName?: string;
  businessKey?: string;
  starterName?: string;
  initiatorName?: string;
  assigneeName?: string;
  status?: string;
  state?: string;
  createdAt?: string;
  createTime?: string;
  startedAt?: string;
}

function statusTone(raw?: string): {label: string; tone: StatusTone} {
  const upper = String(raw ?? '').toUpperCase();
  if (['APPROVED', 'COMPLETED', 'FINISHED', 'PASSED'].includes(upper)) {
    return {label: raw || '已完成', tone: 'success'};
  }
  if (['REJECTED', 'TERMINATED', 'FAILED', 'CANCELLED', 'CANCELED'].includes(upper)) {
    return {label: raw || '已驳回', tone: 'error'};
  }
  if (['PENDING', 'RUNNING', 'IN_PROGRESS', 'ACTIVE', 'SUBMITTED'].includes(upper)) {
    return {label: raw || '处理中', tone: 'processing'};
  }
  if (['DRAFT', 'WAITING', 'SUSPENDED'].includes(upper)) {
    return {label: raw || '待处理', tone: 'warning'};
  }
  return {label: raw || '处理中', tone: 'neutral'};
}

/** Compiles declarative portal preset filters into the backend RecordFilter AST. */
export function compilePortalPresetFilters(filters: PortalPresetFilterItem[] | undefined) {
  const valid = (filters ?? []).filter((f) => f && String(f.field ?? '').trim());
  if (valid.length === 0) return null;
  const opMap: Record<string, string> = {
    EQ: 'EQUALS',
    NE: 'NOT_EQUALS',
    CONTAINS: 'LIKE',
    IN: 'IN',
    GT: 'GREATER_THAN',
    GTE: 'GREATER_THAN_OR_EQUAL',
    LT: 'LESS_THAN',
    LTE: 'LESS_THAN_OR_EQUAL',
    IS_NULL: 'IS_NULL',
    IS_NOT_NULL: 'IS_NOT_NULL',
  };
  const nodes = valid.map((item) => {
    const rawOp = String(item.operator || 'EQ').toUpperCase();
    const operator = opMap[rawOp] ?? 'EQUALS';
    const rawVal = item.value;
    const values =
      operator === 'IS_NULL' || operator === 'IS_NOT_NULL'
        ? []
        : operator === 'IN'
          ? String(rawVal ?? '')
              .split(/[,，]/)
              .map((v) => v.trim())
              .filter(Boolean)
          : rawVal == null || rawVal === ''
            ? []
            : [rawVal];
    return {
      operator,
      fieldId: String(item.field).trim(),
      values,
      children: [],
    };
  });
  return nodes.length === 1 ? nodes[0] : {operator: 'AND', values: [], children: nodes};
}

/**
 * 1. Workflow Approval Workbench (`workflow.approval-center`)
 * Tabbed Pending / Started / Copied / Completed tasks with inline Approve/Reject actions.
 */
export function WorkflowApprovalCenterWidget({instance, context}: PortalWidgetRendererProps) {
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const defaultTab = (
    ['pending', 'started', 'copied', 'completed'].includes(String(instance.config?.defaultTab ?? ''))
      ? String(instance.config?.defaultTab)
      : 'pending'
  ) as ApprovalTabKey;
  const limit = Math.max(1, Math.min(20, Number(instance.config?.limit ?? 6) || 6));
  const allowQuickActions = instance.config?.allowQuickActions !== false;

  const [activeTab, setActiveTab] = useState<ApprovalTabKey>(defaultTab);
  const [rows, setRows] = useState<WorkflowApprovalRow[]>([]);
  const [total, setTotal] = useState<number>(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);
  const [actionTarget, setActionTarget] = useState<{row: WorkflowApprovalRow; mode: 'approve' | 'reject'} | null>(null);
  const [comment, setComment] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const endpointByTab: Record<ApprovalTabKey, string> = {
    pending: '/workflow/tasks/pending',
    started: '/workflow/instances/started',
    copied: '/workflow/instances/copied',
    completed: '/workflow/tasks/completed',
  };

  const load = useCallback(
    async (tab: ApprovalTabKey, signal?: AbortSignal) => {
      if (context.designMode) return;
      setLoading(true);
      setError(null);
      try {
        const res = await get<{
          content?: WorkflowApprovalRow[];
          records?: WorkflowApprovalRow[];
          page?: {totalElements?: number};
          totalElements?: number;
          total?: number;
        }>(endpointByTab[tab], {page: 0, size: limit}, {signal, notifyOnError: false});
        if (signal?.aborted) return;
        const list = Array.isArray(res?.content) ? res.content : Array.isArray(res?.records) ? res.records : [];
        setRows(list.slice(0, limit));
        setTotal(res?.page?.totalElements ?? res?.totalElements ?? res?.total ?? list.length);
        setLastUpdatedAt(new Date().toISOString());
      } catch (err) {
        if (!signal?.aborted) {
          setError(resolveApiErrorMessage(err, context.t('portal.widget.approvalLoadFailed', '审批数据加载失败')));
          setRows([]);
        }
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [context.designMode, context.t, limit],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(activeTab, controller.signal);
    return () => controller.abort();
  }, [activeTab, load, context.tenantId]);

  const handleConfirmAction = async () => {
    if (!actionTarget) return;
    const taskId = actionTarget.row.taskId || actionTarget.row.id;
    if (!taskId) return;
    setSubmitting(true);
    try {
      const path =
        actionTarget.mode === 'approve'
          ? `/workflow/tasks/${encodeURIComponent(taskId)}/complete`
          : `/workflow/tasks/${encodeURIComponent(taskId)}/reject`;
      await post(
        path,
        {comment: comment.trim() || (actionTarget.mode === 'approve' ? '同意' : '驳回')},
        {notifyOnError: false},
      );
      message.success(
        actionTarget.mode === 'approve'
          ? context.t('portal.widget.approvalApproved', '审批已同意')
          : context.t('portal.widget.approvalRejected', '审批已驳回'),
      );
      setActionTarget(null);
      setComment('');
      void load(activeTab);
    } catch (err) {
      message.error(resolveApiErrorMessage(err, context.t('portal.widget.approvalActionFailed', '审批处理失败')));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="AuditOutlined"
      title={title}
      badge={
        !context.designMode && total > 0 ? (
          <Tag color={activeTab === 'pending' ? 'processing' : 'default'}>{total}</Tag>
        ) : undefined
      }
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load(activeTab)}
      extraButtons={[
        {
          key: 'openWorkflow',
          sort: 1,
          icon: 'ExportOutlined',
          text: context.t('portal.widget.openWorkflowCenter', '审批中心'),
          onClick: () => context.navigate('/my/todos'),
        },
      ]}
    >
      <Tabs
        size="small"
        activeKey={activeTab}
        onChange={(key) => setActiveTab(key as ApprovalTabKey)}
        style={{marginBottom: 8}}
        items={[
          {key: 'pending', label: context.t('portal.widget.approvalTab.pending', '待我审批')},
          {key: 'started', label: context.t('portal.widget.approvalTab.started', '我发起的')},
          {key: 'copied', label: context.t('portal.widget.approvalTab.copied', '抄送我的')},
          {key: 'completed', label: context.t('portal.widget.approvalTab.completed', '已办')},
        ]}
      />
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t(
            'portal.widget.approvalDesignHint',
            '运行时按当前登录人权限展示待审批、我发起、抄送及已办任务，支持一键审批',
          )}
        </Typography.Text>
      ) : error ? (
        <Alert type="warning" showIcon title={error} />
      ) : loading && rows.length === 0 ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : rows.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.approvalEmpty', '当前页签暂无记录')}
        />
      ) : (
        <div className="sp-portal-list">
          {rows.map((row) => {
            const label =
              row.title || row.processName || row.processDefinitionName || row.name || row.businessKey || row.id;
            const timeRaw = row.createdAt || row.createTime || row.startedAt;
            const st = statusTone(row.status || row.state || (activeTab === 'pending' ? 'PENDING' : 'COMPLETED'));
            return (
              <div key={row.id || row.taskId} className="sp-portal-list-row">
                <div className="sp-portal-list-main">
                  <div className="sp-portal-list-title">
                    <span>{label}</span>
                    <StatusTag label={st.label} tone={st.tone} />
                  </div>
                  <div className="sp-portal-list-meta">
                    {(row.starterName || row.initiatorName) && <span>{row.starterName || row.initiatorName}</span>}
                    {timeRaw && <span>{formatTemporal(timeRaw, {locale: context.locale, kind: 'datetime'})}</span>}
                  </div>
                </div>
                <div className="sp-portal-list-actions">
                  <TableActions
                    appearance="row"
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      ...(activeTab === 'pending' && allowQuickActions
                        ? [
                            {
                              key: 'approve',
                              sort: 0,
                              icon: 'CheckOutlined',
                              text: context.t('portal.widget.approve', '同意'),
                              onClick: () => {
                                setComment('');
                                setActionTarget({row, mode: 'approve'});
                              },
                            },
                            {
                              key: 'reject',
                              sort: 1,
                              danger: true,
                              icon: 'CloseOutlined',
                              text: context.t('portal.widget.reject', '驳回'),
                              onClick: () => {
                                setComment('');
                                setActionTarget({row, mode: 'reject'});
                              },
                            },
                          ]
                        : []),
                      {
                        key: 'detail',
                        sort: 2,
                        icon: 'RightOutlined',
                        iconOnly: true,
                        title: context.t('portal.action.viewDetail', '查看'),
                        onClick: () => context.navigate(activeTab === 'started' || activeTab === 'copied' ? '/my/items' : '/my/todos'),
                      },
                    ]}
                  />
                </div>
              </div>
            );
          })}
        </div>
      )}

      <Modal
        open={Boolean(actionTarget) && pageSelected}
        title={
          actionTarget?.mode === 'approve'
            ? context.t('portal.widget.approveModalTitle', '确认同意审批')
            : context.t('portal.widget.rejectModalTitle', '确认驳回审批')
        }
        confirmLoading={submitting}
        okText={context.t('common.confirm', '确认')}
        cancelText={context.t('common.cancel', '取消')}
        okButtonProps={{danger: actionTarget?.mode === 'reject'}}
        onOk={() => void handleConfirmAction()}
        onCancel={() => !submitting && setActionTarget(null)}
        destroyOnHidden
      >
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
          <Typography.Text strong>
            {actionTarget?.row.title || actionTarget?.row.processName || actionTarget?.row.name}
          </Typography.Text>
          <Input.TextArea
            rows={3}
            maxLength={500}
            value={comment}
            onChange={(e) => setComment(e.target.value)}
            placeholder={
              actionTarget?.mode === 'approve'
                ? context.t('portal.widget.approveCommentPlaceholder', '填写审批意见（可选，默认“同意”）')
                : context.t('portal.widget.rejectCommentPlaceholder', '请填写驳回原因')
            }
          />
        </Space>
      </Modal>
    </PortalWidgetFrame>
  );
}

/**
 * 2. Quick Form Launch (`app.form-quick-create`)
 * Opens standard PublishedFormRuntime create drawer directly from portal tiles!
 */
export function FormQuickCreatePortalWidget({instance, context}: PortalWidgetRendererProps) {
  const {message} = App.useApp();
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const columns = Math.max(2, Math.min(6, Number(instance.config?.columns ?? 4) || 4));
  const items = Array.isArray(instance.config?.items)
    ? (instance.config.items as PortalQuickCreateItem[]).filter((it) => it?.applicationId && it?.pageId)
    : [];

  const [activeItem, setActiveItem] = useState<PortalQuickCreateItem | null>(null);
  const [descriptor, setDescriptor] = useState<ApplicationFormRuntimeView | null>(null);
  const [loadingForm, setLoadingForm] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [draftValues, setDraftValues] = useState<Record<string, unknown>>({});
  const [submitting, setSubmitting] = useState(false);

  const openQuickForm = async (item: PortalQuickCreateItem) => {
    if (context.designMode) return;
    setActiveItem(item);
    setDescriptor(null);
    setDraftValues({});
    setFormError(null);
    setLoadingForm(true);
    try {
      const desc = await get<ApplicationFormRuntimeView>(
        `/app/runtime/applications/${encodeURIComponent(item.applicationId)}/pages/${encodeURIComponent(item.pageId)}`,
        undefined,
        {notifyOnError: false},
      );
      if (!desc?.capabilities?.canCreate) {
        setFormError(context.t('portal.widget.quickCreateNoPermission', '当前角色暂无该单据的新增发起权限'));
      } else {
        setDescriptor(desc);
      }
    } catch (err) {
      setFormError(resolveApiErrorMessage(err, context.t('portal.widget.quickCreateLoadFailed', '表单加载失败')));
    } finally {
      setLoadingForm(false);
    }
  };

  const handleFormAction = async (
    action: string,
    values: Record<string, unknown>,
    mappings?: Record<string, unknown>,
  ) => {
    if (!descriptor || !activeItem || submitting) return;
    setSubmitting(true);
    try {
      const state = action === 'SUBMIT' ? 'SUBMITTED' : 'DRAFT';
      const cleaned = detailPayload(
        descriptor.document,
        editableValues(values ?? {}, editableFieldIds(descriptor, undefined, undefined)),
        undefined,
      );
      await post<FormRecordMutation>(
        `/app/runtime/applications/${encodeURIComponent(descriptor.applicationId)}/pages/${encodeURIComponent(descriptor.pageId)}/records`,
        {
          runtime: runtimeIdentity(descriptor),
          idempotencyKey: crypto.randomUUID(),
          state,
          ...(mappings ? {referenceMappings: structuredClone(mappings)} : {}),
          values: structuredClone(cleaned),
        },
        {notifyOnError: false},
      );
      message.success(
        state === 'SUBMITTED'
          ? context.t('portal.widget.quickCreateSubmitted', '单据已提交')
          : context.t('portal.widget.quickCreateDraftSaved', '草稿已保存'),
      );
      setActiveItem(null);
      setDescriptor(null);
    } catch (err) {
      message.error(
        resolveApiErrorMessage(err, context.t('portal.widget.quickCreateFailed', '提交失败，请检查表单内容')),
      );
    } finally {
      setSubmitting(false);
    }
  };

  const toneBg = (tone?: string) => {
    switch (String(tone ?? 'PRIMARY').toUpperCase()) {
      case 'SUCCESS':
        return 'rgba(82, 196, 26, 0.12)';
      case 'WARNING':
        return 'rgba(250, 173, 20, 0.14)';
      case 'DANGER':
        return 'rgba(255, 77, 79, 0.12)';
      default:
        return 'rgba(22, 119, 255, 0.10)';
    }
  };

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="FormOutlined"
      title={title}
      badge={items.length > 0 ? <Tag>{items.length}</Tag> : undefined}
    >
      {items.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.quickCreateEmpty', '请在属性面板勾选常用业务表单入口')}
        />
      ) : (
        <div
          className="sp-portal-quick-create-grid"
          style={{gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))`}}
        >
          {items.map((item, idx) => (
            <div
              key={item.id || `${item.applicationId}:${item.pageId}:${idx}`}
              role="button"
              tabIndex={0}
              className="sp-portal-quick-create-tile"
              onClick={() => void openQuickForm(item)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' || e.key === ' ') {
                  e.preventDefault();
                  void openQuickForm(item);
                }
              }}
            >
              <span className="sp-portal-quick-create-icon" style={{background: toneBg(item.tone)}}>
                {createIcon(item.icon || 'PlusCircleOutlined')}
              </span>
              <span className="sp-portal-quick-create-label">{item.label || item.pageId}</span>
            </div>
          ))}
        </div>
      )}

      <ResourceDrawer
        open={Boolean(activeItem)}
        placement="right"
        defaultWidth={960}
        locked={submitting}
        title={
          activeItem?.label || descriptor?.pageName || context.t('portal.widget.quickCreateDrawerTitle', '快速发起单据')
        }
        onClose={() => {
          if (!submitting) {
            setActiveItem(null);
            setDescriptor(null);
          }
        }}
      >
        {loadingForm ? (
          <Skeleton active paragraph={{rows: 8}} />
        ) : formError ? (
          <Alert type="warning" showIcon title={formError} />
        ) : descriptor ? (
          <Suspense fallback={<Skeleton active paragraph={{rows: 6}} />}>
            <PublishedFormRuntime
              descriptor={descriptor}
              value={draftValues}
              disabled={submitting}
              submitting={submitting}
              onChange={(next) => setDraftValues(next)}
              onAction={handleFormAction}
            />
          </Suspense>
        ) : null}
      </ResourceDrawer>
    </PortalWidgetFrame>
  );
}

/**
 * 3. Lightweight Business KPI Metric Card (`app.metric-card`)
 * Computes COUNT / SUM / AVG over RBAC-enforced `/records/query` with target progress bar.
 */
export function MetricCardPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const subtitle = resolvePortalText(instance.subtitleLocalization, instance.subtitle, context.locale);
  const applicationId = String(instance.config?.applicationId ?? '').trim();
  const pageId = String(instance.config?.pageId ?? '').trim();
  const aggregation = String(instance.config?.aggregation ?? 'COUNT').toUpperCase();
  const valueFieldId = String(instance.config?.valueFieldId ?? '').trim();
  const prefix = String(instance.config?.prefix ?? '');
  const unit = String(instance.config?.unit ?? '');
  const targetValue =
    instance.config?.targetValue != null && Number.isFinite(Number(instance.config.targetValue))
      ? Number(instance.config.targetValue)
      : null;
  const tone = String(instance.config?.tone ?? 'PRIMARY').toUpperCase();
  const presetFilters = useMemo(
    () =>
      Array.isArray(instance.config?.presetFilters) ? (instance.config.presetFilters as PortalPresetFilterItem[]) : [],
    [instance.config?.presetFilters],
  );

  const [metricValue, setMetricValue] = useState<number | null>(null);
  const [sampleCount, setSampleCount] = useState<number>(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);
  const metricLoadFailedLabel = context.t('portal.widget.metricLoadFailed', '指标加载失败');
  const canAccessPage = useMemo(() => {
    if (!applicationId || !pageId || context.designMode || context.routes.length === 0) return true;
    const expected = `/app/runtime/${applicationId}/${pageId}`;
    return context.routes.some((r) => (r.path || '').replace(/\/+$/, '') === expected);
  }, [applicationId, pageId, context.designMode, context.routes]);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      if (!applicationId || !pageId || context.designMode || !canAccessPage) return;
      setLoading(true);
      setError(null);
      try {
        const filter = compilePortalPresetFilters(presetFilters);
        const querySize = aggregation === 'COUNT' ? 1 : 200;
        const res = await post<{total?: number; records?: Array<{values?: Record<string, unknown>}>}>(
          `/app/runtime/applications/${encodeURIComponent(applicationId)}/pages/${encodeURIComponent(pageId)}/records/query`,
          {
            page: 0,
            size: querySize,
            fieldIds: valueFieldId ? [valueFieldId] : [],
            filter,
            sorts: [],
          },
          {signal, notifyOnError: false},
        );
        if (signal?.aborted) return;
        const total = Number(res?.total ?? 0);
        setSampleCount(total);
        if (aggregation === 'COUNT') {
          setMetricValue(total);
        } else {
          const nums = (res?.records ?? [])
            .map((r) => {
              const raw = r.values?.[valueFieldId];
              const v = typeof raw === 'object' && raw !== null ? (raw as {value?: unknown}).value : raw;
              const n = Number(v);
              return Number.isFinite(n) ? n : null;
            })
            .filter((n): n is number => n !== null);
          const sum = nums.reduce((acc, n) => acc + n, 0);
          setMetricValue(aggregation === 'AVG' ? (nums.length > 0 ? sum / nums.length : 0) : sum);
        }
        setLastUpdatedAt(new Date().toISOString());
      } catch (err) {
        if (!signal?.aborted) {
          setError(resolveApiErrorMessage(err, metricLoadFailedLabel));
          setMetricValue(null);
        }
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [applicationId, pageId, aggregation, valueFieldId, presetFilters, context.designMode, canAccessPage, metricLoadFailedLabel],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load, context.tenantId]);

  const toneColor =
    tone === 'SUCCESS'
      ? '#52c41a'
      : tone === 'WARNING'
        ? '#faad14'
        : tone === 'DANGER'
          ? '#ff4d4f'
          : 'var(--ant-color-primary, #1677ff)';

  const formattedVal =
    metricValue == null
      ? '—'
      : Number.isInteger(metricValue)
        ? metricValue.toLocaleString()
        : metricValue.toLocaleString(undefined, {maximumFractionDigits: 2});

  const progressPct =
    targetValue && targetValue > 0 && metricValue != null
      ? Math.min(100, Math.max(0, Math.round((metricValue / targetValue) * 100)))
      : null;

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="FundOutlined"
      title={title}
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load()}
      extraButtons={
        applicationId && pageId
          ? [
              {
                key: 'drill',
                sort: 1,
                icon: 'ExportOutlined',
                iconOnly: true,
                title: context.t('portal.action.openPage', '进入台账'),
                onClick: () =>
                  context.navigate(`/app/runtime/${encodeURIComponent(applicationId)}/${encodeURIComponent(pageId)}`),
              },
            ]
          : undefined
      }
    >
      {!applicationId || !pageId ? (
        <Typography.Text type="secondary">
          {context.t('portal.widget.metricEmpty', '请在属性面板选择业务表单与统计方式')}
        </Typography.Text>
      ) : context.designMode ? (
        <div className="sp-portal-metric-body">
          <div className="sp-portal-metric-value" style={{color: toneColor}}>
            {prefix}128{unit}
          </div>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {aggregation} · {subtitle || context.t('portal.widget.metricDesignHint', '运行时按数据权限实时汇总')}
          </Typography.Text>
        </div>
      ) : error ? (
        <Alert type="warning" showIcon title={error} />
      ) : loading && metricValue == null ? (
        <Skeleton active paragraph={{rows: 1}} />
      ) : (
        <div
          className="sp-portal-metric-body sp-portal-metric-clickable"
          role="button"
          tabIndex={0}
          onClick={() =>
            context.navigate(`/app/runtime/${encodeURIComponent(applicationId)}/${encodeURIComponent(pageId)}`)
          }
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              context.navigate(`/app/runtime/${encodeURIComponent(applicationId)}/${encodeURIComponent(pageId)}`);
            }
          }}
        >
          <div className="sp-portal-metric-value" style={{color: toneColor}}>
            {prefix}
            {formattedVal}
            {unit && <span className="sp-portal-metric-unit">{unit}</span>}
          </div>
          {subtitle && (
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {subtitle}
            </Typography.Text>
          )}
          {progressPct != null && (
            <div style={{marginTop: 8}}>
              <Progress percent={progressPct} size="small" strokeColor={toneColor} />
              <Typography.Text type="secondary" style={{fontSize: 11}}>
                {context.t('portal.widget.metricTarget', '目标值')}: {prefix}
                {targetValue?.toLocaleString()}
                {unit} ({sampleCount} {context.t('portal.widget.recordsUnit', '条记录')})
              </Typography.Text>
            </div>
          )}
        </div>
      )}
    </PortalWidgetFrame>
  );
}

/**
 * 4. Tabbed Aggregation Container (`layout.tabs`)
 * Hosts up to 8 non-container child widget instances inside one tabbed portal card.
 */
export function TabContainerPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const tabs = useMemo(
    () =>
      (Array.isArray(instance.config?.tabs) ? (instance.config.tabs as PortalTabItem[]) : []).filter(
        (t) => t && t.widgetType && t.widgetType !== 'layout.tabs',
      ),
    [instance.config?.tabs],
  );
  const [activeKey, setActiveKey] = useState<string>(() => tabs[0]?.tabId ?? '0');

  useEffect(() => {
    if (tabs.length > 0 && !tabs.some((t) => t.tabId === activeKey)) {
      setActiveKey(tabs[0].tabId);
    }
  }, [tabs, activeKey]);

  return (
    <PortalWidgetFrame instance={instance} context={context} icon="FolderOpenOutlined" title={title}>
      {tabs.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.tabsEmpty', '请在属性面板添加页签子组件（如微列表、审批、驾驶舱切片）')}
        />
      ) : (
        <Tabs
          size="small"
          activeKey={activeKey}
          onChange={setActiveKey}
          destroyOnHidden={false}
          items={tabs.map((tab, index) => {
            const tabTitle = resolvePortalText(tab.titleLocalization, tab.title, context.locale) || `Tab ${index + 1}`;
            const childInstance: PortalWidgetInstance = {
              instanceId: `${instance.instanceId}__${tab.tabId || index}`,
              widgetType: tab.widgetType,
              widgetVersion: '1',
              title: tabTitle,
              titleLocalization: tab.titleLocalization ?? null,
              layout: {span: 24, minHeight: null, order: index},
              mobile: {visible: true, order: index, mode: 'FULL'},
              locked: instance.locked,
              config: {...(tab.config ?? {})},
              refreshIntervalSeconds: instance.refreshIntervalSeconds,
            };
            return {
              key: tab.tabId || String(index),
              label: (
                <Space size={4}>
                  {tab.icon && createIcon(tab.icon)}
                  <span>{tabTitle}</span>
                </Space>
              ),
              children: (
                <div className="sp-portal-tab-pane">
                  <PortalWidgetHost instance={childInstance} context={context} />
                </div>
              ),
            };
          })}
        />
      )}
    </PortalWidgetFrame>
  );
}

export {InvoiceMyWalletPortalWidget, InvoiceRiskAlertsPortalWidget} from './widgetsInvoice';
