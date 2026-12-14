export type RegionalProfile = {
  /** ISO 3166-1 alpha-2 country/region code. */
  region: string;
  /** E.164 international dialing prefix including '+'. */
  dialCode: string;
  labelZh: string;
  labelEn: string;
  /** Regional display format for ISO calendar dates (YYYY-MM-DD storage never changes). */
  dateFormat: string;
  /** Regional display format for offset-bearing datetimes. */
  dateTimeFormat: string;
  /** Regional display format for civil clock times (HH:mm:ss storage never changes). */
  timeFormat: string;
  hour12: boolean;
  currencyCode: string;
  currencySymbol: string;
  /** Linear, non-backtracking validation pattern for national subscriber digits (without dial code). */
  nationalPattern: RegExp;
  /** Mobile-specific pattern when requireMobile=true. */
  mobilePattern: RegExp;
  minDigits: number;
  maxDigits: number;
  example: string;
  /** Digit grouping widths used for readable display formatting. */
  groups: readonly number[];
};

export const REGIONAL_PROFILES: readonly RegionalProfile[] = [
  {
    region: 'CN',
    dialCode: '+86',
    labelZh: '中国大陆',
    labelEn: 'China Mainland',
    dateFormat: 'YYYY-MM-DD',
    dateTimeFormat: 'YYYY-MM-DD HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'CNY',
    currencySymbol: '¥',
    nationalPattern: /^(?:1[3-9]\d{9}|[2-9]\d{6,10})$/,
    mobilePattern: /^1[3-9]\d{9}$/,
    minDigits: 7,
    maxDigits: 11,
    example: '138 0013 8000',
    groups: [3, 4, 4],
  },
  {
    region: 'HK',
    dialCode: '+852',
    labelZh: '中国香港',
    labelEn: 'Hong Kong SAR',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'HKD',
    currencySymbol: 'HK$',
    nationalPattern: /^[2-9]\d{7}$/,
    mobilePattern: /^[4-9]\d{7}$/,
    minDigits: 8,
    maxDigits: 8,
    example: '9123 4567',
    groups: [4, 4],
  },
  {
    region: 'TW',
    dialCode: '+886',
    labelZh: '中国台湾',
    labelEn: 'Taiwan, China',
    dateFormat: 'YYYY/MM/DD',
    dateTimeFormat: 'YYYY/MM/DD HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'TWD',
    currencySymbol: 'NT$',
    nationalPattern: /^(?:9\d{8}|[2-8]\d{7,8})$/,
    mobilePattern: /^9\d{8}$/,
    minDigits: 8,
    maxDigits: 9,
    example: '912 345 678',
    groups: [3, 3, 3],
  },
  {
    region: 'MO',
    dialCode: '+853',
    labelZh: '中国澳门',
    labelEn: 'Macao SAR',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'MOP',
    currencySymbol: 'MOP$',
    nationalPattern: /^[268]\d{7}$/,
    mobilePattern: /^6\d{7}$/,
    minDigits: 8,
    maxDigits: 8,
    example: '6612 3456',
    groups: [4, 4],
  },
  {
    region: 'US',
    dialCode: '+1',
    labelZh: '美国',
    labelEn: 'United States',
    dateFormat: 'MM/DD/YYYY',
    dateTimeFormat: 'MM/DD/YYYY hh:mm:ss A',
    timeFormat: 'hh:mm:ss A',
    hour12: true,
    currencyCode: 'USD',
    currencySymbol: '$',
    nationalPattern: /^[2-9]\d{9}$/,
    mobilePattern: /^[2-9]\d{9}$/,
    minDigits: 10,
    maxDigits: 10,
    example: '415 555 0199',
    groups: [3, 3, 4],
  },
  {
    region: 'CA',
    dialCode: '+1',
    labelZh: '加拿大',
    labelEn: 'Canada',
    dateFormat: 'YYYY-MM-DD',
    dateTimeFormat: 'YYYY-MM-DD hh:mm:ss A',
    timeFormat: 'hh:mm:ss A',
    hour12: true,
    currencyCode: 'CAD',
    currencySymbol: 'CA$',
    nationalPattern: /^[2-9]\d{9}$/,
    mobilePattern: /^[2-9]\d{9}$/,
    minDigits: 10,
    maxDigits: 10,
    example: '416 555 0142',
    groups: [3, 3, 4],
  },
  {
    region: 'GB',
    dialCode: '+44',
    labelZh: '英国',
    labelEn: 'United Kingdom',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'GBP',
    currencySymbol: '£',
    nationalPattern: /^[1-9]\d{8,9}$/,
    mobilePattern: /^7\d{9}$/,
    minDigits: 9,
    maxDigits: 10,
    example: '7700 900123',
    groups: [4, 6],
  },
  {
    region: 'JP',
    dialCode: '+81',
    labelZh: '日本',
    labelEn: 'Japan',
    dateFormat: 'YYYY/MM/DD',
    dateTimeFormat: 'YYYY/MM/DD HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'JPY',
    currencySymbol: '¥',
    nationalPattern: /^[1-9]\d{8,9}$/,
    mobilePattern: /^[789]0\d{8}$/,
    minDigits: 9,
    maxDigits: 10,
    example: '90 1234 5678',
    groups: [2, 4, 4],
  },
  {
    region: 'KR',
    dialCode: '+82',
    labelZh: '韩国',
    labelEn: 'South Korea',
    dateFormat: 'YYYY.MM.DD',
    dateTimeFormat: 'YYYY.MM.DD HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'KRW',
    currencySymbol: '₩',
    nationalPattern: /^[1-9]\d{7,9}$/,
    mobilePattern: /^10\d{7,8}$/,
    minDigits: 8,
    maxDigits: 10,
    example: '10 1234 5678',
    groups: [2, 4, 4],
  },
  {
    region: 'SG',
    dialCode: '+65',
    labelZh: '新加坡',
    labelEn: 'Singapore',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'SGD',
    currencySymbol: 'S$',
    nationalPattern: /^[3689]\d{7}$/,
    mobilePattern: /^[89]\d{7}$/,
    minDigits: 8,
    maxDigits: 8,
    example: '9123 4567',
    groups: [4, 4],
  },
  {
    region: 'AU',
    dialCode: '+61',
    labelZh: '澳大利亚',
    labelEn: 'Australia',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'AUD',
    currencySymbol: 'A$',
    nationalPattern: /^[2-9]\d{8}$/,
    mobilePattern: /^4\d{8}$/,
    minDigits: 9,
    maxDigits: 9,
    example: '412 345 678',
    groups: [3, 3, 3],
  },
  {
    region: 'DE',
    dialCode: '+49',
    labelZh: '德国',
    labelEn: 'Germany',
    dateFormat: 'DD.MM.YYYY',
    dateTimeFormat: 'DD.MM.YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'EUR',
    currencySymbol: '€',
    nationalPattern: /^[1-9]\d{6,11}$/,
    mobilePattern: /^1[567]\d{8,9}$/,
    minDigits: 7,
    maxDigits: 12,
    example: '151 2345 6789',
    groups: [3, 4, 4],
  },
  {
    region: 'FR',
    dialCode: '+33',
    labelZh: '法国',
    labelEn: 'France',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'EUR',
    currencySymbol: '€',
    nationalPattern: /^[1-9]\d{8}$/,
    mobilePattern: /^[67]\d{8}$/,
    minDigits: 9,
    maxDigits: 9,
    example: '6 12 34 56 78',
    groups: [1, 2, 2, 2, 2],
  },
  {
    region: 'ES',
    dialCode: '+34',
    labelZh: '西班牙',
    labelEn: 'Spain',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'EUR',
    currencySymbol: '€',
    nationalPattern: /^[6-9]\d{8}$/,
    mobilePattern: /^[67]\d{8}$/,
    minDigits: 9,
    maxDigits: 9,
    example: '612 345 678',
    groups: [3, 3, 3],
  },
  {
    region: 'IT',
    dialCode: '+39',
    labelZh: '意大利',
    labelEn: 'Italy',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'EUR',
    currencySymbol: '€',
    nationalPattern: /^[03]\d{7,9}$/,
    mobilePattern: /^3\d{8,9}$/,
    minDigits: 8,
    maxDigits: 10,
    example: '312 345 6789',
    groups: [3, 3, 4],
  },
  {
    region: 'NL',
    dialCode: '+31',
    labelZh: '荷兰',
    labelEn: 'Netherlands',
    dateFormat: 'DD-MM-YYYY',
    dateTimeFormat: 'DD-MM-YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'EUR',
    currencySymbol: '€',
    nationalPattern: /^[1-9]\d{8}$/,
    mobilePattern: /^6\d{8}$/,
    minDigits: 9,
    maxDigits: 9,
    example: '6 1234 5678',
    groups: [1, 4, 4],
  },
  {
    region: 'BR',
    dialCode: '+55',
    labelZh: '巴西',
    labelEn: 'Brazil',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'BRL',
    currencySymbol: 'R$',
    nationalPattern: /^[1-9]\d{9,10}$/,
    mobilePattern: /^[1-9]\d9\d{8}$/,
    minDigits: 10,
    maxDigits: 11,
    example: '11 91234 5678',
    groups: [2, 5, 4],
  },
  {
    region: 'MY',
    dialCode: '+60',
    labelZh: '马来西亚',
    labelEn: 'Malaysia',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'MYR',
    currencySymbol: 'RM',
    nationalPattern: /^1\d{8,9}|[3-9]\d{7,8}$/,
    mobilePattern: /^1\d{8,9}$/,
    minDigits: 8,
    maxDigits: 10,
    example: '12 345 6789',
    groups: [2, 3, 4],
  },
  {
    region: 'TH',
    dialCode: '+66',
    labelZh: '泰国',
    labelEn: 'Thailand',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'THB',
    currencySymbol: '฿',
    nationalPattern: /^[2-9]\d{7,8}$/,
    mobilePattern: /^[689]\d{8}$/,
    minDigits: 8,
    maxDigits: 9,
    example: '81 234 5678',
    groups: [2, 3, 4],
  },
  {
    region: 'VN',
    dialCode: '+84',
    labelZh: '越南',
    labelEn: 'Vietnam',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'VND',
    currencySymbol: '₫',
    nationalPattern: /^[2-9]\d{8,9}$/,
    mobilePattern: /^[35789]\d{8}$/,
    minDigits: 9,
    maxDigits: 10,
    example: '91 234 5678',
    groups: [2, 3, 4],
  },
  {
    region: 'ID',
    dialCode: '+62',
    labelZh: '印度尼西亚',
    labelEn: 'Indonesia',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY HH:mm:ss',
    timeFormat: 'HH:mm:ss',
    hour12: false,
    currencyCode: 'IDR',
    currencySymbol: 'Rp',
    nationalPattern: /^8\d{8,11}|[2-7]\d{7,10}$/,
    mobilePattern: /^8\d{8,11}$/,
    minDigits: 8,
    maxDigits: 12,
    example: '812 3456 7890',
    groups: [3, 4, 4],
  },
  {
    region: 'IN',
    dialCode: '+91',
    labelZh: '印度',
    labelEn: 'India',
    dateFormat: 'DD/MM/YYYY',
    dateTimeFormat: 'DD/MM/YYYY hh:mm:ss A',
    timeFormat: 'hh:mm:ss A',
    hour12: true,
    currencyCode: 'INR',
    currencySymbol: '₹',
    nationalPattern: /^[6-9]\d{9}|[1-5]\d{7,9}$/,
    mobilePattern: /^[6-9]\d{9}$/,
    minDigits: 8,
    maxDigits: 10,
    example: '98765 43210',
    groups: [5, 5],
  },
] as const;

