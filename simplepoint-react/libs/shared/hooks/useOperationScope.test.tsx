import {act, renderHook} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it} from 'vitest';
import {setStoredTenantId} from '../api/contextId';
import {PageLifecycleContext} from '../page/context';
import {useOperationScope} from './useOperationScope';

describe('useOperationScope', () => {
  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('t1');
  });

  afterEach(() => {
    localStorage.clear();
  });

  function renderScopedHook(initialActive = true, initialOwner?: string) {
    let active = initialActive;
    let ownerKey = initialOwner;

    const Wrapper = ({children}: {children: ReactNode}) => (
      <PageLifecycleContext.Provider value={{active, reportRetention: () => {}}}>
        {children}
      </PageLifecycleContext.Provider>
    );

    const hook = renderHook(() => useOperationScope(ownerKey), {wrapper: Wrapper});

    return {
      ...hook,
      setActive: (next: boolean) => {
        active = next;
        hook.rerender();
      },
      setOwner: (next: string | undefined) => {
        ownerKey = next;
        hook.rerender();
      },
    };
  }

  it('acquires and releases write locks, rejects concurrent or deselected calls, and survives page deselection', () => {
    const {result, setActive} = renderScopedHook(true, 'row-1');

    expect(result.current.selected).toBe(true);
    expect(result.current.busy).toBe(false);
    expect(result.current.isBusy()).toBe(false);
    expect(result.current.isSelected()).toBe(true);

    let writeController: AbortController | undefined;
    act(() => {
      writeController = result.current.begin();
    });
    expect(writeController).toBeInstanceOf(AbortController);
    expect(result.current.busy).toBe(true);
    expect(result.current.isBusy()).toBe(true);

    // Second acquire while busy returns undefined
    expect(result.current.begin()).toBeUndefined();
    expect(result.current.beginRead()).toBeUndefined();

    // Deselecting a retained page does NOT abort an explicit write operation
    act(() => {
      setActive(false);
    });
    expect(result.current.isSelected()).toBe(false);
    expect(writeController?.signal.aborted).toBe(false);
    expect(result.current.busy).toBe(true);

    // Stale controller cannot finish the lock
    act(() => {
      result.current.finish(new AbortController());
    });
    expect(result.current.busy).toBe(true);

    // Matching controller finishes lock
    act(() => {
      result.current.finish(writeController!);
    });
    expect(result.current.busy).toBe(false);
    expect(result.current.isBusy()).toBe(false);

    // Cannot begin while deselected
    expect(result.current.begin()).toBeUndefined();
  });

  it('cancels beginRead operations when page becomes deselected', () => {
    const {result, setActive} = renderScopedHook(true, 'row-1');

    let readController: AbortController | undefined;
    act(() => {
      readController = result.current.beginRead();
    });
    expect(readController).toBeInstanceOf(AbortController);
    expect(result.current.busy).toBe(true);

    act(() => {
      setActive(false);
    });
    expect(readController?.signal.aborted).toBe(true);
    expect(result.current.busy).toBe(false);
  });

  it('aborts active operation on ownerKey change, auth scope change, or unmount', () => {
    const {result, setOwner, unmount} = renderScopedHook(true, 'owner-a');

    let ctrl1: AbortController | undefined;
    act(() => {
      ctrl1 = result.current.begin();
    });

    // Owner change aborts and resets
    act(() => {
      setOwner('owner-b');
    });
    expect(ctrl1?.signal.aborted).toBe(true);
    expect(result.current.busy).toBe(false);

    let ctrl2: AbortController | undefined;
    act(() => {
      ctrl2 = result.current.begin();
    });

    // Scope change aborts and resets
    act(() => {
      setStoredTenantId('t2');
      window.dispatchEvent(new CustomEvent('sp-set-tenant'));
    });
    expect(ctrl2?.signal.aborted).toBe(true);
    expect(result.current.busy).toBe(false);

    let ctrl3: AbortController | undefined;
    act(() => {
      ctrl3 = result.current.begin();
    });
    expect(result.current.current(ctrl3?.signal)).toBe(true);

    unmount();
    expect(ctrl3?.signal.aborted).toBe(true);
    expect(result.current.current()).toBe(false);
  });
});
