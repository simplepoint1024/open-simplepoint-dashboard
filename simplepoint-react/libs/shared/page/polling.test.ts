import {afterEach, describe, expect, it, vi} from 'vitest';
import {createSerialPoller} from './polling';

describe('createSerialPoller', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('schedules next tick only after the previous task completes and stops cleanly', async () => {
    vi.useFakeTimers();
    const start = createSerialPoller();
    const onError = vi.fn();

    let resolveTask!: () => void;
    const task = vi
      .fn()
      .mockImplementationOnce(
        () =>
          new Promise<void>((resolve) => {
            resolveTask = resolve;
          }),
      )
      .mockResolvedValueOnce(undefined);

    const stop = start(task, 100, onError);

    expect(task).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(100);
    expect(task).toHaveBeenCalledTimes(1);

    // Even after multiple intervals, no overlapping call occurs while first is in flight
    await vi.advanceTimersByTimeAsync(500);
    expect(task).toHaveBeenCalledTimes(1);

    resolveTask();
    await Promise.resolve();
    await Promise.resolve();

    await vi.advanceTimersByTimeAsync(99);
    expect(task).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(task).toHaveBeenCalledTimes(2);

    stop();
    await vi.advanceTimersByTimeAsync(500);
    expect(task).toHaveBeenCalledTimes(2);
    expect(onError).not.toHaveBeenCalled();
  });

  it('forwards errors to onError and keeps polling', async () => {
    vi.useFakeTimers();
    const start = createSerialPoller();
    const onError = vi.fn();
    const boom = new Error('poll failed');
    const task = vi.fn().mockRejectedValueOnce(boom).mockResolvedValueOnce('ok');

    const stop = start(task, 50, onError);

    await vi.advanceTimersByTimeAsync(50);
    expect(onError).toHaveBeenCalledWith(boom);

    await vi.advanceTimersByTimeAsync(50);
    expect(task).toHaveBeenCalledTimes(2);
    stop();
  });

  it('shares a single in-flight read across rapid stop/start cycles (re-entrancy guard)', async () => {
    vi.useFakeTimers();
    const start = createSerialPoller();
    const onError = vi.fn();

    let resolveFirst!: () => void;
    const task = vi
      .fn()
      .mockImplementationOnce(
        () =>
          new Promise<void>((resolve) => {
            resolveFirst = resolve;
          }),
      )
      .mockResolvedValue('second');

    const stop1 = start(task, 100, onError);
    await vi.advanceTimersByTimeAsync(100);
    expect(task).toHaveBeenCalledTimes(1);

    // Stop and restart while first task is still in flight
    stop1();
    const stop2 = start(task, 100, onError);
    await vi.advanceTimersByTimeAsync(100);

    // Must reuse inFlight rather than starting a second overlapping call
    expect(task).toHaveBeenCalledTimes(1);

    resolveFirst();
    await Promise.resolve();
    await Promise.resolve();

    await vi.advanceTimersByTimeAsync(100);
    expect(task).toHaveBeenCalledTimes(2);
    stop2();
  });
});
