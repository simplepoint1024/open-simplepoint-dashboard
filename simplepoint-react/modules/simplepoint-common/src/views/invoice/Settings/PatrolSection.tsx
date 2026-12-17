import type {RJSFSchema} from '@rjsf/utils';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {Alert, App, Card, Descriptions, Space, Spin, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  getPatrolStatusPresentation,
  type InvoicePatrolExecutionResult,
  type InvoicePatrolScheduleView,
  invoiceApi,
  toMoneyString,
} from '@/api/invoice';

interface PatrolFormValues {
  enabled: boolean;
  cronExpression: string;
  zoneId: string;
  lookbackDays: number;
  minAmount: number;
  recheckIntervalDays: number;
  batchSize: number;
}

const PATROL_TIMEZONE_OPTIONS: Array<{const: string; title: string}> = [
  {const: 'Asia/Shanghai', title: 'Asia/Shanghai (UTC+8 中国标准时间)'},
  {const: 'UTC', title: 'UTC (协调世界时)'},
  {const: 'Asia/Hong_Kong', title: 'Asia/Hong_Kong (UTC+8)'},
  {const: 'Asia/Singapore', title: 'Asia/Singapore (UTC+8)'},
  {const: 'Asia/Tokyo', title: 'Asia/Tokyo (UTC+9)'},
  {const: 'Europe/London', title: 'Europe/London'},
  {const: 'America/New_York', title: 'America/New_York'},
];

const PATROL_UI_SCHEMA = {
  enabled: {'ui:widget': 'Switch'},
};

function toPatrolForm(view: InvoicePatrolScheduleView): PatrolFormValues {
  return {
    enabled: view.enabled === true,
    cronExpression: view.cronExpression || '0 0 2 * * ?',
    zoneId: view.zoneId || 'Asia/Shanghai',
    lookbackDays: view.lookbackDays ?? 180,
    minAmount: Number(toMoneyString(view.minAmount ?? 0)),
    recheckIntervalDays: view.recheckIntervalDays ?? 3,
    batchSize: view.batchSize ?? 100,
  };
}

interface PatrolSectionProps {
  canManageSettings: boolean;
  canManageRisks: boolean;
  onBusyChange: (busy: boolean) => void;
}

