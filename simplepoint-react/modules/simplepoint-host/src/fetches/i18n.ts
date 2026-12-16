import fetches from '@/fetches';
import { get } from '@simplepoint/shared/api/methods';
import {isHttpError} from '@simplepoint/shared/api/client';
import {loadMessageBundle} from './messageLoader';

export type Language = {
  code: string;   // 例如 zh-CN / en-US
  name: string;   // 展示名，例如 中文（简体）/ English
};

export type Messages = Record<string, string>;
type LanguageMapping = Record<string, string>;
type RawLanguageItem = {
  code?: unknown;
  locale?: unknown;
  name?: unknown;
  nameNative?: unknown;
  nameEnglish?: unknown;
};

const FALLBACK_LANGUAGES: Language[] = [
  { code: 'zh-CN', name: 'Chinese (Simplified)' },
  { code: 'en-US', name: 'English (US)' },
];

const normalizeLanguageCode = (code: string) => {
  const [language, region] = code.trim().replace(/_/g, '-').split('-');
  if (!language) return '';
  return region ? `${language.toLowerCase()}-${region.toUpperCase()}` : language.toLowerCase();
};

const toLanguageList = (data: unknown): Language[] => {
  if (Array.isArray(data)) {
    return data
      .map((entry: unknown) => {
        if (!entry || typeof entry !== 'object') {
          return { code: '', name: '' };
        }
        const item = entry as RawLanguageItem;
        const rawCode = item.code ?? item.locale ?? '';
        const rawName = item.name ?? item.nameNative ?? item.nameEnglish ?? item.code ?? item.locale ?? '';
        return {
          code: normalizeLanguageCode(typeof rawCode === 'string' ? rawCode : String(rawCode)),
          name: String(rawName),
        };
      })
      .filter(item => item.code && item.name);
  }

  if (data && typeof data === 'object') {
    return Object.entries(data as LanguageMapping)
      .map(([code, name]) => ({code: normalizeLanguageCode(code), name: String(name)}))
      .filter(item => item.code && item.name);
  }

  return [];
};

// 获取可选语言列表
export async function fetchLanguages(): Promise<Language[]> {
  const { baseUrl, expansion } = fetches['i18n-languages'];
  const url = `${baseUrl}${expansion.mapping}`;

  try {
    const data = await get<unknown>(url);
    const list = toLanguageList(data);
    if (list.length > 0) return list;
  } catch (err) {
    console.warn('[fetchLanguages] Failed to fetch languages:', err);
  }

  return FALLBACK_LANGUAGES;
}

// 获取指定语言的消息键值对（支持命名空间）
export async function fetchMessages(locale: string, namespaces?: string[]): Promise<Messages> {
  const { baseUrl, expansion } = fetches['i18n-messages'];
  const url = `${baseUrl}${expansion.mapping}`;

  const params: Record<string, string> = { locale };
  if (Array.isArray(namespaces) && namespaces.length > 0) {
    params.ns = namespaces.join(',');
  }

  return loadMessageBundle(
    () => get<Messages>(url, params),
    error => isHttpError(error) && (error.kind === 'network' || error.kind === 'timeout'),
  );
}
