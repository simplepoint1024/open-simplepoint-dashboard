import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntApp, Descriptions, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {acknowledgeInfraAlertEvent, INFRA_ALERT_EVENTS_ENDPOINT, type AlertEventRow} from '@/api/infra';
import {
  AlertEventStatusBadge,
  AlertSeverityBadge,
  formatAlertMetricLabel,
  formatAlertMetricValue,
} from './alertHelpers';

export interface AlertEventsDrawerProps {
  open: boolean;
  onClose: () => void;
  t: TranslateFn;
  canManage: boolean;
  evaluating: boolean;
  refreshToken: number;
  formatTime: (value?: string | null) => string;
  onEvaluateNow: () => Promise<void>;
}

export default function AlertEventsDrawer({
  open,
  onClose,
  t,
  canManage,
  evaluating,
  refreshToken,
  formatTime,
  onEvaluateNow,
}: AlertEventsDrawerProps) {
  const {message} = AntApp.useApp();
  const active = usePageActive();
  const selected = usePageSelected();
  const list = useRemoteList<AlertEventRow>(INFRA_ALERT_EVENTS_ENDPOINT, active && open);

  const ackFormRef = useRef<SFormHandle>(null);
  const lastRefreshRef = useRef(refreshToken);
  const [ackTarget, setAckTarget] = useState<AlertEventRow | null>(null);
  const [ackFormData, setAckFormData] = useState<Record<string, unknown>>({});
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState('');

  useEffect(() => {
    if (lastRefreshRef.current === refreshToken) return;
    lastRefreshRef.current = refreshToken;
    if (active && open) {
      void list.refresh();
    }
  }, [active, list, open, refreshToken]);

  const openAcknowledge = useCallback((row: AlertEventRow) => {
    setActionError('');
    setAckFormData({note: ''});
    setAckTarget(row);
  }, []);

  const handleAcknowledge = async (values: Record<string, unknown>) => {
    if (!ackTarget) return;
    setBusy(true);
    setActionError('');
    const note = values.note ? String(values.note).trim() : undefined;
    try {
      await acknowledgeInfraAlertEvent(ackTarget.id, note);
      message.success(t('infra.alert.event.acknowledged', '告警事件已确认'));
      setAckTarget(null);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '确认告警失败')));
    } finally {
      setBusy(false);
    }
  };

  const columns = useMemo<ColumnsType<AlertEventRow>>(
    () =>
      list.columns([
        {title: t('infra.alert.event.ruleCode', '规则编码'), dataIndex: 'ruleCode', key: 'ruleCode', width: 140},
        {title: t('infra.alert.event.ruleName', '规则名称'), dataIndex: 'ruleName', key: 'ruleName', width: 170},
        {
          title: t('infra.alert.event.metricKey', '监控指标'),
          dataIndex: 'metricKey',
          key: 'metricKey',
          width: 165,
          render: (val: string) => <Tag color="blue">{formatAlertMetricLabel(t, val)}</Tag>,
        },
        {
          title: t('infra.alert.event.metricValue', '触发值'),
          dataIndex: 'metricValue',
          key: 'metricValue',
          width: 95,
          render: (val: number, row) => formatAlertMetricValue(row.metricKey, val),
        },
        {
          title: t('infra.alert.event.thresholdValue', '阈值'),
          dataIndex: 'thresholdValue',
          key: 'thresholdValue',
          width: 95,
          render: (val: number, row) => formatAlertMetricValue(row.metricKey, val),
        },
        {
          title: t('infra.alert.event.severity', '告警级别'),
          dataIndex: 'severity',
          key: 'severity',
          width: 135,
          render: (val: string) => <AlertSeverityBadge severity={val} t={t} />,
        },
        {
          title: t('infra.alert.event.status', '事件状态'),
          dataIndex: 'status',
          key: 'status',
          width: 150,
          render: (val: string) => <AlertEventStatusBadge status={val} t={t} />,
        },
        {
          title: t('infra.alert.event.message', '告警详情'),
          dataIndex: 'message',
          key: 'message',
          width: 280,
          ellipsis: true,
        },
        {
          title: t('infra.alert.event.triggeredAt', '触发时间'),
          dataIndex: 'triggeredAt',
          key: 'triggeredAt',
          width: 170,
          render: (val: string) => formatTime(val),
        },
        {
          title: t('infra.alert.event.acknowledgedBy', '确认人'),
          dataIndex: 'acknowledgedBy',
          key: 'acknowledgedBy',
          width: 120,
          render: (val: string | null | undefined) => val || '—',
        },
        {
          title: t('infra.alert.event.acknowledgedAt', '确认时间'),
          dataIndex: 'acknowledgedAt',
          key: 'acknowledgedAt',
          width: 170,
          render: (val: string | null | undefined) => formatTime(val),
        },
        {
          title: t('infra.alert.event.resolvedAt', '恢复时间'),
          dataIndex: 'resolvedAt',
          key: 'resolvedAt',
          width: 170,
          render: (val: string | null | undefined) => formatTime(val),
        },
        {
          title: t('infra.common.actions', '操作'),
          key: 'actions',
          width: 135,
          render: (_, row) => {
            if (!canManage || row.status !== 'FIRING') return '—';
            const btns: TableButtonProps[] = [
              {
                key: 'acknowledge',
                sort: 1,
                icon: 'CheckOutlined',
                text: t('infra.alert.event.action.acknowledge', '确认告警'),
                disabled: !selected || busy,
                onClick: () => openAcknowledge(row),
              },
            ];
            return (
              <TableActions<AlertEventRow>
                appearance="row"
                selectedKeys={[row.id]}
                selectedRows={[row]}
                buttons={btns}
              />
            );
          },
        },
      ]),
    [busy, canManage, formatTime, list, openAcknowledge, selected, t],
  );

  const toolbarButtons = useMemo<TableButtonProps[]>(() => {
    if (!canManage) return [];
    return [
      {
        key: 'evaluate',
        sort: 1,
        icon: 'ThunderboltOutlined',
        text: t('infra.alert.rule.action.evaluate', '立即采集并评估告警'),
        loading: evaluating,
        disabled: !selected || busy || evaluating,
        onClick: () => {
          void onEvaluateNow();
        },
      },
    ];
  }, [busy, canManage, evaluating, onEvaluateNow, selected, t]);

  return (
    <>
      <ResourceDrawer
        open={open && selected}
        placement="right"
        defaultWidth={1120}
        minWidth={600}
        locked={busy || Boolean(ackTarget)}
        title={t('infra.alert.event.drawerTitle', '基础设施告警事件记录')}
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
            <DataTable<AlertEventRow>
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
        open={Boolean(ackTarget) && selected}
        placement="right"
        defaultWidth={540}
        locked={busy}
        title={`${t('infra.alert.event.drawerAcknowledge', '确认处理中告警事件')} · ${ackTarget?.ruleCode ?? ''}`}
        onClose={() => setAckTarget(null)}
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
                onClick: () => setAckTarget(null),
              },
              {
                key: 'submit',
                sort: 2,
                type: 'primary',
                icon: 'CheckOutlined',
                text: t('infra.alert.event.action.acknowledge', '确认告警'),
                loading: busy,
                onClick: () => ackFormRef.current?.submit(),
              },
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        {ackTarget && (
          <Descriptions size="small" column={1} bordered style={{marginBottom: 16}}>
            <Descriptions.Item label={t('infra.alert.event.ruleName', '规则名称')}>
              {`${ackTarget.ruleName} (${ackTarget.ruleCode})`}
            </Descriptions.Item>
            <Descriptions.Item label={t('infra.alert.event.severity', '告警级别')}>
              <AlertSeverityBadge severity={ackTarget.severity} t={t} />
            </Descriptions.Item>
            <Descriptions.Item label={t('infra.alert.event.metricValue', '触发值 / 阈值')}>
              {`${formatAlertMetricValue(ackTarget.metricKey, ackTarget.metricValue)} / ${formatAlertMetricValue(ackTarget.metricKey, ackTarget.thresholdValue)}`}
            </Descriptions.Item>
            <Descriptions.Item label={t('infra.alert.event.message', '告警详情')}>
              {ackTarget.message}
            </Descriptions.Item>
          </Descriptions>
        )}
        <SForm
          ref={ackFormRef}
          hideSubmit
          disabled={busy}
          formData={ackFormData}
          onChange={({formData: next}) => setAckFormData(next as Record<string, unknown>)}
          onSubmit={({formData: values}) => {
            void handleAcknowledge(values as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            properties: {
              note: {
                type: 'string',
                maxLength: 200,
                title: t('infra.alert.event.ackNote', '确认备注（可选）'),
                description: t('infra.alert.event.ackNoteHint', '可记录排查结论或临时处置措施，留空也可直接确认'),
              },
            },
          }}
          uiSchema={{
            note: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
          }}
        />
      </ResourceDrawer>
    </>
  );
}
