import assert from 'node:assert/strict';
import test from 'node:test';
import {
  ALL_DAILY_STATUSES,
  ALL_USERS_SCOPE,
  REST_SHIFT_SENTINEL,
  buildAdjustmentInput,
  buildBatchRosterCommand,
  buildGroupInput,
  buildRosterCellCommand,
  buildShiftInput,
  buildTeamMonthlyCsv,
  buildWebPunchCommand,
  currentYearMonth,
  dailyStatusMeta,
  dayTypeLabel,
  enrichDailyLedgerTableSchema,
  enrichGroupTableSchema,
  enrichPunchAuditTableSchema,
  enrichShiftTableSchema,
  enumerateDates,
  escapeCsvCell,
  extractErrorMessage,
  formatEffectiveShiftSummary,
  formatMinutesToHours,
  formatPunchLocation,
  formatRosterCellDisplay,
  getRosterWeekdayInfo,
  monthBounds,
  parseIdList,
  periodLockMeta,
  punchStatusMeta,
  shiftTypeLabel,
  shiftYearMonth,
} from './model.ts';

test('dailyStatusMeta maps all statuses and keeps unknown values neutral', () => {
  assert.deepEqual(dailyStatusMeta('NORMAL'), {label: '正常', tone: 'success'});
  assert.deepEqual(dailyStatusMeta('LATE'), {label: '迟到', tone: 'warning'});
  assert.deepEqual(dailyStatusMeta('EARLY_LEAVE'), {label: '早退', tone: 'warning'});
  assert.deepEqual(dailyStatusMeta('LATE_AND_EARLY'), {label: '迟到且早退', tone: 'error'});
  assert.deepEqual(dailyStatusMeta('MISSING_IN'), {label: '缺上班卡', tone: 'error'});
  assert.deepEqual(dailyStatusMeta('MISSING_OUT'), {label: '缺下班卡', tone: 'error'});
  assert.deepEqual(dailyStatusMeta('ABSENT'), {label: '旷工', tone: 'error'});
  assert.deepEqual(dailyStatusMeta('LEAVE'), {label: '请假', tone: 'processing'});
  assert.deepEqual(dailyStatusMeta('BUSINESS_TRIP'), {label: '出差', tone: 'processing'});
  assert.deepEqual(dailyStatusMeta('FIELD_WORK'), {label: '外勤', tone: 'processing'});
  assert.deepEqual(dailyStatusMeta('OVERTIME'), {label: '加班', tone: 'success'});
  assert.deepEqual(dailyStatusMeta('REST'), {label: '休息', tone: 'neutral'});
  assert.deepEqual(dailyStatusMeta(null), {label: '未知', tone: 'neutral'});
  assert.deepEqual(dailyStatusMeta('CUSTOM_STATE'), {label: 'CUSTOM_STATE', tone: 'neutral'});
});

test('punchStatusMeta, dayTypeLabel, shiftTypeLabel, and periodLockMeta return expected labels and tones', () => {
  assert.deepEqual(punchStatusMeta('NORMAL'), {label: '正常', tone: 'success'});
  assert.deepEqual(punchStatusMeta('LATE'), {label: '迟到', tone: 'warning'});
  assert.deepEqual(punchStatusMeta('EARLY_LEAVE'), {label: '早退', tone: 'warning'});
  assert.deepEqual(punchStatusMeta('OUTSIDE_FIELD'), {label: '外勤打卡', tone: 'processing'});
  assert.deepEqual(punchStatusMeta('SUSPECTED_MOCK'), {label: '疑似模拟定位', tone: 'error'});
  assert.deepEqual(punchStatusMeta(undefined), {label: '未知', tone: 'neutral'});

  assert.equal(dayTypeLabel('WORKDAY'), '工作日');
  assert.equal(dayTypeLabel('WEEKEND'), '周末');
  assert.equal(dayTypeLabel('HOLIDAY'), '法定节假日');
  assert.equal(dayTypeLabel('MAKEUP_WORKDAY'), '调休补班');
  assert.equal(dayTypeLabel('REST_DAY'), '排班公休');
  assert.equal(dayTypeLabel(null), '工作日');

  assert.equal(shiftTypeLabel('FIXED'), '固定班次');
  assert.equal(shiftTypeLabel('FLEXIBLE'), '弹性班次');
  assert.equal(shiftTypeLabel('OVERNIGHT'), '跨天夜班');
  assert.equal(shiftTypeLabel(undefined), '固定班次');

  assert.deepEqual(periodLockMeta('LOCKED'), {label: '已锁账', tone: 'error'});
  assert.deepEqual(periodLockMeta('OPEN'), {label: '未锁账', tone: 'success'});
  assert.deepEqual(periodLockMeta(null), {label: '未锁账', tone: 'success'});
});

