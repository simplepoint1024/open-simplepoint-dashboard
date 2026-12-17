import {contextPath} from '@/services';
import {request} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import {normalizePage, type Page, type RawPage} from '@simplepoint/shared/types/request';

export type CoordinateSystem = 'GCJ02' | 'WGS84';
export type PunchType = 'CHECK_IN' | 'CHECK_OUT';
export type PunchResultStatus = 'NORMAL' | 'LATE' | 'EARLY_LEAVE' | 'OUTSIDE_FIELD' | 'SUSPECTED_MOCK';
export type ShiftType = 'FIXED' | 'FLEXIBLE' | 'OVERNIGHT';
export type SchedulingMode = 'FIXED' | 'ROSTER';
export type DayType = 'WORKDAY' | 'WEEKEND' | 'HOLIDAY' | 'MAKEUP_WORKDAY' | 'REST_DAY';
export type DailyStatus =
  | 'NORMAL'
  | 'LATE'
  | 'EARLY_LEAVE'
  | 'LATE_AND_EARLY'
  | 'MISSING_IN'
  | 'MISSING_OUT'
  | 'ABSENT'
  | 'LEAVE'
  | 'BUSINESS_TRIP'
  | 'FIELD_WORK'
  | 'REST'
  | 'OVERTIME';
export type AdjustmentType = 'LEAVE' | 'MAKEUP_IN' | 'MAKEUP_OUT' | 'OVERTIME' | 'BUSINESS_TRIP' | 'FIELD_WORK';
export type AdjustmentStatus = 'ACTIVE' | 'CANCELLED';
export type PeriodLockStatus = 'OPEN' | 'LOCKED';

export interface GeofenceSite {
  siteId?: string | null;
  name: string;
  latitude: number;
  longitude: number;
  radiusMeters: number;
  coordinateSystem: CoordinateSystem;
}

export interface WifiWhitelistEntry {
  ssid: string;
  bssidHash: string;
}

export interface AttendanceCapabilities {
  canManageGroups: boolean;
  canViewTeam: boolean;
  canLockPeriod: boolean;
  tenantId?: string | null;
  timeZone?: string | null;
}

