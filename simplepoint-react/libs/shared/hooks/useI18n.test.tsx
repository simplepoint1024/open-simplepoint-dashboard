import {act, renderHook} from '@testing-library/react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {createTranslator} from '../i18n/translator';
import {type I18nLike, useI18n} from './useI18n';

describe('useI18n', () => {
  beforeEach(() => {
    delete window.spI18n;
    vi.restoreAllMocks();
  });

  afterEach(() => {
    delete window.spI18n;
    vi.restoreAllMocks();
  });

  it('uses safe defaults when window.spI18n is absent', async () => {
    const {result} = renderHook(() => useI18n());

    expect(result.current.locale).toBe('zh-CN');
    expect(result.current.ready).toBe(false);
    expect(result.current.messages).toEqual({});
    expect(result.current.t('missing.key', 'Fallback')).toBe('Fallback');

    await act(async () => {
      await result.current.ensure(['common']);
    });
    act(() => {
      result.current.setLocale('en-US');
    });
    expect(result.current.locale).toBe('zh-CN');
  });

  it('initializes from window.spI18n and syncs on sp-i18n-updated events', () => {
    const initialMessages = {'greeting.hello': '你好'};
    const globalI18n: I18nLike = {
      locale: 'zh-CN',
      messages: initialMessages,
      t: createTranslator(initialMessages),
      setLocale: vi.fn((code: string) => {
        globalI18n.locale = code;
      }),
      ensure: vi.fn(),
    };
    window.spI18n = globalI18n;

    const {result} = renderHook(() => useI18n());
    expect(result.current.ready).toBe(true);
    expect(result.current.locale).toBe('zh-CN');
    expect(result.current.t('greeting.hello')).toBe('你好');

    // No-op update with identical messages and locale
    act(() => {
      window.dispatchEvent(new Event('sp-i18n-updated'));
    });
    expect(result.current.locale).toBe('zh-CN');

    // Locale-only change (same messages reference)
    act(() => {
      globalI18n.locale = 'en-US';
      window.dispatchEvent(new Event('sp-i18n-updated'));
    });
    expect(result.current.locale).toBe('en-US');

    // New messages object without g.t falls back to mkT(nextMessages)
    act(() => {
      const nextMessages = {'greeting.hello': 'Hello'};
      window.spI18n = {
        ...globalI18n,
        locale: 'en-US',
        messages: nextMessages,
        t: undefined as unknown as I18nLike['t'],
      };
      window.dispatchEvent(new Event('sp-i18n-updated'));
    });
    expect(result.current.t('greeting.hello')).toBe('Hello');
  });

  it('delegates setLocale only when locale differs and falls back to local state if g.setLocale throws', () => {
    const setLocaleMock = vi.fn();
    window.spI18n = {
      locale: 'zh-CN',
      messages: {},
      t: createTranslator({}),
      setLocale: setLocaleMock,
      ensure: vi.fn(),
    };

    const {result} = renderHook(() => useI18n());

    act(() => {
      result.current.setLocale('zh-CN');
    });
    expect(setLocaleMock).not.toHaveBeenCalled();

    act(() => {
      result.current.setLocale('en-US');
    });
    expect(setLocaleMock).toHaveBeenCalledWith('en-US');

    setLocaleMock.mockImplementation(() => {
      throw new Error('readonly');
    });
    act(() => {
      result.current.setLocale('ja-JP');
    });
    expect(result.current.locale).toBe('ja-JP');
  });

  it('deduplicates, caches per locale, handles empty namespaces, and recovers from failed ensure calls', async () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    let resolveLoad!: () => void;
    const ensureMock = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          resolveLoad = resolve;
        }),
    );
    const globalI18n: I18nLike = {
      locale: 'locale-a',
      messages: {},
      t: createTranslator({}),
      setLocale: vi.fn(),
      ensure: ensureMock,
    };
    window.spI18n = globalI18n;

    const {result} = renderHook(() => useI18n());

    // Blank namespaces are ignored
    await act(async () => {
      await result.current.ensure(['  ', '']);
    });
    expect(ensureMock).not.toHaveBeenCalled();

    // Concurrent calls for equivalent namespace sets share one load
    const p1 = result.current.ensure(['ns-b', 'ns-a', 'ns-a']);
    const p2 = result.current.ensure(['ns-a', 'ns-b']);
    expect(ensureMock).toHaveBeenCalledTimes(1);
    expect(ensureMock).toHaveBeenCalledWith(['ns-a', 'ns-b']);

    await act(async () => {
      globalI18n.messages = {'ns-a.ok': 'Loaded'};
      globalI18n.t = createTranslator(globalI18n.messages);
      resolveLoad();
      await Promise.all([p1, p2]);
    });
    expect(result.current.t('ns-a.ok')).toBe('Loaded');

    // Already cached for locale-a -> no second call
    await act(async () => {
      await result.current.ensure(['ns-b', 'ns-a']);
    });
    expect(ensureMock).toHaveBeenCalledTimes(1);

    // Different locale -> reloads
    ensureMock.mockResolvedValueOnce(undefined);
    globalI18n.locale = 'locale-b';
    await act(async () => {
      await result.current.ensure(['ns-a', 'ns-b']);
    });
    expect(ensureMock).toHaveBeenCalledTimes(2);

    // Failure logs warning and does NOT cache key, so retry executes
    ensureMock.mockRejectedValueOnce(new Error('network fail'));
    await act(async () => {
      await result.current.ensure(['ns-retry']);
    });
    expect(warnSpy).toHaveBeenCalledTimes(1);

    ensureMock.mockResolvedValueOnce(undefined);
    await act(async () => {
      await result.current.ensure(['ns-retry']);
    });
    expect(ensureMock).toHaveBeenCalledTimes(4);
  });
});
