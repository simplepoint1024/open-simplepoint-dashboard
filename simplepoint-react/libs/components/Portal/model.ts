import {resolveLocalizedText, type LocalizedText} from '@simplepoint/shared/i18n/localizedText';

export * from './portalCore.ts';

export function resolvePortalText(
  localized: LocalizedText | null | undefined,
  fallback: string | null | undefined,
  locale: string,
): string {
  if (localized) {
    const resolved = resolveLocalizedText(localized, locale, undefined, 'TENANT', fallback ?? '');
    if (resolved.text) return resolved.text;
  }
  return fallback ?? '';
}

export function createLocalizedValue(
  text: string,
  locale = 'zh-CN',
  existing?: LocalizedText | null,
): LocalizedText {
  const baseLocale = existing?.defaultLocale || locale || 'zh-CN';
  const translations = {...(existing?.translations ?? {}), [locale || baseLocale]: text};
  const defaultValue = locale === baseLocale || !existing?.defaultValue ? text : existing.defaultValue;
  return {defaultValue, defaultLocale: baseLocale, translations};
}
