import {App, Space, Tag, Typography} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useEffect, useMemo, useState} from 'react';
import {attendanceApi, type AttendanceGroupView, type SchedulingMode} from '@/api/attendance';
import {extractErrorMessage} from './status';

type Props = {
  active: boolean;
  reloadNonce: number;
  groups: AttendanceGroupView[];
  onGroupsLoaded: (groups: AttendanceGroupView[]) => void;
  onNewGroup: () => void;
  onEditGroup: (group: AttendanceGroupView) => void;
  onDeleteGroup: (group: AttendanceGroupView) => void;
};

export default function AttendanceGroupsTab({
  active,
  reloadNonce,
  groups,
  onGroupsLoaded,
  onNewGroup,
  onEditGroup,
  onDeleteGroup,
}: Props) {
  const {t} = useI18n();
  const {message} = App.useApp();

  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    setLoading(true);
    attendanceApi
      .groups(controller.signal)
      .then(list => {
        if (!controller.signal.aborted) onGroupsLoaded(list);
      })
      .catch((err: unknown) => {
        if (!controller.signal.aborted) {
          message.error(extractErrorMessage(err, '加载考勤组失败'));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [active, reloadNonce, message, onGroupsLoaded]);

  const columns = useMemo<ColumnsType<AttendanceGroupView>>(
    () => [
      {
        title: '考勤组名称',
        dataIndex: 'name',
        width: 190,
        render: (name: string, r: AttendanceGroupView) => (
          <Space size={6}>
            <span>{name}</span>
            {r.defaultGroup && <StatusTag label="默认组" tone="processing" />}
          </Space>
        ),
      },
      {
        title: '排班模式',
        dataIndex: 'schedulingMode',
        width: 120,
        render: (v: SchedulingMode) => (
          <StatusTag
            label={v === 'ROSTER' ? '多班排班制' : '固定班制'}
            tone={v === 'ROSTER' ? 'processing' : 'neutral'}
          />
        ),
      },
      {
        title: '工作日历',
        dataIndex: 'workCalendarCode',
        width: 120,
        render: (v?: string | null) => v || '默认周末',
      },
      {
        title: '班次时间',
        width: 135,
        render: (_, r) => `${r.shiftStartTime} - ${r.shiftEndTime}`,
      },
      {
        title: '打卡围栏 / Wi-Fi',
        width: 160,
        render: (_, r) =>
          `围栏 ${r.geofences?.length ?? 0} 个 · Wi-Fi ${r.wifiWhitelist?.length ?? 0} 个`,
      },
      {
        title: '适用范围',
        width: 155,
        render: (_, r) =>
          `部门 ${r.departmentIds?.length ?? 0} · 人员 ${r.memberUserIds?.length ?? 0}`,
      },
      {
        title: '外勤与反作弊',
        width: 170,
        render: (_, r) => (
          <Space size={4}>
            <Tag>{r.allowFieldWork ? '允许外勤' : '禁止外勤'}</Tag>
            <Tag color={r.rejectMockLocation ? 'blue' : 'default'}>
              {r.rejectMockLocation ? '防作弊' : '宽松'}
            </Tag>
          </Space>
        ),
      },
      {
        title: '操作',
        key: 'actions',
        width: 150,
        render: (_, record) => (
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'edit', sort: 0, text: '编辑', icon: 'EditOutlined'},
              {key: 'delete', sort: 1, text: '删除', icon: 'DeleteOutlined', danger: true},
            ]}
            onButtonEvents={{
              edit: () => onEditGroup(record),
              delete: () => onDeleteGroup(record),
            }}
          />
        ),
      },
    ],
    [onEditGroup, onDeleteGroup],
  );

  return (
    <div className="sp-attendance-split">
      <div className="sp-attendance-toolbar">
        <Typography.Text type="secondary">
          配置部门/人员考勤组、工作日历、电子围栏、企业 Wi-Fi、外勤拍照与模拟定位拦截规则。
        </Typography.Text>
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'new-group',
              sort: 0,
              text: t('attendance.action.newGroup', '新建考勤组'),
              icon: 'PlusCircleOutlined',
              type: 'primary',
            },
          ]}
          onButtonEvents={{
            'new-group': onNewGroup,
          }}
        />
      </div>
      <div className="sp-attendance-table-wrap">
        <DataTable<AttendanceGroupView>
          rowKey="id"
          columns={columns}
          dataSource={groups}
          loading={loading}
          pagination={false}
          scroll={{x: 1180}}
        />
      </div>
    </div>
  );
}
