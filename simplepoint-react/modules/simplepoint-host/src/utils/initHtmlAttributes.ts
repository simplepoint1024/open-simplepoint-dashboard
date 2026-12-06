import {cachedPreferenceUser} from '@simplepoint/shared/preferences/cache';
import {initialAppearance} from '@/appearance/model';
import {applyAppearance, resolveMode, systemIsDark} from '@/appearance/document';

export function applyInitialHtmlAttributes() {
  const html = document.documentElement;
  const appearance = initialAppearance(cachedPreferenceUser());
  applyAppearance(html, appearance, resolveMode(appearance.mode, systemIsDark()));
  try {
    // 语言与方向设置
    const rawLocale = localStorage.getItem('sp.locale') || 'zh-CN';
    const low = rawLocale.toLowerCase();
    html.setAttribute('lang', rawLocale);
    html.setAttribute('dir', /^(ar|he|fa|ur)(-|$)/i.test(low) ? 'rtl' : 'ltr');
  } catch (err) {
    console.warn('[applyInitialHtmlAttributes] Failed to initialize <html> attributes:', err);
  }
}
