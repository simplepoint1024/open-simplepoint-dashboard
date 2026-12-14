import {Alert} from 'antd';
import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm';
import {useMemo} from 'react';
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
  shifts: ShiftView[];
  groups: AttendanceGroupView[];
  submitting: boolean;
  onClose: () => void;
  onSaveShift: (input: ShiftInput) => Promise<void>;
  onSaveGroup: (input: AttendanceGroupInput) => Promise<void>;
  onSaveRosters: (command: BatchRosterCommand) => Promise<void>;
  onUnlockPeriod: (yearMonth: string, reason: string) => Promise<void>;
  onApplyAdjustment: (input: AdjustmentInput) => Promise<void>;
};

const parseIdList = (raw?: string | null): string[] =>
  String(raw ?? '')
    .split(/[\s,，]+/)
    .map(item => item.trim())
    .filter(Boolean);

const enumerateDates = (start: string, end: string): string[] => {
  const result: string[] = [];
  const startDate = new Date(`${start}T00:00:00Z`);
  const endDate = new Date(`${end}T00:00:00Z`);
  if (Number.isNaN(startDate.getTime()) || Number.isNaN(endDate.getTime()) || endDate < startDate) {
    return result;
  }
  const cursor = new Date(startDate);
  let guard = 0;
  while (cursor <= endDate && guard < 62) {
    result.push(cursor.toISOString().slice(0, 10));
    cursor.setUTCDate(cursor.getUTCDate() + 1);
    guard += 1;
  }
  return result;
};

