import {App, Segmented, Space, Switch, Typography} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useEffect, useMemo, useState} from 'react';
import {attendanceApi, type DailyLedgerView, type DailyStatus} from '@/api/attendance';
import {
  dailyStatusMeta,
  extractErrorMessage,
  formatInstant,
  formatMinutesToHours,
  monthBounds,
} from './status';

type Props = {
  active: boolean;
  month: string;
  reloadNonce: number;
  canManageGroups: boolean;
  busy: boolean;
  onRecalculate: () => Promise<void>;
  onOpenAdjustment: () => void;
  onDispatchReminders: () => Promise<void>;
};

const DAILY_STATUS_OPTIONS: Array<{label: string; value: 'ALL' | DailyStatus}> = [
  {label: '全部', value: 'ALL'},
  {label: '正常', value: 'NORMAL'},
  {label: '迟到', value: 'LATE'},
  {label: '缺卡', value: 'MISSING_OUT'},
  {label: '请假', value: 'LEAVE'},
  {label: '出差', value: 'BUSINESS_TRIP'},
  {label: '加班', value: 'OVERTIME'},
  {label: '旷工', value: 'ABSENT'},
];

export default function DailyLedgerTab({
  active,
  month,
  reloadNonce,
  canManageGroups,
  busy,
  onRecalculate,
  onOpenAdjustment,
  onDispatchReminders,
}: Props) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();

  const [statusFilter, setStatusFilter] = useState<'ALL' | DailyStatus>('ALL');
  const [abnormalOnly, setAbnormalOnly] = useState(false);
  const [pager, setPager] = useState({month, page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  const [rows, setRows] = useState<DailyLedgerView[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);

  const page = pager.month === month ? pager.page : 0;
  const size = pager.size;

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    const {startDate, endDate} = monthBounds(month);
    setLoading(true);
    attendanceApi
      .listDaily(
        {
          startDate,
          endDate,
          status: statusFilter === 'ALL' ? undefined : statusFilter,
          abnormalOnly,
          page,
          size,
        },
        controller.signal,
      )
      .then(pageData => {
        if (controller.signal.aborted) return;
        setRows(pageData.content ?? []);
        setTotal(pageData.totalElements ?? 0);
      })
      .catch((err: unknown) => {
        if (!controller.signal.aborted) {
          setRows([]);
          setTotal(0);
          message.error(extractErrorMessage(err, '加载每日明细台账失败'));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [active, month, statusFilter, abnormalOnly, page, size, reloadNonce, message]);

  const columns = useMemo<ColumnsType<DailyLedgerView>>(
    () => [
      {title: '日期', dataIndex: 'workDate', width: 110, fixed: 'left'},
      {
        title: '员工',
        dataIndex: 'userName',
        width: 120,
        fixed: 'left',
        render: (v: string | null | undefined, r: DailyLedgerView) => v || r.userId,
      },
      {title: '部门', dataIndex: 'orgName', width: 120, render: (v?: string | null) => v || '—'},
      {title: '考勤组', dataIndex: 'groupName', width: 130, render: (v?: string | null) => v || '—'},
      {title: '班次', dataIndex: 'shiftName', width: 125, render: (v?: string | null) => v || '—'},
      {
        title: '状态',
        dataIndex: 'status',
        width: 110,
        render: v => {
          const meta = dailyStatusMeta(v);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: '上班打卡',
        dataIndex: 'checkInAt',
        width: 165,
        render: (v?: string | null) => formatInstant(v, locale),
      },
      {
        title: '下班打卡',
        dataIndex: 'checkOutAt',
        width: 165,
        render: (v?: string | null) => formatInstant(v, locale),
      },
      {title: '迟到(分)', dataIndex: 'lateMinutes', width: 85},
      {title: '早退(分)', dataIndex: 'earlyLeaveMinutes', width: 85},
      {
        title: '工时',
        dataIndex: 'workMinutes',
        width: 85,
        render: (v?: number | null) => formatMinutesToHours(v),
      },
      {
        title: '加班',
        dataIndex: 'overtimeMinutes',
        width: 85,
        render: (v?: number | null) => formatMinutesToHours(v),
      },
      {title: '请假(天)', dataIndex: 'leaveDays', width: 85},
      {title: '出差(天)', dataIndex: 'tripDays', width: 85},
      {
        title: '备注',
        dataIndex: 'summaryNote',
        width: 180,
        ellipsis: true,
        render: (v?: string | null) => v || '—',
      },
    ],
    [locale],
  );

  return (
    <div className="sp-attendance-split">
      <div className="sp-attendance-toolbar">
        <div className="sp-attendance-filters">
          <Segmented
            value={statusFilter}
            onChange={v => {
              setStatusFilter(v as 'ALL' | DailyStatus);
              setPager(prev => ({...prev, month, page: 0}));
            }}
            options={DAILY_STATUS_OPTIONS}
          />
          <Space size={6}>
            <Switch
              checked={abnormalOnly}
              onChange={v => {
                setAbnormalOnly(v);
                setPager(prev => ({...prev, month, page: 0}));
              }}
            />
            <Typography.Text>仅看异常</Typography.Text>
          </Space>
        </div>
        {canManageGroups && (
          <TableActions
            appearance="toolbar"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'recalc',
                sort: 0,
                text: t('attendance.action.recalculate', '重算每日台账'),
                icon: 'SyncOutlined',
                type: 'primary',
                disabled: busy,
              },
              {
                key: 'adj',
                sort: 1,
                text: '登记调整',
                icon: 'PlusCircleOutlined',
                disabled: busy,
              },
              {
                key: 'remind',
                sort: 2,
                text: t('attendance.action.dispatchReminders', '发送缺卡提醒'),
                icon: 'BellOutlined',
                disabled: busy,
              },
            ]}
            onButtonEvents={{
              recalc: () => void onRecalculate(),
              adj: onOpenAdjustment,
              remind: () => void onDispatchReminders(),
            }}
          />
        )}
      </div>
      <div className="sp-attendance-table-wrap">
        <DataTable<DailyLedgerView>
          rowKey="id"
          columns={columns}
          dataSource={rows}
          loading={loading}
          pagination={{
            current: page + 1,
            pageSize: size,
            total,
            showSizeChanger: true,
            onChange: (nextPage, nextSize) => {
              setPager({month, page: nextPage - 1, size: nextSize});
            },
          }}
          scroll={{x: 1580}}
        />
      </div>
    </div>
  );
}
