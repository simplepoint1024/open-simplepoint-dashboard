// src/hooks/useLocaleLoader.ts
import {useEffect, useState} from 'react';
import dayjs from 'dayjs';
import 'dayjs/locale/zh-cn';
import zhCN from 'antd/locale/zh_CN';
import type {Locale} from 'antd/es/locale';
import {antdLocaleMapping, dayjsLocaleMapping} from '@/i18n/locale';

// Explicit static import maps prevent Rspack from generating context modules over
// hundreds of unused antd/dayjs locale and .d.ts files.
const antdLocaleLoaders: Record<string, () => Promise<{default: Locale}>> = {
  zh_CN: () => Promise.resolve({default: zhCN}),
  zh_TW: () => import('antd/locale/zh_TW'),
  en_US: () => import('antd/locale/en_US'),
  en_GB: () => import('antd/locale/en_GB'),
  ja_JP: () => import('antd/locale/ja_JP'),
  ko_KR: () => import('antd/locale/ko_KR'),
  de_DE: () => import('antd/locale/de_DE'),
  fr_FR: () => import('antd/locale/fr_FR'),
  es_ES: () => import('antd/locale/es_ES'),
  pt_BR: () => import('antd/locale/pt_BR'),
  pt_PT: () => import('antd/locale/pt_PT'),
  ru_RU: () => import('antd/locale/ru_RU'),
  ar_EG: () => import('antd/locale/ar_EG'),
  it_IT: () => import('antd/locale/it_IT'),
  nl_NL: () => import('antd/locale/nl_NL'),
  vi_VN: () => import('antd/locale/vi_VN'),
  th_TH: () => import('antd/locale/th_TH'),
  id_ID: () => import('antd/locale/id_ID'),
};

const dayjsLocaleLoaders: Record<string, () => Promise<unknown>> = {
  'zh-cn': () => Promise.resolve(),
  'zh-tw': () => import('dayjs/locale/zh-tw'),
  en: () => import('dayjs/locale/en'),
  'en-gb': () => import('dayjs/locale/en-gb'),
  ja: () => import('dayjs/locale/ja'),
  ko: () => import('dayjs/locale/ko'),
  de: () => import('dayjs/locale/de'),
  fr: () => import('dayjs/locale/fr'),
  es: () => import('dayjs/locale/es'),
  'pt-br': () => import('dayjs/locale/pt-br'),
  pt: () => import('dayjs/locale/pt'),
  ru: () => import('dayjs/locale/ru'),
  ar: () => import('dayjs/locale/ar'),
  it: () => import('dayjs/locale/it'),
  nl: () => import('dayjs/locale/nl'),
  vi: () => import('dayjs/locale/vi'),
  th: () => import('dayjs/locale/th'),
  id: () => import('dayjs/locale/id'),
};

dayjs.locale('zh-cn');

export function useLocaleLoader(locale: string) {
  const [currentLocale, setCurrentLocale] = useState<Locale>(zhCN);

  useEffect(() => {
    let active = true;
    const dayjsLocale = dayjsLocaleMapping[locale] ?? 'en';
    const antdLocale = antdLocaleMapping[locale] ?? 'zh_CN';

    if (dayjsLocale === 'zh-cn') {
      dayjs.locale('zh-cn');
    } else {
      const loadDayjs = dayjsLocaleLoaders[dayjsLocale] ?? dayjsLocaleLoaders.en;
      void loadDayjs()
        .then(() => {
          if (active) dayjs.locale(dayjsLocaleLoaders[dayjsLocale] ? dayjsLocale : 'en');
        })
        .catch(() => {
          if (active) dayjs.locale('en');
        });
    }

    if (antdLocale === 'zh_CN') {
      setCurrentLocale(zhCN);
      return () => {
        active = false;
      };
    }

    const loadAntd = antdLocaleLoaders[antdLocale] ?? antdLocaleLoaders.en_US;
    void loadAntd()
      .then((mod) => {
        if (active && mod?.default) {
          setCurrentLocale(mod.default);
        }
      })
      .catch(() => {
        if (active) setCurrentLocale(zhCN);
      });

    return () => {
      active = false;
    };
  }, [locale]);

  return currentLocale;
}