const PROFILE_BY_REGION = new Map<string, RegionalProfile>(
  REGIONAL_PROFILES.map(profile => [profile.region, profile]),
);

// Longest dial-code first so +852 / +886 match before shorter prefixes.
const PROFILES_BY_DIAL_LENGTH = [...REGIONAL_PROFILES].sort(
  (a, b) => b.dialCode.length - a.dialCode.length,
);

const LANGUAGE_DEFAULT_REGION: Record<string, string> = {
  zh: 'CN',
  en: 'US',
  ja: 'JP',
  ko: 'KR',
  de: 'DE',
  fr: 'FR',
  es: 'ES',
  it: 'IT',
  nl: 'NL',
  pt: 'BR',
  vi: 'VN',
  th: 'TH',
  id: 'ID',
  ms: 'MY',
  hi: 'IN',
};

const activeLocale = () =>
  typeof window === 'undefined' ? 'zh-CN' : (window as unknown as {spI18n?: {locale?: string}}).spI18n?.locale ?? 'zh-CN';

/** Resolves ISO-3166-1 alpha-2 region code from an explicit setting or active BCP-47 locale. */
export function resolveRegionForLocale(locale?: string | null, explicitRegion?: string | null): string {
  const pinned = (explicitRegion ?? '').trim().toUpperCase();
  if (pinned && pinned !== 'AUTO' && PROFILE_BY_REGION.has(pinned)) {
    return pinned;
  }
  const tag = (locale ?? activeLocale()).trim().replace(/_/g, '-');
  const parts = tag.split('-').filter(Boolean);
  for (let i = parts.length - 1; i >= 1; i--) {
    const candidate = parts[i].toUpperCase();
    if (candidate.length === 2 && PROFILE_BY_REGION.has(candidate)) {
      return candidate;
    }
  }
  if (parts.some((part: string) => part.toLowerCase() === 'hant')) {
    return 'TW';
  }
  const lang = (parts[0] ?? 'zh').toLowerCase();
  return LANGUAGE_DEFAULT_REGION[lang] ?? 'CN';
}

