import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {
  composeE164,
  formatPhoneDisplay,
  formatRegionalCurrency,
  formatRegionalNumber,
  getProfileByRegion,
  getRegionalProfile,
  parsePhoneNumber,
  REGIONAL_PROFILES,
  regionalDateFormat,
  regionalDateTimeFormat,
  regionalTimeFormat,
  resolveRegionForLocale,
  validatePhoneNumber,
} from './regional.ts';

type I18nTarget = {spI18n?: {locale?: string}};
const setWindowLocale = (locale?: string) => {
  (window as unknown as I18nTarget).spI18n = locale === undefined ? {} : {locale};
};

describe('regional formatting and phone utilities', () => {
  let originalSpI18n: unknown;

  beforeEach(() => {
    originalSpI18n = (window as unknown as {spI18n?: unknown}).spI18n;
    (window as unknown as {spI18n?: unknown}).spI18n = undefined;
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    (window as unknown as {spI18n?: unknown}).spI18n = originalSpI18n;
  });

  describe('REGIONAL_PROFILES & profile lookups', () => {
    it('exposes complete metadata for all built-in regional profiles', () => {
      expect(REGIONAL_PROFILES.length).toBeGreaterThanOrEqual(20);
      const regions = new Set(REGIONAL_PROFILES.map(profile => profile.region));
      expect(regions.size).toBe(REGIONAL_PROFILES.length);
      for (const profile of REGIONAL_PROFILES) {
        expect(profile.dialCode.startsWith('+')).toBe(true);
        expect(profile.groups.length).toBeGreaterThan(0);
        expect(profile.minDigits).toBeLessThanOrEqual(profile.maxDigits);
      }
    });

    it('resolves explicit regions, BCP-47 tags, script subtags, language defaults, and fallbacks', () => {
      expect(resolveRegionForLocale('en-US', 'sg')).toBe('SG');
      expect(resolveRegionForLocale('en-US', ' gb ')).toBe('GB');
      expect(resolveRegionForLocale('en-US', 'AUTO')).toBe('US');
      expect(resolveRegionForLocale('en-US', 'auto')).toBe('US');
      expect(resolveRegionForLocale('en-US', 'ZZ')).toBe('US');
      expect(resolveRegionForLocale('en-US', null)).toBe('US');

      expect(resolveRegionForLocale('zh-CN')).toBe('CN');
      expect(resolveRegionForLocale('zh_HK')).toBe('HK');
      expect(resolveRegionForLocale('zh-Hant-TW')).toBe('TW');
      expect(resolveRegionForLocale('zh-Hant-MO')).toBe('MO');
      expect(resolveRegionForLocale('en-Latn-GB')).toBe('GB');
      expect(resolveRegionForLocale('zh-Hant')).toBe('TW');
      expect(resolveRegionForLocale('zh_hant')).toBe('TW');

      // Unknown 2-letter region subtag skips to language default
      expect(resolveRegionForLocale('en-ZZ')).toBe('US');
      expect(resolveRegionForLocale('fr-BE')).toBe('FR');
      expect(resolveRegionForLocale('pt-PT')).toBe('BR');

      // Language-only fallbacks
      expect(resolveRegionForLocale('ja')).toBe('JP');
      expect(resolveRegionForLocale('ko')).toBe('KR');
      expect(resolveRegionForLocale('de')).toBe('DE');
      expect(resolveRegionForLocale('es')).toBe('ES');
      expect(resolveRegionForLocale('it')).toBe('IT');
      expect(resolveRegionForLocale('nl')).toBe('NL');
      expect(resolveRegionForLocale('vi')).toBe('VN');
      expect(resolveRegionForLocale('th')).toBe('TH');
      expect(resolveRegionForLocale('id')).toBe('ID');
      expect(resolveRegionForLocale('ms')).toBe('MY');
      expect(resolveRegionForLocale('hi')).toBe('IN');

      // Unknown language or empty locale defaults to CN
      expect(resolveRegionForLocale('sv-SE')).toBe('CN');
      expect(resolveRegionForLocale('')).toBe('CN');
      expect(resolveRegionForLocale('   ')).toBe('CN');
    });

    it('uses window.spI18n.locale when locale is omitted and falls back when window is unavailable', () => {
      expect(resolveRegionForLocale()).toBe('CN');

      setWindowLocale('ja-JP');
      expect(resolveRegionForLocale()).toBe('JP');
      expect(resolveRegionForLocale(null)).toBe('JP');

      setWindowLocale(undefined);
      expect(resolveRegionForLocale()).toBe('CN');

      vi.stubGlobal('window', undefined);
      expect(resolveRegionForLocale()).toBe('CN');
    });

    it('returns matching profiles and falls back to CN for unknown region codes', () => {
      expect(getRegionalProfile('en-CA').region).toBe('CA');
      expect(getRegionalProfile('zh-CN', 'AU').region).toBe('AU');
      expect(getProfileByRegion(' de ').region).toBe('DE');
      expect(getProfileByRegion('UNKNOWN').region).toBe('CN');
      expect(getProfileByRegion('').region).toBe('CN');
    });

    it('returns regional date, datetime, and time formats', () => {
      expect(regionalDateFormat('zh-CN')).toBe('YYYY-MM-DD');
      expect(regionalDateFormat('en-US')).toBe('MM/DD/YYYY');
      expect(regionalDateFormat('en-GB')).toBe('DD/MM/YYYY');
      expect(regionalDateFormat('ja-JP')).toBe('YYYY/MM/DD');
      expect(regionalDateFormat('de-DE')).toBe('DD.MM.YYYY');
      expect(regionalDateFormat('ko-KR')).toBe('YYYY.MM.DD');
      expect(regionalDateFormat('zh-CN', 'NL')).toBe('DD-MM-YYYY');

      expect(regionalDateTimeFormat('zh-CN')).toBe('YYYY-MM-DD HH:mm:ss');
      expect(regionalDateTimeFormat('en-US')).toBe('MM/DD/YYYY hh:mm:ss A');
      expect(regionalDateTimeFormat('en-IN')).toBe('DD/MM/YYYY hh:mm:ss A');

      expect(regionalTimeFormat('zh-CN')).toBe('HH:mm:ss');
      expect(regionalTimeFormat('en-US')).toBe('hh:mm:ss A');
    });
  });

  describe('parsePhoneNumber', () => {
    it('handles null, undefined, blank, and non-digit-only inputs', () => {
      expect(parsePhoneNumber(null, 'en-US')).toEqual({
        region: 'US',
        dialCode: '+1',
        nationalNumber: '',
        e164: '',
        hasExplicitDialCode: false,
      });
      expect(parsePhoneNumber(undefined, 'zh-CN')).toEqual({
        region: 'CN',
        dialCode: '+86',
        nationalNumber: '',
        e164: '',
        hasExplicitDialCode: false,
      });
      expect(parsePhoneNumber('   ', 'zh-HK')).toEqual({
        region: 'HK',
        dialCode: '+852',
        nationalNumber: '',
        e164: '',
        hasExplicitDialCode: false,
      });
      expect(parsePhoneNumber('---', 'zh-CN')).toEqual({
        region: 'CN',
        dialCode: '+86',
        nationalNumber: '',
        e164: '',
        hasExplicitDialCode: false,
      });
    });

    it('preserves masked phone values intact without mutating asterisks', () => {
      expect(parsePhoneNumber('138****8000', 'zh-CN')).toEqual({
        region: 'CN',
        dialCode: '+86',
        nationalNumber: '138****8000',
        e164: '138****8000',
        hasExplicitDialCode: false,
      });
      expect(parsePhoneNumber('+86 138****8000', 'zh-CN')).toEqual({
        region: 'CN',
        dialCode: '+86',
        nationalNumber: '+86 138****8000',
        e164: '+86 138****8000',
        hasExplicitDialCode: true,
      });
    });

    it('parses E.164 and 00-prefixed international numbers including shared dial codes and unknown prefixes', () => {
      // Fallback region preference for shared +1 dial code (CA vs US)
      expect(parsePhoneNumber('+1 416-555-0142', 'en-CA')).toEqual({
        region: 'CA',
        dialCode: '+1',
        nationalNumber: '4165550142',
        e164: '+14165550142',
        hasExplicitDialCode: true,
      });
      expect(parsePhoneNumber('+1', 'en-CA')).toEqual({
        region: 'CA',
        dialCode: '+1',
        nationalNumber: '',
        e164: '',
        hasExplicitDialCode: true,
      });

      // Longest dial code matched first (+852 / +886 vs shorter codes)
      expect(parsePhoneNumber('+852 9123-4567', 'zh-CN')).toEqual({
        region: 'HK',
        dialCode: '+852',
        nationalNumber: '91234567',
        e164: '+85291234567',
        hasExplicitDialCode: true,
      });
      expect(parsePhoneNumber('00886 912-345-678', 'zh-CN')).toEqual({
        region: 'TW',
        dialCode: '+886',
        nationalNumber: '912345678',
        e164: '+886912345678',
        hasExplicitDialCode: true,
      });
      expect(parsePhoneNumber('+852', 'zh-CN')).toEqual({
        region: 'HK',
        dialCode: '+852',
        nationalNumber: '',
        e164: '',
        hasExplicitDialCode: true,
      });

      // Unknown international dial code
      expect(parsePhoneNumber('+999 1234-5678', 'zh-CN')).toEqual({
        region: 'CN',
        dialCode: '+',
        nationalNumber: '99912345678',
        e164: '+99912345678',
        hasExplicitDialCode: true,
      });
      expect(parsePhoneNumber('+', 'zh-CN')).toEqual({
        region: 'CN',
        dialCode: '+',
        nationalNumber: '',
        e164: '',
        hasExplicitDialCode: true,
      });
    });

    it('handles domestic numbers, numeric inputs, and trunk leading zero stripping rules', () => {
      // Trunk '0' stripped when length > minDigits for trunk-zero regions
      expect(parsePhoneNumber('090-1234-5678', 'ja-JP')).toEqual({
        region: 'JP',
        dialCode: '+81',
        nationalNumber: '9012345678',
        e164: '+819012345678',
        hasExplicitDialCode: false,
      });
      expect(parsePhoneNumber('07700 900123', 'en-GB').e164).toBe('+447700900123');
      // Not stripped when length <= minDigits
      expect(parsePhoneNumber('012345678', 'ja-JP').nationalNumber).toBe('012345678');
      // Not stripped for regions where leading 0 is significant (IT) or non-trunk (CN)
      expect(parsePhoneNumber('0612345678', 'it-IT').nationalNumber).toBe('0612345678');
      expect(parsePhoneNumber(13800138000, 'zh-CN').e164).toBe('+8613800138000');
    });
  });

  describe('composeE164', () => {
    it('composes E.164 values, strips trunk zero when applicable, and returns empty for non-digits', () => {
      expect(composeE164('CN', '138-0013-8000')).toBe('+8613800138000');
      expect(composeE164('US', '(415) 555-0199')).toBe('+14155550199');
      expect(composeE164('JP', '090-1234-5678')).toBe('+819012345678');
      expect(composeE164('JP', '012345678')).toBe('+81012345678');
      expect(composeE164('IT', '0612345678')).toBe('+390612345678');
      expect(composeE164('CN', '---')).toBe('');
      expect(composeE164('CN', '')).toBe('');
      expect(composeE164('UNKNOWN', '13800138000')).toBe('+8613800138000');
    });
  });

  describe('formatPhoneDisplay', () => {
    it('formats empty, masked, unparseable, US/CA, international, short, and long numbers', () => {
      expect(formatPhoneDisplay(null)).toBe('—');
      expect(formatPhoneDisplay(undefined)).toBe('—');
      expect(formatPhoneDisplay('')).toBe('—');
      expect(formatPhoneDisplay('   ')).toBe('—');
      expect(formatPhoneDisplay('138****8000', 'zh-CN')).toBe('138****8000');
      expect(formatPhoneDisplay('+86', 'zh-CN')).toBe('+86');
      expect(formatPhoneDisplay('abc', 'zh-CN')).toBe('abc');

      // Standard regional grouping
      expect(formatPhoneDisplay('+8613800138000', 'zh-CN')).toBe('+86 138 0013 8000');
      expect(formatPhoneDisplay('13800138000', 'zh-CN')).toBe('+86 138 0013 8000');
      expect(formatPhoneDisplay('+85291234567', 'zh-HK')).toBe('+852 9123 4567');
      expect(formatPhoneDisplay('+819012345678', 'ja-JP')).toBe('+81 90 1234 5678');

      // Short digits (early break in groupDigits) and extra digits (tail remainder in groupDigits)
      expect(formatPhoneDisplay('+86138', 'zh-CN')).toBe('+86 138');
      expect(formatPhoneDisplay('+861380013800099', 'zh-CN')).toBe('+86 138 0013 8000 99');

      // US/CA 10-digit vs non-10-digit, local vs explicit dial code
      expect(formatPhoneDisplay('4155550199', 'en-US')).toBe('(415) 555-0199');
      expect(formatPhoneDisplay('+14155550199', 'en-US')).toBe('+1 (415) 555-0199');
      expect(formatPhoneDisplay('4165550142', 'en-CA')).toBe('(416) 555-0142');
      expect(formatPhoneDisplay('+1415555', 'en-US')).toBe('+1 415 555');
      expect(formatPhoneDisplay('415555', 'en-US')).toBe('415 555');

      // Unknown international dial code
      expect(formatPhoneDisplay('+9991234567', 'zh-CN')).toBe('+9991234567');
    });
  });

  describe('validatePhoneNumber', () => {
    it('accepts empty and masked inputs by default', () => {
      expect(validatePhoneNumber(null)).toEqual({valid: true});
      expect(validatePhoneNumber('')).toEqual({valid: true});
      expect(validatePhoneNumber('   ')).toEqual({valid: true});
      expect(validatePhoneNumber('138****8000', {requireMobile: true})).toEqual({valid: true});
    });

    it('enforces allowedRegions, mobile vs national patterns, and generic international digit counts', () => {
      expect(validatePhoneNumber('+8613800138000', {requireMobile: true})).toEqual({valid: true});
      expect(validatePhoneNumber('+862112345678', {requireMobile: false})).toEqual({valid: true});
      expect(validatePhoneNumber('+862112345678', {requireMobile: true})).toEqual({
        valid: false,
        code: 'INVALID_FORMAT',
      });
      expect(validatePhoneNumber('+8612345', {requireMobile: true})).toEqual({
        valid: false,
        code: 'INVALID_FORMAT',
      });

      expect(validatePhoneNumber('+14155550199', {allowedRegions: [' cn ', 'HK']})).toEqual({
        valid: false,
        code: 'REGION_NOT_ALLOWED',
      });
      expect(validatePhoneNumber('+85291234567', {allowedRegions: ['cn', ' hk '], requireMobile: true})).toEqual({
        valid: true,
      });
      expect(validatePhoneNumber('+85221234567', {allowedRegions: ['HK'], requireMobile: true})).toEqual({
        valid: false,
        code: 'INVALID_FORMAT',
      });
      expect(validatePhoneNumber('+85221234567', {allowedRegions: [' ', ''], requireMobile: false})).toEqual({
        valid: true,
      });

      // Unknown dial code falls back to 7-15 digit E.164 check
      expect(validatePhoneNumber('+9991234567')).toEqual({valid: true});
      expect(validatePhoneNumber('+99912')).toEqual({valid: false, code: 'INVALID_FORMAT'});
      expect(validatePhoneNumber('+99912345678901234')).toEqual({valid: false, code: 'INVALID_FORMAT'});
    });
  });

  describe('formatRegionalCurrency and formatRegionalNumber', () => {
    it('formats numbers, comma-formatted strings, negatives, zero, and custom empty fallbacks', () => {
      expect(formatRegionalCurrency(null)).toBe('—');
      expect(formatRegionalCurrency(undefined, 'en-US', undefined, 'N/A')).toBe('N/A');
      expect(formatRegionalCurrency('', 'en-US', undefined, '-')).toBe('-');

      expect(formatRegionalCurrency(12345.6, 'zh-CN')).toMatch(/12,345\.60/);
      expect(formatRegionalCurrency(' 12,345.6 ', 'en-US')).toMatch(/\$12,345\.60/);
      expect(formatRegionalCurrency(-99.5, 'en-GB')).toMatch(/-£99\.50/);
      expect(formatRegionalCurrency(0, 'en-US', 'eur')).toMatch(/€0\.00/);
      expect(formatRegionalCurrency(100, '   ')).toMatch(/100\.00/);

      // Non-finite values return stringified value verbatim
      expect(formatRegionalCurrency(Number.NaN, 'en-US')).toBe('NaN');
      expect(formatRegionalCurrency(Number.POSITIVE_INFINITY, 'en-US')).toBe('Infinity');
      expect(formatRegionalCurrency('not-a-number', 'en-US')).toBe('not-a-number');

      // Invalid currency code triggers catch fallback using profile symbol
      expect(formatRegionalCurrency(42.5, 'en-US', 'BAD_CURRENCY')).toBe('$42.50');
      expect(formatRegionalCurrency(42.5, 'zh-CN', 'INVALID')).toBe('¥42.50');

      // Uses activeLocale when locale is omitted
      setWindowLocale('en-US');
      expect(formatRegionalCurrency(12.5)).toMatch(/\$12\.50/);
    });

    it('formats regional numbers and falls back cleanly on invalid locales or non-finite values', () => {
      expect(formatRegionalNumber(null)).toBe('—');
      expect(formatRegionalNumber(undefined, 'en-US', '-')).toBe('-');
      expect(formatRegionalNumber('', 'en-US', 'N/A')).toBe('N/A');

      expect(formatRegionalNumber(1234567.89, 'en-US')).toBe('1,234,567.89');
      expect(formatRegionalNumber('1,234,567.89', 'de-DE')).toBe('1.234.567,89');
      expect(formatRegionalNumber(-42.5, '   ')).toBe('-42.5');
      expect(formatRegionalNumber(0, 'zh-CN')).toBe('0');

      expect(formatRegionalNumber(Number.NaN, 'en-US')).toBe('NaN');
      expect(formatRegionalNumber(Number.NEGATIVE_INFINITY, 'en-US')).toBe('-Infinity');
      expect(formatRegionalNumber('abc', 'en-US')).toBe('abc');

      // Invalid BCP-47 locale triggers catch fallback
      expect(formatRegionalNumber(1234.5, 'invalid_locale_!!!')).toBe('1234.5');

      // Uses activeLocale when locale is omitted
      setWindowLocale('de-DE');
      expect(formatRegionalNumber(1234.5)).toBe('1.234,5');
    });
  });
});
