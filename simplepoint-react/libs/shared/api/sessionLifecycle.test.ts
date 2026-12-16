import {afterEach, describe, expect, it, vi} from 'vitest';
import {beginSessionExit, isSessionExiting, subscribeSessionExit} from './sessionLifecycle';

type SessionWindow = Window & {__simplepointSessionExiting?: boolean};

describe('sessionLifecycle', () => {
  afterEach(() => {
    delete (window as SessionWindow).__simplepointSessionExiting;
  });

  it('tracks exit state idempotently and notifies subscribers once', () => {
    expect(isSessionExiting()).toBe(false);

    const listener = vi.fn();
    const unsubscribe = subscribeSessionExit(listener);

    beginSessionExit();
    expect(isSessionExiting()).toBe(true);
    expect(listener).toHaveBeenCalledTimes(1);

    // Second call must be a no-op.
    beginSessionExit();
    expect(listener).toHaveBeenCalledTimes(1);

    unsubscribe();
    delete (window as SessionWindow).__simplepointSessionExiting;
    beginSessionExit();
    expect(listener).toHaveBeenCalledTimes(1);
  });

  it('behaves safely when window is undefined', () => {
    const originalWindow = globalThis.window;
    Object.defineProperty(globalThis, 'window', {configurable: true, value: undefined});
    try {
      expect(isSessionExiting()).toBe(false);
      expect(() => beginSessionExit()).not.toThrow();
      const unsubscribe = subscribeSessionExit(vi.fn());
      expect(() => unsubscribe()).not.toThrow();
    } finally {
      Object.defineProperty(globalThis, 'window', {configurable: true, value: originalWindow});
    }
  });
});
