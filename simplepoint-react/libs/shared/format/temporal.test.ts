import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {formatDateTime, formatTemporal} from './temporal.ts';

describe('temporal formatting', () => {
  let originalSpI18n: unknown;

  beforeEach(() => {
    originalSpI18n = (window as unknown as {spI18n?: unknown}).spI18n;
    (window as unknown as {spI18n?: unknown}).spI18n = undefined;
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    (window as unknown as {spI18n?: unknown}).spI18n = originalSpI18n;
  });

  it('returns empty fallback for null, undefined, and empty strings', () => {
    expect(formatTemporal(null)).toBe('—');
    expect(formatTemporal(undefined)).toBe('—');
    expect(formatTemporal('')).toBe('—');
    expect(formatTemporal(null, {empty: '-'})).toBe('-');
    expect(formatDateTime(undefined)).toBe('—');
  });

  it('preserves civil clock times verbatim without timezone conversion', () => {
    expect(formatTemporal('09:30', {kind: 'time'})).toBe('09:30');
    expect(formatTemporal('23:59:59', {kind: 'time', locale: 'en-US', timeZone: 'America/Los_Angeles'})).toBe(
      '23:59:59',
    );
  });

  it('retains calendar dates and civil datetimes regardless of viewer timezone', () => {
    for (const timeZone of ['America/Los_Angeles', 'Asia/Tokyo', 'UTC']) {
      expect(formatTemporal('2026-01-01', {locale: 'en-US', timeZone})).toBe('01/01/2026');
      expect(formatTemporal('2026-01-01', {locale: 'zh-CN', timeZone})).toBe('2026/01/01');
      expect(formatTemporal('2026-01-01T00:30:00', {locale: 'en-US', timeZone})).toBe('01/01/2026, 00:30:00');
      expect(formatTemporal('2026-01-01 09:05', {locale: 'zh-CN', timeZone})).toBe('2026/01/01 09:05:00');
      expect(formatTemporal('2026-01-01T09:05:06.123', {locale: 'zh-CN', timeZone})).toBe('2026/01/01 09:05:06');
      expect(formatTemporal('2026-01-01T09:05:06', {locale: 'en-US', kind: 'date', timeZone})).toBe('01/01/2026');
    }
  });

  it('converts offset-bearing instants and Date instances into the viewer timezone', () => {
    expect(formatTemporal('2026-01-01T00:30:00Z', {locale: 'en-US', timeZone: 'America/Los_Angeles'})).toBe(
      '12/31/2025, 16:30:00',
    );
    expect(formatTemporal('2026-01-01T00:30:00Z', {locale: 'zh-CN', timeZone: 'Asia/Shanghai'})).toBe(
      '2026/01/01 08:30:00',
    );
    expect(formatTemporal('2026-01-01T08:30:00+08:00', {locale: 'en-US', timeZone: 'UTC'})).toBe(
      '01/01/2026, 00:30:00',
    );
    expect(formatTemporal('2026-01-01T08:30:00-0500', {locale: 'en-US', kind: 'date', timeZone: 'UTC'})).toBe(
      '01/01/2026',
    );

    const instant = new Date('2026-01-01T00:30:00Z');
    expect(formatTemporal(instant, {locale: 'en-US', timeZone: 'UTC'})).toBe('01/01/2026, 00:30:00');
    // Without explicit timeZone uses viewer's local zone and still produces a valid formatted timestamp
    expect(formatTemporal(instant, {locale: 'zh-CN'})).toMatch(/^\d{4}\/\d{2}\/\d{2} \d{2}:\d{2}:\d{2}$/);
  });

  it('returns masked, invalid, or non-ISO values untouched', () => {
    for (const raw of [
      '***',
      '2026-02-30',
      '2026-04-31T10:00:00',
      '2026-13-01',
      '2026-01-01T99:99:99',
      '2026-99-99T00:00:00Z',
      'not-a-date',
      '01/02/2026',
    ]) {
      expect(formatTemporal(raw)).toBe(raw);
    }
    expect(formatTemporal(new Date(Number.NaN))).toBe('Invalid Date');
  });

  it('falls back to zh-CN when locale or timeZone is invalid and resolves window.spI18n.locale', () => {
    // Civil date keeps UTC in fallback
    expect(formatTemporal('2026-01-01T00:30:00', {locale: 'invalid_locale_!!!'})).toBe('2026/01/01 00:30:00');
    // Offset-bearing instant drops bad timeZone in fallback
    expect(formatTemporal('2026-01-01T00:30:00Z', {locale: 'zh-CN', timeZone: 'Invalid/Zone'})).toMatch(
      /^\d{4}\/\d{2}\/\d{2} \d{2}:\d{2}:\d{2}$/,
    );

    (window as unknown as {spI18n?: {locale?: string}}).spI18n = {locale: 'en-US'};
    expect(formatDateTime('2026-01-01')).toBe('01/01/2026');
    expect(formatDateTime('2026-01-01', 'zh-CN')).toBe('2026/01/01');

    vi.stubGlobal('window', undefined);
    expect(formatTemporal('2026-01-01')).toBe('2026/01/01');
  });
});
