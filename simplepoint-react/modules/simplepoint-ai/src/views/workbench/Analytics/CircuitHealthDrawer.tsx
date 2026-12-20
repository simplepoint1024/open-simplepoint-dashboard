import type {RJSFSchema} from '@rjsf/utils';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, App as AntdApp, Space, Tag, Tooltip, Typography} from 'antd';
import {useCallback, useMemo, useRef, useState} from 'react';
import {
  ANALYTICS_BASE,
  fetchCircuitHealth,
  resetModelCircuit,
  updateModelResilience,
  type ModelCircuitHealthView,
  type ModelCircuitState,
} from '@/api/analytics';

interface ResilienceFormValues {
  fallbackModelIds: string[];
  circuitErrorThreshold: number;
  circuitOpenSeconds: number;
  latencyThresholdMs: number;
}

const CIRCUIT_TONES: Record<ModelCircuitState, StatusTone> = {
  CLOSED: 'success',
  HALF_OPEN: 'warning',
  OPEN: 'error',
};

function circuitStateLabel(t: (key: string, fallback?: string) => string, state: ModelCircuitState): string {
  switch (state) {
    case 'CLOSED':
      return t('ai.analytics.circuit.CLOSED', '正常');
    case 'HALF_OPEN':
      return t('ai.analytics.circuit.HALF_OPEN', '半开探测');
    case 'OPEN':
      return t('ai.analytics.circuit.OPEN', '熔断开启');
    default:
      return state;
  }
}

