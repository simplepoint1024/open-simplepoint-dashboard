import {describe, expect, it} from 'vitest';
import {
  canonicalLocale,
  editLocalizedText,
  inheritLocalizedText,
  localizeRouteNames,
  localizedOverride,
  localizedTextValid,
  resolveLocalizedText,
  type LocalizedText,
} from './localizedText.ts';

const baseValue: LocalizedText = {
  defaultValue: '客户',
  defaultLocale: 'zh-CN',
  translations: {'zh-CN': '客户', en: 'Customers', 'en-GB': 'Clients'},
};

describe('localizedText', () => {
  describe('canonicalLocale', () => {
    it('canonicalizes valid BCP-47 tags and replaces underscores', () => {
      expect(canonicalLocale('zh_CN')).toBe('zh-CN');
      expect(canonicalLocale('zh_Hant_TW')).toBe('zh-Hant-TW');
      expect(canonicalLocale('EN-us')).toBe('en-US');
      expect(canonicalLocale('sl-rozaj')).toBe('sl-rozaj');
    });

    it('rejects undetermined, malformed, extended, or overly long locale tags', () => {
      expect(() => canonicalLocale('und')).toThrow('form.localized.invalid');
      expect(() => canonicalLocale('en-u-ca-gregory')).toThrow('form.localized.invalid');
      expect(() => canonicalLocale('en-x-private')).toThrow('form.localized.invalid');
      expect(() => canonicalLocale('')).toThrow();
      expect(() => canonicalLocale('not_a_valid_locale_tag_123')).toThrow();
      // Valid BCP-47 variant chain whose canonicalized form exceeds 64 characters
      const longTag = 'en-US-alalc97-baku1926-biske-bohoric-boont-cornu-dajnko-ekavsk-fonipa-fonupa-hepburn';
      expect(longTag.length).toBeGreaterThan(64);
      expect(() => canonicalLocale(longTag)).toThrow('form.localized.invalid');
    });
  });

  describe('localizedOverride', () => {
    it('returns undefined for null, undefined, masked scalar, or malformed translations', () => {
      expect(localizedOverride(null, 'en-US')).toBeUndefined();
      expect(localizedOverride(undefined, 'en-US')).toBeUndefined();
      expect(localizedOverride('***' as unknown as LocalizedText, 'en-US')).toBeUndefined();
      expect(
        localizedOverride({defaultValue: 'A', defaultLocale: 'en', translations: [] as unknown as Record<string, string>}, 'en'),
      ).toBeUndefined();
      expect(
        localizedOverride({defaultValue: 'A', defaultLocale: 'en'} as unknown as LocalizedText, 'en'),
      ).toBeUndefined();
    });

    it('matches exact locale tag before falling back to base language tag', () => {
      expect(localizedOverride(baseValue, 'en_GB')).toBe('Clients');
      expect(localizedOverride(baseValue, 'en-US')).toBe('Customers');
      expect(localizedOverride(baseValue, 'ja-JP')).toBeUndefined();
    });
  });

  describe('resolveLocalizedText', () => {
    it('prioritizes custom overrides over platform inherited values, default value, and fallback', () => {
      expect(resolveLocalizedText(baseValue, 'en-GB', 'Platform')).toEqual({
        text: 'Clients',
        source: 'TENANT_CUSTOM',
      });
      expect(resolveLocalizedText(baseValue, 'en-US', 'Platform', 'PLATFORM')).toEqual({
        text: 'Customers',
        source: 'PLATFORM_CUSTOM',
      });
      expect(resolveLocalizedText(baseValue, 'ja-JP', '顧客')).toEqual({
        text: '顧客',
        source: 'PLATFORM_INHERITED',
      });
      expect(resolveLocalizedText(baseValue, 'ja-JP')).toEqual({
        text: '客户',
        source: 'DEFAULT',
      });
      expect(resolveLocalizedText(null, 'ja-JP', undefined, 'TENANT', 'Fallback')).toEqual({
        text: 'Fallback',
        source: 'DEFAULT',
      });
      expect(resolveLocalizedText(null, 'ja-JP')).toEqual({
        text: '',
        source: 'MISSING',
      });
      // Literal dotted text is preserved without interpreting as an i18n key
      expect(resolveLocalizedText({...baseValue, translations: {'en-US': 'menu.home'}}, 'en-US')).toEqual({
        text: 'menu.home',
        source: 'TENANT_CUSTOM',
      });
      // Masked scalar never dereferences translations
      expect(resolveLocalizedText('***' as unknown as LocalizedText, 'en-US', undefined, 'TENANT', '***')).toEqual({
        text: '***',
        source: 'DEFAULT',
      });
    });
  });

  describe('editLocalizedText and inheritLocalizedText', () => {
    it('immutably updates non-default or default locale values and restores inheritance selectively', () => {
      const original = structuredClone(baseValue);
      const editedJa = editLocalizedText(baseValue, 'ja_JP', '顧客');
      expect(baseValue).toEqual(original);
      expect(editedJa.defaultValue).toBe('客户');
      expect(editedJa.translations['ja-JP']).toBe('顧客');

      const editedDefault = editLocalizedText(baseValue, 'zh_CN', '新客户');
      expect(editedDefault.defaultValue).toBe('新客户');
      expect(editedDefault.translations['zh-CN']).toBe('新客户');

      // Restoring non-default language removes only that override and keeps defaultValue even when inherited is provided
      expect(inheritLocalizedText(editedJa, 'ja-JP', 'Ignored')).toEqual(baseValue);

      // Restoring default language updates defaultValue when inherited is provided
      const restoredWithInherited = inheritLocalizedText(baseValue, 'zh-CN', '客户资料');
      expect(restoredWithInherited.defaultValue).toBe('客户资料');
      expect(restoredWithInherited.translations['zh-CN']).toBeUndefined();
      expect(restoredWithInherited.translations.en).toBe('Customers');
      expect(resolveLocalizedText(restoredWithInherited, 'zh-CN', '客户资料').source).toBe('PLATFORM_INHERITED');

      // Restoring default language without inherited keeps existing defaultValue
      const restoredWithoutInherited = inheritLocalizedText(baseValue, 'zh-CN');
      expect(restoredWithoutInherited.defaultValue).toBe('客户');
      expect(restoredWithoutInherited.translations['zh-CN']).toBeUndefined();
    });
  });

  describe('localizedTextValid', () => {
    it('validates Unicode code point lengths, canonical uniqueness, language limits, and non-blank text', () => {
      expect(localizedTextValid(baseValue)).toBe(true);
      expect(localizedTextValid({...baseValue, defaultValue: '😀'.repeat(100)}, 100)).toBe(true);
      expect(localizedTextValid({...baseValue, defaultValue: '😀'.repeat(101)}, 100)).toBe(false);

      // Rejects duplicate canonical locales, blank values, extended locales, invalid defaultLocale, and maxLanguages overflow
      expect(localizedTextValid({...baseValue, translations: {'en-US': 'A', en_US: 'B'}})).toBe(false);
      expect(localizedTextValid({...baseValue, translations: {en: '   '}})).toBe(false);
      expect(localizedTextValid({...baseValue, defaultValue: '   '})).toBe(false);
      expect(localizedTextValid({...baseValue, translations: {'en-u-ca-gregory': 'A'}})).toBe(false);
      expect(localizedTextValid({...baseValue, defaultLocale: 'und'})).toBe(false);
      expect(localizedTextValid(baseValue, 255, 1)).toBe(false);
      expect(
        localizedTextValid({
          ...baseValue,
          translations: {en: 123 as unknown as string},
        }),
      ).toBe(false);
    });
  });

  describe('localizeRouteNames', () => {
    it('applies tenant overrides recursively, preserves route metadata and masked projections, and avoids mutation', () => {
      type RouteItem = {
        id: string;
        title?: string;
        label?: string;
        path?: string;
        code?: string;
        nameLocalization?: LocalizedText | null;
        children?: RouteItem[];
      };

      const routes: RouteItem[] = [
        {
          id: 'a',
          title: 'menu.customer',
          label: '旧名称',
          path: '/customer',
          code: 'customers',
          nameLocalization: baseValue,
          children: [
            {id: 'b', title: 'menu.detail', label: '明细', path: '/customer/detail'},
            {
              id: 'c',
              title: 'menu.nested',
              label: '子项',
              nameLocalization: {defaultValue: '子项', defaultLocale: 'zh-CN', translations: {en: 'Child'}},
            },
          ],
        },
        {
          id: 'masked',
          label: '***',
          nameLocalization: '***' as unknown as LocalizedText,
        },
      ];

      const snapshot = structuredClone(routes);
      const english = localizeRouteNames(routes, 'en-GB');
      const japanese = localizeRouteNames(routes, 'ja-JP');

      expect(routes).toEqual(snapshot);
      expect(english[0].label).toBe('Clients');
      expect(english[0].title).toBe('');
      expect(english[0].path).toBe('/customer');
      expect(english[0].code).toBe('customers');
      expect(english[0].children?.[0]).toEqual(routes[0].children?.[0]);
      expect(english[0].children?.[1].label).toBe('Child');
      expect(english[0].children?.[1].title).toBe('');

      // No ja-JP override falls back to defaultValue and retains platform title key
      expect(japanese[0].label).toBe('客户');
      expect(japanese[0].title).toBe('menu.customer');

      // Masked projection stays untouched
      expect(english[1]).toEqual(routes[1]);
    });
  });
});
