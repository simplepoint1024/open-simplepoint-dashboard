import {act, renderHook} from '@testing-library/react';
import {afterEach, beforeEach, describe, expect, it} from 'vitest';
import {setStoredContextId, setStoredRoleId, setStoredTenantId} from '../api/contextId';
import {useQueryScope} from './useQueryScope';

describe('useQueryScope', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
  });

  it('returns the current query scope tuple and updates reactively on scope events', () => {
    const {result} = renderHook(() => useQueryScope());
    expect(result.current).toEqual([null, null, null]);

    act(() => {
      setStoredTenantId('t1');
      window.dispatchEvent(new CustomEvent('sp-set-tenant'));
    });
    expect(result.current).toEqual(['t1', null, null]);

    act(() => {
      setStoredRoleId('r1', 't1');
      window.dispatchEvent(new CustomEvent('sp-set-role'));
    });
    expect(result.current).toEqual(['t1', 'r1', null]);

    act(() => {
      setStoredContextId('c1', 't1', 'r1');
      window.dispatchEvent(new CustomEvent('sp-set-context-id'));
    });
    expect(result.current).toEqual(['t1', 'r1', 'c1']);
  });
});
