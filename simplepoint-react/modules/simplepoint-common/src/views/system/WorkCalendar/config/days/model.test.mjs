import assert from 'node:assert/strict';
import {test} from 'node:test';
import {
  formatWeekendDays,
  parseWeekendDays,
  workCalendarFormSchema,
} from '../../model.ts';
import {
  WORK_CALENDAR_IMPORT_CSV_TEMPLATE,
  WORK_CALENDAR_IMPORT_JSON_TEMPLATE,
  parseWorkCalendarImportText,
} from './model.ts';

test('weekendDays parsing, formatting, and multi-select schema transform stay canonical', () => {
  assert.deepEqual(parseWeekendDays('SUNDAY, saturday, INVALID, SATURDAY'), ['SATURDAY', 'SUNDAY']);
  assert.equal(formatWeekendDays(['SUNDAY', 'FRIDAY']), 'FRIDAY,SUNDAY');
  assert.equal(formatWeekendDays([]), '');
  const transformed = workCalendarFormSchema(
    {type: 'object', properties: {weekendDays: {type: 'string', title: '固定周末'}}},
    {
      MONDAY: '周一',
      TUESDAY: '周二',
      WEDNESDAY: '周三',
      THURSDAY: '周四',
      FRIDAY: '周五',
      SATURDAY: '周六',
      SUNDAY: '周日',
    },
  );
  assert.equal(transformed.properties.weekendDays.type, 'array');
  assert.equal(transformed.properties.weekendDays.uniqueItems, true);
  assert.equal(transformed.properties.weekendDays.items.oneOf.length, 7);
});

test('bulk calendar day import parses CSV, JSON, templates, and Chinese aliases', () => {
  const fromCsv = parseWorkCalendarImportText(WORK_CALENDAR_IMPORT_CSV_TEMPLATE);
  assert.equal(fromCsv.length, 2);
  assert.deepEqual(fromCsv[0], {
    calendarDate: '2027-01-01',
    dayType: 'HOLIDAY',
    name: '元旦',
    remark: '2027年元旦放假',
  });
  const fromJson = parseWorkCalendarImportText(WORK_CALENDAR_IMPORT_JSON_TEMPLATE);
  assert.deepEqual(fromJson, fromCsv);

  const fromAliases = parseWorkCalendarImportText(
    '日期,类型,名称,备注\n2027-05-01,法定放假,劳动节,"五一,放假"\n2027-05-08,调休补班,劳动节补班',
  );
  assert.deepEqual(fromAliases, [
    {calendarDate: '2027-05-01', dayType: 'HOLIDAY', name: '劳动节', remark: '五一,放假'},
    {calendarDate: '2027-05-08', dayType: 'WORKDAY', name: '劳动节补班'},
  ]);

  assert.throws(() => parseWorkCalendarImportText(''), /EMPTY/);
  assert.throws(() => parseWorkCalendarImportText('2027/01/01,HOLIDAY,元旦'), /ROW_1_DATE/);
  assert.throws(() => parseWorkCalendarImportText('2027-01-01,UNKNOWN,元旦'), /ROW_1_TYPE/);
});
