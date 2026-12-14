import test from 'node:test';
import assert from 'node:assert/strict';
import {
  composeE164,
  formatPhoneDisplay,
  formatRegionalCurrency,
  parsePhoneNumber,
  regionalDateFormat,
  regionalDateTimeFormat,
  regionalTimeFormat,
  resolveRegionForLocale,
  validatePhoneNumber,
} from './regional.ts';

test('resolves region and date/time/currency conventions automatically from locale', () => {
  assert.equal(resolveRegionForLocale('zh-CN'), 'CN');
  assert.equal(resolveRegionForLocale('zh-HK'), 'HK');
  assert.equal(resolveRegionForLocale('zh-TW'), 'TW');
  assert.equal(resolveRegionForLocale('en-US'), 'US');
  assert.equal(resolveRegionForLocale('en-GB'), 'GB');
  assert.equal(resolveRegionForLocale('ja-JP'), 'JP');
  assert.equal(resolveRegionForLocale('de-DE'), 'DE');
  assert.equal(resolveRegionForLocale('ko-KR'), 'KR');
  assert.equal(resolveRegionForLocale('en-US', 'SG'), 'SG');

  assert.equal(regionalDateFormat('zh-CN'), 'YYYY-MM-DD');
  assert.equal(regionalDateFormat('en-US'), 'MM/DD/YYYY');
  assert.equal(regionalDateFormat('en-GB'), 'DD/MM/YYYY');
  assert.equal(regionalDateFormat('ja-JP'), 'YYYY/MM/DD');
  assert.equal(regionalDateFormat('de-DE'), 'DD.MM.YYYY');
  assert.equal(regionalDateFormat('ko-KR'), 'YYYY.MM.DD');

  assert.equal(regionalDateTimeFormat('zh-CN'), 'YYYY-MM-DD HH:mm:ss');
  assert.equal(regionalDateTimeFormat('en-US'), 'MM/DD/YYYY hh:mm:ss A');
  assert.equal(regionalTimeFormat('en-US'), 'hh:mm:ss A');
  assert.equal(regionalTimeFormat('zh-CN'), 'HH:mm:ss');
});

test('parses, composes, formats, and validates international and legacy local phone numbers', () => {
  assert.equal(composeE164('CN', '138-0013-8000'), '+8613800138000');
  assert.equal(composeE164('US', '(415) 555-0199'), '+14155550199');
  assert.equal(composeE164('JP', '090-1234-5678'), '+819012345678');

  assert.equal(formatPhoneDisplay('+8613800138000', 'zh-CN'), '+86 138 0013 8000');
  assert.equal(formatPhoneDisplay('+14155550199', 'en-US'), '+1 (415) 555-0199');
  assert.equal(formatPhoneDisplay('+85291234567', 'zh-HK'), '+852 9123 4567');
  assert.equal(formatPhoneDisplay('+819012345678', 'ja-JP'), '+81 90 1234 5678');
  // Legacy unprefixed local phone adapts to current locale region
  assert.equal(formatPhoneDisplay('13800138000', 'zh-CN'), '+86 138 0013 8000');
  // Masked phone values remain untouched
  assert.equal(formatPhoneDisplay('138****8000', 'zh-CN'), '138****8000');

  const parsedHk = parsePhoneNumber('+852 9123-4567', 'zh-CN');
  assert.equal(parsedHk.region, 'HK');
  assert.equal(parsedHk.dialCode, '+852');
  assert.equal(parsedHk.nationalNumber, '91234567');

  assert.equal(validatePhoneNumber('+8613800138000', {requireMobile: true}).valid, true);
  assert.equal(validatePhoneNumber('+8612345', {requireMobile: true}).valid, false);
  assert.equal(validatePhoneNumber('+14155550199', {allowedRegions: ['CN', 'HK']}).valid, false);
  assert.equal(validatePhoneNumber('+85291234567', {allowedRegions: ['CN', 'HK']}).valid, true);
});

test('formats currency using regional default currency and locale conventions', () => {
  const cn = formatRegionalCurrency(12345.6, 'zh-CN');
  const us = formatRegionalCurrency(12345.6, 'en-US');
  const gb = formatRegionalCurrency(12345.6, 'en-GB');
  assert.match(cn, /12,345\.60/);
  assert.match(us, /\$12,345\.60/);
  assert.match(gb, /£12,345\.60/);
});
