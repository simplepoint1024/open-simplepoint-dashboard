import {describe, expect, it} from 'vitest';
import {acquireOperation, operationIsCurrent, releaseOperation, resetOperation} from './operationState';

describe('operationState', () => {
  describe('operationIsCurrent', () => {
    it('requires alive, matching scope, matching owner, and non-aborted signal', () => {
      const controller = new AbortController();

      expect(operationIsCurrent('s1', 's1', 'o1', 'o1', true, controller.signal)).toBe(true);
      expect(operationIsCurrent('s1', 's1', undefined, undefined, true)).toBe(true);

      expect(operationIsCurrent('s1', 's1', 'o1', 'o1', false, controller.signal)).toBe(false);
      expect(operationIsCurrent('s1', 's2', 'o1', 'o1', true, controller.signal)).toBe(false);
      expect(operationIsCurrent('s1', 's1', 'o1', 'o2', true, controller.signal)).toBe(false);

      controller.abort();
      expect(operationIsCurrent('s1', 's1', 'o1', 'o1', true, controller.signal)).toBe(false);
    });
  });

  describe('acquireOperation, releaseOperation, and resetOperation', () => {
    it('acquires exclusively, rejects duplicate acquisition, and fences release by controller identity', () => {
      const slot: {current: AbortController | undefined} = {current: undefined};

      const first = acquireOperation(slot);
      expect(first).toBeInstanceOf(AbortController);
      expect(slot.current).toBe(first);

      expect(acquireOperation(slot)).toBeUndefined();

      const unrelated = new AbortController();
      expect(releaseOperation(slot, unrelated)).toBe(false);
      expect(slot.current).toBe(first);

      expect(releaseOperation(slot, first!)).toBe(true);
      expect(slot.current).toBeUndefined();

      const second = acquireOperation(slot);
      expect(second).toBeInstanceOf(AbortController);
      expect(second).not.toBe(first);

      // Releasing stale first controller must not clear second
      expect(releaseOperation(slot, first!)).toBe(false);
      expect(slot.current).toBe(second);

      // Reset aborts and clears slot
      resetOperation(slot);
      expect(second?.signal.aborted).toBe(true);
      expect(slot.current).toBeUndefined();

      // Safe when already empty
      expect(() => resetOperation(slot)).not.toThrow();
    });
  });
});
