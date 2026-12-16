import '@testing-library/jest-dom/vitest';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {render, type RenderOptions} from '@testing-library/react';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {createTranslator, type Messages} from '@simplepoint/shared/i18n/translator';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';

export function createTestQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
        retryDelay: 10,
        gcTime: 0,
      },
      mutations: {
        retry: false,
      },
    },
  });
}

export function installTestI18n(options?: {locale?: string; messages?: Messages}): () => void {
  const previous = window.spI18n;
  let currentLocale = options?.locale ?? 'zh-CN';
  const messages: Messages = options?.messages ?? {};

  const i18n: I18nLike = {
    get locale() {
      return currentLocale;
    },
    messages,
    t: createTranslator(messages),
    setLocale: (code: string) => {
      currentLocale = code;
      window.dispatchEvent(new Event('sp-i18n-updated'));
    },
    ensure: async () => {
      // No-op in unit tests
    },
  };

  window.spI18n = i18n;
  window.dispatchEvent(new Event('sp-i18n-updated'));

  return () => {
    window.spI18n = previous;
    window.dispatchEvent(new Event('sp-i18n-updated'));
  };
}

export interface PlatformRenderOptions extends Omit<RenderOptions, 'wrapper'> {
  queryClient?: QueryClient;
}

export function renderWithPlatform(ui: ReactElement, options: PlatformRenderOptions = {}) {
  const {queryClient = createTestQueryClient(), ...renderOptions} = options;

  function Wrapper({children}: {children: ReactNode}) {
    return (
      <ConfigProvider theme={{hashed: false}}>
        <AntApp>
          <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
        </AntApp>
      </ConfigProvider>
    );
  }

  return {
    queryClient,
    ...render(ui, {wrapper: Wrapper, ...renderOptions}),
  };
}
