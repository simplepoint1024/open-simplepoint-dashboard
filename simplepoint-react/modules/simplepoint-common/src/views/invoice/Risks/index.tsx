import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import TraceabilityDrawer from '@simplepoint/components/FormComponents/Invoice/TraceabilityDrawer';
import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import {referenceLabelFor} from '@simplepoint/components/ReferenceLabel/model';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  getRiskStatusPresentation,
  type InvoicePatrolExecutionResult,
  invoiceApi,
  invoicePageUrls,
  RISK_ALERT_TYPE_LABELS,
  type RiskAlertStatus,
  type RiskAlertType,
  type RiskAlertView,
} from '@/api/invoice';
import {enrichQuerySchemaEnums} from '../components/invoiceSchema';
import {useInvoiceCapabilities} from '../components/useInvoiceCapabilities';
import ResolveDrawer, {type ResolveFormValues} from './ResolveDrawer';

const I18N_NAMESPACES = ['invoice', 'table', 'common'];

const SEVERITY_MAP: Record<string, {label: string; color: string}> = {
  HIGH: {label: '高危', color: 'red'},
  MEDIUM: {label: '中危', color: 'orange'},
  LOW: {label: '低危', color: 'blue'},
};

function InvoiceRisksSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(invoicePageUrls.risks);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const {capabilities, loading: loadingCaps} = useInvoiceCapabilities(pageSelected);
  const list = useRemoteList<RiskAlertView>(invoicePageUrls.risks, pageSelected);

  const [traceInvoiceId, setTraceInvoiceId] = useState<string | null>(null);
  const [resolvingRow, setResolvingRow] = useState<RiskAlertView | null>(null);
  const [resolveFormData, setResolveFormData] = useState<ResolveFormValues>({
    status: 'RESOLVED',
    resolutionNote: '',
  });
  const [savingResolve, setSavingResolve] = useState(false);
  const [runningPatrol, setRunningPatrol] = useState(false);
  const [lastPatrolResult, setLastPatrolResult] = useState<InvoicePatrolExecutionResult | null>(null);

  const hasActiveOverlay = Boolean(traceInvoiceId) || Boolean(resolvingRow);
  const busy = savingResolve || runningPatrol || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const canManageRisks = capabilities.canManageRisks;

  const enrichedQuery = useMemo(() => {
    const baseQuery = list.tableProps.query;
    if (!baseQuery || baseQuery.mode !== 'remote') return baseQuery;
    const schema = enrichQuerySchemaEnums(baseQuery.schema, {
      severity: [
        {const: 'HIGH', title: t('invoice.risks.severity.high', '高危')},
        {const: 'MEDIUM', title: t('invoice.risks.severity.medium', '中危')},
        {const: 'LOW', title: t('invoice.risks.severity.low', '低危')},
      ],
      alertType: (Object.keys(RISK_ALERT_TYPE_LABELS) as RiskAlertType[]).map((key) => ({
        const: key,
        title: RISK_ALERT_TYPE_LABELS[key],
      })),
      status: [
        {const: 'OPEN', title: getRiskStatusPresentation('OPEN').label},
        {const: 'ACKNOWLEDGED', title: getRiskStatusPresentation('ACKNOWLEDGED').label},
        {const: 'RESOLVED', title: getRiskStatusPresentation('RESOLVED').label},
      ],
    });
    return schema ? {...baseQuery, schema} : baseQuery;
  }, [list.tableProps.query, t]);

  const handleRunPatrolNow = useCallback(async () => {
    if (!canManageRisks) return;
    const req = operation.begin();
    if (!req) return;
    setRunningPatrol(true);
    try {
      const result = await invoiceApi.runPatrolNow(req.signal);
      if (!operation.current(req.signal)) return;
      setLastPatrolResult(result);
      const summaryText =
        result.summary ||
        t(
          'invoice.patrol.runSummary',
          '巡检完成：扫描 {scanned} 张，正常 {verified} 张，风险 {risk} 张，新增预警 {alerts} 条，失败 {failed} 张',
          {
            scanned: result.scannedCount,
            verified: result.verifiedCount,
            risk: result.riskFlaggedCount,
            alerts: result.alertsCreatedCount,
            failed: result.failedCount,
          },
        );
      if (operation.isSelected()) {
        if (result.riskFlaggedCount > 0 || result.failedCount > 0) {
          message.warning(summaryText);
        } else {
          message.success(summaryText);
        }
      }
      await list.refresh();
    } catch (cause) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(cause, t('invoice.patrol.runFailed', '立即执行红冲巡检失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setRunningPatrol(false);
    }
  }, [canManageRisks, list, message, operation, t]);

  const handleConfirmResolve = useCallback(
    async (values: ResolveFormValues) => {
      if (!resolvingRow || !canManageRisks) return;
      const req = operation.begin();
      if (!req) return;
      setSavingResolve(true);
      try {
        await invoiceApi.resolveRisk(
          resolvingRow.id,
          {
            status: values.status,
            resolutionNote: values.resolutionNote?.trim() || null,
          },
          req.signal,
        );
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            values.status === 'RESOLVED'
              ? t('invoice.risks.resolved', '风险工单已办结关闭')
              : t('invoice.risks.acknowledged', '已确认受理该风险工单'),
          );
        }
        setResolvingRow(null);
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.risks.resolveFailed', '处置风险工单失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSavingResolve(false);
      }
    },
    [canManageRisks, list, message, operation, resolvingRow, t],
  );

  const columns = useMemo<ColumnsType<RiskAlertView>>(
    () => [
      {
        title: t('invoice.risks.severity', '风险级别'),
        dataIndex: 'severity',
        key: 'severity',
        width: 100,
        render: (severity: string) => {
          const sev = SEVERITY_MAP[severity] ?? {label: severity, color: 'default'};
          return <Tag color={sev.color}>{sev.label}</Tag>;
        },
      },
      {
        title: t('invoice.risks.alertType', '预警类型'),
        dataIndex: 'alertType',
        key: 'alertType',
        width: 125,
        render: (alertType: RiskAlertType) => (
          <Tag color="volcano">{RISK_ALERT_TYPE_LABELS[alertType] ?? alertType}</Tag>
        ),
      },
      {
        title: t('invoice.risks.alertTitle', '风险预警详情'),
        dataIndex: 'title',
        key: 'title',
        width: 340,
        render: (_, row) => (
          <Space orientation="vertical" size={2}>
            <Typography.Text strong>{row.title}</Typography.Text>
            {row.description ? (
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                {row.description}
              </Typography.Text>
            ) : null}
          </Space>
        ),
      },
      {
        title: t('invoice.risks.status', '处理状态'),
        dataIndex: 'status',
        key: 'status',
        width: 125,
        render: (status: RiskAlertStatus) => {
          const st = getRiskStatusPresentation(status);
          return <StatusTag label={st.label} tone={st.tone} />;
        },
      },
      {
        title: t('invoice.risks.invoiceId', '关联发票'),
        dataIndex: 'invoiceId',
        key: 'invoiceId',
        width: 220,
        render: (invoiceId: string, row) => (
          <Space orientation="vertical" size={0}>
            <Typography.Text ellipsis style={{maxWidth: 200}}>
              <ReferenceLabel
                value={invoiceId}
                projection={referenceLabelFor(row, '$displayLabels', 'invoiceId')}
              />
            </Typography.Text>
            <Typography.Text type="secondary" style={{fontSize: 11}}>
              {t('invoice.risks.affectedBrief', '{records} 单 · {allocations} 笔分摊', {
                records: row.affectedRecordIds.length,
                allocations: row.affectedAllocationIds.length,
              })}
            </Typography.Text>
          </Space>
        ),
      },
      {
        title: t('invoice.risks.resolvedBy', '处置人 / 备注'),
        dataIndex: 'resolvedBy',
        key: 'resolvedBy',
        width: 210,
        render: (_, row) => (
          <Space orientation="vertical" size={0}>
            <Typography.Text ellipsis={{tooltip: row.resolutionNote || '—'}} style={{maxWidth: 190}}>
              {row.resolutionNote || '—'}
            </Typography.Text>
            {row.resolvedBy ? (
              <Typography.Text type="secondary" style={{fontSize: 11}}>
                <ReferenceLabel
                  value={row.resolvedBy}
                  projection={referenceLabelFor(row, '$displayLabels', 'resolvedBy')}
                />
              </Typography.Text>
            ) : null}
          </Space>
        ),
      },
      {
        title: t('invoice.risks.resolvedAt', '处置时间'),
        dataIndex: 'resolvedAt',
        key: 'resolvedAt',
        width: 170,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      {
        title: t('invoice.field.createdAt', '发现时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 170,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        fixed: 'right',
        width: 215,
        render: (_, row) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {
                key: 'trace',
                sort: 0,
                icon: 'BranchesOutlined',
                text: t('invoice.pool.action.trace', '整票溯源'),
                disabled: hasActiveOverlay,
                onClick: () => setTraceInvoiceId(row.invoiceId),
              },
              ...(canManageRisks && row.status !== 'RESOLVED'
                ? [
                    {
                      key: 'resolve',
                      sort: 1,
                      icon: 'CheckCircleOutlined',
                      text:
                        row.status === 'OPEN'
                          ? t('invoice.risks.action.handle', '处理 / 确认')
                          : t('invoice.risks.action.close', '办结关闭'),
                      disabled: busy || hasActiveOverlay,
                      onClick: () => {
                        setResolveFormData({
                          status: row.status === 'OPEN' ? 'ACKNOWLEDGED' : 'RESOLVED',
                          resolutionNote: row.resolutionNote ?? '',
                        });
                        setResolvingRow(structuredClone(row));
                      },
                    },
                  ]
                : []),
            ]}
          />
        ),
      },
    ],
    [busy, canManageRisks, hasActiveOverlay, locale, t],
  );

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        minWidth: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 10,
        overflow: 'hidden',
      }}
    >
      {list.error ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={resolveApiErrorMessage(list.error, t('invoice.risks.loadFailed', '加载发票风险预警失败'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  text: t('table.retry', '重试'),
                  disabled: busy,
                  onClick: list.retry,
                },
              ]}
            />
          }
        />
      ) : null}

      {lastPatrolResult ? (
        <Alert
          style={{flexShrink: 0}}
          type={lastPatrolResult.riskFlaggedCount > 0 || lastPatrolResult.failedCount > 0 ? 'warning' : 'success'}
          showIcon
          closable
          onClose={() => setLastPatrolResult(null)}
          title={lastPatrolResult.summary || t('invoice.patrol.manualRunDone', '立即红冲巡检已执行完成')}
          description={
            <Space wrap size={6}>
              <Tag color="blue">
                {t('invoice.patrol.metric.scanned', '扫描 {count} 张', {
                  count: lastPatrolResult.scannedCount,
                })}
              </Tag>
              <Tag color="green">
                {t('invoice.patrol.metric.verified', '核验正常 {count} 张', {
                  count: lastPatrolResult.verifiedCount,
                })}
              </Tag>
              <Tag color={lastPatrolResult.riskFlaggedCount > 0 ? 'error' : 'default'}>
                {t('invoice.patrol.metric.riskFlagged', '风险标记 {count} 张', {
                  count: lastPatrolResult.riskFlaggedCount,
                })}
              </Tag>
              <Tag color={lastPatrolResult.alertsCreatedCount > 0 ? 'volcano' : 'default'}>
                {t('invoice.patrol.metric.alertsCreated', '新增预警 {count} 条', {
                  count: lastPatrolResult.alertsCreatedCount,
                })}
              </Tag>
              <Tag color={lastPatrolResult.failedCount > 0 ? 'warning' : 'default'}>
                {t('invoice.patrol.metric.failed', '失败 {count} 张', {
                  count: lastPatrolResult.failedCount,
                })}
              </Tag>
            </Space>
          }
        />
      ) : null}

      <DataTable<RiskAlertView>
        {...list.tableProps}
        fitContainer
        defaultOrder="provided"
        selectable={false}
        rowKey="id"
        storageKey="invoice.risks"
        query={enrichedQuery}
        loading={Boolean(list.tableProps.loading) || loadingCaps}
        columns={list.columns(columns)}
        scroll={{x: 1640}}
        refresh={() => {
          if (!busy) void list.refresh();
        }}
        toolbarExtra={
          canManageRisks ? (
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'runPatrolNow',
                  sort: 0,
                  type: 'primary',
                  icon: 'ThunderboltOutlined',
                  text: t('invoice.risks.runPatrolNow', '立即红冲巡检'),
                  loading: runningPatrol,
                  disabled: (busy && !runningPatrol) || hasActiveOverlay,
                  onClick: () => void handleRunPatrolNow(),
                },
              ]}
            />
          ) : undefined
        }
      />

      <ResolveDrawer
        alert={resolvingRow}
        formData={resolveFormData}
        saving={savingResolve}
        onChange={setResolveFormData}
        onSubmit={(values) => void handleConfirmResolve(values)}
        onClose={() => {
          if (!savingResolve) setResolvingRow(null);
        }}
      />

      <TraceabilityDrawer
        open={Boolean(traceInvoiceId) && pageSelected}
        invoiceId={traceInvoiceId}
        onClose={() => setTraceInvoiceId(null)}
      />
    </div>
  );
}

export default function InvoiceRisksPage() {
  const scope = useQueryScope();
  return <InvoiceRisksSession key={JSON.stringify(scope)} />;
}