test('formatMinutesToHours handles non-positive, fractional, and standard durations', () => {
  assert.equal(formatMinutesToHours(null), '0.0h');
  assert.equal(formatMinutesToHours(0), '0.0h');
  assert.equal(formatMinutesToHours(-15), '0.0h');
  assert.equal(formatMinutesToHours(30), '0.5h');
  assert.equal(formatMinutesToHours(480), '8.0h');
  assert.equal(formatMinutesToHours(515), '8.6h');
});

test('year-month arithmetic and monthBounds handle leap years and year boundaries', () => {
  assert.equal(currentYearMonth(new Date(2026, 0, 15)), '2026-01');
  assert.equal(currentYearMonth(new Date(2026, 11, 31)), '2026-12');

  assert.equal(shiftYearMonth('2026-01', -1), '2025-12');
  assert.equal(shiftYearMonth('2026-12', 1), '2027-01');
  assert.equal(shiftYearMonth('2026-06', 8), '2027-02');
  assert.equal(shiftYearMonth('2026-03', -15), '2024-12');

  assert.deepEqual(monthBounds('2024-02'), {startDate: '2024-02-01', endDate: '2024-02-29'});
  assert.deepEqual(monthBounds('2025-02'), {startDate: '2025-02-01', endDate: '2025-02-28'});
  assert.deepEqual(monthBounds('2026-04'), {startDate: '2026-04-01', endDate: '2026-04-30'});
  assert.deepEqual(monthBounds('2026-12'), {startDate: '2026-12-01', endDate: '2026-12-31'});
});

test('parseIdList splits ASCII/Chinese commas and whitespace cleanly', () => {
  assert.deepEqual(parseIdList('u1, u2，u3\nu4   u5'), ['u1', 'u2', 'u3', 'u4', 'u5']);
  assert.deepEqual(parseIdList('   '), []);
  assert.deepEqual(parseIdList(null), []);
  assert.deepEqual(parseIdList(undefined), []);
});

test('enumerateDates handles single day, cross-month, inverted, invalid, and 62-day cap', () => {
  assert.deepEqual(enumerateDates('2026-05-01', '2026-05-01'), ['2026-05-01']);
  assert.deepEqual(enumerateDates('2024-02-28', '2024-03-02'), [
    '2024-02-28',
    '2024-02-29',
    '2024-03-01',
    '2024-03-02',
  ]);
  assert.deepEqual(enumerateDates('2026-05-10', '2026-05-01'), []);
  assert.deepEqual(enumerateDates('not-a-date', '2026-05-01'), []);
  const capped = enumerateDates('2026-01-01', '2026-06-01');
  assert.equal(capped.length, 62);
  assert.equal(capped[0], '2026-01-01');
  assert.equal(capped[61], '2026-03-03');
});