export function CircuitHealthDrawer({
  open,
  canManageResilience,
  onClose,
}: {
  open: boolean;
  canManageResilience: boolean;
  onClose: () => void;
}) {
  const {t, locale} = useI18n();
  const {message} = AntdApp.useApp();
  const formRef = useRef<SFormHandle>(null);

  const [editingModel, setEditingModel] = useState<ModelCircuitHealthView | null>(null);
  const [formData, setFormData] = useState<ResilienceFormValues>({
    fallbackModelIds: [],
    circuitErrorThreshold: 3,
    circuitOpenSeconds: 60,
    latencyThresholdMs: 15_000,
  });
  const [saving, setSaving] = useState(false);
  const [formError, setFormError] = useState('');
  const [resettingId, setResettingId] = useState<string | null>(null);

  const circuitQuery = useData(
    [ANALYTICS_BASE, 'circuit-health'],
    ({signal}) => fetchCircuitHealth(signal),
    {enabled: open, retry: false},
  );

  const rows = useMemo(() => (Array.isArray(circuitQuery.data) ? circuitQuery.data : []), [circuitQuery.data]);

  const modelLabelMap = useMemo(() => {
    const map = new Map<string, string>();
    for (const item of rows) {
      map.set(item.modelDefinitionId, item.displayName || item.modelId);
    }
    return map;
  }, [rows]);

  const openResilienceEditor = useCallback((row: ModelCircuitHealthView) => {
    setEditingModel(row);
    setFormError('');
    setFormData({
      fallbackModelIds: [...(row.fallbackModelIds ?? [])],
      circuitErrorThreshold: row.circuitErrorThreshold ?? 3,
      circuitOpenSeconds: row.circuitOpenSeconds ?? 60,
      latencyThresholdMs: row.latencyThresholdMs ?? 15_000,
    });
  }, []);

  const handleSaveResilience = useCallback(
    async (values: ResilienceFormValues) => {
      if (!editingModel) return;
      setSaving(true);
      setFormError('');
      try {
        await updateModelResilience(editingModel.modelDefinitionId, {
          fallbackModelIds: values.fallbackModelIds ?? [],
          circuitErrorThreshold: values.circuitErrorThreshold,
          circuitOpenSeconds: values.circuitOpenSeconds,
          latencyThresholdMs: values.latencyThresholdMs,
        });
        message.success(t('ai.analytics.action.saveResilience', '容灾配置已保存'));
        setEditingModel(null);
        await circuitQuery.refetch();
      } catch (err) {
        setFormError(
          resolveApiErrorMessage(err, t('ai.analytics.error.resilienceFailed', '模型容灾配置更新失败，请稍后重试')),
        );
      } finally {
        setSaving(false);
      }
    },
    [circuitQuery, editingModel, message, t],
  );

  const handleResetCircuit = useCallback(
    async (row: ModelCircuitHealthView) => {
      setResettingId(row.modelDefinitionId);
      try {
        await resetModelCircuit(row.modelDefinitionId);
        message.success(t('ai.analytics.action.resetCircuit', '已重置模型熔断器'));
        await circuitQuery.refetch();
      } catch (err) {
        message.error(
          resolveApiErrorMessage(err, t('ai.analytics.error.resilienceFailed', '重置熔断器失败，请稍后重试')),
        );
      } finally {
        setResettingId(null);
      }
    },
    [circuitQuery, message, t],
  );

  const resilienceSchema = useMemo<RJSFSchema>(() => {
    const candidates = rows.filter(
      item =>
        editingModel &&
        item.modelDefinitionId !== editingModel.modelDefinitionId &&
        (!editingModel.modelType || item.modelType === editingModel.modelType),
    );
    const candidateIds = candidates.map(item => item.modelDefinitionId);
    const candidateLabels = candidates.map(
      item => `${item.displayName || item.modelId} (${item.providerName || item.providerId})`,
    );

    return {
      type: 'object',
      required: ['circuitErrorThreshold', 'circuitOpenSeconds', 'latencyThresholdMs'],
      properties: {
        fallbackModelIds:
          candidateIds.length > 0
            ? {
                type: 'array',
                title: t('ai.analytics.resilience.fallbackModels', '降级模型链（按顺序切换）'),
                uniqueItems: true,
                maxItems: 10,
                items: {
                  type: 'string',
                  enum: candidateIds,
                  enumNames: candidateLabels,
                },
              }
            : {
                type: 'array',
                title: t('ai.analytics.resilience.fallbackModels', '降级模型链（当前无同类型备选模型）'),
                readOnly: true,
                items: {type: 'string'},
              },
        circuitErrorThreshold: {
          type: 'integer',
          title: t('ai.analytics.resilience.errorThreshold', '连续失败触发熔断次数'),
          minimum: 1,
          maximum: 100,
        },
        circuitOpenSeconds: {
          type: 'integer',
          title: t('ai.analytics.resilience.openSeconds', '熔断开启冷却时长（秒）'),
          minimum: 5,
          maximum: 3600,
        },
        latencyThresholdMs: {
          type: 'integer',
          title: t('ai.analytics.resilience.latencyThresholdMs', '慢调用判定延迟阈值（ms）'),
          minimum: 100,
          maximum: 300_000,
        },
      },
    };
  }, [editingModel, rows, t]);

  const columns = useMemo<ColumnsType<ModelCircuitHealthView>>(
    () => [
      {
        title: t('ai.billing.table.model', '模型'),
        dataIndex: 'displayName',
        key: 'displayName',
        width: 210,
        ellipsis: true,
        render: (val: string, row) => (
          <Space orientation="vertical" size={0}>
            <Typography.Text strong>{val || row.modelId}</Typography.Text>
            <Typography.Text type="secondary" style={{fontSize: 11.5}}>
              {row.modelId}
            </Typography.Text>
          </Space>
        ),
      },
      {
        title: t('ai.analytics.groupBy.PROVIDER', '供应商'),
        dataIndex: 'providerName',
        key: 'providerName',
        width: 130,
        ellipsis: true,
      },
      {
        title: t('ai.analytics.circuit.state', '熔断状态'),
        dataIndex: 'state',
        key: 'state',
        width: 120,
        render: (val: ModelCircuitState, row) => {
          const tag = <StatusTag tone={CIRCUIT_TONES[val] ?? 'neutral'} label={circuitStateLabel(t, val)} />;
          const tips = [
            row.lastErrorSummary ? `${t('ai.analytics.circuit.lastError', '最近错误')}: ${row.lastErrorSummary}` : '',
            row.openUntil
              ? `${t('ai.analytics.circuit.openUntil', '冷却截止')}: ${formatDateTime(row.openUntil, locale)}`
              : '',
            row.lastFailureAt
              ? `${t('ai.analytics.circuit.lastFailure', '最近失败')}: ${formatDateTime(row.lastFailureAt, locale)}`
              : '',
          ].filter(Boolean);
          return tips.length > 0 ? <Tooltip title={tips.join(' · ')}>{tag}</Tooltip> : tag;
        },
      },
      {
        title: t('ai.analytics.circuit.consecutiveFailures', '连续失败'),
        dataIndex: 'consecutiveFailures',
        key: 'consecutiveFailures',
        width: 96,
        render: (val: number, row) => (
          <Typography.Text type={val > 0 ? 'danger' : undefined}>
            {val} / {row.circuitErrorThreshold}
          </Typography.Text>
        ),
      },
      {
        title: t('ai.analytics.circuit.slowCalls', '慢调用'),
        dataIndex: 'slowCallCount',
        key: 'slowCallCount',
        width: 90,
      },
      {
        title: t('ai.analytics.circuit.lastLatency', '最近延迟'),
        dataIndex: 'lastLatencyMs',
        key: 'lastLatencyMs',
        width: 100,
        render: (val?: number | null) => (typeof val === 'number' ? `${val} ms` : '—'),
      },
      {
        title: t('ai.analytics.circuit.fallbacks', '降级模型链'),
        dataIndex: 'fallbackModelIds',
        key: 'fallbackModelIds',
        width: 220,
        render: (ids?: string[]) =>
          ids && ids.length > 0 ? (
            <Space size={[4, 4]} wrap>
              {ids.map(id => (
                <Tag key={id} color="geekblue" style={{margin: 0}}>
                  {modelLabelMap.get(id) ?? id}
                </Tag>
              ))}
            </Space>
          ) : (
            <Typography.Text type="secondary">{t('common.none', '未配置')}</Typography.Text>
          ),
      },
      {
        title: t('ai.analytics.circuit.policySummary', '容灾阈值'),
        key: 'thresholds',
        width: 170,
        render: (_: unknown, row) => (
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {row.circuitOpenSeconds}s · {row.latencyThresholdMs}ms
          </Typography.Text>
        ),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 220,
        fixed: 'right',
        render: (_: unknown, row) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.modelDefinitionId]}
            selectedRows={[row]}
            buttons={[
              ...(canManageResilience
                ? [
                    {
                      key: 'resilience',
                      sort: 0,
                      icon: 'SettingOutlined',
                      text: t('ai.analytics.action.configResilience', '配置降级策略'),
                      disabled: Boolean(resettingId) || saving,
                      onClick: () => openResilienceEditor(row),
                    },
                    {
                      key: 'reset',
                      sort: 1,
                      icon: 'ReloadOutlined',
                      text: t('ai.analytics.action.resetCircuit', '重置熔断器'),
                      loading: resettingId === row.modelDefinitionId,
                      disabled: Boolean(resettingId && resettingId !== row.modelDefinitionId) || saving,
                      onClick: () => void handleResetCircuit(row),
                    },
                  ]
                : []),
            ]}
          />
        ),
      },
    ],
    [canManageResilience, handleResetCircuit, locale, modelLabelMap, openResilienceEditor, resettingId, saving, t],
  );

  return (
    <>
      <ResourceDrawer
        open={open}
        placement="right"
        defaultWidth={1120}
        minWidth={680}
        locked={saving || Boolean(resettingId)}
        title={t('ai.analytics.circuit.drawerTitle', '模型熔断与降级路由')}
        onClose={onClose}
      >
        <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 10}}>
          {circuitQuery.error ? (
            <Alert
              type="error"
              showIcon
              title={resolveApiErrorMessage(
                circuitQuery.error,
                t('ai.analytics.error.queryFailed', '模型熔断状态查询失败'),
              )}
            />
          ) : null}
          <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
            <DataTable<ModelCircuitHealthView>
              fitContainer
              rowKey="modelDefinitionId"
              storageKey="ai-workbench-analytics-circuit"
              size="small"
              selectable={false}
              defaultOrder="provided"
              loading={circuitQuery.isFetching}
              columns={columns}
              dataSource={circuitQuery.error ? [] : rows}
              refresh={() => {
                void circuitQuery.refetch();
              }}
              query={{
                mode: 'local',
                scope: 'result',
                contextKey: `circuit:${rows.length}:${circuitQuery.dataUpdatedAt}`,
                fields: {
                  displayName: {type: 'string'},
                  providerName: {type: 'string'},
                  state: {type: 'string'},
                  consecutiveFailures: {type: 'integer'},
                  slowCallCount: {type: 'integer'},
                  lastLatencyMs: {type: 'integer'},
                },
              }}
              pagination={false}
              scroll={{x: 1180}}
            />
          </div>
        </div>
      </ResourceDrawer>

      <ResourceDrawer
        open={open && Boolean(editingModel)}
        placement="right"
        defaultWidth={560}
        minWidth={400}
        locked={saving}
        title={
          editingModel
            ? `${t('ai.analytics.action.configResilience', '配置降级策略')} · ${editingModel.displayName || editingModel.modelId}`
            : t('ai.analytics.action.configResilience', '配置降级策略')
        }
        onClose={() => {
          if (!saving) setEditingModel(null);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 0,
                text: t('cancel', '取消'),
                disabled: saving,
                onClick: () => setEditingModel(null),
              },
              {
                key: 'save',
                sort: 1,
                type: 'primary',
                icon: 'SaveOutlined',
                loading: saving,
                text: t('ai.analytics.action.saveResilience', '保存容灾配置'),
                onClick: () => formRef.current?.submit(),
              },
            ]}
          />
        }
      >
        <Space orientation="vertical" size={12} style={{width: '100%'}}>
          {formError ? <Alert type="error" showIcon title={formError} /> : null}
          {editingModel ? (
            <SForm
              key={editingModel.modelDefinitionId}
              ref={formRef}
              hideSubmit
              disabled={saving}
              schema={resilienceSchema}
              formData={formData}
              i18nNamespaces={['ai-billing', 'ai-common', 'common']}
              onChange={e => setFormData((e.formData ?? formData) as ResilienceFormValues)}
              onSubmit={e => void handleSaveResilience((e.formData ?? formData) as ResilienceFormValues)}
            />
          ) : null}
        </Space>
      </ResourceDrawer>
    </>
  );
}
