import {describe, expect, it} from 'vitest';
import {
  customNumberPreset,
  defaultSerialNumber,
  previewSerialNumber,
  serialDateFormats,
  serialExpression,
  serialFormatInput,
  serialNumberLength,
  serialPresetFormat,
  validSerialLiteral,
  type SerialNumberReset,
} from './serialNumber.ts';

describe('serialNumber', () => {
  it('exports default rule, length constant, date formats, and custom presets for all reset scopes', () => {
    expect(defaultSerialNumber).toEqual({version: 1, mode: 'UUID'});
    expect(serialNumberLength).toBe(120);
    expect(serialDateFormats).toContain('yyyyMMdd');
    expect(serialDateFormats).toContain('yyyyMMddHHmmss');

    expect(customNumberPreset()).toEqual({
      version: 1,
      mode: 'CUSTOM',
      reset: 'DAY',
      zone: 'UTC',
      start: 1,
      expression: 'DOC-{date:yyyyMMdd}-{seq:4}',
    });
    expect(customNumberPreset('NEVER', 'Asia/Shanghai').expression).toBe('DOC-{seq:6}');
    expect(customNumberPreset('YEAR').expression).toBe('DOC-{date:yyyy}-{seq:5}');
    expect(customNumberPreset('MONTH').expression).toBe('DOC-{date:yyyyMM}-{seq:5}');
  });

  it('validates serial literal characters strictly', () => {
    expect(validSerialLiteral('DOC-2026_01.A/B 采购')).toBe(true);
    expect(validSerialLiteral('')).toBe(true);
    expect(validSerialLiteral('DOC\n1')).toBe(false);
    expect(validSerialLiteral('DOC{1}')).toBe(false);
    expect(validSerialLiteral('DOC!@#')).toBe(false);
  });

  describe('previewSerialNumber', () => {
    it('generates UUID and SNOWFLAKE previews while honoring maxLength bounds and epoch clamping', () => {
      const uuid = previewSerialNumber({mode: 'UUID'});
      expect(uuid?.rule).toEqual({version: 1, mode: 'UUID'});
      expect(uuid?.samples).toHaveLength(2);
      expect(previewSerialNumber({mode: 'UUID'}, new Date(), 35)).toBeUndefined();

      const at = new Date('2026-12-03T16:00:00Z');
      const snowflake = previewSerialNumber({mode: 'SNOWFLAKE'}, at);
      expect(snowflake?.rule).toEqual({version: 1, mode: 'SNOWFLAKE'});
      expect(snowflake?.samples).toHaveLength(2);
      expect(BigInt(snowflake!.samples[1]) - BigInt(snowflake!.samples[0])).toBe(1n);

      // Date prior to 2015-01-01 UTC clamps tick to 0
      const preEpoch = previewSerialNumber({mode: 'SNOWFLAKE'}, new Date('2010-01-01T00:00:00Z'));
      expect(preEpoch?.samples).toEqual(['0', '1']);
      expect(previewSerialNumber({mode: 'SNOWFLAKE'}, at, 18)).toBeUndefined();
    });

    it('renders CUSTOM rules with timezone conversion, all date tokens, and zero-padded counters', () => {
      const at = new Date('2026-12-03T16:05:09Z');
      const daily = previewSerialNumber(
        {...customNumberPreset('DAY', 'Asia/Shanghai'), expression: '采购-{date:yyyyMMdd}-{seq:4}', start: 7},
        at,
      );
      expect(daily?.samples).toEqual(['采购-20261204-0007', '采购-20261204-0008']);

      const fullTime = previewSerialNumber(
        {
          mode: 'CUSTOM',
          reset: 'NEVER',
          zone: 'UTC',
          start: 99,
          expression: 'ORD-{date:yyMM}-{date:yyyyMMddHHmmss}-{seq:2}',
        },
        at,
      );
      expect(fullTime?.samples).toEqual(['ORD-2612-20261203160509-99', 'ORD-2612-20261203160509-100']);

      const monthly = previewSerialNumber(
        {mode: 'CUSTOM', reset: 'MONTH', zone: 'UTC', start: 1, expression: '{date:yyyy-MM}/{seq:3}'},
        at,
      );
      expect(monthly?.samples).toEqual(['2026-12/001', '2026-12/002']);

      const yearly = previewSerialNumber(
        {mode: 'CUSTOM', reset: 'YEAR', zone: 'UTC', start: 1, expression: '{date:yyyy}-{seq:1}'},
        at,
      );
      expect(yearly?.samples).toEqual(['2026-1', '2026-2']);
    });

    it('rejects incomplete drafts, out-of-range starts, bad zones, invalid expressions, and budget violations', () => {
      const base = customNumberPreset('DAY');

      // Missing or invalid draft metadata
      expect(previewSerialNumber({})).toBeUndefined();
      expect(previewSerialNumber({...base, expression: ''})).toBeUndefined();
      expect(previewSerialNumber({...base, expression: '   '})).toBeUndefined();
      expect(previewSerialNumber({...base, expression: `${'A'.repeat(235)}{seq:4}`})).toBeUndefined();
      expect(previewSerialNumber({...base, reset: undefined})).toBeUndefined();
      expect(previewSerialNumber({...base, zone: ''})).toBeUndefined();
      expect(previewSerialNumber({...base, zone: 'A'.repeat(65)})).toBeUndefined();
      expect(previewSerialNumber({...base, zone: 'Invalid/Timezone'})).toBeUndefined();
      expect(previewSerialNumber({...base, start: undefined})).toBeUndefined();
      expect(previewSerialNumber({...base, start: 0})).toBeUndefined();
      expect(previewSerialNumber({...base, start: -5})).toBeUndefined();
      expect(previewSerialNumber({...base, start: 1.5})).toBeUndefined();
      expect(previewSerialNumber({...base, start: 1_000_000_000})).toBeUndefined();

      // Invalid tokens, literals, period precision, segment count, and maxLength
      const invalidExpressions = [
        '{seq:4}', // DAY reset requires day precision
        '{date:yyyyMM}-{seq:4}', // DAY reset requires day precision
        '{date:yyMMdd}-{seq:4}', // 2-digit year has precision 0
        '{date:yyyyMMdd}', // missing sequence
        '{date:yyyyMMdd}-{seq:4}-{seq:4}', // duplicate sequence
        '{date:yyyyMMdd}-{seq:0}', // width < 1
        '{date:yyyyMMdd}-{seq:19}', // width > 18
        '{date:yyyyMMdd}-{ seq:4 }', // padded whitespace in seq token
        '{date:yyyyMMdd}-{eval:code}', // unknown token type
        '{date:invalid}-{seq:4}', // unknown date pattern
        '{date:yyyyMMdd}\n{seq:4}', // newline in literal
        '{date:yyyyMMdd}-{seq:4}!', // illegal trailing literal
        `${'{date:yyyyMMdd}-'.repeat(8)}{seq:4}`, // > 16 segments (17 segments)
      ];
      for (const expression of invalidExpressions) {
        expect(previewSerialNumber({...base, expression})).toBeUndefined();
      }

      // Length budget (seq counts as 19 + literal/date code points)
      expect(previewSerialNumber(base, new Date(), 20)).toBeUndefined();
      expect(
        previewSerialNumber({...customNumberPreset('NEVER'), expression: `${'A'.repeat(102)}{seq:4}`}),
      ).toBeUndefined();
    });
  });

  describe('serialFormatInput, serialExpression, and serialPresetFormat', () => {
    it('round-trips visual preset formats for every reset scope and simple custom expressions', () => {
      const resets: SerialNumberReset[] = ['NEVER', 'YEAR', 'MONTH', 'DAY'];
      for (const reset of resets) {
        const parts = serialPresetFormat(reset);
        expect(parts.kind).toBe('parts');
        expect(serialFormatInput(serialExpression(parts))).toEqual(parts);
      }

      expect(serialFormatInput('采购-{date:yyyy-MM}-{seq:5}')).toEqual({
        kind: 'parts',
        prefix: '采购-',
        date: 'yyyy-MM',
        separator: '-',
        width: 5,
      });
      expect(serialFormatInput('DOC-{seq:6}')).toEqual({
        kind: 'parts',
        prefix: 'DOC-',
        date: '',
        separator: '',
        width: 6,
      });
      expect(serialExpression({kind: 'parts', prefix: 'DOC-', date: '', separator: '-', width: 6})).toBe('DOC-{seq:6}');
      expect(serialExpression({kind: 'parts', prefix: 'DOC-', date: 'yyyyMM', separator: '/', width: 4})).toBe(
        'DOC-{date:yyyyMM}/{seq:4}',
      );
    });

    it('keeps advanced or invalid expressions in raw expression mode without modification', () => {
      const rawExpressions = [
        '{seq:1}2',
        '{date:yyyy}{date:yyyyMMdd}{seq:3}',
        '{seq:0}',
        '{seq:19}',
        '{seq:1}\n',
        '{date:bad}{seq:1}',
      ];
      for (const expression of rawExpressions) {
        const parsed = serialFormatInput(expression);
        expect(parsed).toEqual({kind: 'expression', expression});
        expect(serialExpression(parsed)).toBe(expression);
      }
    });
  });
});
