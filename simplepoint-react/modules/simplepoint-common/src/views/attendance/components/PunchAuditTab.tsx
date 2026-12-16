import {App, Space, Switch, Typography} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useEffect, useMemo, useState} from 'react';
import {attendanceApi, type PunchAuditView} from '@/api/attendance';
import {
  extractErrorMessage,
  formatInstant,
  formatPunchLocation,
  monthBounds,
  punchStatusMeta,
} from './status';

type Props = {
  active: boolean;
  month: string;
  reloadNonce: number;
};

export default function PunchAuditTab({active, month, reloadNonce}: Props) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();

  const [outOfRangeOnly, setOutOfRangeOnly] = useState(false);
  const [pager, setPager] = useState({month, page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  const [rows, setRows] = useState<PunchAuditView[]>([]);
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
      .listPunchesAudit(
        {
          startDate,
          endDate,
          outOfRangeOnly,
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
          message.error(
            extractErrorMessage(err, t('attendance.error.loadPunchesFailed', '加载打卡审计流水失败')),
          );
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [active, month, outOfRangeOnly, page, size, reloadNonce, message, t]);

  const columns = useMemo<ColumnsType<PunchAuditView>>(
    () => [
      {title: t('attendance.field.workDate', '考勤日期'), dataIndex: 'workDate', width: 115},
      {
        title: t('attendance.field.employee', '员工'),
        dataIndex: 'userName',
        width: 130,
        render: (v: string | null | undefined, r: PunchAuditView) => v || r.userId,
      },
      {
        title: t('attendance.field.department', '部门'),
        dataIndex: 'orgName',
        width: 130,
        render: (v?: string | null) => v || '—',
      },
      {
        title: t('attendance.field.punchType', '打卡类型'),
        dataIndex: 'punchType',
        width: 100,
        render: v =>
          v === 'CHECK_IN'
            ? t('attendance.punch.checkIn', '上班卡')
            : t('attendance.punch.checkOut', '下班卡'),
      },
      {
        title: t('attendance.field.punchStatus', '打卡状态'),
        dataIndex: 'status',
        width: 120,
        render: v => {
          const m = punchStatusMeta(v);
          return <StatusTag label={m.label} tone={m.tone} />;
        },
      },
      {
        title: t('attendance.field.punchedAt', '打卡时间'),
        dataIndex: 'punchedAt',
        width: 180,
        render: (v?: string | null) => formatInstant(v, locale),
      },
      {
        title: t('attendance.field.location', '围栏 / Wi-Fi / 定位'),
        key: 'loc',
        width: 240,
        ellipsis: true,
        render: (_, r) => formatPunchLocation(r),
      },
      {
        title: t('attendance.field.distance', '围栏距离'),
        dataIndex: 'distanceMeters',
        width: 100,
        render: (v?: number | null) => (v != null ? `${Math.round(v)}m` : '—'),
      },
      {
        title: t('attendance.field.riskFlags', '外勤 / 反作弊'),
        key: 'flags',
        width: 160,
        render: (_, r) => (
          <Space size={4}>
            {r.fieldWork && <StatusTag label={t('attendance.flag.fieldWork', '外勤')} tone="warning" />}
            {r.mockDetected && (
              <StatusTag label={t('attendance.flag.mock', '疑似模拟定位')} tone="error" />
            )}
            {!r.fieldWork && !r.mockDetected && (
              <StatusTag label={t('attendance.flag.clean', '正常校验')} tone="success" />
            )}
          </Space>
        ),
      },
      {
        title: t('attendance.field.deviceId', '设备标识'),
        dataIndex: 'deviceId',
        width: 150,
        ellipsis: true,
        render: (v?: string | null) => v || '—',
      },
    ],
    [locale, t],
  );

  return (
    <div className="sp-attendance-split">
      <div className="sp-attendance-toolbar">
        <div className="sp-attendance-filters">
          <Space size={6}>
            <Switch
              checked={outOfRangeOnly}
              onChange={v => {
                setOutOfRangeOnly(v);
                setPager(prev => ({...prev, month, page: 0}));
              }}
            />
            <Typography.Text>
              {t('attendance.filter.outOfRangeOnly', '仅看外勤 / 超围栏 / 疑似模拟定位')}
            </Typography.Text>
          </Space>
        </div>
      </div>
      <div className="sp-attendance-table-wrap">
        <DataTable<PunchAuditView>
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
          scroll={{x: 1460}}
        />
      </div>
    </div>
  );
}
