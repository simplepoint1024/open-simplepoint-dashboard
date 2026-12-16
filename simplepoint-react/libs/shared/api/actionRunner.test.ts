import {describe, expect, it, vi} from 'vitest';
import {createActionRunner, isFormValidationError} from './actionRunner';

describe('actionRunner', () => {
  describe('createActionRunner', () => {
    it('executes an action and returns success with its resolved value', async () => {
      const run = createActionRunner();
      const onError = vi.fn();

      const result = await run('save', async () => 42, onError);

      expect(result).toEqual({status: 'success', value: 42});
      expect(onError).not.toHaveBeenCalled();
    });

    it('synchronously locks duplicate calls for the same key while allowing other keys', async () => {
      const run = createActionRunner();
      const onError = vi.fn();
      let resolveFirst!: (value: string) => void;
      const firstAction = vi.fn(
        () =>
          new Promise<string>((resolve) => {
            resolveFirst = resolve;
          }),
      );
      const duplicateAction = vi.fn(async () => 'duplicate');
      const parallelAction = vi.fn(async () => 'other');

      const firstPromise = run('submit', firstAction, onError);
      const duplicateResult = await run('submit', duplicateAction, onError);
      const parallelResult = await run('refresh', parallelAction, onError);

      expect(duplicateResult).toEqual({status: 'busy'});
      expect(duplicateAction).not.toHaveBeenCalled();
      expect(parallelResult).toEqual({status: 'success', value: 'other'});

      resolveFirst('done');
      await expect(firstPromise).resolves.toEqual({status: 'success', value: 'done'});

      const rerunResult = await run('submit', async () => 'again', onError);
      expect(rerunResult).toEqual({status: 'success', value: 'again'});
    });

    it('invokes onError, returns failed, and releases the lock when the action rejects', async () => {
      const run = createActionRunner();
      const onError = vi.fn();
      const boom = new Error('boom');

      const result = await run('delete', async () => {
        throw boom;
      }, onError);

      expect(result).toEqual({status: 'failed'});
      expect(onError).toHaveBeenCalledWith(boom);

      const retryResult = await run('delete', async () => 'recovered', onError);
      expect(retryResult).toEqual({status: 'success', value: 'recovered'});
    });
  });

  describe('isFormValidationError', () => {
    it('returns true only for objects with a non-empty errorFields array', () => {
      expect(isFormValidationError({errorFields: [{name: ['title'], errors: ['Required']}]})).toBe(true);
      expect(isFormValidationError({errorFields: []})).toBe(false);
      expect(isFormValidationError({errorFields: 'not-an-array'})).toBe(false);
      expect(isFormValidationError({})).toBe(false);
      expect(isFormValidationError(new Error('invalid'))).toBe(false);
      expect(isFormValidationError(null)).toBe(false);
      expect(isFormValidationError(undefined)).toBe(false);
      expect(isFormValidationError('errorFields')).toBe(false);
    });
  });
});