test('escapeCsvCell and buildTeamMonthlyCsv include UTF-8 BOM and escape RFC4180 characters', () => {
  assert.equal(escapeCsvCell('normal'), 'normal');
  assert.equal(escapeCsvCell(null), '');
  assert.equal(escapeCsvCell('a,b'), '"a,b"');
  assert.equal(escapeCsvCell('say "hi"'), '"say ""hi"""');
  assert.equal(escapeCsvCell('line1\nline2'), '"line1\nline2"');

  const csv = buildTeamMonthlyCsv([
    {
      userId: 'u-1',
      userName: 'Alice, "A"',
      orgName: 'R&D\nCore',
      groupName: 'HQ',
      scheduledWorkDays: 22,
      actualWorkDays: 21,
      normalDays: 20,
      lateCount: 1,
      lateMinutes: 12,
      earlyLeaveCount: 0,
      earlyLeaveMinutes: 0,
      missingPunchCount: 0,
      absentDays: 0,
      leaveDays: 1,
      tripDays: 0,
      fieldWorkCount: 2,
      workHours: 168.5,
      overtimeHours: 4.5,
      abnormalDays: 1,
    },
  ]);

  assert.ok(csv.startsWith('\uFEFF员工姓名,部门,考勤组'));
  const lines = csv.slice(1).split('\n');
  assert.ok(lines[0].endsWith('异常天数'));
  assert.ok(csv.includes('"Alice, ""A""","R&D\nCore",HQ,22,21,20,1,12,0,0,0,0,1,0,2,168.5,4.5,1'));
});

test('formatPunchLocation and formatEffectiveShiftSummary follow priority fallback rules', () => {
  assert.equal(
    formatPunchLocation({
      matchedSiteName: 'HQ Building',
      matchedWifiSsid: 'Corp-5G',
      address: 'Beijing',
      latitude: 39.908823,
      longitude: 116.39747,
    }),
    'HQ Building',
  );
  assert.equal(
    formatPunchLocation({
      matchedSiteName: null,
      matchedWifiSsid: 'Corp-5G',
      address: 'Beijing',
      latitude: 39.9,
      longitude: 116.4,
    }),
    'Wi-Fi: Corp-5G',
  );
  assert.equal(
    formatPunchLocation({
      matchedSiteName: null,
      matchedWifiSsid: null,
      address: 'Chaoyang Road 1',
      latitude: 39.9,
      longitude: 116.4,
    }),
    'Chaoyang Road 1',
  );
  assert.equal(
    formatPunchLocation({
      matchedSiteName: null,
      matchedWifiSsid: null,
      address: null,
      latitude: 39.9088234,
      longitude: 116.3974712,
    }),
    '39.90882, 116.39747',
  );
  assert.equal(
    formatPunchLocation({
      matchedSiteName: null,
      matchedWifiSsid: null,
      address: null,
      latitude: null,
      longitude: null,
    }),
    '—',
  );

  assert.equal(
    formatEffectiveShiftSummary({
      effectiveShift: {name: '早班', startTime: '08:30', endTime: '17:30'},
      group: {shiftStartTime: '09:00', shiftEndTime: '18:00'},
    }),
    '早班 (08:30-17:30)',
  );
  assert.equal(
    formatEffectiveShiftSummary({
      effectiveShift: null,
      group: {shiftStartTime: '09:00', shiftEndTime: '18:00'},
    }),
    '09:00-18:00',
  );
  assert.equal(formatEffectiveShiftSummary(null), '—');
});

test('getRosterWeekdayInfo and formatRosterCellDisplay format shift, rest, and holiday cells', () => {
  assert.deepEqual(getRosterWeekdayInfo('2026-05-01'), {dayNum: '01', weekday: '五'});
  assert.deepEqual(getRosterWeekdayInfo('2026-05-03'), {dayNum: '03', weekday: '日'});

  const shiftCell = formatRosterCellDisplay(
    {
      workDate: '2026-05-04',
      calendarDayType: 'WORKDAY',
      shiftId: 's1',
      shiftCode: 'D1',
      shiftName: '日班',
      shiftColor: '#13c2c2',
      restDay: false,
      explicitOverride: true,
      remark: '替班',
    },
    '2026-05-04',
    true,
  );
  assert.equal(shiftCell.label, 'D1');
  assert.ok(shiftCell.className.includes('sp-attendance-roster-cell--editable'));
  assert.ok(shiftCell.className.includes('sp-attendance-roster-cell--override'));
  assert.deepEqual(shiftCell.style, {
    backgroundColor: '#13c2c21f',
    color: '#13c2c2',
    borderColor: '#13c2c266',
  });
  assert.equal(shiftCell.tooltip, '2026-05-04 · 工作日 · 日班 (手动排班) · 替班');

  const holidayCell = formatRosterCellDisplay(
    {
      workDate: '2026-05-01',
      calendarDayType: 'HOLIDAY',
      restDay: true,
      explicitOverride: false,
    },
    '2026-05-01',
    false,
  );
  assert.equal(holidayCell.label, '节休');
  assert.equal(holidayCell.style, undefined);
  assert.ok(holidayCell.className.includes('sp-attendance-roster-cell--holiday'));
  assert.ok(!holidayCell.className.includes('sp-attendance-roster-cell--editable'));
});

