import {App, Card, Descriptions, Space, Spin, Statistic, Tag, Typography} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  type DailyLedgerView,
  type MonthlySummaryView,
  type PeriodLockStatus,
  type PunchType,
  type TodayAttendanceView,
} from '@/api/attendance';
import {
  dailyStatusMeta,
  dayTypeLabel,
  extractErrorMessage,
  formatEffectiveShiftSummary,
  formatInstant,
  formatMinutesToHours,
  periodLockMeta,
  punchStatusMeta,
} from './status';

type Props = {
  active: boolean;
  month: string;
  reloadNonce: number;
  busy: boolean;
  onWebPunch: (punchType: PunchType, today: TodayAttendanceView | null) => Promise<void>;
  onPeriodLockStatusChange?: (status: PeriodLockStatus) => void;
};

export default function MyAttendanceTab({
  active,
  month,
  reloadNonce,
  busy,
  onWebPunch,
  onPeriodLockStatusChange,
}: Props) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();

  const [today, setToday] = useState<TodayAttendanceView | null>(null);
  const [myMonthly, setMyMonthly] = useState<MonthlySummaryView | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    setLoading(true);
    Promise.all([
      attendanceApi.today(controller.signal),
      attendanceApi.monthly(month, controller.signal),
    ])
      .then(([todayData, monthlyData]) => {
        if (controller.signal.aborted) return;
        setToday(todayData);
        setMyMonthly(monthlyData);
        onPeriodLockStatusChange?.(monthlyData.periodLockStatus);
      })
      .catch((err: unknown) => {
        if (!controller.signal.aborted) {
          message.error(extractErrorMessage(err, '加载个人考勤失败'));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [active, month, reloadNonce, message, onPeriodLockStatusChange]);

  const columns = useMemo<ColumnsType<DailyLedgerView>>(
    () => [
      {title: '日期', dataIndex: 'workDate', width: 115},
      {title: '班次', dataIndex: 'shiftName', width: 130, render: (v?: string | null) => v || '—'},
      {title: '日类型', dataIndex: 'dayType', width: 100, render: v => dayTypeLabel(v)},
      {
        title: '出勤状态',
        dataIndex: 'status',
        width: 115,
        render: v => {
          const meta = dailyStatusMeta(v);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: '上班打卡',
        dataIndex: 'checkInAt',
        width: 170,
        render: (v?: string | null) => formatInstant(v, locale),
      },
      {
        title: '下班打卡',
        dataIndex: 'checkOutAt',
        width: 170,
        render: (v?: string | null) => formatInstant(v, locale),
      },
      {
        title: '实出工时',
        dataIndex: 'workMinutes',
        width: 95,
        render: (v?: number | null) => formatMinutesToHours(v),
      },
      {title: '迟到(分)', dataIndex: 'lateMinutes', width: 85},
      {
        title: '加班(h)',
        dataIndex: 'overtimeMinutes',
        width: 85,
        render: (v?: number | null) => formatMinutesToHours(v),
      },
      {title: '请假(天)', dataIndex: 'leaveDays', width: 85},
      {
        title: '说明',
        dataIndex: 'summaryNote',
        ellipsis: true,
        render: (v?: string | null) => v || '—',
      },
    ],
    [locale],
  );

  const lockMeta = periodLockMeta(myMonthly?.periodLockStatus);

  return (
    <Spin spinning={loading}>
      <div className="sp-attendance-split">
        <Card size="small" className="sp-attendance-card">
          <div className="sp-attendance-toolbar">
            <Space wrap size={12}>
              <Typography.Text strong>
                今日：{today?.workDate ?? '—'} ({dayTypeLabel(today?.dayType)})
              </Typography.Text>
              <Tag color="blue">考勤组：{today?.group?.name ?? '未分配'}</Tag>
              <Tag color="cyan">班次：{formatEffectiveShiftSummary(today)}</Tag>
              {today?.dailySummary && (
                <StatusTag
                  label={dailyStatusMeta(today.dailySummary.status).label}
                  tone={dailyStatusMeta(today.dailySummary.status).tone}
                />
              )}
            </Space>
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'check-in',
                  sort: 0,
                  text: t('attendance.action.checkIn', '上班打卡'),
                  icon: 'LoginOutlined',
                  type: 'primary',
                  disabled: busy || myMonthly?.periodLockStatus === 'LOCKED',
                },
                {
                  key: 'check-out',
                  sort: 1,
                  text: t('attendance.action.checkOut', '下班打卡'),
                  icon: 'LogoutOutlined',
                  disabled: busy || myMonthly?.periodLockStatus === 'LOCKED',
                },
              ]}
              onButtonEvents={{
                'check-in': () => void onWebPunch('CHECK_IN', today),
                'check-out': () => void onWebPunch('CHECK_OUT', today),
              }}
            />
          </div>
          <Descriptions size="small" column={3} style={{marginTop: 12}}>
            <Descriptions.Item label="上班打卡时间">
              {today?.checkIn ? (
                <Space size={6}>
                  <span>{formatInstant(today.checkIn.punchedAt, locale)}</span>
                  <StatusTag
                    label={punchStatusMeta(today.checkIn.status).label}
                    tone={punchStatusMeta(today.checkIn.status).tone}
                  />
                </Space>
              ) : (
                '尚未打卡'
              )}
            </Descriptions.Item>
            <Descriptions.Item label="下班打卡时间">
              {today?.checkOut ? (
                <Space size={6}>
                  <span>{formatInstant(today.checkOut.punchedAt, locale)}</span>
                  <StatusTag
                    label={punchStatusMeta(today.checkOut.status).label}
                    tone={punchStatusMeta(today.checkOut.status).tone}
                  />
                </Space>
              ) : (
                '尚未打卡'
              )}
            </Descriptions.Item>
            <Descriptions.Item label="本月考勤锁账">
              <StatusTag label={lockMeta.label} tone={lockMeta.tone} />
            </Descriptions.Item>
          </Descriptions>
        </Card>

        <div className="sp-attendance-cards">
          <Card size="small" className="sp-attendance-card">
            <Statistic title={`${month} 打卡天数`} value={myMonthly?.punchedDays ?? 0} suffix="天" />
          </Card>
          <Card size="small" className="sp-attendance-card">
            <Statistic title="正常打卡" value={myMonthly?.normalCount ?? 0} suffix="次" />
          </Card>
          <Card size="small" className="sp-attendance-card">
            <Statistic title="迟到" value={myMonthly?.lateCount ?? 0} suffix="次" />
          </Card>
          <Card size="small" className="sp-attendance-card">
            <Statistic title="早退" value={myMonthly?.earlyLeaveCount ?? 0} suffix="次" />
          </Card>
          <Card size="small" className="sp-attendance-card">
            <Statistic title="外勤打卡" value={myMonthly?.fieldWorkCount ?? 0} suffix="次" />
          </Card>
        </div>

        <div className="sp-attendance-table-wrap">
          <DataTable<DailyLedgerView>
            rowKey="id"
            columns={columns}
            dataSource={myMonthly?.dailyLedgers ?? []}
            loading={loading}
            pagination={false}
            scroll={{x: 1180}}
          />
        </div>
      </div>
    </Spin>
  );
}