export interface ShiftView {
  id: string;
  code: string;
  name: string;
  shiftType: ShiftType;
  startTime: string;
  endTime: string;
  crossDay: boolean;
  breakStartTime?: string | null;
  breakEndTime?: string | null;
  breakMinutes: number;
  standardWorkMinutes: number;
  graceMinutes: number;
  earlyGraceMinutes: number;
  flexMinutes: number;
  color: string;
  enabled: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ShiftInput {
  id?: string | null;
  code: string;
  name: string;
  shiftType: ShiftType;
  startTime: string;
  endTime: string;
  crossDay?: boolean;
  breakStartTime?: string | null;
  breakEndTime?: string | null;
  breakMinutes?: number;
  standardWorkMinutes?: number;
  graceMinutes?: number;
  earlyGraceMinutes?: number;
  flexMinutes?: number;
  color?: string | null;
  enabled?: boolean;
}

export interface AttendanceGroupView {
  id: string;
  name: string;
  timeZone: string;
  shiftStartTime: string;
  shiftEndTime: string;
  graceMinutes: number;
  allowFieldWork: boolean;
  requireFieldWorkPhoto: boolean;
  rejectMockLocation: boolean;
  geofences: GeofenceSite[];
  wifiWhitelist: WifiWhitelistEntry[];
  workCalendarCode?: string | null;
  defaultShiftId?: string | null;
  schedulingMode: SchedulingMode;
  departmentIds: string[];
  memberUserIds: string[];
  excludedUserIds: string[];
  defaultGroup: boolean;
  reminderBeforeMinutes: number;
  reminderAfterMinutes: number;
  defaultShiftName?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface AttendanceGroupInput {
  id?: string | null;
  name: string;
  timeZone?: string;
  shiftStartTime?: string;
  shiftEndTime?: string;
  graceMinutes?: number;
  allowFieldWork: boolean;
  requireFieldWorkPhoto: boolean;
  rejectMockLocation: boolean;
  geofences: GeofenceSite[];
  wifiWhitelist: WifiWhitelistEntry[];
  workCalendarCode?: string | null;
  defaultShiftId?: string | null;
  schedulingMode?: SchedulingMode;
  departmentIds?: string[];
  memberUserIds?: string[];
  excludedUserIds?: string[];
  defaultGroup?: boolean;
  reminderBeforeMinutes?: number;
  reminderAfterMinutes?: number;
}

export interface PunchCommand {
  idempotencyKey?: string;
  nonce?: string;
  punchType: PunchType;
  latitude?: number | null;
  longitude?: number | null;
  accuracyMeters?: number | null;
  coordinateSystem?: CoordinateSystem;
  address?: string | null;
  poiName?: string | null;
  wifiSsid?: string | null;
  wifiBssidHash?: string | null;
  isMockDetected?: boolean;
  fieldWork?: boolean;
  fieldWorkReason?: string | null;
  photoAttachmentId?: string | null;
  deviceId?: string | null;
}

export interface PunchRecordView {
  id: string;
  workDate: string;
  punchType: PunchType;
  status: PunchResultStatus;
  punchedAt: string;
  latitude?: number | null;
  longitude?: number | null;
  accuracyMeters?: number | null;
  coordinateSystem?: CoordinateSystem | null;
  distanceMeters?: number | null;
  matchedSiteName?: string | null;
  matchedWifiSsid?: string | null;
  address?: string | null;
  fieldWork: boolean;
  fieldWorkReason?: string | null;
  photoAttachmentId?: string | null;
}

export interface DailyLedgerView {
  id: string;
  userId: string;
  userName?: string | null;
  orgName?: string | null;
  groupId?: string | null;
  groupName?: string | null;
  shiftId?: string | null;
  shiftName?: string | null;
  workDate: string;
  dayType: DayType;
  status: DailyStatus;
  checkInAt?: string | null;
  checkOutAt?: string | null;
  lateMinutes: number;
  earlyLeaveMinutes: number;
  workMinutes: number;
  overtimeMinutes: number;
  leaveDays: number;
  tripDays: number;
  fieldWorkCount: number;
  missingPunchCount: number;
  abnormal: boolean;
  summaryNote?: string | null;
  recalculatedAt?: string | null;
}

export interface TodayAttendanceView {
  workDate: string;
  serverNow: string;
  group?: AttendanceGroupView | null;
  checkIn?: PunchRecordView | null;
  checkOut?: PunchRecordView | null;
  punches: PunchRecordView[];
  effectiveShift?: ShiftView | null;
  dayType: DayType;
  dailySummary?: DailyLedgerView | null;
}

export interface MonthlySummaryView {
  yearMonth: string;
  punchedDays: number;
  normalCount: number;
  lateCount: number;
  earlyLeaveCount: number;
  fieldWorkCount: number;
  punches: PunchRecordView[];
  dailyLedgers: DailyLedgerView[];
  periodLockStatus: PeriodLockStatus;
}

export interface RosterCellView {
  workDate: string;
  calendarDayType: DayType;
  shiftId?: string | null;
  shiftCode?: string | null;
  shiftName?: string | null;
  shiftColor?: string | null;
  restDay: boolean;
  explicitOverride: boolean;
  remark?: string | null;
}

export interface RosterRowView {
  id?: string;
  userId: string;
  userName?: string | null;
  orgId?: string | null;
  orgName?: string | null;
  groupId?: string | null;
  groupName?: string | null;
  days: RosterCellView[];
}

export interface MonthlyRosterView {
  yearMonth: string;
  dates: string[];
  shifts: ShiftView[];
  rows: RosterRowView[];
  lockStatus: PeriodLockStatus;
}

export interface RosterAssignmentInput {
  userId: string;
  workDate: string;
  shiftId?: string | null;
  restDay?: boolean;
  remark?: string | null;
}

export interface BatchRosterCommand {
  groupId?: string | null;
  assignments: RosterAssignmentInput[];
}

export interface AdjustmentInput {
  userId: string;
  startDate: string;
  endDate?: string | null;
  adjustmentType: AdjustmentType;
  leaveType?: string | null;
  durationHours?: number | null;
  durationDays?: number | null;
  effectiveTime?: string | null;
  sourceType?: string | null;
  sourceId?: string | null;
  operationId?: string | null;
  remark?: string | null;
}

export interface AdjustmentView {
  id: string;
  userId: string;
  userName?: string | null;
  workDate: string;
  adjustmentType: AdjustmentType;
  leaveType?: string | null;
  durationHours?: number | null;
  durationDays?: number | null;
  effectiveTime?: string | null;
  sourceType?: string | null;
  sourceId?: string | null;
  operationId?: string | null;
  status: AdjustmentStatus;
  remark?: string | null;
  createdAt: string;
}

export interface DailyLedgerPageView {
  content: DailyLedgerView[];
  totalElements: number;
  page: number;
  size: number;
}

export interface TeamMonthlySummaryRow {
  id?: string;
  userId: string;
  userName?: string | null;
  orgId?: string | null;
  orgName?: string | null;
  groupName?: string | null;
  scheduledWorkDays: number;
  actualWorkDays: number;
  normalDays: number;
  lateCount: number;
  lateMinutes: number;
  earlyLeaveCount: number;
  earlyLeaveMinutes: number;
  missingPunchCount: number;
  absentDays: number;
  leaveDays: number;
  tripDays: number;
  fieldWorkCount: number;
  workHours: number;
  overtimeHours: number;
  abnormalDays: number;
}

export interface PeriodLockView {
  yearMonth: string;
  status: PeriodLockStatus;
  lockedBy?: string | null;
  lockedAt?: string | null;
  unlockReason?: string | null;
  sourceSubmissionId?: string | null;
}

export interface TeamMonthlySummaryView {
  yearMonth: string;
  lock: PeriodLockView;
  rows: TeamMonthlySummaryRow[];
}

export interface ReminderDispatchResult {
  workDate: string;
  checkedUsers: number;
  remindersSent: number;
}

export interface PunchAuditView {
  id: string;
  userId: string;
  userName?: string | null;
  orgName?: string | null;
  groupId?: string | null;
  groupName?: string | null;
  workDate: string;
  punchType: PunchType;
  status: PunchResultStatus;
  punchedAt: string;
  latitude?: number | null;
  longitude?: number | null;
  accuracyMeters?: number | null;
  coordinateSystem?: CoordinateSystem | null;
  distanceMeters?: number | null;
  matchedSiteName?: string | null;
  matchedWifiSsid?: string | null;
  address?: string | null;
  fieldWork: boolean;
  fieldWorkReason?: string | null;
  photoAttachmentId?: string | null;
  mockDetected: boolean;
  deviceId?: string | null;
  outOfRange?: boolean;
}

export interface PunchAuditPageView {
  content: PunchAuditView[];
  totalElements: number;
  page: number;
  size: number;
}

export interface AttendancePageQueryParams {
  page: number;
  size: number;
  filters?: Record<string, string>;
  sort?: string | string[];
}

const baseUrl = `${contextPath}/attendance`;

export const attendancePageUrls = {
  myMonthly: `${baseUrl}/monthly/my/page`,
  daily: `${baseUrl}/daily/page`,
  punches: `${baseUrl}/punches/page`,
  teamMonthly: `${baseUrl}/monthly/team/page`,
  shifts: `${baseUrl}/shifts/page`,
  rosters: `${baseUrl}/rosters/page`,
  groups: `${baseUrl}/groups/page`,
} as const;

function buildTableParams(
  query: AttendancePageQueryParams,
  extra?: Record<string, string | undefined>,
): Record<string, string | number | string[]> {
  const params: Record<string, string | number | string[]> = {
    ...(query.filters ?? {}),
    page: query.page,
    size: query.size,
  };
  if (query.sort) {
    params.sort = query.sort;
  }
  if (extra) {
    for (const [key, value] of Object.entries(extra)) {
      if (value) {
        params[key] = value;
      }
    }
  }
  return params;
}

export const attendanceApi = {
  capabilities: (signal?: AbortSignal) =>
    get<AttendanceCapabilities>(`${baseUrl}/capabilities`, undefined, {signal}),

  today: (signal?: AbortSignal) =>
    get<TodayAttendanceView>(`${baseUrl}/today`, undefined, {signal}),

  punch: (payload: PunchCommand, signal?: AbortSignal) =>
    post<PunchRecordView>(`${baseUrl}/punch`, payload, {signal}),

  monthly: (month?: string, signal?: AbortSignal) =>
    get<MonthlySummaryView>(`${baseUrl}/monthly`, month ? {month} : undefined, {signal}),

  shifts: (signal?: AbortSignal) =>
    get<ShiftView[]>(`${baseUrl}/shifts`, undefined, {signal}),

  saveShift: (payload: ShiftInput, signal?: AbortSignal) =>
    post<ShiftView>(`${baseUrl}/shifts`, payload, {signal}),

  deleteShift: (id: string, signal?: AbortSignal) =>
    request<{deleted: boolean}>(`${baseUrl}/shifts/${encodeURIComponent(id)}`, {
      method: 'DELETE',
      signal,
    }),

  groups: (signal?: AbortSignal) =>
    get<AttendanceGroupView[]>(`${baseUrl}/groups`, undefined, {signal}),

  saveGroup: (payload: AttendanceGroupInput, signal?: AbortSignal) =>
    post<AttendanceGroupView>(`${baseUrl}/groups`, payload, {signal}),

  deleteGroup: (id: string, signal?: AbortSignal) =>
    request<{deleted: boolean}>(`${baseUrl}/groups/${encodeURIComponent(id)}`, {
      method: 'DELETE',
      signal,
    }),

  monthlyRoster: (
    params: {month?: string; orgId?: string; groupId?: string},
    signal?: AbortSignal,
  ) => get<MonthlyRosterView>(`${baseUrl}/rosters`, params, {signal}),

  saveRostersBatch: (payload: BatchRosterCommand, signal?: AbortSignal) =>
    put<{saved: number}>(`${baseUrl}/rosters/batch`, payload, {signal}),

  listDaily: (
    params: {
      startDate?: string;
      endDate?: string;
      userId?: string;
      orgId?: string;
      status?: DailyStatus;
      abnormalOnly?: boolean;
      page?: number;
      size?: number;
    },
    signal?: AbortSignal,
  ) => get<DailyLedgerPageView>(`${baseUrl}/daily`, params, {signal}),

  recalculateDaily: (
    payload: {startDate?: string; endDate?: string; userIds?: string[]},
    signal?: AbortSignal,
  ) => post<{recalculated: number}>(`${baseUrl}/daily/recalculate`, payload, {signal}),

  listAdjustments: (params: {month?: string; userId?: string}, signal?: AbortSignal) =>
    get<AdjustmentView[]>(`${baseUrl}/adjustments`, params, {signal}),

  applyAdjustment: (payload: AdjustmentInput, signal?: AbortSignal) =>
    post<AdjustmentView[]>(`${baseUrl}/adjustments`, payload, {signal}),

  cancelAdjustment: (
    payload: {operationId?: string; sourceId?: string; reason?: string},
    signal?: AbortSignal,
  ) => post<{cancelled: number}>(`${baseUrl}/adjustments/cancel`, payload, {signal}),

  teamMonthlySummary: (
    params: {month?: string; orgId?: string; keyword?: string},
    signal?: AbortSignal,
  ) => get<TeamMonthlySummaryView>(`${baseUrl}/monthly/team`, params, {signal}),

  lockPeriod: (yearMonth: string, sourceSubmissionId?: string, signal?: AbortSignal) =>
    post<PeriodLockView>(
      `${baseUrl}/locks/${encodeURIComponent(yearMonth)}/lock`,
      sourceSubmissionId ? {sourceSubmissionId} : {},
      {signal},
    ),

  getPeriodLock: (yearMonth: string, signal?: AbortSignal) =>
    get<PeriodLockView>(`${baseUrl}/locks/${encodeURIComponent(yearMonth)}`, undefined, {signal}),

  unlockPeriod: (yearMonth: string, reason: string, signal?: AbortSignal) =>
    post<PeriodLockView>(
      `${baseUrl}/locks/${encodeURIComponent(yearMonth)}/unlock`,
      {reason},
      {signal},
    ),

  dispatchReminders: (workDate?: string, signal?: AbortSignal) =>
    post<ReminderDispatchResult>(
      workDate
        ? `${baseUrl}/reminders/dispatch?workDate=${encodeURIComponent(workDate)}`
        : `${baseUrl}/reminders/dispatch`,
      {},
      {signal},
    ),

  listPunchesAudit: (
    params: {
      startDate?: string;
      endDate?: string;
      userId?: string;
      orgId?: string;
      outOfRangeOnly?: boolean;
      page?: number;
      size?: number;
    },
    signal?: AbortSignal,
  ) => get<PunchAuditPageView>(`${baseUrl}/punches`, params, {signal}),

  downloadTeamMonthlyCsv: (
    params: {month?: string; orgId?: string; keyword?: string},
    signal?: AbortSignal,
  ) =>
    request<Blob>(`${baseUrl}/monthly/team/export`, {
      method: 'GET',
      params,
      responseType: 'blob',
      signal,
    }),

  queryMyMonthlyPage: async (
    params: AttendancePageQueryParams & {month?: string},
    signal?: AbortSignal,
  ): Promise<Page<DailyLedgerView>> =>
    normalizePage(
      await get<RawPage<DailyLedgerView>>(
        attendancePageUrls.myMonthly,
        buildTableParams(params, {month: params.month}),
        {signal},
      ),
      params.size,
    ),

  queryDailyPage: async (
    params: AttendancePageQueryParams & {
      month?: string;
      startDate?: string;
      endDate?: string;
      orgId?: string;
    },
    signal?: AbortSignal,
  ): Promise<Page<DailyLedgerView>> =>
    normalizePage(
      await get<RawPage<DailyLedgerView>>(
        attendancePageUrls.daily,
        buildTableParams(params, {
          month: params.month,
          startDate: params.startDate,
          endDate: params.endDate,
          orgId: params.orgId,
        }),
        {signal},
      ),
      params.size,
    ),

  queryPunchesPage: async (
    params: AttendancePageQueryParams & {
      month?: string;
      startDate?: string;
      endDate?: string;
      orgId?: string;
    },
    signal?: AbortSignal,
  ): Promise<Page<PunchAuditView>> =>
    normalizePage(
      await get<RawPage<PunchAuditView>>(
        attendancePageUrls.punches,
        buildTableParams(params, {
          month: params.month,
          startDate: params.startDate,
          endDate: params.endDate,
          orgId: params.orgId,
        }),
        {signal},
      ),
      params.size,
    ),

  queryTeamMonthlyPage: async (
    params: AttendancePageQueryParams & {month?: string; orgId?: string},
    signal?: AbortSignal,
  ): Promise<Page<TeamMonthlySummaryRow>> =>
    normalizePage(
      await get<RawPage<TeamMonthlySummaryRow>>(
        attendancePageUrls.teamMonthly,
        buildTableParams(params, {month: params.month, orgId: params.orgId}),
        {signal},
      ),
      params.size,
    ),

  queryShiftsPage: async (
    params: AttendancePageQueryParams,
    signal?: AbortSignal,
  ): Promise<Page<ShiftView>> =>
    normalizePage(
      await get<RawPage<ShiftView>>(attendancePageUrls.shifts, buildTableParams(params), {signal}),
      params.size,
    ),

  queryRostersPage: async (
    params: AttendancePageQueryParams & {month?: string; orgId?: string; groupId?: string},
    signal?: AbortSignal,
  ): Promise<Page<RosterRowView>> =>
    normalizePage(
      await get<RawPage<RosterRowView>>(
        attendancePageUrls.rosters,
        buildTableParams(params, {month: params.month, orgId: params.orgId, groupId: params.groupId}),
        {signal},
      ),
      params.size,
    ),

  queryGroupsPage: async (
    params: AttendancePageQueryParams,
    signal?: AbortSignal,
  ): Promise<Page<AttendanceGroupView>> =>
    normalizePage(
      await get<RawPage<AttendanceGroupView>>(
        attendancePageUrls.groups,
        buildTableParams(params),
        {signal},
      ),
      params.size,
    ),
};