export function getRegionalProfile(locale?: string | null, explicitRegion?: string | null): RegionalProfile {
  const region = resolveRegionForLocale(locale, explicitRegion);
  return PROFILE_BY_REGION.get(region) ?? REGIONAL_PROFILES[0];
}

export function getProfileByRegion(region: string): RegionalProfile {
  return PROFILE_BY_REGION.get(region.trim().toUpperCase()) ?? REGIONAL_PROFILES[0];
}

export function regionalDateFormat(locale?: string | null, explicitRegion?: string | null): string {
  return getRegionalProfile(locale, explicitRegion).dateFormat;
}

export function regionalDateTimeFormat(locale?: string | null, explicitRegion?: string | null): string {
  return getRegionalProfile(locale, explicitRegion).dateTimeFormat;
}

export function regionalTimeFormat(locale?: string | null, explicitRegion?: string | null): string {
  return getRegionalProfile(locale, explicitRegion).timeFormat;
}

export type ParsedPhoneNumber = {
  region: string;
  dialCode: string;
  nationalNumber: string;
  e164: string;
  hasExplicitDialCode: boolean;
};

/** Parses E.164, international, or legacy local numbers into region + national digits. */
export function parsePhoneNumber(raw: unknown, locale?: string | null, explicitRegion?: string | null): ParsedPhoneNumber {
  const fallback = getRegionalProfile(locale, explicitRegion);
  const text = raw == null ? '' : String(raw).trim();
  if (!text) {
    return {
      region: fallback.region,
      dialCode: fallback.dialCode,
      nationalNumber: '',
      e164: '',
      hasExplicitDialCode: false,
    };
  }
  // Keep masked text intact without mutating asterisks.
  if (text.includes('*')) {
    return {
      region: fallback.region,
      dialCode: fallback.dialCode,
      nationalNumber: text,
      e164: text,
      hasExplicitDialCode: text.startsWith('+'),
    };
  }
  const normalized = text.startsWith('00') ? `+${text.slice(2)}` : text;
  if (normalized.startsWith('+')) {
    const compact = `+${normalized.slice(1).replace(/\D/g, '')}`;
    // Prefer fallback region when sharing dialCode (+1 US vs CA).
    if (compact.startsWith(fallback.dialCode)) {
      const national = compact.slice(fallback.dialCode.length);
      return {
        region: fallback.region,
        dialCode: fallback.dialCode,
        nationalNumber: national,
        e164: national ? `${fallback.dialCode}${national}` : '',
        hasExplicitDialCode: true,
      };
    }
    const matched = PROFILES_BY_DIAL_LENGTH.find(item => compact.startsWith(item.dialCode));
    if (matched) {
      const national = compact.slice(matched.dialCode.length);
      return {
        region: matched.region,
        dialCode: matched.dialCode,
        nationalNumber: national,
        e164: national ? `${matched.dialCode}${national}` : '',
        hasExplicitDialCode: true,
      };
    }
    const generic = compact.slice(1);
    return {
      region: fallback.region,
      dialCode: '+',
      nationalNumber: generic,
      e164: generic ? `+${generic}` : '',
      hasExplicitDialCode: true,
    };
  }
  // Strip trunk leading '0' for regions like JP/UK/DE/FR/AU/KR/TW when typing domestic numbers.
  let digits = normalized.replace(/\D/g, '');
  if (
    digits.startsWith('0')
    && digits.length > fallback.minDigits
    && ['TW', 'GB', 'JP', 'KR', 'AU', 'DE', 'FR', 'NL', 'MY', 'TH', 'VN', 'ID', 'IN'].includes(fallback.region)
  ) {
    digits = digits.slice(1);
  }
  return {
    region: fallback.region,
    dialCode: fallback.dialCode,
    nationalNumber: digits,
    e164: digits ? `${fallback.dialCode}${digits}` : '',
    hasExplicitDialCode: false,
  };
}