export default function PatrolSection({canManageSettings, canManageRisks, onBusyChange}: PatrolSectionProps) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const operation = useOperationScope('invoice.settings.patrol');
  const formRef = useRef<SFormHandle>(null);

  const query = useData<InvoicePatrolScheduleView>(
    ['common', 'invoice', 'patrol-schedule'],
    ({signal}) => invoiceApi.getPatrolSchedule(signal),
    {retry: false},
  );

  const [formData, setFormData] = useState<PatrolFormValues>({
    enabled: false,
    cronExpression: '0 0 2 * * ?',
    zoneId: 'Asia/Shanghai',
    lookbackDays: 180,
    minAmount: 1000,
    recheckIntervalDays: 3,
    batchSize: 100,
  });
  const [saving, setSaving] = useState(false);
  const [running, setRunning] = useState(false);
  const [lastResult, setLastResult] = useState<InvoicePatrolExecutionResult | null>(null);

  useEffect(() => {
    if (query.data) {
      setFormData(toPatrolForm(query.data));
    }
  }, [query.data]);

  const busy = saving || running || operation.busy;

  useEffect(() => {
    onBusyChange(busy);
  }, [busy, onBusyChange]);

  const schema = useMemo<RJSFSchema>(() => {
    const currentZone = formData.zoneId?.trim() || 'Asia/Shanghai';
    const zoneOptions = PATROL_TIMEZONE_OPTIONS.some((opt) => opt.const === currentZone)
      ? PATROL_TIMEZONE_OPTIONS
      : [{const: currentZone, title: currentZone}, ...PATROL_TIMEZONE_OPTIONS];

    return {
      type: 'object',
      required: ['cronExpression', 'zoneId', 'lookbackDays', 'minAmount', 'recheckIntervalDays', 'batchSize'],
      properties: {
        enabled: {
          type: 'boolean',
          title: t('invoice.patrol.field.enabled', '启用定时红冲自动巡检（db-scheduler 持久化调度）'),
        },
        cronExpression: {
          type: 'string',
          title: t(
            'invoice.patrol.field.cronExpression',
            'Cron 表达式（支持 6 段秒级或 5 段标准 Cron，如 0 0 2 * * ? / 0 0 */6 * * ?）',
          ),
          maxLength: 120,
        },
        zoneId: {
          type: 'string',
          title: t('invoice.patrol.field.zoneId', '调度时区'),
          oneOf: zoneOptions,
        },
        lookbackDays: {
          type: 'integer',
          title: t('invoice.patrol.field.lookbackDays', '回溯开票天数窗口（默认 180 天）'),
          minimum: 1,
          maximum: 3650,
        },
        minAmount: {
          type: 'number',
          title: t('invoice.patrol.field.minAmount', '巡检最低发票金额门槛（元）'),
          minimum: 0,
        },
        recheckIntervalDays: {
          type: 'integer',
          title: t('invoice.patrol.field.recheckIntervalDays', '距上次查验最小复验间隔（天）'),
          minimum: 0,
          maximum: 365,
        },
        batchSize: {
          type: 'integer',
          title: t('invoice.patrol.field.batchSize', '单批巡检上限（张，默认 100，最高 500）'),
          minimum: 1,
          maximum: 500,
        },
      },
    };
  }, [formData.zoneId, t]);

  const handleSave = useCallback(
    async (values: PatrolFormValues) => {
      if (!canManageSettings) return;
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const updated = await invoiceApi.updatePatrolSchedule(
          {
            enabled: values.enabled === true,
            cronExpression: values.cronExpression.trim(),
            zoneId: values.zoneId?.trim() || 'Asia/Shanghai',
            lookbackDays: Math.max(1, Math.min(3650, Number(values.lookbackDays) || 180)),
            minAmount: toMoneyString(values.minAmount ?? 0),
            recheckIntervalDays: Math.max(0, Math.min(365, Number(values.recheckIntervalDays) || 0)),
            batchSize: Math.max(1, Math.min(500, Number(values.batchSize) || 100)),
          },
          req.signal,
        );
        if (!operation.current(req.signal)) return;
        setFormData(toPatrolForm(updated));
        if (operation.isSelected()) {
          message.success(t('invoice.patrol.saved', '定时红冲巡检计划已保存'));
        }
        await query.refetch();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.patrol.saveFailed', '保存定时红冲巡检计划失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSaving(false);
      }
    },
    [canManageSettings, message, operation, query, t],
  );

  const handleRunNow = useCallback(async () => {
    if (!canManageRisks) return;
    const req = operation.begin();
    if (!req) return;
    setRunning(true);
    try {
      const result = await invoiceApi.runPatrolNow(req.signal);
      if (!operation.current(req.signal)) return;
      setLastResult(result);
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
      await query.refetch();
    } catch (cause) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(cause, t('invoice.patrol.runFailed', '立即执行红冲巡检失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setRunning(false);
    }
  }, [canManageRisks, message, operation, query, t]);

  const applyPresetCron = (cron: string) => {
    if (!canManageSettings || busy) return;
    setFormData((prev) => ({...prev, cronExpression: cron}));
  };

  const patrolPresentation = getPatrolStatusPresentation(query.data?.status ?? 'NOT_CONFIGURED');

  return (
    <Spin spinning={query.isFetching && !query.data}>
      <Space orientation="vertical" size={14} style={{width: '100%', maxWidth: 880}}>
        {query.error ? (
          <Alert
            type="error"
            showIcon
            title={resolveApiErrorMessage(query.error, t('invoice.patrol.loadFailed', '加载定时红冲巡检计划失败'))}
            action={
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retry',
                    sort: 0,
                    text: t('table.retry', '重试'),
                    onClick: () => void query.refetch(),
                  },
                ]}
              />
            }
          />
        ) : null}

        <Card
          size="small"
          title={
            <Space wrap size={8}>
              <Typography.Text strong>{t('invoice.patrol.statusCardTitle', '调度任务实时状态')}</Typography.Text>
              <StatusTag label={patrolPresentation.label} tone={patrolPresentation.tone} />
              {query.data?.status ? <Tag>{query.data.status}</Tag> : null}
            </Space>
          }
          extra={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'refreshPatrol',
                  sort: 0,
                  icon: 'ReloadOutlined',
                  text: t('table.refresh', '刷新'),
                  disabled: query.isFetching || busy,
                  onClick: () => void query.refetch(),
                },
              ]}
            />
          }
        >
          <Descriptions size="small" column={{xs: 1, sm: 2}} bordered>
            <Descriptions.Item label={t('invoice.patrol.nextFireAt', '下次计划执行时间')}>
              {query.data?.nextFireAt ? formatDateTime(query.data.nextFireAt, locale) : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('invoice.patrol.lastFireAt', '最近执行时间')}>
              {query.data?.lastFireAt ? formatDateTime(query.data.lastFireAt, locale) : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('invoice.patrol.lastSummary', '最近执行摘要')} span={2}>
              {query.data?.lastExecutionSummary || t('invoice.patrol.noExecutionYet', '暂无定时执行记录')}
            </Descriptions.Item>
          </Descriptions>
        </Card>

        {lastResult ? (
          <Alert
            type={lastResult.riskFlaggedCount > 0 || lastResult.failedCount > 0 ? 'warning' : 'success'}
            showIcon
            closable
            onClose={() => setLastResult(null)}
            title={lastResult.summary || t('invoice.patrol.manualRunDone', '立即红冲巡检已执行完成')}
            description={
              <Space wrap size={6}>
                <Tag color="blue">
                  {t('invoice.patrol.metric.scanned', '扫描 {count} 张', {
                    count: lastResult.scannedCount,
                  })}
                </Tag>
                <Tag color="green">
                  {t('invoice.patrol.metric.verified', '核验正常 {count} 张', {
                    count: lastResult.verifiedCount,
                  })}
                </Tag>
                <Tag color={lastResult.riskFlaggedCount > 0 ? 'error' : 'default'}>
                  {t('invoice.patrol.metric.riskFlagged', '风险标记 {count} 张', {
                    count: lastResult.riskFlaggedCount,
                  })}
                </Tag>
                <Tag color={lastResult.alertsCreatedCount > 0 ? 'volcano' : 'default'}>
                  {t('invoice.patrol.metric.alertsCreated', '新增预警 {count} 条', {
                    count: lastResult.alertsCreatedCount,
                  })}
                </Tag>
                <Tag color={lastResult.failedCount > 0 ? 'warning' : 'default'}>
                  {t('invoice.patrol.metric.failed', '失败 {count} 张', {
                    count: lastResult.failedCount,
                  })}
                </Tag>
              </Space>
            }
          />
        ) : null}

        <Card
          size="small"
          title={t('invoice.patrol.configCardTitle', '巡检调度策略配置')}
          extra={
            canManageSettings ? (
              <Space wrap size={6}>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {t('invoice.patrol.cronPresetsLabel', '常用周期预设：')}
                </Typography.Text>
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'daily2am',
                      sort: 0,
                      size: 'small',
                      type: formData.cronExpression === '0 0 2 * * ?' ? 'primary' : 'default',
                      text: t('invoice.patrol.preset.daily2am', '每日 02:00 (0 0 2 * * ?)'),
                      disabled: busy,
                      onClick: () => applyPresetCron('0 0 2 * * ?'),
                    },
                    {
                      key: 'every6h',
                      sort: 1,
                      size: 'small',
                      type: formData.cronExpression === '0 0 */6 * * ?' ? 'primary' : 'default',
                      text: t('invoice.patrol.preset.every6h', '每 6 小时 (0 0 */6 * * ?)'),
                      disabled: busy,
                      onClick: () => applyPresetCron('0 0 */6 * * ?'),
                    },
                    {
                      key: 'every12h',
                      sort: 2,
                      size: 'small',
                      type: formData.cronExpression === '0 0 */12 * * ?' ? 'primary' : 'default',
                      text: t('invoice.patrol.preset.every12h', '每 12 小时 (0 0 */12 * * ?)'),
                      disabled: busy,
                      onClick: () => applyPresetCron('0 0 */12 * * ?'),
                    },
                    {
                      key: 'weeklyMon',
                      sort: 3,
                      size: 'small',
                      type: formData.cronExpression === '0 0 3 ? * MON' ? 'primary' : 'default',
                      text: t('invoice.patrol.preset.weeklyMon', '每周一 03:00 (0 0 3 ? * MON)'),
                      disabled: busy,
                      onClick: () => applyPresetCron('0 0 3 ? * MON'),
                    },
                  ]}
                />
              </Space>
            ) : undefined
          }
        >
          <SForm
            ref={formRef}
            hideSubmit
            i18nNamespaces={['invoice', 'common']}
            disabled={!canManageSettings || busy}
            schema={schema}
            uiSchema={PATROL_UI_SCHEMA}
            formData={formData}
            onChange={(event) => setFormData((event.formData ?? formData) as PatrolFormValues)}
            onSubmit={(event) => void handleSave(event.formData as PatrolFormValues)}
          />
          {canManageSettings || canManageRisks ? (
            <div style={{marginTop: 12, display: 'flex', justifyContent: 'flex-end'}}>
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  ...(canManageSettings
                    ? [
                        {
                          key: 'resetPatrol',
                          sort: 0,
                          icon: 'ReloadOutlined',
                          text: t('invoice.patrol.action.reset', '恢复已保存值'),
                          disabled: busy || !query.data,
                          onClick: () => query.data && setFormData(toPatrolForm(query.data)),
                        },
                      ]
                    : []),
                  ...(canManageRisks
                    ? [
                        {
                          key: 'runPatrolNow',
                          sort: 1,
                          icon: 'ThunderboltOutlined',
                          text: t('invoice.patrol.action.runNow', '立即执行一次巡检'),
                          loading: running,
                          disabled: saving || operation.busy,
                          onClick: () => void handleRunNow(),
                        },
                      ]
                    : []),
                  ...(canManageSettings
                    ? [
                        {
                          key: 'savePatrol',
                          sort: 2,
                          type: 'primary' as const,
                          icon: 'SaveOutlined',
                          text: t('invoice.patrol.action.save', '保存巡检计划'),
                          loading: saving,
                          disabled: running || operation.busy,
                          onClick: () => formRef.current?.submit(),
                        },
                      ]
                    : []),
                ]}
              />
            </div>
          ) : null}
        </Card>
      </Space>
    </Spin>
  );
}
