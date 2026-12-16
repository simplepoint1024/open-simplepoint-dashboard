export type I18nEventDetailMap = {
  'sp-set-locale': string;
  'sp-i18n-updated': { locale: string };
  'sp-i18n-missing-batch': { keys: string[] };
  'sp-refresh-route': { path?: string };
};

export type I18nEventType = keyof I18nEventDetailMap;

/**
 * 异步派发自定义事件，避免在 React 渲染期间触发副作用
 */
export const emitAsync = <T extends I18nEventType>(type: T, detail?: I18nEventDetailMap[T]) => {
  try {
    window.setTimeout(() => {
      try {
        window.dispatchEvent(new CustomEvent(type, { detail }));
      } catch (err) {
        console.warn(`[i18n] Failed to dispatch event: ${type}`, err);
      }
    }, 0);
  } catch (err) {
    console.warn(`[i18n] Failed to schedule event: ${type}`, err);
  }
};
