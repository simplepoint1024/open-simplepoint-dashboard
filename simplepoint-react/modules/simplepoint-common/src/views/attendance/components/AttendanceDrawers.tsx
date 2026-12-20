import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert} from 'antd';
import {useEffect, useMemo, useRef, useState} from 'react';
import type {
  AdjustmentInput,
  AttendanceGroupInput,
  AttendanceGroupView,
  BatchRosterCommand,
  RosterCellView,
  RosterRowView,
  ShiftInput,
  ShiftView,
} from '@/api/attendance';
import {
  ALL_USERS_SCOPE,
  REST_SHIFT_SENTINEL,
  buildAdjustmentInput,
  buildBatchRosterCommand,
  buildGroupInput,
  buildRosterCellCommand,
  buildShiftInput,
} from './model';

export type AttendanceDrawerMode =
  | {kind: 'shift'; editing: ShiftView | null}
  | {kind: 'group'; editing: AttendanceGroupView | null}
  | {kind: 'rosterCell'; row: RosterRowView; cell: RosterCellView}
  | {kind: 'batchRoster'; yearMonth: string; rows: RosterRowView[]}
  | {kind: 'unlock'; yearMonth: string}
  | {kind: 'adjustment'; defaultUserId?: string; defaultDate?: string}
  | null;

type Props = {
  mode: AttendanceDrawerMode;
  shifts?: ShiftView[];
  groups?: AttendanceGroupView[];
  submitting: boolean;
  onClose: () => void;
  onSaveShift?: (input: ShiftInput) => Promise<void>;
  onSaveGroup?: (input: AttendanceGroupInput) => Promise<void>;
  onSaveRosters?: (command: BatchRosterCommand) => Promise<void>;
  onUnlockPeriod?: (yearMonth: string, reason: string) => Promise<void>;
  onApplyAdjustment?: (input: AdjustmentInput) => Promise<void>;
};

const EMPTY_SHIFTS: ShiftView[] = [];
const EMPTY_GROUPS: AttendanceGroupView[] = [];

