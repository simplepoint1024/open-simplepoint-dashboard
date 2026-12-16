import {act, render, renderHook, screen} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, describe, expect, it, vi} from 'vitest';
import {PageLifecycleContext, type PageLifecycle} from './context';
import {
  useAvailablePaths,
  usePageActive,
  usePageLocation,
  usePageRetention,
  usePageSelected,
} from './hooks';
import PageSection from './Section';

describe('page lifecycle context, hooks, and PageSection', () => {
  const originalVisibilityDescriptor = Object.getOwnPropertyDescriptor(document, 'visibilityState');

  afterEach(() => {
    if (originalVisibilityDescriptor) {
      Object.defineProperty(document, 'visibilityState', originalVisibilityDescriptor);
    } else {
      Object.defineProperty(document, 'visibilityState', {configurable: true, value: 'visible'});
    }
    window.history.replaceState(null, '', '/');
    window.location.hash = '';
  });

  function setVisibility(state: DocumentVisibilityState) {
    Object.defineProperty(document, 'visibilityState', {configurable: true, value: state});
    document.dispatchEvent(new Event('visibilitychange'));
  }

  it('provides safe defaults outside PageLifecycleContext', () => {
    window.history.replaceState(null, '', '/fallback/path');
    const {result} = renderHook(() => ({
      selected: usePageSelected(),
      active: usePageActive(),
      location: usePageLocation(),
      paths: useAvailablePaths(),
    }));

    expect(result.current.selected).toBe(true);
    expect(result.current.active).toBe(true);
    expect(result.current.location).toBe('/fallback/path');
    expect(result.current.paths).toBeUndefined();

    // Hash takes priority over pathname when context location is absent
    window.location.hash = '#/hash-route';
    const {result: hashResult} = renderHook(() => usePageLocation());
    expect(hashResult.current).toBe('/hash-route');

    // usePageRetention is a safe no-op without provider
    expect(() => renderHook(() => usePageRetention(false, true))).not.toThrow();
  });

  it('tracks page selection, location, availablePaths, document visibility, and retention', () => {
    const reportRetention = vi.fn();
    const availablePaths = new Set(['/users', '/roles']);
    let active = true;
    let canEvict = false;
    let blockClose = true;

    const Wrapper = ({children}: {children: ReactNode}) => {
      const lifecycle: PageLifecycle = {
        active,
        location: '/users?tab=1',
        availablePaths,
        reportRetention,
      };
      return <PageLifecycleContext.Provider value={lifecycle}>{children}</PageLifecycleContext.Provider>;
    };

    const {result, rerender, unmount} = renderHook(
      () => {
        usePageRetention(canEvict, blockClose);
        return {
          selected: usePageSelected(),
          active: usePageActive(),
          location: usePageLocation(),
          paths: useAvailablePaths(),
        };
      },
      {wrapper: Wrapper},
    );

    expect(result.current.selected).toBe(true);
    expect(result.current.active).toBe(true);
    expect(result.current.location).toBe('/users?tab=1');
    expect(result.current.paths).toBe(availablePaths);
    expect(reportRetention).toHaveBeenCalledTimes(1);
    const ownerId = reportRetention.mock.calls[0][0];
    expect(reportRetention).toHaveBeenLastCalledWith(ownerId, false, true);

    // Hiding browser tab deactivates usePageActive while keeping usePageSelected true
    act(() => {
      setVisibility('hidden');
    });
    expect(result.current.selected).toBe(true);
    expect(result.current.active).toBe(false);

    act(() => {
      setVisibility('visible');
    });
    expect(result.current.active).toBe(true);

    // Deselecting page tab deactivates both
    act(() => {
      active = false;
      canEvict = true;
      blockClose = false;
      rerender();
    });
    expect(result.current.selected).toBe(false);
    expect(result.current.active).toBe(false);
    expect(reportRetention).toHaveBeenLastCalledWith(ownerId, true, false);

    // Unmount reports undefined to release retention claim
    unmount();
    expect(reportRetention).toHaveBeenLastCalledWith(ownerId, undefined);
  });

  it('composes parent lifecycle state inside PageSection and works standalone', () => {
    const parentReport = vi.fn();
    const Inspector = () => {
      const selected = usePageSelected();
      const location = usePageLocation();
      usePageRetention(false);
      return <div data-testid="state">{`${String(selected)}|${location}`}</div>;
    };

    // Standalone PageSection
    const {rerender} = render(
      <PageSection selected={false}>
        <Inspector />
      </PageSection>,
    );
    expect(screen.getByTestId('state').textContent).toBe('false|/');

    rerender(
      <PageSection selected={true}>
        <Inspector />
      </PageSection>,
    );
    expect(screen.getByTestId('state').textContent).toBe('true|/');

    // Nested inside parent PageLifecycleContext
    const parent: PageLifecycle = {
      active: true,
      location: '/nested',
      reportRetention: parentReport,
    };
    rerender(
      <PageLifecycleContext.Provider value={parent}>
        <PageSection selected={true}>
          <Inspector />
        </PageSection>
      </PageLifecycleContext.Provider>,
    );
    expect(screen.getByTestId('state').textContent).toBe('true|/nested');
    expect(parentReport).toHaveBeenCalled();

    // Parent inactive overrides child selected=true
    rerender(
      <PageLifecycleContext.Provider value={{...parent, active: false}}>
        <PageSection selected={true}>
          <Inspector />
        </PageSection>
      </PageLifecycleContext.Provider>,
    );
    expect(screen.getByTestId('state').textContent).toBe('false|/nested');
  });
});
