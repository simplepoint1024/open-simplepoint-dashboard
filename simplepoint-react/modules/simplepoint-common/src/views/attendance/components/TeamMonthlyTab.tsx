import {App, Input, Typography} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  type PeriodLockStatus,
  type TeamMonthlySummaryRow,
  type TeamMonthlySummaryView,
} from '@/api/attendance';
import {extractErrorMessage, formatInstant, periodLockMeta} from './status';

type Props = {
  active: boolean;
  month: string;
  reloadNonce: number;
  canLockPeriod: boolean;
  fallbackLockStatus: PeriodLockStatus;
  busy: boolean;
  onLockPeriod: () => void;
  onOpenUnlockDrawer: (yearMonth: string) => void;
  onExportCsv: (keyword: string, rows: ReadonlyArray<TeamMonthlySummaryRow>) => Promise<void>;
};

export default function TeamMonthlyTab({
  active,
  month,
  reloadNonce,
  canLockPeriod,
  fallbackLockStatus,
  busy,
  onLockPeriod,
  onOpenUnlockDrawer,
  onExportCsv,
}: Props) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();

  const [keyword, setKeyword] = useState('');
  const [teamMonthly, setTeamMonthly] = useState<TeamMonthlySummaryView | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    setLoading(true);
    attendanceApi
      .teamMonthlySummary({month, keyword: keyword.trim() || undefined}, controller.signal)
      .then(data => {
        if (!controller.signal.aborted) setTeamMonthly(data);
      })
      .catch((err: unknown) => {
        if (!controller.signal.aborted) {
          setTeamMonthly(null);
          message.error(extractErrorMessage(err, '加载团队月报失败'));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [active, month, keyword, reloadNonce, message]);

  const columns = useMemo<ColumnsType<TeamMonthlySummaryRow>>(
    () => [
      {
        title: '员工',
        dataIndex: 'userName',
        width: 120,
        fixed: 'left',
        render: (v: string | null | undefined, r: TeamMonthlySummaryRow) => v || r.userId,
      },
      {title: '部门', dataIndex: 'orgName', width: 125, render: (v?: string | null) => v || '—'},
      {title: '考勤组', dataIndex: 'groupName', width: 130, render: (v?: string | null) => v || '—'},
      {title: '应出勤', dataIndex: 'scheduledWorkDays', width: 85},
      {title: '实出勤', dataIndex: 'actualWorkDays', width: 85},
      {title: '正常天数', dataIndex: 'normalDays', width: 90},
      {title: '迟到(次/分)', width: 105, render: (_, r) => `${r.lateCount} / ${r.lateMinutes}m`},
      {
        title: '早退(次/分)',
        width: 105,
        render: (_, r) => `${r.earlyLeaveCount} / ${r.earlyLeaveMinutes}m`,
      },
      {title: '缺卡', dataIndex: 'missingPunchCount', width: 75},
      {title: '旷工', dataIndex: 'absentDays', width: 75},
      {title: '请假(天)', dataIndex: 'leaveDays', width: 85},
      {title: '出差(天)', dataIndex: 'tripDays', width: 85},
      {title: '外勤(次)', dataIndex: 'fieldWorkCount', width: 85},
      {title: '总工时(h)', dataIndex: 'workHours', width: 95},
      {title: '加班(h)', dataIndex: 'overtimeHours', width: 90},
      {
        title: '异常天数',
        dataIndex: 'abnormalDays',
        width: 95,
        render: (v: number) =>
          v > 0 ? (
            <StatusTag label={`${v} 天异常`} tone="warning" />
          ) : (
            <StatusTag label="全勤" tone="success" />
          ),
      },
    ],
    [],
  );

  const lockStatus = teamMonthly?.lock?.status ?? fallbackLockStatus;
  const lockMeta = periodLockMeta(lockStatus);
  const rows = teamMonthly?.rows ?? [];

  return (
    <div className="sp-attendance-split">
      <div className="sp-attendance-toolbar">
        <div className="sp-attendance-filters">
          <Input.Search
            allowClear
            placeholder="按员工姓名 / 部门搜索"
            value={keyword}
            onChange={e => setKeyword(e.target.value)}
            style={{width: 240}}
          />
          <StatusTag label={`${month} · ${lockMeta.label}`} tone={lockMeta.tone} />
          {teamMonthly?.lock?.lockedAt && (
            <Typography.Text type="secondary">
              锁账时间：{formatInstant(teamMonthly.lock.lockedAt, locale)}
            </Typography.Text>
          )}
        </div>
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            ...(canLockPeriod
              ? lockStatus === 'LOCKED'
                ? [
                    {
                      key: 'unlock',
                      sort: 0,
                      text: t('attendance.action.unlockPeriod', '解锁本月考勤'),
                      icon: 'UnlockOutlined',
                      danger: true,
                      disabled: busy,
                    },
                  ]
                : [
                    {
                      key: 'lock',
                      sort: 0,
                      text: t('attendance.action.lockPeriod', '锁定本月考勤'),
                      icon: 'LockOutlined',
                      type: 'primary' as const,
                      disabled: busy,
                    },
                  ]
              : []),
            {
              key: 'export',
              sort: 1,
              text: t('attendance.action.exportCsv', '导出月报 CSV'),
              icon: 'DownloadOutlined',
              disabled: !rows.length,
            },
          ]}
          onButtonEvents={{
            unlock: () => onOpenUnlockDrawer(month),
            lock: onLockPeriod,
            export: () => void onExportCsv(keyword, rows),
          }}
        />
      </div>
      <div className="sp-attendance-table-wrap">
        <DataTable<TeamMonthlySummaryRow>
          rowKey="userId"
          columns={columns}
          dataSource={rows}
          loading={loading}
          pagination={{pageSize: DEFAULT_TABLE_PAGE_SIZE, showSizeChanger: true}}
          scroll={{x: 1620}}
        />
      </div>
    </div>
  );
}
