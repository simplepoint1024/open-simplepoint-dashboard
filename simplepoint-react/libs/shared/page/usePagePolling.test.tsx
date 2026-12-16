import {act, renderHook} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, describe, expect, it, vi} from 'vitest';
import {PageLifecycleContext} from './context';
import {usePagePolling} from './usePagePolling';

describe('usePagePolling', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('polls while active and enabled, pauses when inactive or disabled, warns on error, and cleans up on unmount', async () => {
    vi.useFakeTimers();
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const task = vi.fn().mockResolvedValueOnce(undefined).mockRejectedValueOnce(new Error('timeout'));

    let active = true;
    let enabled = true;

    const Wrapper = ({children}: {children: ReactNode}) => (
      <PageLifecycleContext.Provider value={{active, reportRetention: () => {}}}>
        {children}
      </PageLifecycleContext.Provider>
    );

    const {rerender, unmount} = renderHook(() => usePagePolling(task, enabled, 100), {wrapper: Wrapper});

    await vi.advanceTimersByTimeAsync(100);
    expect(task).toHaveBeenCalledTimes(1);

    await vi.advanceTimersByTimeAsync(100);
    expect(task).toHaveBeenCalledTimes(2);
    expect(warnSpy).toHaveBeenCalledWith('[Polling] Background refresh failed', expect.any(Error));

    // Deactivate page -> polling stops
    act(() => {
      active = false;
      rerender();
    });
    await vi.advanceTimersByTimeAsync(300);
    expect(task).toHaveBeenCalledTimes(2);

    // Reactivate but disable -> stays stopped
    act(() => {
      active = true;
      enabled = false;
      rerender();
    });
    await vi.advanceTimersByTimeAsync(300);
    expect(task).toHaveBeenCalledTimes(2);

    // Re-enable -> resumes, then unmount stops
    task.mockResolvedValue(undefined);
    act(() => {
      enabled = true;
      rerender();
    });
    await vi.advanceTimersByTimeAsync(100);
    expect(task).toHaveBeenCalledTimes(3);

    unmount();
    await vi.advanceTimersByTimeAsync(300);
    expect(task).toHaveBeenCalledTimes(3);
  });
});