/** Composes canonical E.164 storage string from a region code and national digits. */
export function composeE164(region: string, nationalInput: string): string {
  const profile = getProfileByRegion(region);
  let digits = nationalInput.replace(/\D/g, '');
  if (!digits) return '';
  if (
    digits.startsWith('0')
    && digits.length > profile.minDigits
    && ['TW', 'GB', 'JP', 'KR', 'AU', 'DE', 'FR', 'NL', 'MY', 'TH', 'VN', 'ID', 'IN'].includes(profile.region)
  ) {
    digits = digits.slice(1);
  }
  return `${profile.dialCode}${digits}`;
}

function groupDigits(digits: string, widths: readonly number[]): string {
  if (!digits || !widths.length) return digits;
  const parts: string[] = [];
  let cursor = 0;
  for (const width of widths) {
    if (cursor >= digits.length) break;
    parts.push(digits.slice(cursor, cursor + width));
    cursor += width;
  }
  if (cursor < digits.length) {
    parts.push(digits.slice(cursor));
  }
  return parts.join(' ');
}

/** Formats a stored E.164 or legacy local phone number according to region conventions without changing stored values. */
export function formatPhoneDisplay(raw: unknown, locale?: string | null, explicitRegion?: string | null): string {
  if (raw == null || raw === '') return '—';
  const text = String(raw).trim();
  if (!text) return '—';
  if (text.includes('*')) return text; // Preserve server-masked phone strings.
  const parsed = parsePhoneNumber(text, locale, explicitRegion);
  if (!parsed.nationalNumber) return text;
  const profile = getProfileByRegion(parsed.region);
  const viewerRegion = resolveRegionForLocale(locale, explicitRegion);
  if (parsed.region === 'US' || parsed.region === 'CA') {
    const n = parsed.nationalNumber;
    const formatted = n.length === 10 ? `(${n.slice(0, 3)}) ${n.slice(3, 6)}-${n.slice(6)}` : groupDigits(n, profile.groups);
    return parsed.hasExplicitDialCode || parsed.region !== viewerRegion ? `${parsed.dialCode} ${formatted}` : formatted;
  }
  const formatted = groupDigits(parsed.nationalNumber, profile.groups);
  if (parsed.dialCode === '+') return `+${parsed.nationalNumber}`;
  return `${parsed.dialCode} ${formatted}`;
}