test('buildWebPunchCommand handles geofence and fieldWork fallback', () => {
  const withSite = buildWebPunchCommand(
    'CHECK_IN',
    {
      workDate: '2026-05-04',
      serverNow: '2026-05-04T09:00:00Z',
      dayType: 'WORKDAY',
      punches: [],
      group: {
        id: 'g1',
        name: 'HQ',
        timeZone: 'Asia/Shanghai',
        shiftStartTime: '09:00',
        shiftEndTime: '18:00',
        graceMinutes: 5,
        allowFieldWork: true,
        requireFieldWorkPhoto: false,
        rejectMockLocation: true,
        geofences: [
          {
            siteId: 's1',
            name: '总部大楼',
            latitude: 39.9,
            longitude: 116.4,
            radiusMeters: 300,
            coordinateSystem: 'WGS84',
          },
        ],
        wifiWhitelist: [],
        schedulingMode: 'FIXED',
        departmentIds: [],
        memberUserIds: [],
        excludedUserIds: [],
        defaultGroup: true,
        reminderBeforeMinutes: 10,
        reminderAfterMinutes: 15,
      },
    },
    1700000000000,
  );
  assert.equal(withSite.idempotencyKey, 'web-CHECK_IN-1700000000000');
  assert.equal(withSite.fieldWork, false);
  assert.equal(withSite.coordinateSystem, 'WGS84');
  assert.equal(withSite.address, '总部大楼 (Web端打卡)');

  const withoutSite = buildWebPunchCommand('CHECK_OUT', null, 1700000000001);
  assert.equal(withoutSite.fieldWork, true);
  assert.equal(withoutSite.fieldWorkReason, 'Web端考勤打卡');
  assert.equal(withoutSite.coordinateSystem, 'GCJ02');
});

test('drawer payload builders normalize shift, group, roster, and adjustment inputs without any', () => {
  const shift = buildShiftInput({
    code: ' NIGHT ',
    name: ' 夜班 ',
    shiftType: 'OVERNIGHT',
    startTime: ' 22:00 ',
    endTime: ' 06:00 ',
    crossDay: true,
    breakMinutes: 30,
    standardWorkMinutes: 450,
    enabled: false,
  });
  assert.equal(shift.code, 'NIGHT');
  assert.equal(shift.name, '夜班');
  assert.equal(shift.shiftType, 'OVERNIGHT');
  assert.equal(shift.crossDay, true);
  assert.equal(shift.enabled, false);
  assert.equal(shift.color, '#1677ff');

  const group = buildGroupInput({
    name: ' 研发考勤组 ',
    schedulingMode: 'ROSTER',
    siteName: ' 园区A ',
    siteLatitude: 39.91,
    siteLongitude: 116.41,
    siteRadiusMeters: 250,
    wifiSsid: ' OfficeWifi ',
    wifiBssidHash: ' abc123 ',
    departmentIdsText: 'd1, d2，d3',
    memberUserIdsText: 'u1 u2',
    allowFieldWork: true,
    rejectMockLocation: true,
  });
  assert.equal(group.name, '研发考勤组');
  assert.equal(group.schedulingMode, 'ROSTER');
  assert.equal(group.geofences.length, 1);
  assert.equal(group.geofences[0].name, '园区A');
  assert.deepEqual(group.wifiWhitelist, [{ssid: 'OfficeWifi', bssidHash: 'abc123'}]);
  assert.deepEqual(group.departmentIds, ['d1', 'd2', 'd3']);
  assert.deepEqual(group.memberUserIds, ['u1', 'u2']);

  const cellCmd = buildRosterCellCommand(
    {shiftSelection: REST_SHIFT_SENTINEL, remark: ' 调休 '},
    {userId: 'u1', groupId: 'g1', days: []},
    {workDate: '2026-05-05', calendarDayType: 'WORKDAY', restDay: false, explicitOverride: false},
  );
  assert.deepEqual(cellCmd, {
    groupId: 'g1',
    assignments: [{userId: 'u1', workDate: '2026-05-05', shiftId: null, restDay: true, remark: '调休'}],
  });

  const batchCmd = buildBatchRosterCommand(
    {
      targetUserScope: ALL_USERS_SCOPE,
      startDate: '2026-05-01',
      endDate: '2026-05-02',
      shiftSelection: 'shift-1',
      groupId: 'g2',
      remark: '批量',
    },
    [
      {userId: 'u1', days: []},
      {userId: 'u2', days: []},
    ],
  );
  assert.equal(batchCmd.groupId, 'g2');
  assert.equal(batchCmd.assignments.length, 4);
  assert.equal(batchCmd.assignments[0].shiftId, 'shift-1');
  assert.equal(batchCmd.assignments[0].restDay, false);

  const adj = buildAdjustmentInput({
    userId: ' u1 ',
    adjustmentType: 'LEAVE',
    startDate: ' 2026-05-06 ',
    durationDays: '1.5',
    leaveType: ' ANNUAL ',
  });
  assert.equal(adj.userId, 'u1');
  assert.equal(adj.startDate, '2026-05-06');
  assert.equal(adj.endDate, '2026-05-06');
  assert.equal(adj.durationDays, 1.5);
  assert.equal(adj.leaveType, 'ANNUAL');
  assert.equal(adj.sourceType, 'MANUAL');
});