export default function AttendanceDrawers({
  mode,
  shifts = EMPTY_SHIFTS,
  groups = EMPTY_GROUPS,
  submitting,
  onClose,
  onSaveShift,
  onSaveGroup,
  onSaveRosters,
  onUnlockPeriod,
  onApplyAdjustment,
}: Props) {
  const {t} = useI18n();
  const selected = usePageSelected();
  const formRef = useRef<SFormHandle>(null);

  const [todayDate, setTodayDate] = useState(() => new Date().toISOString().slice(0, 10));
  useEffect(() => {
    if (mode?.kind === 'adjustment') {
      const current = new Date().toISOString().slice(0, 10);
      setTodayDate(prev => (prev === current ? prev : current));
    }
  }, [mode]);

  const shiftOneOf = useMemo(
    () => [
      {const: REST_SHIFT_SENTINEL, title: '公休（不排班）'},
      ...shifts.map(s => ({
        const: s.id,
        title: `${s.name} (${s.startTime}-${s.endTime}${s.crossDay ? '+1d' : ''})`,
      })),
    ],
    [shifts],
  );

  const title = useMemo(() => {
    if (!mode) return '';
    switch (mode.kind) {
      case 'shift':
        return mode.editing
          ? `${t('attendance.action.editShift', '编辑班次')} · ${mode.editing.name}`
          : t('attendance.action.newShift', '新建班次模板');
      case 'group':
        return mode.editing
          ? `${t('attendance.action.editGroup', '编辑考勤组')} · ${mode.editing.name}`
          : t('attendance.action.newGroup', '新建考勤组');
      case 'rosterCell':
        return `调整排班 · ${mode.row.userName || t('common.referenceUnavailable', '名称不可用')} · ${mode.cell.workDate}`;
      case 'batchRoster':
        return `${t('attendance.action.batchRoster', '批量排班')} · ${mode.yearMonth}`;
      case 'unlock':
        return `${t('attendance.action.unlockPeriod', '解锁本月考勤')} · ${mode.yearMonth}`;
      case 'adjustment':
        return '手动登记考勤调整（补卡 / 请假 / 加班 / 出差）';
    }
  }, [mode, t]);

  const schema = useMemo((): RJSFSchema | null => {
    if (!mode) return null;
    if (mode.kind === 'shift') {
      return {
        type: 'object',
        required: ['code', 'name', 'shiftType', 'startTime', 'endTime'],
        properties: {
          code: {type: 'string', title: '班次编码', maxLength: 32},
          name: {type: 'string', title: '班次名称', maxLength: 80},
          shiftType: {
            type: 'string',
            title: '班次类型',
            default: 'FIXED',
            oneOf: [
              {const: 'FIXED', title: '固定班次'},
              {const: 'FLEXIBLE', title: '弹性班次'},
              {const: 'OVERNIGHT', title: '跨天夜班'},
            ],
          },
          startTime: {type: 'string', title: '上班时间 (HH:mm)', default: '09:00'},
          endTime: {type: 'string', title: '下班时间 (HH:mm)', default: '18:00'},
          crossDay: {type: 'boolean', title: '跨天班次（次日下班）', default: false},
          breakStartTime: {type: 'string', title: '午休开始 (HH:mm)', default: '12:00'},
          breakEndTime: {type: 'string', title: '午休结束 (HH:mm)', default: '13:00'},
          breakMinutes: {
            type: 'integer',
            title: '休息时长（分钟）',
            default: 60,
            minimum: 0,
            maximum: 480,
          },
          standardWorkMinutes: {
            type: 'integer',
            title: '标准工时（分钟）',
            default: 480,
            minimum: 60,
            maximum: 1440,
          },
          graceMinutes: {
            type: 'integer',
            title: '迟到宽限（分钟）',
            default: 5,
            minimum: 0,
            maximum: 180,
          },
          earlyGraceMinutes: {
            type: 'integer',
            title: '早退宽限（分钟）',
            default: 0,
            minimum: 0,
            maximum: 180,
          },
          flexMinutes: {
            type: 'integer',
            title: '弹性浮动（分钟）',
            default: 0,
            minimum: 0,
            maximum: 240,
          },
          color: {type: 'string', title: '排班颜色（Hex）', default: '#1677ff'},
          enabled: {type: 'boolean', title: '启用状态', default: true},
        },
      };
    }

    if (mode.kind === 'group') {
      const defaultShiftOptions = [
        {const: '', title: '无（使用考勤组默认上下班时间）'},
        ...shifts.map(s => ({const: s.id, title: `${s.name} (${s.startTime}-${s.endTime})`})),
      ];
      return {
        type: 'object',
        required: ['name', 'schedulingMode'],
        properties: {
          name: {type: 'string', title: '考勤组名称', maxLength: 100},
          schedulingMode: {
            type: 'string',
            title: '排班模式',
            default: 'FIXED',
            oneOf: [
              {const: 'FIXED', title: '固定班制（按工作日历）'},
              {const: 'ROSTER', title: '排班制（多班+按天排班表）'},
            ],
          },
          defaultShiftId: {
            type: 'string',
            title: '默认班次模板',
            oneOf: defaultShiftOptions,
          },
          workCalendarCode: {type: 'string', title: '关联工作日历编码', default: 'CN_DEFAULT'},
          timeZone: {type: 'string', title: '考勤时区', default: 'Asia/Shanghai'},
          shiftStartTime: {type: 'string', title: '兜底上班时间 (HH:mm)', default: '09:00'},
          shiftEndTime: {type: 'string', title: '兜底下班时间 (HH:mm)', default: '18:00'},
          graceMinutes: {
            type: 'integer',
            title: '迟到宽限（分钟）',
            default: 5,
            minimum: 0,
            maximum: 120,
          },
          defaultGroup: {
            type: 'boolean',
            title: '设为租户默认考勤组（新入职自动加入）',
            default: false,
          },
          allowFieldWork: {type: 'boolean', title: '允许外勤打卡', default: true},
          requireFieldWorkPhoto: {type: 'boolean', title: '外勤强制拍照', default: false},
          rejectMockLocation: {type: 'boolean', title: '拒绝模拟定位/反作弊', default: true},
          siteName: {type: 'string', title: '主办公电子围栏名称', default: '总部办公区'},
          siteLatitude: {type: 'number', title: '围栏纬度', default: 39.908823},
          siteLongitude: {type: 'number', title: '围栏经度', default: 116.39747},
          siteRadiusMeters: {
            type: 'integer',
            title: '围栏半径（米）',
            default: 300,
            minimum: 50,
            maximum: 1000,
          },
          wifiSsid: {type: 'string', title: '企业 Wi-Fi 名称（可选）'},
          wifiBssidHash: {type: 'string', title: 'Wi-Fi BSSID SHA-256 哈希（可选）'},
          departmentIds: {
            type: 'array',
            title: '适用部门（可选）',
            items: {type: 'string'},
          },
          memberUserIds: {
            type: 'array',
            title: '指定成员（可选）',
            items: {type: 'string'},
          },
          reminderBeforeMinutes: {
            type: 'integer',
            title: '班前提醒（分钟）',
            default: 10,
            minimum: 0,
            maximum: 120,
          },
          reminderAfterMinutes: {
            type: 'integer',
            title: '缺卡催促（分钟）',
            default: 15,
            minimum: 0,
            maximum: 180,
          },
        },
      };
    }

    if (mode.kind === 'rosterCell') {
      return {
        type: 'object',
        required: ['shiftSelection'],
        properties: {
          shiftSelection: {
            type: 'string',
            title: '当日班次',
            oneOf: shiftOneOf,
          },
          remark: {type: 'string', title: '排班备注', maxLength: 200},
        },
      };
    }

    if (mode.kind === 'batchRoster') {
      return {
        type: 'object',
        required: ['targetUserScope', 'startDate', 'endDate', 'shiftSelection'],
        properties: {
          targetUserScope: {
            type: 'string',
            title: '排班对象',
            default: ALL_USERS_SCOPE,
            oneOf: [
              {const: ALL_USERS_SCOPE, title: `当前视图全部人员 (${mode.rows.length} 人)`},
              ...mode.rows.map(r => ({
                const: r.userId,
                title: `${r.userName || t('common.referenceUnavailable', '名称不可用')}${r.orgName ? ` (${r.orgName})` : ''}`,
              })),
            ],
          },
          startDate: {type: 'string', title: '开始日期 (YYYY-MM-DD)'},
          endDate: {type: 'string', title: '结束日期 (YYYY-MM-DD)'},
          shiftSelection: {
            type: 'string',
            title: '指定班次或公休',
            oneOf: shiftOneOf,
          },
          groupId: {
            type: 'string',
            title: '归属考勤组（可选）',
            oneOf: [
              {const: '', title: '自动匹配员工所属考勤组'},
              ...groups.map(g => ({const: g.id, title: g.name})),
            ],
          },
          remark: {type: 'string', title: '批量排班备注', maxLength: 200},
        },
      };
    }

    if (mode.kind === 'unlock') {
      return {
        type: 'object',
        required: ['reason'],
        properties: {
          reason: {
            type: 'string',
            title: '解锁审计原因（必填）',
            minLength: 2,
            maxLength: 200,
          },
        },
      };
    }

    return {
      type: 'object',
      required: ['userId', 'adjustmentType', 'startDate'],
      properties: {
        userId: {type: 'string', title: '员工'},
        adjustmentType: {
          type: 'string',
          title: '调整类型',
          default: 'MAKEUP_IN',
          oneOf: [
            {const: 'MAKEUP_IN', title: '上班补卡'},
            {const: 'MAKEUP_OUT', title: '下班补卡'},
            {const: 'LEAVE', title: '请假'},
            {const: 'OVERTIME', title: '加班'},
            {const: 'BUSINESS_TRIP', title: '出差'},
            {const: 'FIELD_WORK', title: '外勤'},
          ],
        },
        startDate: {type: 'string', title: '开始日期 (YYYY-MM-DD)'},
        endDate: {type: 'string', title: '结束日期 (YYYY-MM-DD，单日可留空)'},
        effectiveTime: {type: 'string', title: '补卡时间 (HH:mm，补卡类型填写)'},
        durationDays: {type: 'number', title: '请假/出差天数（可选）'},
        durationHours: {type: 'number', title: '加班时长（小时，可选）'},
        leaveType: {
          type: 'string',
          title: '假别类型（请假时选择）',
          oneOf: [
            {const: 'ANNUAL', title: '年假'},
            {const: 'SICK', title: '病假'},
            {const: 'PERSONAL', title: '事假'},
            {const: 'COMP_OFF', title: '调休假'},
            {const: 'MARRIAGE', title: '婚假'},
            {const: 'MATERNITY', title: '产假'},
            {const: 'PATERNITY', title: '陪产假'},
            {const: 'BEREAVEMENT', title: '丧假'},
            {const: 'OTHER', title: '其他假别'},
          ],
        },
        remark: {type: 'string', title: '说明备注', maxLength: 200},
      },
    };
  }, [mode, shifts, groups, shiftOneOf]);

  const initialFormData = useMemo((): Record<string, unknown> | undefined => {
    if (!mode) return undefined;
    if (mode.kind === 'shift') {
      if (!mode.editing) {
        return {
          shiftType: 'FIXED',
          startTime: '09:00',
          endTime: '18:00',
          crossDay: false,
          breakStartTime: '12:00',
          breakEndTime: '13:00',
          breakMinutes: 60,
          standardWorkMinutes: 480,
          graceMinutes: 5,
          earlyGraceMinutes: 0,
          flexMinutes: 0,
          color: '#1677ff',
          enabled: true,
        };
      }
      return {...mode.editing};
    }
    if (mode.kind === 'group') {
      if (!mode.editing) {
        return {
          schedulingMode: 'FIXED',
          defaultShiftId: shifts[0]?.id ?? '',
          workCalendarCode: 'CN_DEFAULT',
          timeZone: 'Asia/Shanghai',
          shiftStartTime: '09:00',
          shiftEndTime: '18:00',
          graceMinutes: 5,
          defaultGroup: false,
          allowFieldWork: true,
          requireFieldWorkPhoto: false,
          rejectMockLocation: true,
          siteName: '总部办公区',
          siteLatitude: 39.908823,
          siteLongitude: 116.39747,
          siteRadiusMeters: 300,
          reminderBeforeMinutes: 10,
          reminderAfterMinutes: 15,
        };
      }
      const g = mode.editing;
      const firstSite = g.geofences?.[0];
      const firstWifi = g.wifiWhitelist?.[0];
      return {
        name: g.name,
        schedulingMode: g.schedulingMode ?? 'FIXED',
        defaultShiftId: g.defaultShiftId ?? '',
        workCalendarCode: g.workCalendarCode ?? 'CN_DEFAULT',
        timeZone: g.timeZone ?? 'Asia/Shanghai',
        shiftStartTime: g.shiftStartTime ?? '09:00',
        shiftEndTime: g.shiftEndTime ?? '18:00',
        graceMinutes: g.graceMinutes ?? 5,
        defaultGroup: Boolean(g.defaultGroup),
        allowFieldWork: Boolean(g.allowFieldWork),
        requireFieldWorkPhoto: Boolean(g.requireFieldWorkPhoto),
        rejectMockLocation: Boolean(g.rejectMockLocation),
        siteName: firstSite?.name ?? '',
        siteLatitude: firstSite?.latitude ?? undefined,
        siteLongitude: firstSite?.longitude ?? undefined,
        siteRadiusMeters: firstSite?.radiusMeters ?? 300,
        wifiSsid: firstWifi?.ssid ?? '',
        wifiBssidHash: firstWifi?.bssidHash ?? '',
        departmentIds: g.departmentIds ?? [],
        memberUserIds: g.memberUserIds ?? [],
        reminderBeforeMinutes: g.reminderBeforeMinutes ?? 10,
        reminderAfterMinutes: g.reminderAfterMinutes ?? 15,
      };
    }
    if (mode.kind === 'rosterCell') {
      return {
        shiftSelection: mode.cell.restDay
          ? REST_SHIFT_SENTINEL
          : mode.cell.shiftId || REST_SHIFT_SENTINEL,
        remark: mode.cell.remark ?? '',
      };
    }
    if (mode.kind === 'batchRoster') {
      return {
        targetUserScope: ALL_USERS_SCOPE,
        startDate: `${mode.yearMonth}-01`,
        endDate: `${mode.yearMonth}-07`,
        shiftSelection: shifts[0]?.id ?? REST_SHIFT_SENTINEL,
        groupId: '',
        remark: '',
      };
    }
    if (mode.kind === 'unlock') {
      return {reason: ''};
    }
    return {
      userId: mode.defaultUserId ?? '',
      adjustmentType: 'MAKEUP_IN',
      startDate: mode.defaultDate ?? todayDate,
      effectiveTime: '09:00',
    };
  }, [mode, shifts, todayDate]);

  const drawerKey = useMemo(() => {
    if (!mode) return 'closed';
    switch (mode.kind) {
      case 'shift':
        return `shift:${mode.editing?.id ?? 'new'}`;
      case 'group':
        return `group:${mode.editing?.id ?? 'new'}`;
      case 'rosterCell':
        return `cell:${mode.row.userId}:${mode.cell.workDate}`;
      case 'batchRoster':
        return `batch:${mode.yearMonth}`;
      case 'unlock':
        return `unlock:${mode.yearMonth}`;
      case 'adjustment':
        return `adj:${mode.defaultUserId ?? ''}:${mode.defaultDate ?? ''}`;
    }
  }, [mode]);

  const [draft, setDraft] = useState<Record<string, unknown> | undefined>(initialFormData);
  const lastKeyRef = useRef(drawerKey);
  useEffect(() => {
    if (lastKeyRef.current !== drawerKey) {
      lastKeyRef.current = drawerKey;
      setDraft(initialFormData);
    }
  }, [drawerKey, initialFormData]);

  return (
    <ResourceDrawer
      open={Boolean(mode)}
      title={title}
      placement="right"
      defaultWidth={540}
      minWidth={380}
      locked={submitting}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('cancel', '取消'),
              disabled: submitting || !selected,
              onClick: onClose,
            },
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('attendance.action.save', '保存'),
              loading: submitting,
              disabled: submitting || !selected,
              onClick: () => {
                formRef.current?.submit();
              },
            },
          ]}
        />
      }
    >
      {mode && schema && (
        <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
          {mode.kind === 'unlock' && (
            <Alert
              type="warning"
              showIcon
              title="解锁后将重新允许该月打卡、排班、补卡调整与重算，请确保薪资尚未最终发放并填写审计原因。"
            />
          )}
          <SForm
            key={drawerKey}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['attendance', 'common']}
            schema={schema}
            uiSchema={
              mode.kind === 'group'
                ? {
                    departmentIds: {'ui:widget': 'OrgTreeMultiSelect'},
                    memberUserIds: {'ui:widget': 'UserSelect', 'ui:options': {directory: 'tenant', multiple: true}},
                  }
                : mode.kind === 'adjustment'
                  ? {
                      userId: {'ui:widget': 'UserSelect', 'ui:options': {directory: 'tenant'}},
                    }
                  : undefined
            }
            formData={draft ?? initialFormData}
            disabled={submitting || !selected}
            onChange={event => {
              if (event.formData && typeof event.formData === 'object') {
                setDraft(event.formData as Record<string, unknown>);
              }
            }}
            onSubmit={async ({formData: submitted}) => {
              if (!selected) return;
              const p: Record<string, unknown> =
                submitted && typeof submitted === 'object'
                  ? (submitted as Record<string, unknown>)
                  : {};
              if (mode.kind === 'shift' && onSaveShift) {
                await onSaveShift(buildShiftInput(p, mode.editing));
              } else if (mode.kind === 'group' && onSaveGroup) {
                await onSaveGroup(buildGroupInput(p, mode.editing));
              } else if (mode.kind === 'rosterCell' && onSaveRosters) {
                await onSaveRosters(buildRosterCellCommand(p, mode.row, mode.cell));
              } else if (mode.kind === 'batchRoster' && onSaveRosters) {
                await onSaveRosters(buildBatchRosterCommand(p, mode.rows));
              } else if (mode.kind === 'unlock' && onUnlockPeriod) {
                await onUnlockPeriod(mode.yearMonth, String(p.reason ?? '').trim());
              } else if (mode.kind === 'adjustment' && onApplyAdjustment) {
                await onApplyAdjustment(buildAdjustmentInput(p));
              }
            }}
          />
        </div>
      )}
    </ResourceDrawer>
  );
}
