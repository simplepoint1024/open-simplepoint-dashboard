import {act, renderHook} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredTenantId} from '../api/contextId';
import {PageLifecycleContext} from '../page/context';
import {useOperationScope} from './useOperationScope';
import {useOwnedReads} from './useOwnedReads';

describe('useOwnedReads', () => {
  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('t1');
  });

  afterEach(() => {
    localStorage.clear();
  });

  function renderReadsHook(initialActive = true, initialEnabled = true) {
    let active = initialActive;
    let enabled = initialEnabled;

    const Wrapper = ({children}: {children: ReactNode}) => (
      <PageLifecycleContext.Provider value={{active, reportRetention: () => {}}}>
        {children}
      </PageLifecycleContext.Provider>
    );

    const hook = renderHook(
      () => {
        const operation = useOperationScope('tree');
        const reads = useOwnedReads(operation, enabled);
        return {operation, reads};
      },
      {wrapper: Wrapper},
    );

    return {
      ...hook,
      setActive: (next: boolean) => {
        active = next;
        hook.rerender();
      },
      setEnabled: (next: boolean) => {
        enabled = next;
        hook.rerender();
      },
    };
  }

  it('deduplicates same-channel reads, runs distinct channels concurrently, commits data, and tracks errors', async () => {
    const {result} = renderReadsHook(true, true);

    let resolveNodeA!: (value: string) => void;
    const fetchA = vi.fn(
      () =>
        new Promise<string>((resolve) => {
          resolveNodeA = resolve;
        }),
    );
    const commitA = vi.fn();

    let p1!: Promise<void>;
    let p2!: Promise<void>;
    act(() => {
      p1 = result.current.reads.run('branch:a', fetchA, commitA);
      p2 = result.current.reads.run('branch:a', fetchA, commitA);
    });

    expect(p1).toBe(p2);
    expect(result.current.reads.isBusy()).toBe(true);
    expect(result.current.reads.loading).toEqual(['branch:a']);

    // Run a second failing channel concurrently
    const boom = new Error('load failed');
    let pFail!: Promise<void>;
    act(() => {
      pFail = result.current.reads.run('branch:b', async () => {
        throw boom;
      }, vi.fn());
    });

    await act(async () => {
      await pFail;
    });
    expect(result.current.reads.errors['branch:b']).toBe(boom);

    // Resolve branch:a
    await act(async () => {
      resolveNodeA('items-a');
      await p1;
    });
    expect(fetchA).toHaveBeenCalledTimes(1);
    expect(commitA).toHaveBeenCalledWith('items-a');
    expect(result.current.reads.loading).toEqual([]);
    expect(result.current.reads.isBusy()).toBe(false);

    // Succeeding on previously errored channel clears its error
    await act(async () => {
      await result.current.reads.run('branch:b', async () => 'recovered', vi.fn());
    });
    expect(result.current.reads.errors['branch:b']).toBeUndefined();

    // Record two errors and selectively clearErrors by prefix
    await act(async () => {
      await result.current.reads.run('org:1', async () => {
        throw new Error('e1');
      }, vi.fn());
      await result.current.reads.run('role:1', async () => {
        throw new Error('e2');
      }, vi.fn());
    });
    expect(Object.keys(result.current.reads.errors)).toEqual(['org:1', 'role:1']);

    act(() => {
      result.current.reads.clearErrors('org:');
    });
    expect(Object.keys(result.current.reads.errors)).toEqual(['role:1']);

    act(() => {
      result.current.reads.clearErrors();
    });
    expect(result.current.reads.errors).toEqual({});
  });

  it('refuses to start reads when disabled, inactive, or operation lock is busy', async () => {
    const {result, setActive, setEnabled} = renderReadsHook(true, true);
    const fetchFn = vi.fn(async () => 'x');

    // Operation busy blocks reads
    let ctrl: AbortController | undefined;
    act(() => {
      ctrl = result.current.operation.begin();
    });
    await act(async () => {
      await result.current.reads.run('c1', fetchFn, vi.fn());
    });
    expect(fetchFn).not.toHaveBeenCalled();

    act(() => {
      result.current.operation.finish(ctrl!);
    });

    // Disabled blocks reads
    act(() => {
      setEnabled(false);
    });
    await act(async () => {
      await result.current.reads.run('c1', fetchFn, vi.fn());
    });
    expect(fetchFn).not.toHaveBeenCalled();

    // Inactive blocks reads
    act(() => {
      setEnabled(true);
      setActive(false);
    });
    await act(async () => {
      await result.current.reads.run('c1', fetchFn, vi.fn());
    });
    expect(fetchFn).not.toHaveBeenCalled();
  });

  it('cancels matching prefixes, aborts on deactivation, and suppresses late commits/errors', async () => {
    const {result, setActive} = renderReadsHook(true, true);
    let resolveAlpha!: (v: string) => void;
    let rejectBeta!: (e: Error) => void;
    let alphaSignal!: AbortSignal;
    let betaSignal!: AbortSignal;

    const commitAlpha = vi.fn();
    const commitBeta = vi.fn();

    let pAlpha!: Promise<void>;
    let pBeta!: Promise<void>;
    act(() => {
      pAlpha = result.current.reads.run(
        'alpha:1',
        (signal) => {
          alphaSignal = signal;
          return new Promise<string>((r) => {
            resolveAlpha = r;
          });
        },
        commitAlpha,
      );
      pBeta = result.current.reads.run(
        'beta:1',
        (signal) => {
          betaSignal = signal;
          return new Promise<string>((_r, rej) => {
            rejectBeta = rej;
          });
        },
        commitBeta,
      );
    });

    // Wait one microtask so deferred fetch callbacks register signals
    await act(async () => {
      await Promise.resolve();
    });

    // Prefix cancel aborts alpha:1 but leaves beta:1 running
    act(() => {
      result.current.reads.cancel('alpha:');
    });
    expect(alphaSignal.aborted).toBe(true);
    expect(betaSignal.aborted).toBe(false);
    expect(result.current.reads.loading).toEqual(['beta:1']);

    // Resolving cancelled alpha must not commit
    await act(async () => {
      resolveAlpha('stale');
      await pAlpha;
    });
    expect(commitAlpha).not.toHaveBeenCalled();

    // Deactivating cancels beta:1 and prevents error recording
    act(() => {
      setActive(false);
    });
    expect(betaSignal.aborted).toBe(true);
    await act(async () => {
      rejectBeta(new Error('late error'));
      await pBeta;
    });
    expect(result.current.reads.errors['beta:1']).toBeUndefined();
  });
});