export type PhoneValidationOptions = {
  locale?: string | null;
  defaultRegion?: string | null;
  allowedRegions?: readonly string[] | null;
  requireMobile?: boolean;
};

export function validatePhoneNumber(
  raw: unknown,
  options: PhoneValidationOptions = {},
): {valid: boolean; code?: 'REGION_NOT_ALLOWED' | 'INVALID_FORMAT'} {
  const text = raw == null ? '' : String(raw).trim();
  if (!text) return {valid: true};
  if (text.includes('*')) return {valid: true};
  const parsed = parsePhoneNumber(text, options.locale, options.defaultRegion);
  const allowed = (options.allowedRegions ?? [])
    .map(item => item.trim().toUpperCase())
    .filter(Boolean);
  if (allowed.length > 0 && !allowed.includes(parsed.region)) {
    return {valid: false, code: 'REGION_NOT_ALLOWED'};
  }
  if (parsed.dialCode === '+') {
    return /^\d{7,15}$/.test(parsed.nationalNumber)
      ? {valid: true}
      : {valid: false, code: 'INVALID_FORMAT'};
  }
  const profile = getProfileByRegion(parsed.region);
  const pattern = options.requireMobile ? profile.mobilePattern : profile.nationalPattern;
  return pattern.test(parsed.nationalNumber)
    ? {valid: true}
    : {valid: false, code: 'INVALID_FORMAT'};
}

/** Formats currency values using the active locale and regional default currency (unless currencyCode is explicit). */
export function formatRegionalCurrency(
  value: unknown,
  locale?: string | null,
  currencyCode?: string | null,
  empty = '—',
): string {
  if (value == null || value === '') return empty;
  const numeric = typeof value === 'number' ? value : Number(String(value).replace(/,/g, '').trim());
  if (!Number.isFinite(numeric)) return String(value);
  const effectiveLocale = (locale ?? activeLocale()).trim() || 'zh-CN';
  const currency = (currencyCode ?? getRegionalProfile(effectiveLocale).currencyCode).trim().toUpperCase();
  try {
    return new Intl.NumberFormat(effectiveLocale, {
      style: 'currency',
      currency,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(numeric);
  } catch {
    const profile = getRegionalProfile(effectiveLocale);
    return `${profile.currencySymbol}${numeric.toFixed(2)}`;
  }
}

export function formatRegionalNumber(value: unknown, locale?: string | null, empty = '—'): string {
  if (value == null || value === '') return empty;
  const numeric = typeof value === 'number' ? value : Number(String(value).replace(/,/g, '').trim());
  if (!Number.isFinite(numeric)) return String(value);
  const effectiveLocale = (locale ?? activeLocale()).trim() || 'zh-CN';
  try {
    return new Intl.NumberFormat(effectiveLocale).format(numeric);
  } catch {
    return String(numeric);
  }
}