export default function AttendanceDrawers({
  mode,
  shifts,
  groups,
  submitting,
  onClose,
  onSaveShift,
  onSaveGroup,
  onSaveRosters,
  onUnlockPeriod,
  onApplyAdjustment,
}: Props) {
  const shiftOneOf = useMemo(
    () => [
      {const: '__REST__', title: '公休（不排班）'},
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
        return mode.editing ? `编辑班次 · ${mode.editing.name}` : '新建班次模板';
      case 'group':
        return mode.editing ? `编辑考勤组 · ${mode.editing.name}` : '新建考勤组';
      case 'rosterCell':
        return `调整排班 · ${mode.row.userName || mode.row.userId} · ${mode.cell.workDate}`;
      case 'batchRoster':
        return `批量排班 · ${mode.yearMonth}`;
      case 'unlock':
        return `解锁月度考勤 · ${mode.yearMonth}`;
      case 'adjustment':
        return '手动登记考勤调整（补卡 / 请假 / 加班 / 出差）';
    }
  }, [mode]);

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
          breakMinutes: {type: 'integer', title: '休息时长（分钟）', default: 60, minimum: 0, maximum: 480},
          standardWorkMinutes: {type: 'integer', title: '标准工时（分钟）', default: 480, minimum: 60, maximum: 1440},
          graceMinutes: {type: 'integer', title: '迟到宽限（分钟）', default: 5, minimum: 0, maximum: 180},
          earlyGraceMinutes: {type: 'integer', title: '早退宽限（分钟）', default: 0, minimum: 0, maximum: 180},
          flexMinutes: {type: 'integer', title: '弹性浮动（分钟）', default: 0, minimum: 0, maximum: 240},
          color: {type: 'string', title: '排班颜色（Hex）', default: '#1677ff'},
          enabled: {type: 'boolean', title: '启用状态', default: true},
        },
      };
    }

    if (mode.kind === 'group') {
      const defaultShiftOptions = shifts.length
        ? shifts.map(s => ({const: s.id, title: `${s.name} (${s.startTime}-${s.endTime})`}))
        : [{const: '', title: '无（使用考勤组默认上下班时间）'}];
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
          graceMinutes: {type: 'integer', title: '迟到宽限（分钟）', default: 5, minimum: 0, maximum: 120},
          defaultGroup: {type: 'boolean', title: '设为租户默认考勤组（新入职自动加入）', default: false},
          allowFieldWork: {type: 'boolean', title: '允许外勤打卡', default: true},
          requireFieldWorkPhoto: {type: 'boolean', title: '外勤强制拍照', default: false},
          rejectMockLocation: {type: 'boolean', title: '拒绝模拟定位/反作弊', default: true},
          siteName: {type: 'string', title: '主办公电子围栏名称', default: '总部办公区'},
          siteLatitude: {type: 'number', title: '围栏纬度', default: 39.908823},
          siteLongitude: {type: 'number', title: '围栏经度', default: 116.39747},
          siteRadiusMeters: {type: 'integer', title: '围栏半径（米）', default: 300, minimum: 30, maximum: 5000},
          wifiSsid: {type: 'string', title: '企业 Wi-Fi 名称（可选）'},
          wifiBssidHash: {type: 'string', title: 'Wi-Fi BSSID SHA-256 哈希（可选）'},
          departmentIdsText: {type: 'string', title: '适用部门 ID（逗号分隔，可选）'},
          memberUserIdsText: {type: 'string', title: '指定成员用户 ID（逗号分隔，可选）'},
          reminderBeforeMinutes: {type: 'integer', title: '班前提醒（分钟）', default: 10, minimum: 0, maximum: 120},
          reminderAfterMinutes: {type: 'integer', title: '缺卡催促（分钟）', default: 15, minimum: 0, maximum: 180},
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
            default: '__ALL__',
            oneOf: [
              {const: '__ALL__', title: `当前视图全部人员 (${mode.rows.length} 人)`},
              ...mode.rows.map(r => ({
                const: r.userId,
                title: `${r.userName || r.userId}${r.orgName ? ` (${r.orgName})` : ''}`,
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
        userId: {type: 'string', title: '员工用户 ID'},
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
        leaveType: {type: 'string', title: '假别编码（如 ANNUAL / SICK / COMP_OFF）'},
        remark: {type: 'string', title: '说明备注', maxLength: 200},
      },
    };
  }, [mode, shifts, groups, shiftOneOf]);

  const formData = useMemo(() => {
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
        departmentIdsText: (g.departmentIds ?? []).join(', '),
        memberUserIdsText: (g.memberUserIds ?? []).join(', '),
        reminderBeforeMinutes: g.reminderBeforeMinutes ?? 10,
        reminderAfterMinutes: g.reminderAfterMinutes ?? 15,
      };
    }
    if (mode.kind === 'rosterCell') {
      return {
        shiftSelection: mode.cell.restDay ? '__REST__' : mode.cell.shiftId || '__REST__',
        remark: mode.cell.remark ?? '',
      };
    }
    if (mode.kind === 'batchRoster') {
      return {
        targetUserScope: '__ALL__',
        startDate: `${mode.yearMonth}-01`,
        endDate: `${mode.yearMonth}-07`,
        shiftSelection: shifts[0]?.id ?? '__REST__',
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
      startDate: mode.defaultDate ?? new Date().toISOString().slice(0, 10),
      effectiveTime: '09:00',
    };
  }, [mode, shifts]);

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

  return (
    <ResourceDrawer
      open={Boolean(mode)}
      title={title}
      placement="right"
      defaultWidth={540}
      minWidth={380}
      locked={submitting}
      onClose={onClose}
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
            schema={schema}
            uiSchema={{
              'ui:submitButtonOptions': {submitText: '保存提交'},
            }}
            formData={formData}
            submitLoading={submitting}
            submitDisabled={submitting}
            onSubmit={async ({formData: submitted}) => {
              const p = (submitted ?? {}) as Record<string, any>;
              if (mode.kind === 'shift') {
                await onSaveShift({
                  id: mode.editing?.id ?? undefined,
                  code: String(p.code).trim(),
                  name: String(p.name).trim(),
                  shiftType: p.shiftType ?? 'FIXED',
                  startTime: String(p.startTime).trim(),
                  endTime: String(p.endTime).trim(),
                  crossDay: Boolean(p.crossDay),
                  breakStartTime: p.breakStartTime ? String(p.breakStartTime).trim() : null,
                  breakEndTime: p.breakEndTime ? String(p.breakEndTime).trim() : null,
                  breakMinutes: Number(p.breakMinutes ?? 0),
                  standardWorkMinutes: Number(p.standardWorkMinutes ?? 480),
                  graceMinutes: Number(p.graceMinutes ?? 5),
                  earlyGraceMinutes: Number(p.earlyGraceMinutes ?? 0),
                  flexMinutes: Number(p.flexMinutes ?? 0),
                  color: p.color ? String(p.color).trim() : '#1677ff',
                  enabled: p.enabled !== false,
                });
              } else if (mode.kind === 'group') {
                const geofences =
                  p.siteName && p.siteLatitude != null && p.siteLongitude != null
                    ? [
                        {
                          siteId: mode.editing?.geofences?.[0]?.siteId ?? 'site-primary',
                          name: String(p.siteName).trim(),
                          latitude: Number(p.siteLatitude),
                          longitude: Number(p.siteLongitude),
                          radiusMeters: Number(p.siteRadiusMeters ?? 300),
                          coordinateSystem: 'GCJ02' as const,
                        },
                      ]
                    : mode.editing?.geofences ?? [];
                const wifiWhitelist =
                  p.wifiSsid && p.wifiBssidHash
                    ? [{ssid: String(p.wifiSsid).trim(), bssidHash: String(p.wifiBssidHash).trim()}]
                    : mode.editing?.wifiWhitelist ?? [];
                await onSaveGroup({
                  id: mode.editing?.id ?? undefined,
                  name: String(p.name).trim(),
                  schedulingMode: p.schedulingMode ?? 'FIXED',
                  defaultShiftId: p.defaultShiftId ? String(p.defaultShiftId) : null,
                  workCalendarCode: p.workCalendarCode ? String(p.workCalendarCode).trim() : null,
                  timeZone: p.timeZone ? String(p.timeZone).trim() : 'Asia/Shanghai',
                  shiftStartTime: p.shiftStartTime ? String(p.shiftStartTime).trim() : '09:00',
                  shiftEndTime: p.shiftEndTime ? String(p.shiftEndTime).trim() : '18:00',
                  graceMinutes: Number(p.graceMinutes ?? 5),
                  defaultGroup: Boolean(p.defaultGroup),
                  allowFieldWork: Boolean(p.allowFieldWork),
                  requireFieldWorkPhoto: Boolean(p.requireFieldWorkPhoto),
                  rejectMockLocation: Boolean(p.rejectMockLocation),
                  geofences,
                  wifiWhitelist,
                  departmentIds: parseIdList(p.departmentIdsText),
                  memberUserIds: parseIdList(p.memberUserIdsText),
                  excludedUserIds: mode.editing?.excludedUserIds ?? [],
                  reminderBeforeMinutes: Number(p.reminderBeforeMinutes ?? 10),
                  reminderAfterMinutes: Number(p.reminderAfterMinutes ?? 15),
                });
              } else if (mode.kind === 'rosterCell') {
                const isRest = p.shiftSelection === '__REST__';
                await onSaveRosters({
                  groupId: mode.row.groupId ?? undefined,
                  assignments: [
                    {
                      userId: mode.row.userId,
                      workDate: mode.cell.workDate,
                      shiftId: isRest ? null : String(p.shiftSelection),
                      restDay: isRest,
                      remark: p.remark ? String(p.remark).trim() : null,
                    },
                  ],
                });
              } else if (mode.kind === 'batchRoster') {
                const isRest = p.shiftSelection === '__REST__';
                const dates = enumerateDates(String(p.startDate).trim(), String(p.endDate).trim());
                const userIds =
                  p.targetUserScope === '__ALL__'
                    ? mode.rows.map(r => r.userId)
                    : [String(p.targetUserScope)];
                await onSaveRosters({
                  groupId: p.groupId ? String(p.groupId) : undefined,
                  assignments: userIds.flatMap(uid =>
                    dates.map(workDate => ({
                      userId: uid,
                      workDate,
                      shiftId: isRest ? null : String(p.shiftSelection),
                      restDay: isRest,
                      remark: p.remark ? String(p.remark).trim() : null,
                    })),
                  ),
                });
              } else if (mode.kind === 'unlock') {
                await onUnlockPeriod(mode.yearMonth, String(p.reason).trim());
              } else if (mode.kind === 'adjustment') {
                await onApplyAdjustment({
                  userId: String(p.userId).trim(),
                  adjustmentType: p.adjustmentType,
                  startDate: String(p.startDate).trim(),
                  endDate: p.endDate ? String(p.endDate).trim() : String(p.startDate).trim(),
                  effectiveTime: p.effectiveTime ? String(p.effectiveTime).trim() : null,
                  durationDays: p.durationDays != null ? Number(p.durationDays) : null,
                  durationHours: p.durationHours != null ? Number(p.durationHours) : null,
                  leaveType: p.leaveType ? String(p.leaveType).trim() : null,
                  sourceType: 'MANUAL',
                  remark: p.remark ? String(p.remark).trim() : null,
                });
              }
            }}
          />
        </div>
      )}
    </ResourceDrawer>
  );
}
