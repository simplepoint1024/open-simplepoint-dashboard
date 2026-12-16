import {afterEach, describe, expect, it, vi} from 'vitest';
import {createPreferenceSession} from './session';

describe('createPreferenceSession', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('loads remote preference when clean and unchanged', async () => {
    const change = vi.fn();
    const failure = vi.fn();
    const session = createPreferenceSession({
      initial: 'default',
      load: vi.fn(async () => 'server-value'),
      save: vi.fn(async () => {}),
      current: () => true,
      change,
      failure,
    });

    await session.load();

    expect(failure).toHaveBeenCalledWith(false);
    expect(change).toHaveBeenCalledWith('server-value', false);
  });

  it('seeds remote storage when seedIfMissing is true and server has no value', async () => {
    const change = vi.fn();
    const failure = vi.fn();
    const save = vi.fn(async () => {});
    const session = createPreferenceSession({
      initial: 'legacy-value',
      seedIfMissing: true,
      load: vi.fn(async () => undefined),
      save,
      current: () => true,
      change,
      failure,
    });

    await session.load();
    await Promise.resolve();
    await Promise.resolve();

    expect(change).toHaveBeenNthCalledWith(1, 'legacy-value', true);
    expect(save).toHaveBeenCalledWith('legacy-value');
    expect(change).toHaveBeenLastCalledWith('legacy-value', false);
  });

  it('never lets an in-flight load overwrite a newer local edit and coalesces rapid updates', async () => {
    vi.useFakeTimers();
    let resolveLoad!: (value: string | undefined) => void;
    const save = vi.fn(async () => {});
    const change = vi.fn();
    const failure = vi.fn();

    const session = createPreferenceSession({
      initial: 'v0',
      load: () => new Promise<string | undefined>((r) => {
        resolveLoad = r;
      }),
      save,
      current: () => true,
      change,
      failure,
    });

    const loadPromise = session.load();
    session.update('v1');
    session.update('v2');

    // Load resolves with stale server data while local edit is dirty -> must flush local 'v2', not overwrite
    resolveLoad('stale-server');
    await loadPromise;
    await Promise.resolve();

    expect(save).toHaveBeenCalledTimes(1);
    expect(save).toHaveBeenCalledWith('v2');
    expect(change).not.toHaveBeenCalledWith('stale-server', false);
    expect(change).toHaveBeenLastCalledWith('v2', false);

    // Further debounced updates coalesce within 500ms
    session.update('v3');
    session.update('v4');
    await vi.advanceTimersByTimeAsync(499);
    expect(save).toHaveBeenCalledTimes(1);

    await vi.advanceTimersByTimeAsync(1);
    expect(save).toHaveBeenCalledTimes(2);
    expect(save).toHaveBeenLastCalledWith('v4');
  });

  it('serializes writes, stops automatic loop on failed revision, supports explicit retry, and sends newer edits', async () => {
    vi.useFakeTimers();
    let resolveFirstSave!: () => void;
    let rejectSecondSave!: (err: Error) => void;
    const save = vi
      .fn()
      .mockImplementationOnce(() => new Promise<void>((r) => {
        resolveFirstSave = r;
      }))
      .mockImplementationOnce(() => new Promise<void>((_r, rej) => {
        rejectSecondSave = rej;
      }))
      .mockResolvedValueOnce(undefined);

    const change = vi.fn();
    const failure = vi.fn();

    const session = createPreferenceSession({
      initial: 'v0',
      load: vi.fn(async () => 'v0'),
      save,
      current: () => true,
      change,
      failure,
    });

    session.update('v1');
    await vi.advanceTimersByTimeAsync(500);
    expect(save).toHaveBeenCalledTimes(1);
    expect(save).toHaveBeenCalledWith('v1');

    // Edit arrives while v1 is still saving
    session.update('v2');
    resolveFirstSave();
    await Promise.resolve();
    await Promise.resolve();

    // Immediately starts follow-up save for v2 without keeping v1's clean state
    expect(save).toHaveBeenCalledTimes(2);
    expect(save).toHaveBeenLastCalledWith('v2');

    // Second save fails -> marks failure(true) and does NOT infinite-loop
    rejectSecondSave(new Error('network down'));
    await Promise.resolve();
    await Promise.resolve();
    expect(failure).toHaveBeenLastCalledWith(true);
    expect(save).toHaveBeenCalledTimes(2);

    // Explicit retry flushes dirty revision and recovers
    await session.retry();
    expect(save).toHaveBeenCalledTimes(3);
    expect(save).toHaveBeenLastCalledWith('v2');
    expect(failure).toHaveBeenLastCalledWith(false);
    expect(change).toHaveBeenLastCalledWith('v2', false);

    // Retry when clean reloads
    const loadSpy = vi.fn(async () => 'reloaded');
    const cleanSession = createPreferenceSession({
      initial: 'a',
      load: loadSpy,
      save: vi.fn(async () => {}),
      current: () => true,
      change: vi.fn(),
      failure: vi.fn(),
    });
    loadSpy.mockRejectedValueOnce(new Error('load fail')).mockResolvedValueOnce('reloaded');
    await cleanSession.load();
    await cleanSession.retry();
    expect(loadSpy).toHaveBeenCalledTimes(2);
  });

  it('fences callbacks after dispose or when current() returns false', async () => {
    vi.useFakeTimers();
    let active = true;
    let resolveLoad!: (value: string) => void;
    let rejectSave!: (err: Error) => void;
    const change = vi.fn();
    const failure = vi.fn();
    const save = vi.fn(() => new Promise<void>((_r, rej) => {
      rejectSave = rej;
    }));

    const session = createPreferenceSession({
      initial: 'init',
      load: () => new Promise<string>((r) => {
        resolveLoad = r;
      }),
      save,
      current: () => active,
      change,
      failure,
    });

    const loadPromise = session.load();
    session.dispose();
    resolveLoad('late');
    await loadPromise;
    expect(change).not.toHaveBeenCalled();

    // update after dispose is ignored
    session.update('ignored');
    await vi.advanceTimersByTimeAsync(600);
    expect(save).not.toHaveBeenCalled();

    // Failure after current() flips to false does not notify
    const session2 = createPreferenceSession({
      initial: 'init',
      dirty: true,
      load: vi.fn(async () => undefined),
      save,
      current: () => active,
      change,
      failure,
    });
    const retryPromise = session2.retry();
    active = false;
    rejectSave(new Error('late save fail'));
    await retryPromise;
    expect(failure).not.toHaveBeenCalled();
  });
});
