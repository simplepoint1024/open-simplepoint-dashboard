import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {APPEARANCE_KEY} from './appearance';
import {preferenceCacheKey} from './cache';
import {
  clearStorageKeepingWorkspaceChoices,
  rememberedWorkspace,
  rememberWorkspace,
  selectInitialWorkspace,
  workspaceUserId,
} from './workspace';

describe('workspace preferences', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    vi.restoreAllMocks();
  });

  describe('workspaceUserId', () => {
    it('extracts valid bounded trimmed sub or id and rejects invalid inputs', () => {
      expect(workspaceUserId({sub: 'user-1', id: 'user-2'})).toBe('user-1');
      expect(workspaceUserId({id: 'user-2'})).toBe('user-2');

      expect(workspaceUserId(null)).toBeUndefined();
      expect(workspaceUserId('user-1')).toBeUndefined();
      expect(workspaceUserId({})).toBeUndefined();
      expect(workspaceUserId({sub: ''})).toBeUndefined();
      expect(workspaceUserId({sub: ' spaced '})).toBeUndefined();
      expect(workspaceUserId({sub: 'a'.repeat(513)})).toBeUndefined();
      expect(workspaceUserId({sub: 123})).toBeUndefined();
    });
  });

  describe('rememberWorkspace and rememberedWorkspace', () => {
    it('persists account-isolated workspace choices and guards against invalid data and prototype keys', () => {
      expect(rememberedWorkspace('user-1')).toBeUndefined();

      rememberWorkspace('user-1', 'tenant-a');
      rememberWorkspace('user-2', 'tenant-b');
      expect(rememberedWorkspace('user-1')).toBe('tenant-a');
      expect(rememberedWorkspace('user-2')).toBe('tenant-b');
      expect(rememberedWorkspace('toString')).toBeUndefined();

      // Invalid identifiers are ignored
      rememberWorkspace('', 'tenant-c');
      rememberWorkspace('user-3', ' untrimmed ');
      rememberWorkspace(undefined, 'tenant-c');
      expect(rememberedWorkspace('user-3')).toBeUndefined();

      // Malformed / non-object storage returns empty safely
      localStorage.setItem('sp.preference.workspace.v1', '[1,2,3]');
      expect(rememberedWorkspace('user-1')).toBeUndefined();

      localStorage.setItem('sp.preference.workspace.v1', '{broken');
      expect(rememberedWorkspace('user-1')).toBeUndefined();

      // Storage write errors are swallowed
      const setSpy = vi.spyOn(localStorage, 'setItem').mockImplementation(() => {
        throw new Error('disabled');
      });
      expect(() => rememberWorkspace('user-1', 'tenant-z')).not.toThrow();
      setSpy.mockRestore();
    });
  });

  describe('selectInitialWorkspace', () => {
    it('validates remembered and active choices against current membership list', () => {
      expect(selectInitialWorkspace('t2', 't1', ['t1', 't2'])).toBe('t2');
      // Invalid remembered choice falls back to first available rather than bypassing check
      expect(selectInitialWorkspace('removed', 't2', ['t1', 't2'])).toBe('t1');
      // Without remembered choice, prefers valid active then first available
      expect(selectInitialWorkspace(undefined, 't2', ['t1', 't2'])).toBe('t2');
      expect(selectInitialWorkspace(undefined, 'removed', ['t1', 't2'])).toBe('t1');
      expect(selectInitialWorkspace(undefined, undefined, [])).toBeUndefined();
    });
  });

  describe('clearStorageKeepingWorkspaceChoices', () => {
    it('erases credentials/business keys while preserving workspace choices and allowlisted appearance caches', () => {
      rememberWorkspace('alice', 'tenant-1');
      sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'bob'}));

      const aliceAppearanceKey = preferenceCacheKey('alice', APPEARANCE_KEY);
      const bobAppearanceKey = preferenceCacheKey('bob', APPEARANCE_KEY);
      const bobOtherPrefKey = preferenceCacheKey('bob', 'table.secret');

      localStorage.setItem('sp.tenantId', 'tenant-1');
      localStorage.setItem('sp.contextId', 'ctx-secret');
      localStorage.setItem(
        aliceAppearanceKey,
        JSON.stringify({version: 1, value: {preset: 'google', mode: 'dark', size: 'small'}, dirty: false}),
      );
      localStorage.setItem(
        bobAppearanceKey,
        JSON.stringify({version: 1, value: {preset: 'classic', mode: 'system', size: 'large'}, dirty: true}),
      );
      localStorage.setItem(bobOtherPrefKey, JSON.stringify({version: 1, value: {cols: ['a']}, dirty: false}));

      clearStorageKeepingWorkspaceChoices();

      expect(localStorage.getItem('sp.tenantId')).toBeNull();
      expect(localStorage.getItem('sp.contextId')).toBeNull();
      expect(localStorage.getItem(bobOtherPrefKey)).toBeNull();
      expect(rememberedWorkspace('alice')).toBe('tenant-1');
      expect(JSON.parse(localStorage.getItem(aliceAppearanceKey) ?? '{}').value.preset).toBe('google');
      expect(JSON.parse(localStorage.getItem(bobAppearanceKey) ?? '{}').value.mode).toBe('system');
    });

    it('clears storage cleanly when no workspace choices exist and tolerates storage failures', () => {
      localStorage.setItem('temp', '1');
      clearStorageKeepingWorkspaceChoices();
      expect(localStorage.length).toBe(0);

      const clearSpy = vi.spyOn(localStorage, 'clear').mockImplementation(() => {
        throw new Error('blocked');
      });
      expect(() => clearStorageKeepingWorkspaceChoices()).not.toThrow();
      clearSpy.mockRestore();
    });
  });
});
