import {afterEach, describe, expect, it, vi} from 'vitest';
import {
  type FeedbackBridge,
  getFeedbackBridge,
  registerFeedbackBridge,
  waitForFeedbackBridge,
} from './feedbackBridge';

function createMockBridge(label: string): FeedbackBridge {
  return {
    message: {error: vi.fn(), info: vi.fn(), success: vi.fn(), warning: vi.fn(), loading: vi.fn(), open: vi.fn(), destroy: vi.fn()},
    modal: {confirm: vi.fn(), info: vi.fn(), success: vi.fn(), error: vi.fn(), warning: vi.fn()},
    ...({__label: label} as Record<string, unknown>),
  } as unknown as FeedbackBridge;
}

describe('feedbackBridge', () => {
  const cleanups: Array<() => void> = [];

  afterEach(() => {
    while (cleanups.length) {
      cleanups.pop()?.();
    }
    vi.useRealTimers();
  });

  it('registers, retrieves, and unregisters the active bridge safely with token fencing', () => {
    expect(getFeedbackBridge()).toBeUndefined();

    const first = createMockBridge('first');
    const second = createMockBridge('second');
    const unregisterFirst = registerFeedbackBridge(first);
    expect(getFeedbackBridge()).toBe(first);

    const unregisterSecond = registerFeedbackBridge(second);
    cleanups.push(unregisterSecond);
    expect(getFeedbackBridge()).toBe(second);

    // Unregistering the superseded first registration must not clear the second.
    unregisterFirst();
    expect(getFeedbackBridge()).toBe(second);

    unregisterSecond();
    expect(getFeedbackBridge()).toBeUndefined();
  });

  it('resolves waitForFeedbackBridge immediately when already registered or timeoutMs <= 0', async () => {
    await expect(waitForFeedbackBridge(0)).resolves.toBeUndefined();
    await expect(waitForFeedbackBridge(-10)).resolves.toBeUndefined();

    const bridge = createMockBridge('ready');
    cleanups.push(registerFeedbackBridge(bridge));

    await expect(waitForFeedbackBridge(500)).resolves.toBe(bridge);
  });

  it('notifies all pending waiters when a bridge registers before the timeout', async () => {
    vi.useFakeTimers();

    const waiter1 = waitForFeedbackBridge(500);
    const waiter2 = waitForFeedbackBridge(1000);

    const bridge = createMockBridge('delayed');
    cleanups.push(registerFeedbackBridge(bridge));

    await expect(Promise.all([waiter1, waiter2])).resolves.toEqual([bridge, bridge]);
  });

  it('resolves with undefined once timeoutMs elapses and detaches expired waiters', async () => {
    vi.useFakeTimers();

    const waiter = waitForFeedbackBridge(300);
    await vi.advanceTimersByTimeAsync(300);
    await expect(waiter).resolves.toBeUndefined();

    const bridge = createMockBridge('late');
    cleanups.push(registerFeedbackBridge(bridge));
    expect(getFeedbackBridge()).toBe(bridge);
  });
});
