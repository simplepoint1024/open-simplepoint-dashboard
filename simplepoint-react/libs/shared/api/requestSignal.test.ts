import {afterEach, describe, expect, it, vi} from 'vitest';
import {createRequestSignal} from './requestSignal';

describe('createRequestSignal', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('returns the external signal directly when timeoutMs is 0 or negative', () => {
    const controller = new AbortController();
    const zero = createRequestSignal(controller.signal, 0);
    expect(zero.signal).toBe(controller.signal);
    expect(zero.isTimeout()).toBe(false);
    zero.cleanup();

    const negative = createRequestSignal(undefined, -100);
    expect(negative.signal).toBeUndefined();
    expect(negative.isTimeout()).toBe(false);
    negative.cleanup();
  });

  it('aborts with TimeoutError when timeout elapses without an external signal', () => {
    vi.useFakeTimers();
    const {signal, cleanup, isTimeout} = createRequestSignal(undefined, 250);

    expect(signal?.aborted).toBe(false);
    expect(isTimeout()).toBe(false);

    vi.advanceTimersByTime(250);

    expect(signal?.aborted).toBe(true);
    expect(isTimeout()).toBe(true);
    expect(signal?.reason).toBeInstanceOf(DOMException);
    expect((signal?.reason as DOMException | undefined)?.name).toBe('TimeoutError');
    cleanup();
  });

  it('cancels the timeout timer when cleanup is invoked early', () => {
    vi.useFakeTimers();
    const {signal, cleanup, isTimeout} = createRequestSignal(undefined, 200);

    cleanup();
    vi.advanceTimersByTime(500);

    expect(signal?.aborted).toBe(false);
    expect(isTimeout()).toBe(false);
  });

  it('keeps external cancellation distinct from timeout when both are active', () => {
    vi.useFakeTimers();
    const external = new AbortController();
    const {signal, cleanup, isTimeout} = createRequestSignal(external.signal, 500);

    external.abort('user-cancelled');
    expect(signal?.aborted).toBe(true);
    expect(isTimeout()).toBe(false);

    // Timeout callback firing after external abort must not mark isTimeout true.
    vi.advanceTimersByTime(600);
    expect(isTimeout()).toBe(false);
    cleanup();
  });

  it('marks timeout when timeout fires before external signal aborts', () => {
    vi.useFakeTimers();
    const external = new AbortController();
    const {signal, cleanup, isTimeout} = createRequestSignal(external.signal, 100);

    vi.advanceTimersByTime(100);
    expect(signal?.aborted).toBe(true);
    expect(isTimeout()).toBe(true);
    cleanup();
  });
});
