import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {act, renderHook, waitFor} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredTenantId} from '../api/contextId';
import {PageLifecycleContext} from '../page/context';
import {useOwnedData} from './useOwnedData';

describe('useOwnedData', () => {
  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('t1');
  });

  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('fetches when active and enabled, and cancels inactive scoped query when hidden or disabled', async () => {
    const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
    const cancelSpy = vi.spyOn(client, 'cancelQueries');
    let active = true;
    let enabled = true;

    const Wrapper = ({children}: {children: ReactNode}) => (
      <QueryClientProvider client={client}>
        <PageLifecycleContext.Provider value={{active, reportRetention: () => {}}}>
          {children}
        </PageLifecycleContext.Provider>
      </QueryClientProvider>
    );

    const fetchFn = vi.fn(async () => 'loaded-data');
    const {result, rerender} = renderHook(
      () => useOwnedData(['owned-resource'], fetchFn, {enabled}),
      {wrapper: Wrapper},
    );

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(result.current.data).toBe('loaded-data');
    expect(cancelSpy).not.toHaveBeenCalled();

    // Hide page -> cancels inactive scoped query
    act(() => {
      active = false;
      rerender();
    });
    expect(cancelSpy).toHaveBeenCalledTimes(1);

    // Re-activate, then disable via option -> cancels again
    act(() => {
      active = true;
      enabled = false;
      rerender();
    });
    expect(cancelSpy).toHaveBeenCalledTimes(2);
    client.clear();
  });
});
