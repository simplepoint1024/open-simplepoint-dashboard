import {describe, expect, it, vi} from 'vitest';
import {switchAuthorizedContext} from './contextSwitch';

describe('switchAuthorizedContext', () => {
  it('commits and returns true when intent stays current, confirmed, and authorized', async () => {
    const confirm = vi.fn(async () => true);
    const authorize = vi.fn(async () => 'ctx-42');
    const commit = vi.fn();

    const result = await switchAuthorizedContext({
      confirm,
      current: () => true,
      authorize,
      commit,
      unavailable: 'Context unavailable',
    });

    expect(result).toBe(true);
    expect(confirm).toHaveBeenCalledTimes(1);
    expect(authorize).toHaveBeenCalledTimes(1);
    expect(commit).toHaveBeenCalledWith('ctx-42');
  });

  it('aborts immediately when intent is already stale before confirmation', async () => {
    const confirm = vi.fn(async () => true);
    const authorize = vi.fn(async () => 'ctx-1');
    const commit = vi.fn();

    const result = await switchAuthorizedContext({
      confirm,
      current: () => false,
      authorize,
      commit,
      unavailable: 'Unavailable',
    });

    expect(result).toBe(false);
    expect(confirm).not.toHaveBeenCalled();
    expect(authorize).not.toHaveBeenCalled();
    expect(commit).not.toHaveBeenCalled();
  });

  it('aborts without authorizing when confirmation is declined', async () => {
    const authorize = vi.fn(async () => 'ctx-1');
    const commit = vi.fn();

    const result = await switchAuthorizedContext({
      confirm: async () => false,
      current: () => true,
      authorize,
      commit,
      unavailable: 'Unavailable',
    });

    expect(result).toBe(false);
    expect(authorize).not.toHaveBeenCalled();
    expect(commit).not.toHaveBeenCalled();
  });

  it('aborts without authorizing when intent becomes stale during confirmation', async () => {
    let active = true;
    const authorize = vi.fn(async () => 'ctx-1');
    const commit = vi.fn();

    const result = await switchAuthorizedContext({
      confirm: async () => {
        active = false;
        return true;
      },
      current: () => active,
      authorize,
      commit,
      unavailable: 'Unavailable',
    });

    expect(result).toBe(false);
    expect(authorize).not.toHaveBeenCalled();
    expect(commit).not.toHaveBeenCalled();
  });

  it('does not commit or throw when intent becomes stale during authorization', async () => {
    let active = true;
    const commit = vi.fn();

    const result = await switchAuthorizedContext({
      confirm: async () => true,
      current: () => active,
      authorize: async () => {
        active = false;
        return undefined;
      },
      commit,
      unavailable: 'Unavailable',
    });

    expect(result).toBe(false);
    expect(commit).not.toHaveBeenCalled();
  });

  it('throws the unavailable message when authorization returns no contextId while current', async () => {
    const commit = vi.fn();

    await expect(
      switchAuthorizedContext({
        confirm: async () => true,
        current: () => true,
        authorize: async () => undefined,
        commit,
        unavailable: 'Authorization context unavailable',
      }),
    ).rejects.toThrow('Authorization context unavailable');

    expect(commit).not.toHaveBeenCalled();
  });
});
