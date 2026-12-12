import assert from 'node:assert/strict';
import test from 'node:test';
import {
  buildCronFromPreset,
  formatScheduleSummary,
  normalizeScheduleRule,
  parseCronPreset,
  serializeScheduleRule,
  splitInterval,
  toIntervalSeconds,
} from './model.ts';

test('cron preset parser and builder round-trip daily, weekly, monthly, and custom expressions', () => {
  assert.deepEqual(parseCronPreset('30 9 * * *'), {preset: 'DAILY', hour: 9, minute: 30, dayOfWeek: 1, dayOfMonth: 1});
  assert.equal(buildCronFromPreset({preset: 'DAILY', hour: 8, minute: 15, dayOfWeek: 1, dayOfMonth: 1}), '15 8 * * *');

  assert.deepEqual(parseCronPreset('0 10 * * 5'), {preset: 'WEEKLY', hour: 10, minute: 0, dayOfWeek: 5, dayOfMonth: 1});
  assert.equal(buildCronFromPreset({preset: 'WEEKLY', hour: 10, minute: 0, dayOfWeek: 5, dayOfMonth: 1}), '0 10 * * 5');

  assert.deepEqual(parseCronPreset('45 23 15 * *'), {preset: 'MONTHLY', hour: 23, minute: 45, dayOfWeek: 1, dayOfMonth: 15});
  assert.equal(buildCronFromPreset({preset: 'MONTHLY', hour: 23, minute: 45, dayOfWeek: 1, dayOfMonth: 15}), '45 23 15 * *');

  assert.equal(parseCronPreset('0 9 * * 1-5').preset, 'CUSTOM');
  assert.equal(buildCronFromPreset({preset: 'CUSTOM', hour: 9, minute: 0, dayOfWeek: 1, dayOfMonth: 1}, '0 9 * * 1-5'), '0 9 * * 1-5');
});

test('interval splitting and normalization preserve clean schedule payloads', () => {
  assert.deepEqual(splitInterval(86400), {value: 1, unit: 'days'});
  assert.deepEqual(splitInterval(7200), {value: 2, unit: 'hours'});
  assert.deepEqual(splitInterval(300), {value: 5, unit: 'minutes'});
  assert.deepEqual(splitInterval(90), {value: 90, unit: 'seconds'});
  assert.equal(toIntervalSeconds(5, 'minutes'), 300);

  const normalized = normalizeScheduleRule(JSON.stringify({
    mode: 'ONCE',
    fireAt: '2026-12-20T09:00:00Z',
    timeZone: 'Asia/Shanghai',
    calendarCode: 'CN_LEGAL',
    holidayPolicy: 'NEXT_WORKDAY',
  }));
  const serialized = serializeScheduleRule(normalized);
  assert.equal(serialized.mode, 'ONCE');
  assert.equal(serialized.cronExpression, null);
  assert.equal(serialized.intervalSeconds, null);
  assert.equal(serialized.calendarCode, 'CN_LEGAL');
  assert.equal(serialized.holidayPolicy, 'NEXT_WORKDAY');
  assert.match(formatScheduleSummary(serialized), /CN_LEGAL/);
  assert.match(formatScheduleSummary(serialized), /节假日顺延/);
});