test('extractErrorMessage reads Error, object message, or falls back cleanly', () => {
  assert.equal(extractErrorMessage(new Error('network down'), 'fallback'), 'network down');
  assert.equal(extractErrorMessage({message: 'backend error'}, 'fallback'), 'backend error');
  assert.equal(extractErrorMessage({message: '   '}, 'fallback'), 'fallback');
  assert.equal(extractErrorMessage(null, 'fallback'), 'fallback');
});

test('table schema enrichers populate all enum oneOf labels without mutating source schema', () => {
  const dailySource = {
    type: 'object',
    properties: {
      status: {type: 'string', enum: [...ALL_DAILY_STATUSES]},
      dayType: {type: 'string', enum: ['WORKDAY', 'WEEKEND']},
    },
  };
  const enrichedDaily = enrichDailyLedgerTableSchema(dailySource, {MISSING_IN: '缺上班卡'});
  assert.equal(dailySource.properties.status.enum.length, 12);
  assert.equal(enrichedDaily.properties.status.enum, undefined);
  assert.equal(enrichedDaily.properties.status.oneOf.length, 12);
  assert.deepEqual(
    enrichedDaily.properties.status.oneOf.map(o => o.const),
    [...ALL_DAILY_STATUSES],
  );
  assert.equal(
    enrichedDaily.properties.status.oneOf.find(o => o.const === 'MISSING_IN')?.title,
    '缺上班卡',
  );
  assert.equal(enrichedDaily.properties.dayType.oneOf.length, 5);

  const enrichedShift = enrichShiftTableSchema({
    type: 'object',
    properties: {shiftType: {type: 'string', enum: ['FIXED', 'FLEXIBLE', 'OVERNIGHT']}},
  });
  assert.equal(enrichedShift.properties.shiftType.oneOf.length, 3);

  const enrichedGroup = enrichGroupTableSchema({
    type: 'object',
    properties: {schedulingMode: {type: 'string', enum: ['FIXED', 'ROSTER']}},
  });
  assert.equal(enrichedGroup.properties.schedulingMode.oneOf.length, 2);

  const enrichedPunch = enrichPunchAuditTableSchema(
    {
      type: 'object',
      properties: {
        punchType: {type: 'string', enum: ['CHECK_IN', 'CHECK_OUT']},
        status: {type: 'string', enum: ['NORMAL', 'LATE']},
      },
    },
    {checkIn: '上班卡', checkOut: '下班卡'},
  );
  assert.equal(enrichedPunch.properties.punchType.oneOf.length, 2);
  assert.equal(enrichedPunch.properties.status.oneOf.length, 5);
});
