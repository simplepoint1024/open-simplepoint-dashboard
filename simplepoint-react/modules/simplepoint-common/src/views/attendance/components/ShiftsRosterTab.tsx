import {App, Card, Space, Tooltip, Typography} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  type MonthlyRosterView,
  type RosterCellView,
  type RosterRowView,
  type ShiftView,
} from '@/api/attendance';
import {
  extractErrorMessage,
  formatMinutesToHours,
  formatRosterCellDisplay,
  getRosterWeekdayInfo,
  periodLockMeta,
  shiftTypeLabel,
} from './status';

type Props = {
  active: boolean;
  month: string;
  reloadNonce: number;
  canManageGroups: boolean;
  shifts: ShiftView[];
  onShiftsLoaded: (shifts: ShiftView[]) => void;
  onNewShift: () => void;
  onEditShift: (shift: ShiftView) => void;
  onDeleteShift: (shift: ShiftView) => void;
  onOpenRosterCell: (row: RosterRowView, cell: RosterCellView) => void;
  onOpenBatchRoster: (yearMonth: string, rows: RosterRowView[]) => void;
};

export default function ShiftsRosterTab({
  active,
  month,
  reloadNonce,
  canManageGroups,
  shifts,
  onShiftsLoaded,
  onNewShift,
  onEditShift,
  onDeleteShift,
  onOpenRosterCell,
  onOpenBatchRoster,
}: Props) {
  const {t} = useI18n();
  const {message} = App.useApp();

  const [roster, setRoster] = useState<MonthlyRosterView | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    setLoading(true);
    Promise.all([
      attendanceApi.shifts(controller.signal),
      attendanceApi.monthlyRoster({month}, controller.signal),
    ])
      .then(([shiftList, rosterData]) => {
        if (controller.signal.aborted) return;
        onShiftsLoaded(shiftList);
        setRoster(rosterData);
      })
      .catch((err: unknown) => {
        if (!controller.signal.aborted) {
          message.error(extractErrorMessage(err, '加载班次与排班表失败'));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [active, month, reloadNonce, message, onShiftsLoaded]);

  const shiftColumns = useMemo<ColumnsType<ShiftView>>(
    () => [
      {
        title: '班次名称',
        dataIndex: 'name',
        width: 170,
        render: (name: string, record: ShiftView) => (
          <span>
            <span
              className="sp-attendance-shift-dot"
              style={{backgroundColor: record.color || '#1677ff'}}
            />
            {name}
          </span>
        ),
      },
      {title: '编码', dataIndex: 'code', width: 120},
      {title: '类型', dataIndex: 'shiftType', width: 110, render: v => shiftTypeLabel(v)},
      {
        title: '上下班时段',
        width: 150,
        render: (_, r) => `${r.startTime} - ${r.endTime}${r.crossDay ? ' (次日)' : ''}`,
      },
      {
        title: '午休 / 标准工时',
        width: 160,
        render: (_, r) => `${r.breakMinutes}m / ${formatMinutesToHours(r.standardWorkMinutes)}`,
      },
      {
        title: '宽限 / 弹性',
        width: 150,
        render: (_, r) => `迟到${r.graceMinutes}m · 弹性${r.flexMinutes}m`,
      },
      {
        title: '状态',
        dataIndex: 'enabled',
        width: 90,
        render: (v: boolean) => (
          <StatusTag label={v ? '启用' : '停用'} tone={v ? 'success' : 'neutral'} />
        ),
      },
      ...(canManageGroups
        ? [
            {
              title: '操作',
              key: 'actions',
              width: 150,
              render: (_: unknown, record: ShiftView) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {key: 'edit', sort: 0, text: '编辑', icon: 'EditOutlined'},
                    {key: 'delete', sort: 1, text: '删除', icon: 'DeleteOutlined', danger: true},
                  ]}
                  onButtonEvents={{
                    edit: () => onEditShift(record),
                    delete: () => onDeleteShift(record),
                  }}
                />
              ),
            },
          ]
        : []),
    ],
    [canManageGroups, onEditShift, onDeleteShift],
  );

  const rosterColumns = useMemo<ColumnsType<RosterRowView>>(() => {
    const baseCols: ColumnsType<RosterRowView> = [
      {
        title: '员工',
        dataIndex: 'userName',
        width: 120,
        fixed: 'left',
        render: (v: string | null | undefined, r: RosterRowView) => v || r.userId,
      },
      {
        title: '部门',
        dataIndex: 'orgName',
        width: 115,
        fixed: 'left',
        render: (v?: string | null) => v || '—',
      },
      {title: '考勤组', dataIndex: 'groupName', width: 120, render: (v?: string | null) => v || '—'},
    ];
    const dates = roster?.dates ?? [];
    const editable = Boolean(canManageGroups && roster?.lockStatus !== 'LOCKED');
    const dayCols: ColumnsType<RosterRowView> = dates.map((dateStr, idx) => {
      const {dayNum, weekday} = getRosterWeekdayInfo(dateStr);
      return {
        title: (
          <div style={{textAlign: 'center', lineHeight: 1.2}}>
            <div>{dayNum}</div>
            <div style={{fontSize: 11, opacity: 0.65}}>周{weekday}</div>
          </div>
        ),
        key: dateStr,
        width: 78,
        align: 'center' as const,
        render: (_: unknown, row: RosterRowView) => {
          const cell = row.days[idx];
          if (!cell) return '—';
          const display = formatRosterCellDisplay(cell, dateStr, editable);
          const openCell = () => {
            if (!editable) return;
            onOpenRosterCell(row, cell);
          };
          return (
            <Tooltip title={display.tooltip}>
              <div
                role={editable ? 'button' : undefined}
                tabIndex={editable ? 0 : undefined}
                className={display.className}
                style={display.style}
                onClick={openCell}
                onKeyDown={e => {
                  if (editable && (e.key === 'Enter' || e.key === ' ')) {
                    e.preventDefault();
                    openCell();
                  }
                }}
              >
                {display.label}
              </div>
            </Tooltip>
          );
        },
      };
    });
    return [...baseCols, ...dayCols];
  }, [roster, canManageGroups, onOpenRosterCell]);

  const rosterLockMeta = periodLockMeta(roster?.lockStatus);

  return (
    <div className="sp-attendance-split">
      <Card
        size="small"
        title="可复用班次模板（支持固定班 / 弹性班 / 跨天夜班）"
        extra={
          canManageGroups && (
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'new-shift',
                  sort: 0,
                  text: t('attendance.action.newShift', '新建班次模板'),
                  icon: 'PlusCircleOutlined',
                  type: 'primary',
                },
              ]}
              onButtonEvents={{
                'new-shift': onNewShift,
              }}
            />
          )
        }
      >
        <DataTable<ShiftView>
          rowKey="id"
          columns={shiftColumns}
          dataSource={shifts}
          loading={loading}
          pagination={false}
          scroll={{x: 980}}
        />
      </Card>

      <Card
        size="small"
        title={
          <Space>
            <span>{month} 月度按天多班排班表</span>
            <StatusTag label={rosterLockMeta.label} tone={rosterLockMeta.tone} />
            {canManageGroups && roster?.lockStatus !== 'LOCKED' && (
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                点击任意单元格可直接切换当日班次或公休
              </Typography.Text>
            )}
          </Space>
        }
        extra={
          canManageGroups && (
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'batch-roster',
                  sort: 0,
                  text: t('attendance.action.batchRoster', '批量排班'),
                  icon: 'CalendarOutlined',
                  type: 'primary',
                  disabled: roster?.lockStatus === 'LOCKED' || !roster?.rows?.length,
                },
              ]}
              onButtonEvents={{
                'batch-roster': () => onOpenBatchRoster(month, roster?.rows ?? []),
              }}
            />
          )
        }
      >
        <DataTable<RosterRowView>
          rowKey="userId"
          columns={rosterColumns}
          dataSource={roster?.rows ?? []}
          loading={loading}
          pagination={{pageSize: DEFAULT_TABLE_PAGE_SIZE, showSizeChanger: true}}
          scroll={{x: 355 + (roster?.dates?.length ?? 31) * 78}}
        />
      </Card>
    </div>
  );
}
