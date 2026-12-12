import {useEffect} from 'react';
import {Divider, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {get, useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import DataTable from '../DataTable';
import StatusTag, {type StatusTone} from '../StatusTag';
import {formatScheduleSummary, type ScheduleRuleValue} from '../FormComponents/ScheduleRule/model';

type RecordScheduledJob = {
  id: string;
  name: string;
  code: string;
  status: 'ACTIVE' | 'PAUSED' | 'COMPLETED' | 'CANCELLED' | 'CIRCUIT_OPEN';
  schedule: ScheduleRuleValue;
  nextFireAt?: string | null;
  lastFireAt?: string | null;
  lastStatus?: 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'SKIPPED' | 'RETRYING' | null;
};

/** Displays managed Scheduler Center jobs attached to one APP form record in the detail drawer. */
export default function RecordScheduledJobs({baseUrl, recordId}: {baseUrl: string; recordId: string}) {
  const {t, ensure, locale} = useI18n();
  useEffect(() => {void ensure(['app-workbench', 'scheduler']);}, [ensure, locale]);

  const query = useData(
    ['app', 'record-scheduled-jobs', baseUrl, recordId],
    ({signal}) => get<RecordScheduledJob[]>(
      `${baseUrl}/${encodeURIComponent(recordId)}/scheduled-jobs`,
      undefined,
      {signal, notifyOnError: false},
    ),
    {enabled: Boolean(baseUrl && recordId), retry: false},
  );
  const rows = query.data ?? [];
  if (!rows.length) return null;

  const statusTone = (status: RecordScheduledJob['status']): {label: string; tone: StatusTone} => {
    switch (status) {
      case 'ACTIVE': return {label: t('scheduler.status.ACTIVE', '运行中'), tone: 'success'};
      case 'PAUSED': return {label: t('scheduler.status.PAUSED', '已暂停'), tone: 'warning'};
      case 'COMPLETED': return {label: t('scheduler.status.COMPLETED', '已完成'), tone: 'neutral'};
      case 'CANCELLED': return {label: t('scheduler.status.CANCELLED', '已取消'), tone: 'neutral'};
      case 'CIRCUIT_OPEN': return {label: t('scheduler.status.CIRCUIT_OPEN', '熔断保护'), tone: 'error'};
      default: return {label: status, tone: 'neutral'};
    }
  };

  const columns: ColumnsType<RecordScheduledJob> = [
    {key: 'name', dataIndex: 'name', title: t('scheduler.field.name', '任务名称'), width: 200},
    {
      key: 'status', dataIndex: 'status', title: t('scheduler.field.status', '状态'), width: 100,
      render: value => <StatusTag {...statusTone(value)}/>,
    },
    {
      key: 'schedule', dataIndex: 'schedule', title: t('scheduler.field.scheduleRule', '调度规则'), width: 240,
      render: value => formatScheduleSummary(value, iso => formatDateTime(iso, locale)),
    },
    {
      key: 'nextFireAt', dataIndex: 'nextFireAt', title: t('scheduler.field.nextFireAt', '下次执行时间'), width: 170,
      render: value => (value ? formatDateTime(value, locale) : '—'),
    },
    {
      key: 'lastFireAt', dataIndex: 'lastFireAt', title: t('scheduler.field.lastFireAt', '上次执行时间'), width: 170,
      render: value => (value ? formatDateTime(value, locale) : '—'),
    },
  ];

  return (
    <div style={{marginTop: 16}}>
      <Divider style={{margin: '12px 0'}}/>
      <Typography.Title level={5} style={{marginBottom: 8}}>
        {t('app.runtime.record.scheduledJobs', '关联定时任务')}
      </Typography.Title>
      <div style={{height: 220}}>
        <DataTable<RecordScheduledJob>
          rowKey="id"
          fitContainer
          pagination={false}
          settings={false}
          cards={false}
          selectable={false}
          defaultOrder="provided"
          storageKey="app.record.scheduledJobs"
          loading={query.isFetching}
          dataSource={rows}
          columns={columns}
          scroll={{x: 880}}
          refresh={() => void query.refetch()}
        />
      </div>
    </div>
  );
}
